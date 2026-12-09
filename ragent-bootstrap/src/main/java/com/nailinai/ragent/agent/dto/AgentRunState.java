package com.nailinai.ragent.agent.dto;

import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.dto.response.ReferenceChunkResponse;
import com.nailinai.ragent.dto.response.RetrievalResult;
import com.nailinai.ragent.dto.response.ToolCallTraceResponse;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Agent 运行的可恢复快照（agent_run.state_json）。
 *
 * <p>只存「恢复循环所必需」的状态：请求参数、检索结果、计划与任务进度、
 * 守卫计数、用量累计、待确认的工具调用。步骤正文不在这里重复存——
 * 它们已经在 agent_step 表里，恢复时按 run_id 读回即可。</p>
 *
 * <p>版本号用于未来结构变更：读到不认识的版本时宁可拒绝恢复，也不要
 * 按新语义解释旧快照。</p>
 */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class AgentRunState {

    public static final int CURRENT_VERSION = 1;

    @Builder.Default
    private int version = CURRENT_VERSION;
    private String runId;
    private Long ownerUserId;
    private String traceId;
    /** 原始请求：恢复时无需客户端重传参数 */
    private ChatRequest request;
    /** 原始检索结果：最终回答与 Planner 都依赖它，恢复时不能重新检索出另一批切片 */
    private RetrievalResult retrievalResult;

    // ---- 计划与任务进度 ----
    private List<AgentPlanItem> plan;
    private String currentActionKey;
    private List<String> completedTaskKeys;
    private List<Map<String, Object>> skippedTaskKeys;
    private List<String> unresolvedTaskKeys;
    private Map<String, Integer> toolCallsPerTask;
    private int guardBlockCount;
    private int approvalBlockCount;
    private List<String> budgetExhaustedTaskKeys;

    // ---- 收尾状态 ----
    private String answerMode;
    private String finalInstruction;
    /** true 表示主循环已结束（已产出收尾指令），恢复时只需重新生成最终回答 */
    private boolean loopCompleted;
    private String terminalStatus;
    private int lastStepIndex;
    private boolean anyHardFailure;

    // ---- 用量累计（跨恢复次数累加）----
    private int llmCalls;
    private int inputTokens;
    private int outputTokens;
    private int cachedTokens;
    private int reasoningTokens;
    private long accumulatedDurationMs;

    // ---- 已产出的副作用结果（工具轨迹/补充引用/补充上下文）----
    private List<ToolCallTraceResponse> toolCalls;
    private List<ReferenceChunkResponse> extraReferences;
    private List<String> supplementalContexts;

    /**
     * 中断时仍在执行中的全部工具调用。并行工具批次会同时有多个在飞调用，
     * 逐个保存才能在恢复时为每个调用落 INTERRUPTED，而不是只记录第一个。
     */
    private List<PendingToolCall> pendingToolCalls;

    /**
     * 旧快照的单槽位字段（只存了批次中的第一个在飞调用）。
     * 仅用于向后兼容读取；新快照写 {@link #pendingToolCalls}。
     */
    @Deprecated
    private PendingToolCall pendingToolCall;
}