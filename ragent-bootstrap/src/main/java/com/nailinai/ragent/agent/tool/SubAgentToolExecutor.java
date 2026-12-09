package com.nailinai.ragent.agent.tool;

import com.nailinai.ragent.agent.AgentRunStore;
import com.nailinai.ragent.agent.AgentRuntimeListener;
import com.nailinai.ragent.agent.AgentRuntimeService;
import com.nailinai.ragent.agent.ApprovalOutcome;
import com.nailinai.ragent.agent.FinalAnswerComposer;
import com.nailinai.ragent.agent.dto.AgentRuntimeResult;
import com.nailinai.ragent.agent.dto.ApprovalRequest;
import com.nailinai.ragent.agent.dto.ToolContext;
import com.nailinai.ragent.agent.dto.ToolExecutionResult;
import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.dto.response.RetrievalResult;
import com.nailinai.ragent.dto.response.ToolCallTraceResponse;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 子代理工具：把一个可独立完成的子任务交给有独立上下文与步数预算的子 Agent。
 *
 * <p>为什么需要它：多子问题场景里，主 Agent 的上下文会被每个子任务的检索观察撑满，
 * 后续任务的决策质量随步数下降。子代理把子任务放进独立 run，主 Agent 只接收最终结论
 * （上下文隔离），成本与轨迹按 parent_run_id 可追溯。</p>
 *
 * <p>安全边界：</p>
 * <ul>
 *   <li>层级上限 {@code app.agent.subagent.max-depth}（默认 2）——子代理不能无限套娃；</li>
 *   <li>子 run 步数上限独立配置，且只会收紧全局 {@code app.agent.max-steps}；</li>
 *   <li>子代理继承父 run 的用户归属；工具审批策略不变（高风险调用仍会要求人工确认）；</li>
 *   <li>子代理没有插话通道、不能恢复——它是父 run 内部的一次同步调用。</li>
 * </ul>
 *
 * <p>代价说明：子代理的 token 用量记在子 run 上，不滚入父 run 的 usage；
 * 父 run 的成本看板需要按 parent_run_id 汇总（本项目的评估脚本已按 run 粒度统计）。</p>
 */
@Component
@ConditionalOnProperty(name = "app.agent.subagent.enabled", havingValue = "true")
public class SubAgentToolExecutor implements ToolExecutor {

    public static final String TOOL_NAME = "spawn_subagent";

    private final AgentRuntimeService agentRuntimeService;
    private final FinalAnswerComposer finalAnswerComposer;
    private final AgentRunStore agentRunStore;
    private final int maxDepth;
    private final int maxSteps;
    /** 子代理独立超时（默认 180s），避免被父工具默认 60s 超时提前截断 */
    private long subagentTimeoutMs = 180_000L;

    public SubAgentToolExecutor(AgentRuntimeService agentRuntimeService,
                                FinalAnswerComposer finalAnswerComposer,
                                AgentRunStore agentRunStore,
                                @Value("${app.agent.subagent.max-depth:2}") int maxDepth,
                                @Value("${app.agent.subagent.max-steps:3}") int maxSteps) {
        this.agentRuntimeService = agentRuntimeService;
        this.finalAnswerComposer = finalAnswerComposer;
        this.agentRunStore = agentRunStore;
        this.maxDepth = Math.max(1, maxDepth);
        this.maxSteps = Math.max(1, maxSteps);
    }

    @Autowired(required = false)
    public void setSubagentTimeoutMs(@Value("${app.agent.subagent.timeout-ms:180000}") long subagentTimeoutMs) {
        this.subagentTimeoutMs = Math.max(10_000L, subagentTimeoutMs);
    }

    @Override
    public long getExecutionTimeoutMs() {
        return subagentTimeoutMs;
    }

    @Override
    public String getToolName() {
        return TOOL_NAME;
    }

    @Override
    public String getDisplayName() {
        return "子代理";
    }

    @Override
    public String getDescription() {
        return "把一个可独立完成的子任务交给子代理执行。子代理拥有独立上下文与步数预算，"
                + "只返回结论，适合需要多步检索/多工具但不应污染主上下文的子任务。"
                + "不要用它执行需要用户确认的高风险操作。";
    }

    @Override
    public Map<String, Object> getParametersSchema() {
        return ToolExecutor.objectSchema(Map.of(
                "goal", ToolExecutor.stringProperty("交给子代理独立完成的目标（自包含，不要依赖主对话的隐含指代）"),
                "maxSteps", ToolExecutor.integerProperty("子代理最多执行步数（越少越省钱）", 1, 8)
        ), List.of("goal"));
    }

    @Override
    public ToolExecutionResult execute(Map<String, Object> arguments, ToolContext context) {
        Map<String, Object> args = arguments == null ? Map.of() : arguments;
        String goal = args.get("goal") instanceof String value ? value.trim() : "";
        if (!StringUtils.hasText(goal)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "goal is required for spawn_subagent");
        }

        int depth = context == null ? 0 : context.getDepth();
        if (depth >= maxDepth) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "子代理嵌套深度已达上限 " + maxDepth + "，请直接完成该任务或拆成更小的独立目标。");
        }

        int childMaxSteps = clamp(resolveInt(args.get("maxSteps"), maxSteps), 1, Math.max(1, maxSteps));
        String parentRunId = context == null ? null : context.getParentRunId();
        String rootRunId = context == null || !StringUtils.hasText(context.getRootRunId())
                ? parentRunId
                : context.getRootRunId();
        ChatRequest parentRequest = context == null ? null : context.getRequest();

        ChatRequest childRequest = buildChildRequest(goal, parentRunId, parentRequest);
        List<com.nailinai.ragent.entity.DocumentChunk> inheritedChunks =
                context == null || context.getRetrievedChunks() == null
                        ? List.of()
                        : context.getRetrievedChunks();
        RetrievalResult childRetrieval = RetrievalResult.builder()
                .originalQuery(goal)
                .effectiveQuery(goal)
                .queryRewritten(false)
                .reranked(false)
                .chunks(inheritedChunks)
                .build();

        long startTime = System.currentTimeMillis();
        AgentRuntimeListener childListener = createBridgedListener(context == null ? null : context.getRuntimeListener());
        AgentRuntimeResult runtimeResult = agentRuntimeService.run(
                childRequest,
                List.of(),
                childRetrieval,
                childListener,
                context == null ? null : context.getCancelSignal(),
                new AgentRuntimeService.RunOptions(childMaxSteps, parentRunId, rootRunId, depth + 1));

        String answer = finalAnswerComposer.composeAnswer(
                finalAnswerComposer.buildPrompt(childRequest, List.of(), runtimeResult));
        String status = runtimeResult.getRun().getStatus();
        agentRunStore.completeRun(runtimeResult.getRun().getRunId(), status, answer, runtimeResult.getUsage());

        String observation = "子代理 runId=" + runtimeResult.getRun().getRunId()
                + "，状态=" + status + "。\n结论：\n" + truncate(answer, 4000);

        return ToolExecutionResult.builder()
                .trace(ToolCallTraceResponse.builder()
                        .toolName(TOOL_NAME)
                        .displayName(getDisplayName())
                        .source(getSource())
                        .status("SUCCESS")
                        .arguments(args)
                        .summary("子代理完成：" + truncate(answer, 160))
                        .durationMs(System.currentTimeMillis() - startTime)
                        .build())
                .summary("子代理完成：" + truncate(answer, 160))
                .observation(observation)
                .supplementalContext(answer)
                .references(runtimeResult.getReferences())
                .childUsage(runtimeResult.getUsage())
                .build();
    }

    /**
     * 桥接子代理监听器到父代理：
     * 透传工具结果进度与高风险工具人工审批通道，同时屏蔽子 run 的计划变更/完成事件以免覆盖父级 UI 状态。
     */
    private AgentRuntimeListener createBridgedListener(AgentRuntimeListener parentListener) {
        if (parentListener == null || parentListener == AgentRuntimeListener.NOOP) {
            return AgentRuntimeListener.NOOP;
        }
        return new AgentRuntimeListener() {
            @Override
            public void onToolResult(ToolCallTraceResponse trace) {
                if (trace != null) {
                    parentListener.onToolResult(trace);
                }
            }

            @Override
            public boolean supportsApproval() {
                return parentListener.supportsApproval();
            }

            @Override
            public ApprovalOutcome requestApproval(ApprovalRequest request) {
                return parentListener.requestApproval(request);
            }
        };
    }

    private ChatRequest buildChildRequest(String goal, String parentRunId, ChatRequest parentRequest) {
        ChatRequest child = new ChatRequest();
        // sessionId 只用于标识子 run 的归属会话；长度控制在 agent_run.session_id 的 64 字符内
        child.setSessionId((StringUtils.hasText(parentRunId) ? parentRunId : "sub")
                + ":sub:" + UUID.randomUUID().toString().substring(0, 8));
        child.setQuestion(goal);
        if (parentRequest != null) {
            child.setKbId(parentRequest.getKbId());
            child.setSkillNames(parentRequest.getSkillNames());
            child.setDocumentIds(parentRequest.getDocumentIds());
            child.setFileTypes(parentRequest.getFileTypes());
            child.setDocumentNameKeyword(parentRequest.getDocumentNameKeyword());
        }
        child.setAgentEnabled(true);
        return child;
    }

    private int resolveInt(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private String truncate(String text, int maxChars) {
        if (text == null) {
            return "";
        }
        return text.length() <= maxChars ? text : text.substring(0, maxChars) + "…";
    }
}