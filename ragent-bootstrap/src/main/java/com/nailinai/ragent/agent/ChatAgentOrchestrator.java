package com.nailinai.ragent.agent;

import com.nailinai.ragent.agent.dto.AgentPlanItem;
import com.nailinai.ragent.agent.dto.AgentRun;
import com.nailinai.ragent.agent.dto.AgentRunState;
import com.nailinai.ragent.agent.dto.AgentRuntimeResult;
import com.nailinai.ragent.agent.dto.AgentStep;
import com.nailinai.ragent.agent.dto.RunUsage;
import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.dto.response.ReferenceChunkResponse;
import com.nailinai.ragent.dto.response.RetrievalResult;
import com.nailinai.ragent.dto.response.ToolCallTraceResponse;
import com.nailinai.ragent.entity.ChatMessage;
import com.nailinai.ragent.chat.service.RetrievalService;
import com.nailinai.ragent.infra.observability.GenAiTelemetry;
import com.nailinai.ragent.user.context.UserIdHolder;
import com.nailinai.ragent.util.ReferenceUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 聊天链路上的 Agent 编排器。
 *
 * <p>职责：为普通知识库问答准备检索增强回答，或将显式 Agent 请求交给
 * {@link AgentRuntimeService} 跑多步循环，再用 {@link FinalAnswerComposer} 组装最终回答提示词。</p>
 *
 * <p>历史说明：本类曾包含一条「单轮工具规划」链路（{@code decideToolPlan} 及其年份正则归一逻辑），
 * 那是 v2.1 之前的遗留实现，在引入多步 Agent Runtime 后已无调用方，于本次改造中删除。</p>
 */
@Component
public class ChatAgentOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(ChatAgentOrchestrator.class);

    private final RetrievalService retrievalService;
    private final AgentRuntimeService agentRuntimeService;
    private final FinalAnswerComposer finalAnswerComposer;
    private final int defaultTopK;
    private final double defaultScoreThreshold;
    private AdaptiveRagPolicy adaptiveRagPolicy;
    private AgentRunStore agentRunStore;
    private GenAiTelemetry telemetry;

    public ChatAgentOrchestrator(RetrievalService retrievalService,
                                 AgentRuntimeService agentRuntimeService,
                                 FinalAnswerComposer finalAnswerComposer,
                                 @Value("${app.rag.top-k}") int defaultTopK,
                                 @Value("${app.rag.reference-distance-threshold:0.6}") double referenceDistanceThreshold) {
        this.retrievalService = retrievalService;
        this.agentRuntimeService = agentRuntimeService;
        this.finalAnswerComposer = finalAnswerComposer;
        this.defaultTopK = defaultTopK;
        this.defaultScoreThreshold = Math.max(0.0, Math.min(1.0, 1 - referenceDistanceThreshold));
    }

    @Autowired(required = false)
    public void setAdaptiveRagPolicy(AdaptiveRagPolicy adaptiveRagPolicy) {
        this.adaptiveRagPolicy = adaptiveRagPolicy;
    }

    @Autowired(required = false)
    public void setAgentRunStore(AgentRunStore agentRunStore) {
        this.agentRunStore = agentRunStore;
    }

    @Autowired(required = false)
    public void setTelemetry(GenAiTelemetry telemetry) {
        this.telemetry = telemetry;
    }

    public RetrievalResult retrieve(ChatRequest request) {
        return retrievalService.retrieve(request, defaultTopK, defaultScoreThreshold);
    }

    public ToolOrchestrationResult prepare(ChatRequest request, List<ChatMessage> history, RetrievalResult retrievalResult) {
        return prepare(request, history, retrievalResult, AgentRuntimeListener.NOOP, null);
    }

    /** 普通知识库问答固定走一次检索和一次有证据约束的回答生成。 */
    public ToolOrchestrationResult prepareRag(ChatRequest request,
                                               List<ChatMessage> history,
                                               RetrievalResult retrievalResult,
                                               AgentRuntimeListener listener) {
        return prepareRetrievedAnswer(request, history, retrievalResult,
                listener == null ? AgentRuntimeListener.NOOP : listener);
    }

    /**
     * 兼容的自适应入口：旧调用方仍可选择高置信快路径，正式聊天路由使用 {@link #prepareRag}。
     */
    public ToolOrchestrationResult prepareAdaptive(ChatRequest request,
                                                   List<ChatMessage> history,
                                                   RetrievalResult retrievalResult,
                                                   AgentRuntimeListener listener,
                                                   AtomicBoolean cancelSignal) {
        if (adaptiveRagPolicy != null && adaptiveRagPolicy.shouldUseFastPath(request, retrievalResult)) {
            return prepareRetrievedAnswer(request, history, retrievalResult,
                    listener == null ? AgentRuntimeListener.NOOP : listener);
        }
        return prepare(request, history, retrievalResult, listener, cancelSignal);
    }

    private ToolOrchestrationResult prepareRetrievedAnswer(ChatRequest request,
                                                          List<ChatMessage> history,
                                                          RetrievalResult retrievalResult,
                                                          AgentRuntimeListener listener) {
        RetrievalResult effectiveRetrieval = normalizeRetrievalResult(retrievalResult);
        long startMs = System.currentTimeMillis();
        String runId = "run_" + UUID.randomUUID().toString().replace("-", "");
        LocalDateTime now = LocalDateTime.now();
        Long primaryKbId = request.primaryKbId();
        GenAiTelemetry.SpanHandle span = telemetry == null
                ? null
                : telemetry.startAgentRunSpan(request.getSessionId(), primaryKbId);
        boolean runPersisted = false;
        try {
            AgentRun initialRun = AgentRun.builder()
                    .runId(runId)
                    .sessionId(request.getSessionId())
                    .kbId(primaryKbId)
                    .userGoal(request.getQuestion())
                    .ownerUserId(UserIdHolder.get())
                    .traceId(telemetry == null ? null : telemetry.currentTraceId())
                    .status("RUNNING")
                    .createdAt(now)
                    .updatedAt(now)
                    .build();
            if (agentRunStore != null) {
                agentRunStore.createRun(initialRun);
                runPersisted = true;
            }
            listener.onRunCreated(initialRun);

            List<ReferenceChunkResponse> references = ReferenceUtils.mergeReferences(
                    effectiveRetrieval.getChunks(), List.of());
            boolean hasEvidence = effectiveRetrieval.getChunks() != null
                    && !effectiveRetrieval.getChunks().isEmpty();
            AgentRun finishedRun = AgentRun.builder()
                    .runId(runId)
                    .sessionId(initialRun.getSessionId())
                    .kbId(initialRun.getKbId())
                    .userGoal(initialRun.getUserGoal())
                    .ownerUserId(initialRun.getOwnerUserId())
                    .traceId(initialRun.getTraceId())
                    .status("SUCCESS")
                    .createdAt(now)
                    .updatedAt(LocalDateTime.now())
                    .build();

            RunUsage usage = new RunUsage(0, 0, 0, 0, 0,
                    Math.max(1L, System.currentTimeMillis() - startMs), BigDecimal.ZERO);

            AgentRuntimeResult fastResult = AgentRuntimeResult.builder()
                    .run(finishedRun)
                    .plan(List.of())
                    .completedTaskKeys(List.of())
                    .steps(List.of())
                    .toolCalls(List.of())
                    .references(references)
                    .retrievalResult(effectiveRetrieval)
                    .supplementalContexts(List.of())
                    .answerMode(hasEvidence ? "rag" : "no_evidence")
                    .usage(usage)
                    .build();

            ToolOrchestrationResult orchestrated = toOrchestrationResult(request, history, fastResult);
            log.info("RAG answer path activated: runId={}, chunks={}, kbIds={}",
                    runId, effectiveRetrieval.getChunks() == null ? 0 : effectiveRetrieval.getChunks().size(),
                    request.resolvedKbIds());
            return orchestrated;
        } catch (RuntimeException ex) {
            if (runPersisted) {
                try {
                    agentRunStore.completeRun(runId, "FAILED", null);
                } catch (RuntimeException persistEx) {
                    ex.addSuppressed(persistEx);
                }
            }
            throw ex;
        } finally {
            if (span != null) {
                span.close();
            }
        }
    }

    public ToolOrchestrationResult prepare(ChatRequest request,
                                           List<ChatMessage> history,
                                           RetrievalResult retrievalResult,
                                           AgentRuntimeListener listener) {
        return prepare(request, history, retrievalResult, listener, null);
    }

    public ToolOrchestrationResult prepare(ChatRequest request,
                                           List<ChatMessage> history,
                                           RetrievalResult retrievalResult,
                                           AgentRuntimeListener listener,
                                           AtomicBoolean cancelSignal) {
        AgentRuntimeResult runtimeResult = agentRuntimeService.run(request, history, retrievalResult, listener, cancelSignal);
        return toOrchestrationResult(request, history, runtimeResult);
    }

    /**
     * 从 checkpoint 继续一次被中断的运行。
     *
     * <p>与 {@link #prepare} 共用同一套结果组装，保证恢复后的最终回答提示词、
     * 引用与用量口径和首次运行完全一致。</p>
     */
    public ToolOrchestrationResult resume(AgentRunState state,
                                          List<AgentStep> existingSteps,
                                          List<ChatMessage> history,
                                          AgentRuntimeListener listener) {
        AgentRuntimeResult runtimeResult = agentRuntimeService.resume(
                state, existingSteps, history, listener, new AtomicBoolean(false));
        return toOrchestrationResult(state.getRequest(), history, runtimeResult);
    }

    private ToolOrchestrationResult toOrchestrationResult(ChatRequest request,
                                                          List<ChatMessage> history,
                                                          AgentRuntimeResult runtimeResult) {
        String finalPrompt = "no_evidence".equals(runtimeResult.getAnswerMode())
                ? null
                : finalAnswerComposer.buildPrompt(request, history, runtimeResult);
        return ToolOrchestrationResult.builder()
                .runId(runtimeResult.getRun().getRunId())
                .runStatus(runtimeResult.getRun().getStatus())
                .finalPrompt(finalPrompt)
                .agentPlan(runtimeResult.getPlan())
                .currentActionKey(runtimeResult.getCurrentActionKey())
                .completedTaskKeys(runtimeResult.getCompletedTaskKeys())
                .toolCalls(runtimeResult.getToolCalls())
                .references(runtimeResult.getReferences())
                .retrievalResult(runtimeResult.getRetrievalResult())
                .answerMode(runtimeResult.getAnswerMode())
                .agentSteps(runtimeResult.getSteps())
                .usage(runtimeResult.getUsage())
                .traceId(runtimeResult.getRun().getTraceId())
                .build();
    }

    private RetrievalResult normalizeRetrievalResult(RetrievalResult retrievalResult) {
        if (retrievalResult == null) {
            return RetrievalResult.builder().chunks(List.of()).build();
        }
        return RetrievalResult.builder()
                .originalQuery(retrievalResult.getOriginalQuery())
                .effectiveQuery(retrievalResult.getEffectiveQuery())
                .queryRewritten(retrievalResult.isQueryRewritten())
                .reranked(retrievalResult.isReranked())
                .degradedChannels(retrievalResult.getDegradedChannels() == null
                        ? List.of()
                        : retrievalResult.getDegradedChannels())
                .chunks(retrievalResult.getChunks() == null ? List.of() : retrievalResult.getChunks())
                .build();
    }

    @lombok.Builder
    @lombok.Value
    public static class ToolOrchestrationResult {
        String runId;
        String runStatus;
        String finalPrompt;
        List<AgentPlanItem> agentPlan;
        String currentActionKey;
        List<String> completedTaskKeys;
        List<ToolCallTraceResponse> toolCalls;
        List<ReferenceChunkResponse> references;
        RetrievalResult retrievalResult;
        String answerMode;
        List<AgentStep> agentSteps;
        com.nailinai.ragent.agent.dto.RunUsage usage;
        String traceId;
    }
}
