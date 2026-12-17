package com.nailinai.ragent.chat.service.impl;

import com.nailinai.ragent.agent.ChatAgentOrchestrator;
import com.nailinai.ragent.agent.FinalAnswerComposer;
import com.nailinai.ragent.agent.AgentRunStore;
import com.nailinai.ragent.agent.AgentRuntimeListener;
import com.nailinai.ragent.agent.ApprovalOutcome;
import com.nailinai.ragent.agent.ApprovalRegistry;
import com.nailinai.ragent.agent.dto.AgentRunState;
import com.nailinai.ragent.agent.dto.AgentStep;
import com.nailinai.ragent.agent.dto.RunUsage;
import com.nailinai.ragent.audit.AuditService;
import com.nailinai.ragent.entity.AgentRunEntity;
import com.nailinai.ragent.feature.FeatureFlagService;
import com.nailinai.ragent.feature.FeatureFlagsResponse;
import com.nailinai.ragent.user.context.UserIdHolder;
import com.nailinai.ragent.chat.guardrail.GuardrailManager;
import com.nailinai.ragent.chat.guardrail.GuardrailResult;
import com.nailinai.ragent.chat.intent.IntentClassifier;
import com.nailinai.ragent.chat.intent.IntentDecision;
import com.nailinai.ragent.chat.intent.IntentRouter;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.mapper.ChatMessageMapper;
import com.nailinai.ragent.dto.response.AgentRunDetailResponse;
import com.nailinai.ragent.dto.response.ChatResponse;
import com.nailinai.ragent.dto.response.RetrievalResult;
import com.nailinai.ragent.dto.response.SessionSummaryResponse;
import com.nailinai.ragent.dto.response.ToolCallTraceResponse;
import com.nailinai.ragent.entity.ChatMessage;
import com.nailinai.ragent.chat.service.ChatService;
import com.nailinai.ragent.chat.service.ChatStreamSink;
import com.nailinai.ragent.chat.service.ChunkOptimizer;
import com.nailinai.ragent.infra.chat.ChatClient;
import com.nailinai.ragent.infra.chat.LlmRequestTooLongException;
import com.nailinai.ragent.chat.service.MemoryService;
import com.nailinai.ragent.chat.retrieve.EffectiveRetrievalConfig;
import com.nailinai.ragent.chat.retrieve.KbRetrievalConfigService;
import com.nailinai.ragent.framework.util.JsonUtils;
import com.nailinai.ragent.util.CitationValidator;
import com.nailinai.ragent.util.PromptBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

@Service
public class ChatServiceImpl implements ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatServiceImpl.class);
    private static final String NO_EVIDENCE_ANSWER =
            "我暂时没有在所选知识库中找到足够依据回答这个问题。你可以补充关键词，或确认当前选择的知识库。";

    private final MemoryService memoryService;
    private final ChatAgentOrchestrator chatAgentOrchestrator;
    private final FinalAnswerComposer finalAnswerComposer;
    private final AgentRunStore agentRunStore;
    private final PromptBuilder promptBuilder;
    private final ChatClient chatClient;
    private final ChatMessageMapper chatMessageMapper;
    private final IntentClassifier intentClassifier;
    private final IntentRouter intentRouter;
    private final SessionExecutionGuard sessionExecutionGuard;
    private final ContextWindowManager contextWindowManager;
    private final GuardrailManager guardrailManager;
    private final CitationValidator citationValidator;
    private final ScheduledExecutorService sseHeartbeatExecutor;
    private final int topK;
    private final int historyLimit;
    private final double defaultScoreThreshold;
    /** 大 chunk 拆片限速（打字机演示效果）：默认关闭，LLM 流式直发；见 ChunkOptimizer 类注释 */
    private final boolean chunkSplitEnabled;

    /**
     * 待决审批注册表。用 setter 注入并允许缺省：单元测试里直接 new 时不具备审批通道，
     * 审批策略会按「问不到人」处理——这正是期望的降级行为，而不是让测试意外阻塞。
     */
    private ApprovalRegistry approvalRegistry;

    /** 人工确认的等待上限；超时按未授权处理，绝不放行 */
    private long toolApprovalTimeoutMs = 120000L;

    /** 审计：run 恢复等运维操作旁路记录；单测直接 new 时为 null */
    private AuditService auditService;

    /** 运行中插话队列；单测直接 new 时为 null（steerRun 返回 false） */
    private com.nailinai.ragent.agent.AgentSteeringQueue steeringQueue;

    /** 知识库读权限校验（owner / editor / viewer）；单测直接 new 时为 null，跳过预校验 */
    private com.nailinai.ragent.kb.KnowledgeBaseAccessService kbAccessService;

    /** SSE 指标；单测直接 new 时为 null，不记录指标 */
    private com.nailinai.ragent.observability.SseMetrics sseMetrics;

    /** 管理端功能开关；直接构造的离线测试不装配时保持旧行为。 */
    private FeatureFlagService featureFlagService;

    /** 管理员配置的检索策略，用于记录实际生效的对话配置。 */
    private KbRetrievalConfigService kbRetrievalConfigService;

    @Autowired(required = false)
    public void setApprovalRegistry(ApprovalRegistry approvalRegistry) {
        this.approvalRegistry = approvalRegistry;
    }

    @Autowired(required = false)
    public void setAuditService(AuditService auditService) {
        this.auditService = auditService;
    }

    @Autowired(required = false)
    public void setSteeringQueue(com.nailinai.ragent.agent.AgentSteeringQueue steeringQueue) {
        this.steeringQueue = steeringQueue;
    }

    @Autowired(required = false)
    public void setKbAccessService(com.nailinai.ragent.kb.KnowledgeBaseAccessService kbAccessService) {
        this.kbAccessService = kbAccessService;
    }

    @Autowired(required = false)
    public void setSseMetrics(com.nailinai.ragent.observability.SseMetrics sseMetrics) {
        this.sseMetrics = sseMetrics;
    }

    @Autowired(required = false)
    public void setFeatureFlagService(FeatureFlagService featureFlagService) {
        this.featureFlagService = featureFlagService;
    }

    @Autowired(required = false)
    public void setKbRetrievalConfigService(KbRetrievalConfigService kbRetrievalConfigService) {
        this.kbRetrievalConfigService = kbRetrievalConfigService;
    }

    @Value("${app.agent.tool-approval.approval-timeout-ms:120000}")
    public void setToolApprovalTimeoutMs(long toolApprovalTimeoutMs) {
        this.toolApprovalTimeoutMs = Math.max(5000L, toolApprovalTimeoutMs);
    }

    public ChatServiceImpl(MemoryService memoryService,
                           ChatAgentOrchestrator chatAgentOrchestrator,
                           FinalAnswerComposer finalAnswerComposer,
                           AgentRunStore agentRunStore,
                           PromptBuilder promptBuilder,
                           ChatClient chatClient,
                           ChatMessageMapper chatMessageMapper,
                           IntentClassifier intentClassifier,
                           IntentRouter intentRouter,
                           SessionExecutionGuard sessionExecutionGuard,
                           ContextWindowManager contextWindowManager,
                           GuardrailManager guardrailManager,
                           CitationValidator citationValidator,
                           ScheduledExecutorService sseHeartbeatExecutor,
                           @Value("${app.rag.top-k}") int topK,
                           @Value("${app.rag.reference-distance-threshold:0.6}") double referenceDistanceThreshold,
                           @Value("${app.rag.history-limit}") int historyLimit,
                           @Value("${app.chat.chunk-optimizer.split-enabled:false}") boolean chunkSplitEnabled) {
        this.memoryService = memoryService;
        this.chatAgentOrchestrator = chatAgentOrchestrator;
        this.finalAnswerComposer = finalAnswerComposer;
        this.agentRunStore = agentRunStore;
        this.promptBuilder = promptBuilder;
        this.chatClient = chatClient;
        this.chatMessageMapper = chatMessageMapper;
        this.intentClassifier = intentClassifier;
        this.intentRouter = intentRouter;
        this.sessionExecutionGuard = sessionExecutionGuard;
        this.contextWindowManager = contextWindowManager;
        this.guardrailManager = guardrailManager;
        this.citationValidator = citationValidator;
        this.sseHeartbeatExecutor = sseHeartbeatExecutor;
        this.topK = topK;
        this.historyLimit = historyLimit;
        this.chunkSplitEnabled = chunkSplitEnabled;
        this.defaultScoreThreshold = Math.max(0.0, Math.min(1.0, 1 - referenceDistanceThreshold));
    }

    @Override
    public ChatResponse chat(ChatRequest request) {
        applyManagedRetrievalSettings(request);
        GuardrailResult guardrail = guardrailManager.validate(request);
        if (!guardrail.allowed()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, guardrail.reason());
        }
        assertKnowledgeBaseReadable(request);
        if (!sessionExecutionGuard.tryAcquire(request.getSessionId())) {
            throw new BusinessException(ErrorCode.CONFLICT, "当前会话正在处理中，请稍后再试");
        }
        try {
            return doChat(request);
        } finally {
            sessionExecutionGuard.release(request.getSessionId());
        }
    }

    private ChatResponse doChat(ChatRequest request) {
        // 先校验会话归属再写消息：知道 sessionId 不能成为读写他人会话的入口
        List<ChatMessage> recentMessages = memoryService.getRecentMessages(request.getSessionId(), historyLimit);
        assertSessionOwner(recentMessages);
        memoryService.saveUserMessage(request.getSessionId(), request.primaryKbId(), request.getQuestion());
        List<ChatMessage> history = contextWindowManager.trimHistory(recentMessages, 2);

        IntentDecision decision = resolveIntent(request);
        IntentRouter.RoutingOutcome outcome = intentRouter.route(decision, request, history);

        if (outcome.mode() == IntentRouter.Mode.CLARIFY) {
            String clarification = outcome.clarification();
            memoryService.saveAssistantMessage(
                    request.getSessionId(),
                    request.primaryKbId(),
                    null,
                    clarification,
                    JsonUtils.toJson(List.of()),
                    JsonUtils.toJson(List.of())
            );
            return ChatResponse.builder()
                    .answer(clarification)
                    .answerMode("clarify")
                    .clarification(clarification)
                    .references(List.of())
                    .toolCalls(List.of())
                    .agentPlan(List.of())
                    .completedTaskKeys(List.of())
                    .agentSteps(List.of())
                    .build();
        }

        if (outcome.mode() == IntentRouter.Mode.DIRECT) {
            String answer = directChat(history, request.getQuestion(), request.getSkillNames());
            memoryService.saveAssistantMessage(
                    request.getSessionId(),
                    request.primaryKbId(),
                    null,
                    answer,
                    JsonUtils.toJson(List.of()),
                    JsonUtils.toJson(List.of())
            );
            return ChatResponse.builder()
                    .answer(answer)
                    .answerMode("chat")
                    .references(List.of())
                    .toolCalls(List.of())
                    .agentPlan(List.of())
                    .completedTaskKeys(List.of())
                    .agentSteps(List.of())
                    .build();
        }

        ChatAgentOrchestrator.ToolOrchestrationResult orchestration = outcome.orchestration();
        boolean statusPersisted = false;
        try {
            // 引用真实性校验：模型可能编造 references 里不存在的「片段#N」引用，
            // 交给用户前剔除（同步路径的修正对用户完全可见）
            String answer = citationValidator.validateAndFix(
                    isNoEvidence(orchestration)
                            ? NO_EVIDENCE_ANSWER
                            : finalAnswerComposer.composeAnswer(orchestration.getFinalPrompt()),
                    orchestration.getReferences());
            agentRunStore.completeRun(orchestration.getRunId(), orchestration.getRunStatus(), answer,
                    orchestration.getUsage());
            statusPersisted = true;

            memoryService.saveAssistantMessage(
                    request.getSessionId(),
                    request.primaryKbId(),
                    orchestration.getRunId(),
                    answer,
                    JsonUtils.toJson(orchestration.getReferences()),
                    JsonUtils.toJson(sanitizeToolCalls(orchestration.getToolCalls()))
            );

            return ChatResponse.builder()
                    .runId(orchestration.getRunId())
                    .runStatus(orchestration.getRunStatus())
                    .answer(answer)
                    .answerMode(orchestration.getAnswerMode())
                    .retrievalConfig(buildRetrievalConfig(request, orchestration.getRetrievalResult()))
                    .references(orchestration.getReferences())
                    .toolCalls(orchestration.getToolCalls())
                    .agentPlan(orchestration.getAgentPlan())
                    .currentActionKey(orchestration.getCurrentActionKey())
                    .completedTaskKeys(orchestration.getCompletedTaskKeys())
                    .agentSteps(orchestration.getAgentSteps())
                    .usage(orchestration.getUsage())
                    .traceId(orchestration.getTraceId())
                    .build();
        } catch (RuntimeException exception) {
            // 终态已写过就不要再改写成 FAILED：否则「回答已落库、仅后续写消息失败」
            // 会把一次成功运行降级，并把用量/成本列清空。
            if (!statusPersisted && orchestration != null) {
                completeRunFailedQuietly(orchestration.getRunId(), exception);
            }
            throw exception;
        }
    }

    @Override
    public void streamChat(ChatRequest request, SseEmitter emitter) {
        streamChat(request, new SseChatStreamSink(emitter, sseMetrics));
    }

    @Override
    public void streamChat(ChatRequest request, ChatStreamSink sink) {
        applyManagedRetrievalSettings(request);
        GuardrailResult guardrail = guardrailManager.validate(request);
        if (!guardrail.allowed()) {
            send(sink, "error", Map.of("message", guardrail.reason()));
            sink.complete();
            return;
        }
        try {
            assertKnowledgeBaseReadable(request);
        } catch (BusinessException accessDenied) {
            // SSE 连接已建立：用 error 事件结束，而不是让异常冒到容器变成断开
            send(sink, "error", Map.of("message", accessDenied.getMessage()));
            sink.complete();
            return;
        }
        if (!sessionExecutionGuard.tryAcquire(request.getSessionId())) {
            send(sink, "error", Map.of("message", "当前会话正在处理中，请稍后再试"));
            sink.complete();
            return;
        }
        try {
            streamChatInternal(request, sink);
        } catch (BusinessException denied) {
            // 会话归属校验失败发生在事件循环开始前：用 error 事件结束，而不是让连接异常断开
            send(sink, "error", Map.of("message", denied.getMessage()));
            sink.complete();
        } finally {
            sessionExecutionGuard.release(request.getSessionId());
        }
    }

    private void streamChatInternal(ChatRequest request, ChatStreamSink sink) {
        // 先校验会话归属再写消息：知道 sessionId 不能成为读写他人会话的入口
        List<ChatMessage> recentMessages = memoryService.getRecentMessages(request.getSessionId(), historyLimit);
        assertSessionOwner(recentMessages);
        memoryService.saveUserMessage(request.getSessionId(), request.primaryKbId(), request.getQuestion());
        ChatAgentOrchestrator.ToolOrchestrationResult orchestration = null;
        // 运行创建后、orchestration 赋值前也可能抛异常（例如路由装配阶段）。
        // 用 onRunCreated 记下 runId，失败处理才能把这条 RUNNING 记录终结掉。
        java.util.concurrent.atomic.AtomicReference<String> createdRunId =
                new java.util.concurrent.atomic.AtomicReference<>();
        boolean statusPersisted = false;
        StringBuilder answerBuilder = new StringBuilder();
        StreamState streamState = new StreamState();
        AtomicBoolean cancelSignal = new AtomicBoolean(false);
        // 审批的归属校验要用发起人 id。取的是 Controller 在请求线程捕获、再绑定到异步线程上的值：
        // 本方法已运行在异步线程里，直接读 Sa-Token 的 ThreadLocal 必然失败
        // （UserIdHolder.get() 只读绑定值/回退 capture，不会抛异常）。
        Long streamUserId = UserIdHolder.get();
        // 同一次运行内已获授权的调用签名（工具名 + 参数）。模型常把同一个调用重复发出，
        // 每次都弹窗会让用户觉得「批了也没用」；记忆范围刻意只限本次运行——
        // 下一次提问必须重新授权，避免一次同意变成长期放行。
        java.util.Set<String> approvedCallSignatures = java.util.concurrent.ConcurrentHashMap.newKeySet();
        sink.onDisconnect(() -> {
            // 断开即取消：不要等下一次心跳（≤10s）才把信号传给运行时
            streamState.markDisconnected();
            cancelSignal.set(true);
        });
        List<ChatMessage> history = contextWindowManager.trimHistory(recentMessages, 2);

        ScheduledFuture<?> heartbeatFuture = sseHeartbeatExecutor.scheduleAtFixedRate(
                () -> {
                    try {
                        if (streamState.isDisconnected()) {
                            cancelSignal.set(true);
                            return;
                        }
                        if (!send(sink, "ping", Map.of("ts", System.currentTimeMillis()))) {
                            // 心跳写失败说明连接已断：标记断开并取消运行，
                            // 不必等 SSE 10 分钟超时才发现
                            streamState.markDisconnected();
                            cancelSignal.set(true);
                        }
                    } catch (Exception ex) {
                        // scheduleAtFixedRate 的任务抛未捕获异常会静默终止后续所有调度；
                        // 心跳失败必须记录并吞掉，保证心跳循环不被一次瞬时故障杀死
                        log.warn("SSE heartbeat task failed", ex);
                    }
                },
                10,
                10,
                TimeUnit.SECONDS
        );

        try {

            IntentDecision streamDecision = resolveIntent(request);
            AgentRuntimeListener runtimeListener = new AgentRuntimeListener() {
                @Override
                public void onRunCreated(com.nailinai.ragent.agent.dto.AgentRun run) {
                    createdRunId.set(run.getRunId());
                    if (streamState.isDisconnected()) {
                        return;
                    }
                    java.util.Map<String, Object> runPayload = new java.util.LinkedHashMap<>();
                    runPayload.put("runId", run.getRunId());
                    runPayload.put("status", run.getStatus());
                    runPayload.put("traceId", run.getTraceId());
                    send(sink, "run_status", runPayload);
                }

                @Override
                public void onStepStarted(com.nailinai.ragent.agent.dto.AgentStep step) {
                    if (streamState.isDisconnected()) {
                        return;
                    }
                    send(sink, "agent_step", step);
                }

                @Override
                public void onPlanUpdated(String runId,
                                          java.util.List<com.nailinai.ragent.agent.dto.AgentPlanItem> plan,
                                          String currentActionKey,
                                          java.util.List<String> completedTaskKeys,
                                          java.util.List<java.util.Map<String, Object>> skippedTaskKeys,
                                          java.util.List<String> unresolvedTaskKeys) {
                    if (streamState.isDisconnected()) {
                        return;
                    }
                    // skipped / unresolved 让前端区分「合理跳过」与「漏做」；
                    // 只传事实，展示策略（是否呈现计划状态）由前端决定。
                    java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
                    payload.put("runId", runId);
                    payload.put("tasks", plan);
                    payload.put("currentActionKey", currentActionKey == null ? "" : currentActionKey);
                    payload.put("completedTaskKeys", completedTaskKeys == null ? java.util.List.of() : completedTaskKeys);
                    payload.put("skippedTaskKeys", skippedTaskKeys == null ? java.util.List.of() : skippedTaskKeys);
                    payload.put("unresolvedTaskKeys", unresolvedTaskKeys == null ? java.util.List.of() : unresolvedTaskKeys);
                    send(sink, "agent_plan", payload);
                }

                @Override
                public void onStepCompleted(com.nailinai.ragent.agent.dto.AgentStep step) {
                    if (streamState.isDisconnected()) {
                        return;
                    }
                    send(sink, "agent_step", step);
                }

                @Override
                public void onToolResult(ToolCallTraceResponse trace) {
                    if (streamState.isDisconnected()) {
                        return;
                    }
                    send(sink, "tool_result", trace);
                }

                @Override
                public void onRunCompleted(com.nailinai.ragent.agent.dto.AgentRun run) {
                    if (streamState.isDisconnected()) {
                        return;
                    }
                    send(sink, "run_status", Map.of(
                            "runId", run.getRunId(),
                            "status", run.getStatus()
                    ));
                }

                @Override
                public void onSteering(String runId, String message) {
                    if (streamState.isDisconnected()) {
                        return;
                    }
                    java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
                    payload.put("runId", runId);
                    payload.put("message", message);
                    send(sink, "steering", payload);
                }

                @Override
                public boolean supportsApproval() {
                    return approvalRegistry != null;
                }

                /**
                 * 工具审批：把待确认项推给前端，然后<b>阻塞当前线程</b>等人从另一个 HTTP 请求回话。
                 *
                 * <p>这里必须阻塞而不是「先拒绝、稍后重试」——策略要的是明确结论，
                 * 而结论只能来自人。SSE 单向，所以客户端无法在同一条连接上答复，
                 * 只能走独立的提交接口；两边通过 {@link ApprovalRegistry} 会合。</p>
                 */
                @Override
                public ApprovalOutcome requestApproval(com.nailinai.ragent.agent.dto.ApprovalRequest request) {
                    if (approvalRegistry == null || streamState.isDisconnected()) {
                        return ApprovalOutcome.UNAVAILABLE;
                    }
                    String signature = request.toolName() + "|" + request.arguments();
                    if (approvedCallSignatures.contains(signature)) {
                        // 同一运行内同一个调用已获授权，不再重复打扰用户
                        return ApprovalOutcome.APPROVED;
                    }
                    ApprovalRegistry.PendingApproval approval =
                            approvalRegistry.register(request.runId(), request.toolName(), streamUserId);
                    java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
                    payload.put("approvalId", approval.approvalId());
                    payload.put("runId", request.runId());
                    payload.put("toolName", request.toolName());
                    payload.put("displayName", request.displayName());
                    payload.put("source", request.source());
                    payload.put("arguments", request.arguments());
                    payload.put("riskSummary", request.riskSummary());
                    payload.put("timeoutSeconds", toolApprovalTimeoutMs / 1000);
                    try {
                        if (!send(sink, "approval_required", payload)) {
                            // 连接已断时 send 返回 false（不抛异常）：没人能看到审批弹窗，
                            // 立刻撤销并返回不可用，不再阻塞等待超时
                            approvalRegistry.remove(approval.approvalId());
                            streamState.markDisconnected();
                            cancelSignal.set(true);
                            return ApprovalOutcome.UNAVAILABLE;
                        }
                    } catch (RuntimeException ex) {
                        approvalRegistry.remove(approval.approvalId());
                        return ApprovalOutcome.UNAVAILABLE;
                    }
                    try {
                        ApprovalOutcome outcome = approvalRegistry.await(approval.approvalId(),
                                toolApprovalTimeoutMs, () -> !streamState.isDisconnected());
                        if (outcome == ApprovalOutcome.APPROVED) {
                            approvedCallSignatures.add(signature);
                        }
                        return outcome;
                    } finally {
                        approvalRegistry.remove(approval.approvalId());
                    }
                }
            };
            IntentRouter.RoutingOutcome streamOutcome = intentRouter.route(streamDecision, request, history, runtimeListener, cancelSignal);

            if (streamOutcome.mode() == IntentRouter.Mode.CLARIFY) {
                streamClarify(request, sink, streamState, streamOutcome.clarification());
                return;
            }
            if (streamOutcome.mode() == IntentRouter.Mode.DIRECT) {
                streamDirectChat(request, sink, streamState, history, answerBuilder);
                return;
            }

            orchestration = streamOutcome.orchestration();
            ensureStreamConnected(streamState, "sse client disconnected before answer generation");

            ScheduledExecutorService chunkScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = Thread.ofVirtual().unstarted(r);
            t.setName("chunk-sched");
            return t;
        });
            ChunkOptimizer messageOptimizer = new ChunkOptimizer(
                    optimizedChunk -> {
                        ensureStreamConnected(streamState, "sse client disconnected while sending message");
                        if (!send(sink, "message", Map.of("delta", optimizedChunk))) {
                            streamState.markDisconnected();
                            throw new IllegalStateException("sse client disconnected while sending message");
                        }
                    },
                    chunkScheduler,
                    chunkSplitEnabled
            );

            try {
                if (isNoEvidence(orchestration)) {
                    answerBuilder.append(NO_EVIDENCE_ANSWER);
                    messageOptimizer.accept(NO_EVIDENCE_ANSWER);
                } else {
                    finalAnswerComposer.streamAnswer(
                            orchestration.getFinalPrompt(),
                            reasoning -> {
                                if (StringUtils.hasText(reasoning)) {
                                    ensureStreamConnected(streamState, "sse client disconnected while sending reasoning");
                                    if (!send(sink, "thinking", Map.of("delta", reasoning))) {
                                        streamState.markDisconnected();
                                        throw new IllegalStateException("sse client disconnected while sending reasoning");
                                    }
                                }
                            },
                            chunk -> {
                                if (chunk != null && !chunk.isEmpty()) {
                                    answerBuilder.append(chunk);
                                    messageOptimizer.accept(chunk);
                                }
                            }
                    );
                }
                messageOptimizer.flush();
            } finally {
                chunkScheduler.shutdownNow();
            }

            // 引用真实性校验：流式 delta 已实时发出、无法回撤，这里修正的是
            // 持久化的消息与 done 事件携带的最终回答（前端以最终回答渲染正文）
            String answer = citationValidator.validateAndFix(
                    answerBuilder.toString().trim(), orchestration.getReferences());
            if (!StringUtils.hasText(answer)) {
                throw new BusinessException(ErrorCode.INTERNAL_ERROR, "model returned empty content");
            }
            agentRunStore.completeRun(orchestration.getRunId(), orchestration.getRunStatus(), answer,
                    orchestration.getUsage());
            statusPersisted = true;
            send(sink, "run_status", Map.of(
                    "runId", orchestration.getRunId(),
                    "status", orchestration.getRunStatus()
            ));

            memoryService.saveAssistantMessage(
                    request.getSessionId(),
                    request.primaryKbId(),
                    orchestration.getRunId(),
                    answer,
                    JsonUtils.toJson(orchestration.getReferences()),
                    JsonUtils.toJson(sanitizeToolCalls(orchestration.getToolCalls()))
            );

            List<ToolCallTraceResponse> sanitizedToolCalls = sanitizeToolCalls(orchestration.getToolCalls());
            if (!sanitizedToolCalls.isEmpty() && !send(sink, "tool_calls", sanitizedToolCalls)) {
                sink.complete();
                return;
            }
            if (!send(sink, "references", orchestration.getReferences())) {
                sink.complete();
                return;
            }
            send(sink, "done", ChatResponse.builder()
                    .runId(orchestration.getRunId())
                    .runStatus(orchestration.getRunStatus())
                    .answer(answer)
                    .answerMode(orchestration.getAnswerMode())
                    .retrievalConfig(buildRetrievalConfig(request, orchestration.getRetrievalResult()))
                    .references(orchestration.getReferences())
                    .toolCalls(sanitizedToolCalls)
                    .agentPlan(orchestration.getAgentPlan())
                    .currentActionKey(orchestration.getCurrentActionKey())
                    .completedTaskKeys(orchestration.getCompletedTaskKeys())
                    .agentSteps(orchestration.getAgentSteps())
                    .usage(orchestration.getUsage())
                    .traceId(orchestration.getTraceId())
                    .build());
            sink.complete();
        } catch (Exception ex) {
            try {
                handleStreamingFailure(request, sink, orchestration, answerBuilder.toString().trim(),
                        createdRunId.get(), statusPersisted, ex);
                if (!isClientDisconnect(ex)) {
                    Map<String, Object> errorPayload = new LinkedHashMap<>();
                    errorPayload.put("message", ex.getMessage() == null ? "stream chat failed" : ex.getMessage());
                    if (ex instanceof LlmRequestTooLongException) {
                        errorPayload.put("code", "CONTEXT_TOO_LONG");
                    }
                    send(sink, "error", errorPayload);
                }
            } catch (Exception failureHandlingException) {
                // 兜底：失败处理自身（completeRun/落库/发事件）再出问题也不能跳过 complete，
                // 否则 SSE 连接与相关资源永久挂住。
                log.warn("stream failure handling failed, sessionId={}", request.getSessionId(), failureHandlingException);
            }
            sink.complete();
        } finally {
            if (heartbeatFuture != null) {
                heartbeatFuture.cancel(false);
            }
        }
    }

    @Override
    public List<ChatMessage> getSessionMessages(String sessionId) {
        List<ChatMessage> messages = memoryService.getSessionMessages(sessionId);
        assertSessionOwner(messages);
        return messages;
    }

    @Override
    public List<SessionSummaryResponse> listSessions() {
        Long userId = UserIdHolder.get();
        List<Map<String, Object>> rows = chatMessageMapper.selectSessionSummaries(userId);
        List<SessionSummaryResponse> result = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            String sessionId = (String) row.get("sessionId");
            String title = (String) row.get("title");
            if (title != null && title.length() > 22) {
                title = title.substring(0, 22);
            }
            Number messageCount = (Number) row.get("messageCount");
            Object kbIdObj = row.get("kbId");
            Long kbId = kbIdObj instanceof Number ? ((Number) kbIdObj).longValue() : null;
            // kbName 已由 SQL join 带出：此前每个会话各查一次知识库，会话多时是 N+1
            Object kbNameObj = row.get("kbName");
            String kbName = kbNameObj instanceof String name ? name : "";
            // MyBatis 的 Map 结果里 timestamp 列是 java.sql.Timestamp，
            // 直接强转 LocalDateTime 会 ClassCastException（接口 500 → 前端降级到旧缓存）
            Object lastActivityObj = row.get("lastActivityAt");
            String lastActivityStr = "";
            if (lastActivityObj instanceof java.time.LocalDateTime ldt) {
                lastActivityStr = ldt.toString();
            } else if (lastActivityObj instanceof java.sql.Timestamp ts) {
                lastActivityStr = ts.toLocalDateTime().toString();
            }
            result.add(SessionSummaryResponse.builder()
                    .sessionId(sessionId)
                    .title(title != null ? title : "未命名会话")
                    .preview("")
                    .kbId(kbId)
                    .kbName(kbName)
                    .messageCount(messageCount != null ? messageCount.intValue() : 0)
                    .lastActivityAt(lastActivityStr)
                    .build());
        }
        return result;
    }

    @Override
    public void deleteSession(String sessionId) {
        assertSessionOwner(memoryService.getSessionMessages(sessionId));
        chatMessageMapper.deleteBySessionId(sessionId);
    }

    /**
     * 会话归属校验：sessionId 虽是前端生成的随机串，但不能假设它不可泄露——
     * 任何登录用户拿到他人 sessionId 都不得读取或删除。
     * 空会话（尚无消息）无数据可泄露，直接放行。
     */
    /**
     * 进入 LLM 之前先校验知识库读权限（owner / editor / viewer 均可）。
     *
     * <p>检索 SQL 本身也是 fail-closed 的，但提前校验能把「知识库不存在/无权访问」
     * 变成明确的 404，而不是让 Agent 在空检索结果上继续消耗 token。</p>
     */
    private void assertKnowledgeBaseReadable(ChatRequest request) {
        if (kbAccessService == null || request == null) {
            return;
        }
        List<Long> kbIds = request.resolvedKbIds();
        if (kbIds.isEmpty()) {
            return;
        }
        Long userId = UserIdHolder.get();
        if (userId == null) {
            return;
        }
        for (Long kbId : kbIds) {
            kbAccessService.requireReadable(kbId, userId);
        }
    }

    private void assertSessionOwner(List<ChatMessage> messages) {
        if (messages.isEmpty()) {
            return;
        }
        Long ownerUserId = messages.get(0).getOwnerUserId();
        Long currentUserId = UserIdHolder.get();
        // 安全：owner 为 NULL 说明历史异步路径丢过用户上下文，这类会话对任何
        // 用户（包括管理员）都不应可见可删，统一按不存在处理，避免成为共享数据。
        if (ownerUserId == null || !ownerUserId.equals(currentUserId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "session not found");
        }
    }

    @Override
    public AgentRunDetailResponse getRunDetail(String runId) {
        AgentRunDetailResponse detail = agentRunStore.getRunDetail(runId);
        // 安全：run 详情含原始提问、最终回答与全部执行步骤，必须校验归属。
        // 优先用 run 自带的 owner_user_id（建 run 时从 UserIdHolder 写入）；
        // 迁移前的历史 run 该列为 NULL，回退到旧的会话消息归属校验——
        // 两类路径都保证「非本人不可读」，不因迁移引入放行口子。
        Long ownerUserId = detail.getOwnerUserId();
        if (ownerUserId != null) {
            Long currentUserId = UserIdHolder.get();
            if (!ownerUserId.equals(currentUserId)) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "agent run not found");
            }
            return detail;
        }
        assertSessionOwner(memoryService.getSessionMessages(detail.getSessionId()));
        return detail;
    }

    @Override
    public ChatResponse resumeRun(String runId) {
        requireAgentEnabled();
        if (!StringUtils.hasText(runId)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "runId is required");
        }
        AgentRunEntity run = agentRunStore.getRun(runId);
        if (run == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "agent run not found");
        }
        assertRunOwner(run);
        if (!"INTERRUPTED".equalsIgnoreCase(run.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT,
                    "仅支持恢复处于 INTERRUPTED 状态的运行（当前状态 " + run.getStatus() + "）");
        }
        String sessionId = run.getSessionId();
        if (!StringUtils.hasText(sessionId)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "run is not associated with a session");
        }
        if (!sessionExecutionGuard.tryAcquire(sessionId)) {
            throw new BusinessException(ErrorCode.CONFLICT, "当前会话正在处理中，请稍后再试");
        }
        try {
            // 锁内复查：状态检查与加锁之间可能已被并发请求/其他实例恢复。
            // 这里的读是最新状态，不再信任加锁前的快照。
            AgentRunEntity lockedRun = agentRunStore.getRun(runId);
            if (lockedRun == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "agent run not found");
            }
            if (!"INTERRUPTED".equalsIgnoreCase(lockedRun.getStatus())) {
                throw new BusinessException(ErrorCode.CONFLICT,
                        "仅支持恢复处于 INTERRUPTED 状态的运行（当前状态 " + lockedRun.getStatus() + "）");
            }
            return doResumeRun(lockedRun);
        } finally {
            sessionExecutionGuard.release(sessionId);
        }
    }

    private ChatResponse doResumeRun(AgentRunEntity run) {
        String runId = run.getRunId();
        AgentRunState state = agentRunStore.loadCheckpoint(runId);
        List<AgentStep> steps = agentRunStore.getSteps(runId);

        // 幂等分支：上一次进程已经保存过助手消息，只是没来得及写终态。
        // 此时直接补终态并返回既有回答——再跑一遍模型既浪费钱，也可能给出与已展示内容不同的答案。
        // 但断线兜底也会用同一个 runId 落「部分答案」：只有主循环已收尾时才把它当最终答案。
        ChatMessage existingAnswer = chatMessageMapper.selectAssistantByRunId(runId);
        boolean existingAnswerIsFinal = existingAnswer != null
                && (state == null || state.isLoopCompleted());
        if (existingAnswerIsFinal) {
            String status = state == null || !StringUtils.hasText(state.getTerminalStatus())
                    ? "SUCCESS"
                    : state.getTerminalStatus();
            RunUsage usage = toUsage(state);
            agentRunStore.completeRun(runId, status, existingAnswer.getContent(), usage);
            if (auditService != null) {
                auditService.record("run.resume", "agent_run", runId, "ALREADY_COMPLETED", null);
            }
            return ChatResponse.builder()
                    .runId(runId)
                    .runStatus(status)
                    .answer(existingAnswer.getContent())
                    .answerMode(state == null ? "rag" : state.getAnswerMode())
                    .references(List.of())
                    .toolCalls(List.of())
                    .agentPlan(state == null ? List.of() : state.getPlan())
                    .currentActionKey(state == null ? null : state.getCurrentActionKey())
                    .completedTaskKeys(state == null ? List.of() : state.getCompletedTaskKeys())
                    .agentSteps(steps)
                    .usage(usage)
                    .traceId(run.getTraceId())
                    .build();
        }

        if (state == null || state.getRequest() == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "run has no recoverable checkpoint (created before checkpointing or state was lost)");
        }
        ChatRequest request = state.getRequest();
        if (!sessionIdOf(request).equals(run.getSessionId())) {
            // 快照被篡改或串号时 fail-closed，避免把 A 会话的状态恢复到 B 会话
            throw new BusinessException(ErrorCode.BAD_REQUEST, "checkpoint session does not match run session");
        }

        // 归属用户必须在恢复线程内可见：runtime 会把该值带进工具执行线程。
        // 历史 run 的 owner 可能为 NULL，此时用当前请求用户兜底（此前已通过会话校验）。
        Long resumeUserId = run.getOwnerUserId() != null ? run.getOwnerUserId() : UserIdHolder.capture();
        UserIdHolder.set(resumeUserId);
        try {
            // 原子占用：只有仍为 INTERRUPTED 的 run 能被恢复。锁内复查已挡住同实例并发，
            // 这里再兜住「多实例 local 锁各自放行」的情况，防止同一 run 被重放两次。
            if (!agentRunStore.markResumed(runId)) {
                throw new BusinessException(ErrorCode.CONFLICT,
                        "run 已被其他请求恢复或状态已变化，请刷新后再试");
            }
            if (auditService != null) {
                auditService.record("run.resume", "agent_run", runId, "STARTED", null);
            }
            List<ChatMessage> history = contextWindowManager.trimHistory(
                    memoryService.getRecentMessages(request.getSessionId(), historyLimit), 2);

            ChatAgentOrchestrator.ToolOrchestrationResult orchestration;
            try {
                orchestration = chatAgentOrchestrator.resume(state, steps, history, AgentRuntimeListener.NOOP);
            } catch (RuntimeException exception) {
                agentRunStore.completeRun(runId, "FAILED", null);
                throw exception;
            }

            boolean resumeStatusPersisted = false;
            try {
                String answer = citationValidator.validateAndFix(
                        finalAnswerComposer.composeAnswer(orchestration.getFinalPrompt()),
                        orchestration.getReferences());
                agentRunStore.completeRun(runId, orchestration.getRunStatus(), answer,
                        orchestration.getUsage());
                resumeStatusPersisted = true;
                memoryService.saveAssistantMessage(
                        request.getSessionId(),
                        request.primaryKbId(),
                        runId,
                        answer,
                        JsonUtils.toJson(orchestration.getReferences()),
                        JsonUtils.toJson(sanitizeToolCalls(orchestration.getToolCalls()))
                );
                if (auditService != null) {
                    auditService.record("run.resume", "agent_run", runId,
                            orchestration.getRunStatus(), null);
                }
                return ChatResponse.builder()
                        .runId(runId)
                        .runStatus(orchestration.getRunStatus())
                        .answer(answer)
                        .answerMode(orchestration.getAnswerMode())
                        .retrievalConfig(buildRetrievalConfig(request, orchestration.getRetrievalResult()))
                        .references(orchestration.getReferences())
                        .toolCalls(sanitizeToolCalls(orchestration.getToolCalls()))
                        .agentPlan(orchestration.getAgentPlan())
                        .currentActionKey(orchestration.getCurrentActionKey())
                        .completedTaskKeys(orchestration.getCompletedTaskKeys())
                        .agentSteps(orchestration.getAgentSteps())
                        .usage(orchestration.getUsage())
                        .traceId(orchestration.getTraceId())
                        .build();
            } catch (RuntimeException exception) {
                // 终态已经写入时不能再覆盖成 FAILED：否则 saveAssistantMessage 等后续失败
                // 会把刚写好的 SUCCESS 与最终答案清空，run 既不可恢复也丢答案。
                if (!resumeStatusPersisted) {
                    agentRunStore.completeRun(runId, "FAILED", null);
                }
                throw exception;
            }
        } finally {
            UserIdHolder.clear();
        }
    }

    @Override
    public boolean steerRun(String runId, String message) {
        requireAgentEnabled();
        if (!StringUtils.hasText(runId) || !StringUtils.hasText(message)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "runId and message are required");
        }
        if (steeringQueue == null) {
            // 没有插话通道（例如单测/同步运行的部署形态）——明确告知而不是静默吞掉
            return false;
        }
        AgentRunEntity run = agentRunStore.getRun(runId);
        if (run == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "agent run not found");
        }
        assertRunOwner(run);
        if (!"RUNNING".equalsIgnoreCase(run.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "运行已结束，无法插话");
        }
        boolean accepted = steeringQueue.offer(runId, message);
        if (!accepted) {
            throw new BusinessException(ErrorCode.CONFLICT, "插话过多，请等待当前运行消化后再试");
        }
        if (auditService != null) {
            auditService.record("run.steer", "agent_run", runId, "ACCEPTED", null);
        }
        return true;
    }

    private String sessionIdOf(ChatRequest request) {
        return request == null || request.getSessionId() == null ? "" : request.getSessionId();
    }

    private RunUsage toUsage(AgentRunState state) {
        if (state == null) {
            return null;
        }
        return new RunUsage(state.getLlmCalls(), state.getInputTokens(), state.getOutputTokens(),
                state.getCachedTokens(), state.getReasoningTokens(), state.getAccumulatedDurationMs());
    }

    /** run 归属校验：优先 owner 列；历史 NULL 行回退会话消息校验，与 getRunDetail 同口径 */
    private void assertRunOwner(AgentRunEntity run) {
        Long ownerUserId = run.getOwnerUserId();
        if (ownerUserId != null) {
            Long currentUserId = UserIdHolder.get();
            if (!ownerUserId.equals(currentUserId)) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "agent run not found");
            }
            return;
        }
        assertSessionOwner(memoryService.getSessionMessages(run.getSessionId()));
    }

    private Map<String, Object> buildRetrievalConfig(ChatRequest request, RetrievalResult retrievalResult) {
        // LinkedHashMap 而非 Map.of：键数已到 10 个（Map.of 的上限），后续加键不再受限
        Map<String, Object> config = new java.util.LinkedHashMap<>();
        config.put("kbIds", request.resolvedKbIds());
        EffectiveRetrievalConfig effective = kbRetrievalConfigService == null
                ? null
                : kbRetrievalConfigService.resolve(
                        request.resolvedKbIds().size() == 1 ? request.resolvedKbIds().get(0) : null,
                        null,
                        null,
                        topK,
                        defaultScoreThreshold);
        config.put("topK", effective == null ? topK : effective.topK());
        double effectiveThreshold = effective == null ? defaultScoreThreshold : effective.scoreThreshold();
        config.put("scoreThreshold", Double.valueOf(String.format(Locale.ROOT, "%.3f", effectiveThreshold)));
        config.put("documentIds", request.getDocumentIds() == null ? List.of() : request.getDocumentIds());
        config.put("fileTypes", request.getFileTypes() == null ? List.of() : request.getFileTypes());
        config.put("documentNameKeyword", request.getDocumentNameKeyword() == null ? "" : request.getDocumentNameKeyword());
        config.put("originalQuery", retrievalResult.getOriginalQuery());
        config.put("effectiveQuery", retrievalResult.getEffectiveQuery());
        config.put("queryRewritten", retrievalResult.isQueryRewritten());
        config.put("reranked", retrievalResult.isReranked());
        // 通道可见性：哪个通道因异常退出了本轮检索（空列表 = 全部正常）。
        // 通道静默降级会让混合检索无声变成单通道检索，必须让调用方看得到。
        config.put("degradedChannels", retrievalResult.getDegradedChannels() == null
                ? List.of()
                : retrievalResult.getDegradedChannels());
        return config;
    }

    /**
     * 普通聊天只使用管理员配置的检索参数。请求 DTO 保留旧字段以兼容现有客户端，
     * 但这些字段不能覆盖全局或知识库级策略。检索调试与评估直接调用 RetrievalService，
     * 不经过此入口，仍可显式调整参数。
     */
    private void applyManagedRetrievalSettings(ChatRequest request) {
        request.setTopK(null);
        request.setScoreThreshold(null);
    }

    private boolean isNoEvidence(ChatAgentOrchestrator.ToolOrchestrationResult orchestration) {
        return orchestration != null && "no_evidence".equals(orchestration.getAnswerMode());
    }

    private IntentDecision resolveIntent(ChatRequest request) {
        if (request == null) {
            return IntentDecision.system();
        }
        FeatureFlagsResponse flags = featureFlagService == null
                ? new FeatureFlagsResponse(true, true, true, true)
                : featureFlagService.get();
        if (!flags.agentEnabled()) {
            // Server-side enforcement means a caller cannot re-enable the advanced path
            // by posting agentEnabled=true or skillNames directly.
            request.setAgentEnabled(false);
            request.setSkillNames(List.of());
        } else if (!flags.skillsEnabled()) {
            request.setSkillNames(List.of());
        }
        if (Boolean.TRUE.equals(request.getAgentEnabled())
                || (request.getSkillNames() != null && !request.getSkillNames().isEmpty())) {
            return IntentDecision.mcp();
        }
        return intentClassifier.classify(request);
    }

    private void requireAgentEnabled() {
        if (featureFlagService != null && !featureFlagService.get().agentEnabled()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Agent feature is disabled");
        }
    }

    private void streamClarify(ChatRequest request,
                               ChatStreamSink sink,
                               StreamState streamState,
                               String clarification) {
        if (!StringUtils.hasText(clarification)) {
            clarification = "请问您能进一步说明一下需求吗？";
        }

        ensureStreamConnected(streamState, "sse client disconnected before clarify");
        if (!send(sink, "clarify", Map.of("clarification", clarification))) {
            streamState.markDisconnected();
            sink.complete();
            return;
        }

        memoryService.saveAssistantMessage(
                request.getSessionId(),
                request.primaryKbId(),
                null,
                clarification,
                JsonUtils.toJson(List.of()),
                JsonUtils.toJson(List.of())
        );

        send(sink, "done", ChatResponse.builder()
                .answer(clarification)
                .answerMode("clarify")
                .clarification(clarification)
                .references(List.of())
                .toolCalls(List.of())
                .agentPlan(List.of())
                .completedTaskKeys(List.of())
                .agentSteps(List.of())
                .build());
        sink.complete();
    }

    private String directChat(List<ChatMessage> history, String question, List<String> skillNames) {
        String prompt = promptBuilder.buildPrompt(
                question,
                history,
                List.of(),
                null,
                null,
                null,
                false
        );
        String answer = chatClient.chat(prompt);
        if (!StringUtils.hasText(answer)) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "model returned empty content");
        }
        return answer;
    }

    private void streamDirectChat(ChatRequest request,
                                  ChatStreamSink sink,
                                  StreamState streamState,
                                  List<ChatMessage> history,
                                  StringBuilder answerBuilder) {
        String prompt = promptBuilder.buildPrompt(
                request.getQuestion(),
                history,
                List.of(),
                null,
                null,
                null,
                false
        );

        ScheduledExecutorService chunkScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = Thread.ofVirtual().unstarted(r);
            t.setName("chunk-sched");
            return t;
        });
        ChunkOptimizer messageOptimizer = new ChunkOptimizer(
                optimizedChunk -> {
                    ensureStreamConnected(streamState, "sse client disconnected while sending message");
                    if (!send(sink, "message", Map.of("delta", optimizedChunk))) {
                        streamState.markDisconnected();
                        throw new IllegalStateException("sse client disconnected while sending message");
                    }
                },
                chunkScheduler,
                chunkSplitEnabled
        );

        try {
            chatClient.streamChat(
                    prompt,
                    reasoning -> {
                        if (StringUtils.hasText(reasoning)) {
                            ensureStreamConnected(streamState, "sse client disconnected while sending reasoning");
                            if (!send(sink, "thinking", Map.of("delta", reasoning))) {
                                streamState.markDisconnected();
                                throw new IllegalStateException("sse client disconnected while sending reasoning");
                            }
                        }
                    },
                    chunk -> {
                        if (chunk != null && !chunk.isEmpty()) {
                            answerBuilder.append(chunk);
                            messageOptimizer.accept(chunk);
                        }
                    }
            );
            messageOptimizer.flush();
        } finally {
            chunkScheduler.shutdownNow();
        }

        String answer = answerBuilder.toString().trim();
        if (!StringUtils.hasText(answer)) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "model returned empty content");
        }

        memoryService.saveAssistantMessage(
                request.getSessionId(),
                request.primaryKbId(),
                null,
                answer,
                JsonUtils.toJson(List.of()),
                JsonUtils.toJson(List.of())
        );

        send(sink, "done", ChatResponse.builder()
                .answer(answer)
                .answerMode("chat")
                .references(List.of())
                .toolCalls(List.of())
                .agentPlan(List.of())
                .completedTaskKeys(List.of())
                .agentSteps(List.of())
                .build());
        sink.complete();
    }

    private boolean send(ChatStreamSink sink, String eventName, Object payload) {
        // 工具结果可能含原始参数/大对象，先脱敏再交给传输层；两种 sink 共用同一口径
        return sink.send(eventName, sanitizeSsePayload(payload));
    }

    @Override
    public boolean decideApproval(String approvalId, boolean approved) {
        requireAgentEnabled();
        if (approvalRegistry == null || !StringUtils.hasText(approvalId)) {
            return false;
        }
        // 归属校验在注册表内完成：决定只能由发起该次运行的用户提交
        return approvalRegistry.decide(approvalId, approved, UserIdHolder.get());
    }

    
    private void ensureStreamConnected(StreamState streamState, String message) {
        if (streamState.isDisconnected()) {
            throw new IllegalStateException(message);
        }
    }

    private boolean isClientDisconnect(Exception ex) {
        String message = ex.getMessage();
        if (!StringUtils.hasText(message)) {
            return false;
        }
        String normalized = message.toLowerCase(Locale.ROOT);
        return normalized.contains("broken pipe")
                || normalized.contains("connection reset")
                || normalized.contains("client disconnected")
                || normalized.contains("failed to send sse event")
                || normalized.contains("sse client disconnected");
    }

    private Object sanitizeSsePayload(Object payload) {
        if (payload instanceof ToolCallTraceResponse traceResponse) {
            return sanitizeToolCall(traceResponse);
        }
        if (payload instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof ToolCallTraceResponse) {
            @SuppressWarnings("unchecked")
            List<ToolCallTraceResponse> toolCalls = (List<ToolCallTraceResponse>) list;
            return sanitizeToolCalls(toolCalls);
        }
        if (payload instanceof ChatResponse response) {
            response.setToolCalls(sanitizeToolCalls(response.getToolCalls()));
            return response;
        }
        return payload;
    }

    private List<ToolCallTraceResponse> sanitizeToolCalls(List<ToolCallTraceResponse> toolCalls) {
        if (toolCalls == null || toolCalls.isEmpty()) {
            return List.of();
        }
        List<ToolCallTraceResponse> sanitized = new ArrayList<>(toolCalls.size());
        for (ToolCallTraceResponse toolCall : toolCalls) {
            sanitized.add(sanitizeToolCall(toolCall));
        }
        return List.copyOf(sanitized);
    }

    private ToolCallTraceResponse sanitizeToolCall(ToolCallTraceResponse toolCall) {
        if (toolCall == null) {
            return null;
        }
        return ToolCallTraceResponse.builder()
                .toolName(toolCall.getToolName())
                .displayName(toolCall.getDisplayName())
                .source(toolCall.getSource())
                .status(toolCall.getStatus())
                .summary(toolCall.getSummary())
                .resultPreview(toolCall.getResultPreview())
                .rawResult(null)
                .durationMs(toolCall.getDurationMs())
                .build();
    }

    private void handleStreamingFailure(ChatRequest request,
                                        ChatStreamSink sink,
                                        ChatAgentOrchestrator.ToolOrchestrationResult orchestration,
                                        String partialAnswer,
                                        String createdRunId,
                                        boolean statusPersisted,
                                        Exception exception) {
        // 终态已经落库：失败只发生在后续发送/落消息阶段，不能把 SUCCESS 改写成 FAILED
        if (statusPersisted) {
            return;
        }

        // orchestration 为空时（运行已创建但路由装配失败）仍要终结那条 RUNNING 记录
        String runId = orchestration != null ? orchestration.getRunId() : createdRunId;
        if (!StringUtils.hasText(runId)) {
            return;
        }

        try {
            boolean hasPartialAnswer = StringUtils.hasText(partialAnswer);
            String fallbackStatus = hasPartialAnswer ? "PARTIAL" : "FAILED";
            // 运行时已给出真实终态时以它为准：断线只影响推送，不应把 SUCCESS/CANCELLED 改写成 FAILED
            String resolvedStatus = orchestration != null && StringUtils.hasText(orchestration.getRunStatus())
                    ? orchestration.getRunStatus() : fallbackStatus;
            // 已有终态优先：断线时运行本身可能已经成功/部分成功/取消，
            // 不能用 FAILED 把真实结果覆盖掉（否则已完成的 run 既不可 resume 也丢了答案语义）。
            boolean alreadyTerminal = false;
            try {
                com.nailinai.ragent.entity.AgentRunEntity current = agentRunStore.getRun(runId);
                alreadyTerminal = current != null && current.getStatus() != null
                        && !"RUNNING".equalsIgnoreCase(current.getStatus());
            } catch (RuntimeException readFailure) {
                // 读状态失败不能阻断收尾：退回无条件写入终态
                log.warn("failed to read current status for runId={}, falling back to completeRun", runId, readFailure);
            }
            if (!alreadyTerminal) {
                agentRunStore.completeRun(runId, resolvedStatus, hasPartialAnswer ? partialAnswer : null);
            } else {
                log.info("run {} already terminal; keep status and only persist partial answer", runId);
            }

            if (orchestration == null) {
                // 没有引用/工具轨迹可安全落库，但终态已经写入
                return;
            }

            if (hasPartialAnswer) {
                // 断线时也要落库：用户刷新/换设备后仍能看到已生成的部分答案，
                // 而不是连接一断就丢失（与「部分输出兜底」的目标一致）。
                memoryService.saveAssistantMessage(
                        request.getSessionId(),
                        request.primaryKbId(),
                        orchestration.getRunId(),
                        partialAnswer,
                        JsonUtils.toJson(orchestration.getReferences()),
                        JsonUtils.toJson(sanitizeToolCalls(orchestration.getToolCalls()))
                );
            }

            if (!isClientDisconnect(exception)) {
                send(sink, "run_status", Map.of(
                        "runId", orchestration.getRunId(),
                        "status", resolvedStatus
                ));
            }
        } catch (Exception cleanupException) {
            // 调用方已经在外层兜底 complete，但这里如果把 DB 故障等再抛上去，
            // 会覆盖掉原始异常上下文并可能跳过后续 sendEvent。记录后吞掉。
            log.warn("failed to persist partial result for runId={}", runId, cleanupException);
        }
    }

    /** 尽力写 FAILED 终态；落库失败只记录并挂到原始异常上，绝不掩盖原始错误。 */
    private void completeRunFailedQuietly(String runId, Throwable original) {
        if (!StringUtils.hasText(runId)) {
            return;
        }
        try {
            agentRunStore.completeRun(runId, "FAILED", null);
        } catch (RuntimeException persistFailure) {
            original.addSuppressed(persistFailure);
            log.warn("failed to persist FAILED status for runId={}", runId, persistFailure);
        }
    }


    private static final class StreamState {
        private final AtomicBoolean disconnected = new AtomicBoolean(false);

        boolean isDisconnected() {
            return disconnected.get();
        }

        void markDisconnected() {
            disconnected.set(true);
        }
    }
}
