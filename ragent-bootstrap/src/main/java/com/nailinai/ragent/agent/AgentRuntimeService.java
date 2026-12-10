package com.nailinai.ragent.agent;

import com.nailinai.ragent.agent.dto.AgentRun;
import com.nailinai.ragent.agent.dto.AgentRunState;
import com.nailinai.ragent.agent.dto.AgentPlanItem;
import com.nailinai.ragent.agent.dto.AgentRuntimeResult;
import com.nailinai.ragent.agent.dto.AgentStep;
import com.nailinai.ragent.agent.dto.PendingToolCall;
import com.nailinai.ragent.agent.dto.PlannerDecision;
import com.nailinai.ragent.agent.dto.RunUsage;
import com.nailinai.ragent.agent.dto.ToolContext;
import com.nailinai.ragent.agent.dto.ToolExecutionResult;
import com.nailinai.ragent.agent.dto.ToolFailureType;
import com.nailinai.ragent.agent.tool.ToolExecutor;
import com.nailinai.ragent.audit.AuditService;
import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.dto.response.ReferenceChunkResponse;
import com.nailinai.ragent.dto.response.RetrievalResult;
import com.nailinai.ragent.dto.response.ToolCallTraceResponse;
import com.nailinai.ragent.entity.ChatMessage;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.infra.chat.ChatClient;
import com.nailinai.ragent.infra.chat.ToolCall;
import com.nailinai.ragent.infra.chat.ToolSpec;
import com.nailinai.ragent.infra.observability.GenAiTelemetry;
import com.nailinai.ragent.observability.CostCalculator;
import com.nailinai.ragent.user.context.UserIdHolder;
import com.nailinai.ragent.util.ReferenceUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import jakarta.annotation.PreDestroy;

import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.MDC;

@Service
public class AgentRuntimeService {

    private static final Logger log = LoggerFactory.getLogger(AgentRuntimeService.class);

    private final AgentPlannerService agentPlannerService;
    private final ToolExecutorRegistry toolExecutorRegistry;
    private final AgentRunStore agentRunStore;
    private final int maxSteps;
    private final long plannerTimeoutMs;
    private final long toolTimeoutMs;
    /** 轮间钩子（可多个，按 Spring 注入顺序依次生效）。未注册时行为与旧版完全一致。 */
    private List<AgentTurnHook> turnHooks = List.of();
    /** 可观测性门面：单测直接 new 时为 null，工具 span 退化为直通 */
    private GenAiTelemetry telemetry;
    /** 成本估算器：单测直接 new 时为 null，成本记 0 */
    private CostCalculator costCalculator;
    /** 审计：工具调用旁路记录；单测直接 new 时为 null */
    private AuditService auditService;
    /** 运行中插话队列：单测直接 new 时为 null（无插话通道） */
    private AgentSteeringQueue steeringQueue;
    /** 连续被守卫拦截多少次后强制收尾；见 {@link #setMaxGuardBlocksPerRun(int)} */
    private int maxGuardBlocksPerRun = 2;
    /** 授权类拦截上限，默认 2；见 {@link #setMaxApprovalBlocksPerRun(int)} */
    private int maxApprovalBlocksPerRun = 2;

    /**
     * 超时守卫专用执行器：planner 决策与工具执行在这里限时运行。
     *
     * <p>历史缺陷：plannerTimeoutMs / toolTimeoutMs 曾只是注入而从未生效，一次挂死的
     * LLM 请求或 MCP 调用会无限阻塞循环并占住会话锁。用虚拟线程逐任务提交 +
     * Future.get(限时) 实现真正的超时边界；超时后 cancel(true) 尽力中断被阻塞的调用，
     * 底层 HTTP 读超时（见 AbstractOpenAIStyleChatClient）负责最终释放资源。
     */
    private final ExecutorService timeoutExecutor = Executors.newVirtualThreadPerTaskExecutor();

    @PreDestroy
    public void shutdownTimeoutExecutor() {
        timeoutExecutor.shutdownNow();
    }

    public AgentRuntimeService(AgentPlannerService agentPlannerService,
                               ToolExecutorRegistry toolExecutorRegistry,
                               AgentRunStore agentRunStore,
                               @Value("${app.agent.max-steps:6}") int maxSteps,
                               @Value("${app.agent.planner-timeout-ms:30000}") long plannerTimeoutMs,
                               @Value("${app.agent.tool-timeout-ms:60000}") long toolTimeoutMs) {
        this.agentPlannerService = agentPlannerService;
        this.toolExecutorRegistry = toolExecutorRegistry;
        this.agentRunStore = agentRunStore;
        this.maxSteps = Math.max(1, maxSteps);
        this.plannerTimeoutMs = Math.max(5000, plannerTimeoutMs);
        this.toolTimeoutMs = Math.max(5000, toolTimeoutMs);
    }

    /**
     * 钩子以<b>列表</b>注入：上下文压缩、收敛守卫等策略各自实现 {@link AgentTurnHook}，互不覆盖。
     * 使用 setter 注入以保持既有构造器签名不变（测试直接 new 不受影响）。
     */
    @Autowired(required = false)
    public void setTurnHooks(List<AgentTurnHook> turnHooks) {
        this.turnHooks = turnHooks == null ? List.of() : List.copyOf(turnHooks);
    }

    @Autowired(required = false)
    public void setTelemetry(GenAiTelemetry telemetry) {
        this.telemetry = telemetry;
    }

    @Autowired(required = false)
    public void setCostCalculator(CostCalculator costCalculator) {
        this.costCalculator = costCalculator;
    }

    @Autowired(required = false)
    public void setAuditService(AuditService auditService) {
        this.auditService = auditService;
    }

    @Autowired(required = false)
    public void setSteeringQueue(AgentSteeringQueue steeringQueue) {
        this.steeringQueue = steeringQueue;
    }

    /**
     * 连续被守卫拦截多少次后强制收尾。
     *
     * <p>钩子只能拦单次调用；若模型不听劝持续请求被拦的调用，步数仍会被守卫吃光。
     * 这里是运行时的硬兜底：宁可「答一部分 + 明确说明缺口」，也不把整轮步数耗尽。
     */
    @Value("${app.agent.max-guard-blocks:2}")
    public void setMaxGuardBlocksPerRun(int maxGuardBlocksPerRun) {
        this.maxGuardBlocksPerRun = Math.max(1, maxGuardBlocksPerRun);
    }

    /**
     * 授权类拦截的上限：模型可能反复请求同一个未被批准的工具，把用户拖进无意义的反复确认。
     * 达到上限后收尾，保住「答一部分 + 说明哪些步骤缺授权」而不是空转。
     */
    @Value("${app.agent.max-approval-blocks:2}")
    public void setMaxApprovalBlocksPerRun(int maxApprovalBlocksPerRun) {
        this.maxApprovalBlocksPerRun = Math.max(1, maxApprovalBlocksPerRun);
    }

    public AgentRuntimeResult run(ChatRequest request, List<ChatMessage> history, RetrievalResult retrievalResult) {
        return run(request, history, retrievalResult, AgentRuntimeListener.NOOP);
    }

    public AgentRuntimeResult run(ChatRequest request,
                                  List<ChatMessage> history,
                                  RetrievalResult retrievalResult,
                                  AgentRuntimeListener listener) {
        return run(request, history, retrievalResult, listener, null);
    }

    public AgentRuntimeResult run(ChatRequest request,
                                  List<ChatMessage> history,
                                  RetrievalResult retrievalResult,
                                  AgentRuntimeListener listener,
                                  AtomicBoolean cancelSignal) {
        return run(request, history, retrievalResult, listener, cancelSignal, null);
    }

    /**
     * 带运行选项的执行入口（子代理使用）：可限制子 run 的步数，并记录父子关系与层级。
     *
     * <p>顶层调用传 {@code null}，等价于默认配置。</p>
     */
    public AgentRuntimeResult run(ChatRequest request,
                                  List<ChatMessage> history,
                                  RetrievalResult retrievalResult,
                                  AgentRuntimeListener listener,
                                  AtomicBoolean cancelSignal,
                                  RunOptions options) {
        // agent 根 span：runId 在内部才生成，所以用 startAgentRunSpan 手动管理生命周期；
        // 这样 run 内所有 planner/tool/retrieval span 都挂在这条 trace 下。
        GenAiTelemetry.SpanHandle agentSpan = telemetry == null
                ? null
                : telemetry.startAgentRunSpan(request.getSessionId(), request.primaryKbId());
        try {
            return runInternal(request, history, retrievalResult, listener, cancelSignal, options, null, null);
        } finally {
            if (agentSpan != null) {
                agentSpan.close();
            }
        }
    }

    /**
     * 从中断的 checkpoint 继续运行。
     *
     * <p>调用方负责：归属校验、会话锁、把 run 置回 RUNNING（{@link AgentRunStore#markResumed}）。
     * 本方法只负责按快照继续循环，并把新产生的步骤/用量累加进去。</p>
     *
     * @param state         从 agent_run.state_json 读出的快照
     * @param existingSteps 该 run 已落库的步骤（恢复期 Planner 必须看到完整历史）
     * @param history       当前会话历史（与首次运行同源，用于 Planner/最终回答）
     */
    public AgentRuntimeResult resume(AgentRunState state,
                                     List<AgentStep> existingSteps,
                                     List<ChatMessage> history,
                                     AgentRuntimeListener listener,
                                     AtomicBoolean cancelSignal) {
        if (state == null || state.getRequest() == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "run state is missing or incomplete");
        }
        GenAiTelemetry.SpanHandle agentSpan = telemetry == null
                ? null
                : telemetry.startAgentRunSpan(state.getRequest().getSessionId(), state.getRequest().getKbId());
        try {
            return runInternal(state.getRequest(), history, state.getRetrievalResult(),
                    listener, cancelSignal, null, state, existingSteps);
        } finally {
            if (agentSpan != null) {
                agentSpan.close();
            }
        }
    }

    private AgentRuntimeResult runInternal(ChatRequest request,
                                  List<ChatMessage> history,
                                  RetrievalResult retrievalResult,
                                  AgentRuntimeListener listener,
                                  AtomicBoolean cancelSignal,
                                  RunOptions runOptions,
                                  AgentRunState resumeState,
                                  List<AgentStep> existingSteps) {
        boolean resuming = resumeState != null;
        // 历史快照可能缺少检索结果（或旧版本未保存）：给一个空结果，
        // 让恢复仍能继续，而不是在 mergeReferences 上 NPE。
        // 用新局部变量而非改写参数：后续 lambda 需要 effectively final 的捕获值。
        RetrievalResult effectiveRetrieval = retrievalResult == null
                ? RetrievalResult.builder().chunks(List.of()).build()
                : retrievalResult;
        LocalDateTime now = LocalDateTime.now();
        long loopStartMs = System.currentTimeMillis();
        long accumulatedDurationMs = resuming ? resumeState.getAccumulatedDurationMs() : 0L;
        int llmCalls = resuming ? resumeState.getLlmCalls() : 0;
        int inputTokens = resuming ? resumeState.getInputTokens() : 0;
        int outputTokens = resuming ? resumeState.getOutputTokens() : 0;
        int cachedTokens = resuming ? resumeState.getCachedTokens() : 0;
        int reasoningTokens = resuming ? resumeState.getReasoningTokens() : 0;
        String runId = resuming
                ? resumeState.getRunId()
                : "run_" + UUID.randomUUID().toString().replace("-", "");
        RunOptions effectiveOptions = runOptions == null ? RunOptions.topLevel() : runOptions;
        // 子代理只能收紧步数，不能借 RunOptions 突破全局上限
        int effectiveMaxSteps = effectiveOptions.maxSteps() > 0
                ? Math.min(effectiveOptions.maxSteps(), maxSteps)
                : maxSteps;
        String rootRunId = StringUtils.hasText(effectiveOptions.rootRunId())
                ? effectiveOptions.rootRunId()
                : runId;
        // 日志关联：循环内所有日志（含 Planner/工具内部）都带上 runId/sessionId；
        // traceId/spanId 由 Micrometer Tracing 自己写入 MDC，这里不覆盖。
        org.slf4j.MDC.put("runId", runId);
        if (StringUtils.hasText(request.getSessionId())) {
            org.slf4j.MDC.put("sessionId", request.getSessionId());
        }
        AgentRun.AgentRunBuilder runBuilder = AgentRun.builder()
                .runId(runId)
                .sessionId(request.getSessionId())
                .kbId(request.primaryKbId())
                .userGoal(request.getQuestion())
                // 归属用户：取值走 UserIdHolder——agent 循环可能运行在异步线程，
                // 直接读 Sa-Token 的 ThreadLocal 会失败（与检索归属过滤同一先例）。
                // 写 NULL 的历史 run 由 getRunDetail 回退会话消息校验兜底。
                .ownerUserId(resuming && resumeState.getOwnerUserId() != null
                        ? resumeState.getOwnerUserId()
                        : UserIdHolder.get())
                .traceId(resuming ? resumeState.getTraceId()
                        : (telemetry == null ? null : telemetry.currentTraceId()))
                .parentRunId(effectiveOptions.parentRunId())
                .status("RUNNING")
                .createdAt(now)
                .updatedAt(now);

        AgentRun initialRun = runBuilder.build();
        if (!resuming) {
            agentRunStore.createRun(initialRun);
            listener.onRunCreated(initialRun);
        }

        List<AgentStep> steps = resuming && existingSteps != null
                ? new ArrayList<>(existingSteps)
                : new ArrayList<>();
        List<AgentPlanItem> plan = resuming && resumeState.getPlan() != null
                ? new ArrayList<>(resumeState.getPlan())
                : List.of();
        List<ToolCallTraceResponse> toolCalls = resuming && resumeState.getToolCalls() != null
                ? new ArrayList<>(resumeState.getToolCalls())
                : new ArrayList<>();
        List<ReferenceChunkResponse> extraReferences = resuming && resumeState.getExtraReferences() != null
                ? new ArrayList<>(resumeState.getExtraReferences())
                : new ArrayList<>();
        List<String> supplementalContexts = resuming && resumeState.getSupplementalContexts() != null
                ? new ArrayList<>(resumeState.getSupplementalContexts())
                : new ArrayList<>();

        String answerMode = resuming && StringUtils.hasText(resumeState.getAnswerMode())
                ? resumeState.getAnswerMode()
                : "rag";
        String finalInstruction = resuming ? resumeState.getFinalInstruction() : null;
        String terminalStatus = resuming && StringUtils.hasText(resumeState.getTerminalStatus())
                ? resumeState.getTerminalStatus()
                : "SUCCESS";
        // 是否发生过「真实工具执行失败/超时」：循环正常收尾时决定 run 终态是 SUCCESS 还是 PARTIAL。
        // 未知工具与守卫拦截不置位——它们是引导模型自我纠正的信号，不代表本轮答案质量受损。
        boolean anyHardFailure = resuming && resumeState.isAnyHardFailure();
        String currentActionKey = resuming ? resumeState.getCurrentActionKey() : null;
        Set<String> completedTaskKeys = resuming && resumeState.getCompletedTaskKeys() != null
                ? new LinkedHashSet<>(resumeState.getCompletedTaskKeys())
                : new LinkedHashSet<>();
        // 有计划 ≠ 必须逐个执行：信息可能一次检索就被覆盖。跳过是正当行为，但必须留痕，
        // 否则轨迹上无法区分「有意跳过」与「漏做」——见 finish 的 skippedTaskKeys 声明。
        List<Map<String, Object>> skippedTaskKeys = resuming && resumeState.getSkippedTaskKeys() != null
                ? new ArrayList<>(resumeState.getSkippedTaskKeys())
                : new ArrayList<>();
        List<String> unresolvedTaskKeys = resuming && resumeState.getUnresolvedTaskKeys() != null
                ? new ArrayList<>(resumeState.getUnresolvedTaskKeys())
                : new ArrayList<>();
        // 收敛守卫状态：每个任务已消耗的工具调用次数，以及被守卫拦下的次数
        Map<String, Integer> toolCallsPerTask = resuming && resumeState.getToolCallsPerTask() != null
                ? new LinkedHashMap<>(resumeState.getToolCallsPerTask())
                : new LinkedHashMap<>();
        int guardBlockCount = resuming ? resumeState.getGuardBlockCount() : 0;
        int approvalBlockCount = resuming ? resumeState.getApprovalBlockCount() : 0;
        // 已用尽检索预算的任务：既不再允许调工具，也不再作为本轮推进目标
        Set<String> budgetExhaustedTaskKeys = resuming && resumeState.getBudgetExhaustedTaskKeys() != null
                ? new LinkedHashSet<>(resumeState.getBudgetExhaustedTaskKeys())
                : new LinkedHashSet<>();

        // 快照的静态部分只构建一次；每轮只补可变字段。
        AgentRunState.AgentRunStateBuilder checkpointBase = AgentRunState.builder()
                .version(AgentRunState.CURRENT_VERSION)
                .runId(runId)
                .ownerUserId(initialRun.getOwnerUserId())
                .traceId(initialRun.getTraceId())
                .request(request)
                .retrievalResult(effectiveRetrieval)
                .accumulatedDurationMs(accumulatedDurationMs);

        // 恢复：处理「上次进程死在工具执行中间」的待确认调用。
        // 刻意不自动重放：调用可能已经产生了副作用，重放等于重复执行；
        // 落一条 INTERRUPTED 步骤把不确定性交给模型核实，比假装成功/失败都安全。
        // 并行批次可能有多个在飞调用，逐个处理，不能只恢复第一个。
        if (resuming) {
            List<PendingToolCall> pendingCalls = resumeState.getPendingToolCalls();
            if ((pendingCalls == null || pendingCalls.isEmpty())
                    && resumeState.getPendingToolCall() != null) {
                // 旧快照兼容：历史 checkpoint 只有单槽位字段
                pendingCalls = List.of(resumeState.getPendingToolCall());
            }
            for (PendingToolCall pending : pendingCalls == null ? List.<PendingToolCall>of() : pendingCalls) {
                boolean completed = steps.stream().anyMatch(step -> pending.getIdempotencyKey() != null
                        && pending.getIdempotencyKey().equals(step.getIdempotencyKey()));
                if (completed) {
                    continue;
                }
                AgentStep interruptedStep = AgentStep.builder()
                        .runId(runId)
                        .stepIndex(pending.getStepIndex())
                        .stepType("tool_call")
                        .toolName(pending.getToolName())
                        .toolCallId(pending.getToolCallId())
                        .arguments(withTaskKey(
                                pending.getArguments() == null ? Map.of() : pending.getArguments(),
                                pending.getTaskKey()))
                        .reason("Tool call was in flight when the run was interrupted.")
                        .observationSummary("上一次运行在工具 \"" + pending.getToolName() + "\" 执行期间中断，"
                                + "该调用结果未知。不要假设它成功或失败；如果它可能产生副作用，请先核实实际状态再决定是否重试。")
                        .status("INTERRUPTED")
                        .durationMs(0L)
                        .idempotencyKey(pending.getIdempotencyKey())
                        .build();
                steps.add(interruptedStep);
                agentRunStore.appendStep(interruptedStep);
                listener.onStepCompleted(interruptedStep);
                if (StringUtils.hasText(pending.getTaskKey())) {
                    toolCallsPerTask.merge(pending.getTaskKey(), 1, Integer::sum);
                }
            }
        }

        // 已收尾的 run（主循环跑完但进程在生成最终回答前挂掉）：不再进循环，直接复用收尾指令。
        boolean restoringCompletedLoop = resuming && resumeState.isLoopCompleted();
        int startStepIndex = restoringCompletedLoop ? effectiveMaxSteps + 1
                : (resuming ? Math.max(0, resumeState.getLastStepIndex()) + 1 : 1);
        int lastStepIndex = startStepIndex - 1;

        try {
        for (int stepIndex = startStepIndex; stepIndex <= effectiveMaxSteps; stepIndex++) {
            lastStepIndex = stepIndex;
            boolean iterationFailed = false;
            try {
            // 运行中插话：在每轮 Planner 决策前统一取出，作为 steering 步骤进入本轮视图。
            // 放在钩子之前，让压缩/守卫看到的是「包含用户最新意图」的轨迹。
            drainSteeringMessages(initialRun.getRunId(), stepIndex, steps, listener);
            if (isCancelled(cancelSignal, terminalStatus)) {
                terminalStatus = "CANCELLED";
                finalInstruction = summaryFrom(finalInstruction, "用户取消了操作，请基于已有结果进行简洁总结。");
                break;
            }

            // 轮间钩子：只替换 Planner 的输入视图，真实 steps（落库与轨迹展示）不受影响。
            // 多个钩子依次生效（如压缩 → 守卫），任一钩子返回 null 表示沿用当前视图。
            List<AgentStep> plannerView = steps;
            for (AgentTurnHook hook : turnHooks) {
                List<AgentStep> hooked = hook.beforeTurn(plannerView);
                if (hooked != null) {
                    plannerView = hooked;
                }
                // 钩子（如上下文压缩）可能额外消耗了一次 LLM 调用：用量并入 run 统计，
                // 否则 RunUsage 只算 Planner 会漏计压缩成本。
                AgentTurnHook.TokenUsageReport hookUsage = hook.lastTurnUsage();
                if (hookUsage != null) {
                    llmCalls += hookUsage.llmCalls();
                    inputTokens += hookUsage.inputTokens();
                    outputTokens += hookUsage.outputTokens();
                    cachedTokens += hookUsage.cachedTokens();
                    reasoningTokens += hookUsage.reasoningTokens();
                }
            }
            // 钩子视图里新增的合成步（压缩摘要步）回写真实 steps 并落库：
            // 否则下一轮钩子收到的候选集合不含上次摘要，ContextCompactionService 的
            // 防重与增量合并分支沦为死代码，同一批早期步骤会被每轮重新全量摘要。
            syncSyntheticSteps(plannerView, steps, initialRun.getRunId(), listener);
            PlannerDecision decision = decideNextAction(
                    request,
                    history,
                    effectiveRetrieval,
                    plannerView,
                    plan,
                    completedTaskKeys
            );
            if (decision == null) {
                break;
            }

            // 成本观测：每次 Planner 调用都是一次真实 LLM 请求，用量按供应商上报值累计。
            // 缓存命中单独累计——system prompt 与工具 schema 每轮重发但大多命中 prompt 缓存，
            // 只统计 inputTokens 会把成本高估数倍。
            llmCalls++;
            if (decision.getUsage() != null) {
                inputTokens += decision.getUsage().inputTokens();
                outputTokens += decision.getUsage().outputTokens();
                cachedTokens += decision.getUsage().cachedTokens();
                reasoningTokens += decision.getUsage().reasoningTokens();
            }

            String previousActionKey = currentActionKey;
            if (StringUtils.hasText(previousActionKey)
                    && StringUtils.hasText(decision.getTaskKey())
                    && !Objects.equals(previousActionKey, decision.getTaskKey())
                    && hasSuccessfulTaskActivity(steps, previousActionKey)) {
                completedTaskKeys.add(previousActionKey);
            }

            // 任务预算封顶后的强制推进：真机验证发现模型会执着于已封顶的任务
            // （换个措辞、甚至换个工具想绕过去），光在观察里劝说无效。
            // 因此由运行时把本轮任务切到「下一个未完成且未封顶」的任务上——
            // 这才是让后续子问题真正获得执行机会的关键。
            String requestedTaskKey = StringUtils.hasText(decision.getTaskKey())
                    ? decision.getTaskKey()
                    : currentActionKey;
            if (!plan.isEmpty()
                    && decision.getCurrentAction() != null
                    && StringUtils.hasText(requestedTaskKey)
                    && budgetExhaustedTaskKeys.contains(requestedTaskKey)) {
                String nextTaskKey = resolveNextOpenTaskKey(plan, completedTaskKeys, budgetExhaustedTaskKeys);
                if (nextTaskKey == null) {
                    terminalStatus = "PARTIAL";
                    finalInstruction = "所有任务的检索预算都已用尽，请基于已获得的信息给出尽可能完整的回答，"
                            + "并明确指出哪些子问题尚未解决。";
                    break;
                }
                decision.getCurrentAction().setTaskKey(nextTaskKey);
                log.info("Task budget exhausted for {}; advancing to {} (runId={})",
                        requestedTaskKey, nextTaskKey, initialRun.getRunId());
            }

            if (!decision.getPlan().isEmpty() && !samePlan(plan, decision.getPlan())) {
                plan = decision.getPlan();
                currentActionKey = decision.getTaskKey();
                listener.onPlanUpdated(initialRun.getRunId(), plan, currentActionKey,
                        List.copyOf(completedTaskKeys), List.copyOf(skippedTaskKeys), List.copyOf(unresolvedTaskKeys));

                AgentStep planStep = AgentStep.builder()
                        .runId(initialRun.getRunId())
                        .stepIndex(0)
                        .stepType("plan")
                        .arguments(Map.of(
                                "tasks", plan,
                                "currentActionKey", currentActionKey == null ? "" : currentActionKey
                        ))
                        .reason(decision.getReason())
                        .observationSummary("Planner generated an execution plan.")
                        .status("SUCCESS")
                        .durationMs(0L)
                        .build();
                steps.add(planStep);
                agentRunStore.appendStep(planStep);
                listener.onStepCompleted(planStep);
            } else if (StringUtils.hasText(decision.getTaskKey())) {
                currentActionKey = decision.getTaskKey();
                listener.onPlanUpdated(initialRun.getRunId(), plan, currentActionKey,
                        List.copyOf(completedTaskKeys), List.copyOf(skippedTaskKeys), List.copyOf(unresolvedTaskKeys));
            }

            if (decision.getCurrentAction() != null && (decision.shouldFinish() || decision.shouldRespondWithGap())) {
                String normalizedTerminalTaskKey = resolveTerminalTaskKey(plan, decision.getTaskKey());
                decision.getCurrentAction().setTaskKey(normalizedTerminalTaskKey);
                currentActionKey = normalizedTerminalTaskKey;
            }

            if (decision.shouldFinish()) {
                finalInstruction = decision.getResponse();
                applyDeclaredTaskOutcome(decision, completedTaskKeys, skippedTaskKeys);
                markTaskCompleted(completedTaskKeys, currentActionKey);
                unresolvedTaskKeys = computeUnresolvedTaskKeys(plan, completedTaskKeys, skippedTaskKeys);
                AgentStep step = AgentStep.builder()
                        .runId(initialRun.getRunId())
                        .stepIndex(stepIndex)
                        .stepType("finish")
                        .arguments(buildTerminalArguments(
                                currentActionKey, completedTaskKeys, skippedTaskKeys, unresolvedTaskKeys))
                        .reason(decision.getReason())
                        .observationSummary(summaryFrom(decision.getResponse(), "Planner decided to finish with current context."))
                        .status("SUCCESS")
                        .durationMs(0L)
                        .build();
                steps.add(step);
                agentRunStore.appendStep(step);
                listener.onStepCompleted(step);
                listener.onPlanUpdated(initialRun.getRunId(), plan, currentActionKey,
                        List.copyOf(completedTaskKeys), List.copyOf(skippedTaskKeys), List.copyOf(unresolvedTaskKeys));
                break;
            }

            if (decision.shouldRespondWithGap()) {
                finalInstruction = decision.getResponse();
                answerMode = "respond_with_gap";
                applyDeclaredTaskOutcome(decision, completedTaskKeys, skippedTaskKeys);
                markTaskCompleted(completedTaskKeys, currentActionKey);
                unresolvedTaskKeys = computeUnresolvedTaskKeys(plan, completedTaskKeys, skippedTaskKeys);
                AgentStep step = AgentStep.builder()
                        .runId(initialRun.getRunId())
                        .stepIndex(stepIndex)
                        .stepType("respond_with_gap")
                        .arguments(buildTerminalArguments(
                                currentActionKey, completedTaskKeys, skippedTaskKeys, unresolvedTaskKeys))
                        .reason(decision.getReason())
                        .observationSummary(summaryFrom(decision.getResponse(), "Planner identified an information gap."))
                        .status("SUCCESS")
                        .durationMs(0L)
                        .build();
                steps.add(step);
                agentRunStore.appendStep(step);
                listener.onStepCompleted(step);
                listener.onPlanUpdated(initialRun.getRunId(), plan, currentActionKey,
                        List.copyOf(completedTaskKeys), List.copyOf(skippedTaskKeys), List.copyOf(unresolvedTaskKeys));
                break;
            }

            // 「continue」表示本轮只更新了计划、没有实际动作（例如模型单独调用了 submit_plan）。
            // 此时不应结束循环，而应进入下一轮，让模型真正选择工具。
            if (isContinueDecision(decision)) {
                continue;
            }

            if (!decision.shouldCallTool()) {
                break;
            }

            // 同一响应中的全部业务工具调用：按序通过闸门与解析后，多调用在虚拟线程池并发执行，
            // 并严格按原始 plannedCalls 顺序提交结果、步骤与计费预算。
            List<PlannedToolCall> plannedCalls = new ArrayList<>();
            plannedCalls.add(new PlannedToolCall(
                    decision.getCallId(),
                    decision.getTool(),
                    decision.getArguments() == null ? Map.of() : new LinkedHashMap<>(decision.getArguments())));
            if (decision.getAdditionalToolCalls() != null) {
                for (ToolCall extraCall : decision.getAdditionalToolCalls()) {
                    plannedCalls.add(new PlannedToolCall(
                            extraCall.id(),
                            extraCall.name(),
                            extraCall.arguments() == null ? Map.of() : new LinkedHashMap<>(extraCall.arguments())));
                }
            }

            BatchLoopState batchState = new BatchLoopState(
                    guardBlockCount, approvalBlockCount, answerMode, terminalStatus, finalInstruction,
                    anyHardFailure, llmCalls, inputTokens, outputTokens, cachedTokens, reasoningTokens);
            boolean abortRun = executePlannedToolCalls(
                    plannedCalls, initialRun, runId, rootRunId, effectiveOptions.depth(), stepIndex,
                    decision, request, history, effectiveRetrieval, plan, currentActionKey,
                    completedTaskKeys, skippedTaskKeys, unresolvedTaskKeys, toolCallsPerTask,
                    budgetExhaustedTaskKeys, steps, toolCalls, extraReferences, supplementalContexts,
                    listener, checkpointBase, accumulatedDurationMs, loopStartMs, batchState, cancelSignal);
            guardBlockCount = batchState.guardBlockCount;
            approvalBlockCount = batchState.approvalBlockCount;
            answerMode = batchState.answerMode;
            terminalStatus = batchState.terminalStatus;
            finalInstruction = batchState.finalInstruction;
            anyHardFailure = batchState.anyHardFailure;
            llmCalls = batchState.llmCalls;
            inputTokens = batchState.inputTokens;
            outputTokens = batchState.outputTokens;
            cachedTokens = batchState.cachedTokens;
            reasoningTokens = batchState.reasoningTokens;
            if (abortRun) {
                break;
            }
            } catch (RuntimeException | Error iterationException) {
                iterationFailed = true;
                throw iterationException;
            } finally {
                // 每一轮结束（含 continue/break）都刷新快照：正常路径下这就是「下一步从哪继续」，
                // 崩溃路径下恢复器据此把损失限制在「最多重做一轮 Planner 决策」。
                if (!iterationFailed) {
                    saveCheckpoint(checkpointBase, plan, currentActionKey, completedTaskKeys,
                            skippedTaskKeys, unresolvedTaskKeys, toolCallsPerTask, guardBlockCount,
                            approvalBlockCount, budgetExhaustedTaskKeys, answerMode, finalInstruction,
                            false, terminalStatus, stepIndex, llmCalls, inputTokens, outputTokens,
                            cachedTokens, reasoningTokens, anyHardFailure, toolCalls, extraReferences,
                            supplementalContexts, null, accumulatedDurationMs, loopStartMs);
                }
            }
        }

        } catch (Exception loopException) {
            // 兜底：循环内任何未捕获异常（planner 超时、工具超时、DB 故障等）都不能把
            // run 永久留在 RUNNING。先落 FAILED 终态，再向上抛给聊天链路做用户侧回写。
            log.error("Agent loop failed: runId={}, completedSteps={}",
                    initialRun.getRunId(), steps.size(), loopException);
            markRunFailedQuietly(initialRun.getRunId(), loopException);
            if (loopException instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException(loopException);
        } finally {
            // 无论正常结束还是异常退出，都不能把插话留在队列里跨运行复用
            if (steeringQueue != null) {
                steeringQueue.clear(runId);
            }
            // MDC 是线程本地：agent 循环可能跑在请求线程或虚拟线程池线程上，
            // 不清理会污染后续复用同一线程的任务
            org.slf4j.MDC.remove("runId");
            org.slf4j.MDC.remove("sessionId");
        }

        // 循环之后的收尾装配（终态裁决 / 快照 / 引用合并 / 用量计算）同样可能失败。
        // 若不兜底，异常会让 run 永久停在 RUNNING——调用方拿不到 orchestration，
        // 流式链路的失败处理也无从知道 runId。
        try {
            // 终态裁决：显式成功收尾（finish / respond_with_gap）时，run 状态只反映真实失败——
            // 否则循环早期一次工具失败会把最终正常收尾的 run 永远钉在 PARTIAL，与事实不符。
            // 非正常收尾路径（步数耗尽、预算/授权兜底、取消）维持循环内已设置的终态不变。
            // 恢复「已收尾的循环」时跳过裁决：快照里的终态与收尾指令就是当时的事实，
            // 不能因为重放判定逻辑把它改写成另一套说法。
            if (!restoringCompletedLoop) {
                boolean finishedCleanly = steps.stream().anyMatch(step ->
                        ("finish".equalsIgnoreCase(step.getStepType())
                                || "respond_with_gap".equalsIgnoreCase(step.getStepType()))
                                && "SUCCESS".equalsIgnoreCase(step.getStatus()));
                if (finishedCleanly) {
                    terminalStatus = anyHardFailure ? "PARTIAL" : "SUCCESS";
                } else if (anyHardFailure && "SUCCESS".equals(terminalStatus)) {
                    terminalStatus = "PARTIAL";
                }
                long executedActionCount = steps.stream()
                        .filter(step -> !"plan".equalsIgnoreCase(step.getStepType()))
                        // 插话是用户输入而非 Agent 动作，不能算进步数预算
                        .filter(step -> !"steering".equalsIgnoreCase(step.getStepType()))
                        .count();
                if (executedActionCount >= effectiveMaxSteps && steps.stream().noneMatch(step -> "finish".equalsIgnoreCase(step.getStepType()) || "respond_with_gap".equalsIgnoreCase(step.getStepType()))) {
                    finalInstruction = summaryFrom(finalInstruction, "Agent reached the max step limit. Summarize what is known and state remaining uncertainty.");
                    terminalStatus = "PARTIAL";
                }
            }

            // 主循环收尾快照：此刻进程若在生成最终回答前挂掉，重启后可直接复用收尾指令，
            // 不必重新跑一遍 Planner（也就不会重复消耗 token）。
            saveCheckpoint(checkpointBase, plan, currentActionKey, completedTaskKeys, skippedTaskKeys,
                    unresolvedTaskKeys, toolCallsPerTask, guardBlockCount, approvalBlockCount,
                    budgetExhaustedTaskKeys, answerMode, finalInstruction, true, terminalStatus,
                    lastStepIndex, llmCalls, inputTokens, outputTokens, cachedTokens, reasoningTokens,
                    anyHardFailure, toolCalls, extraReferences, supplementalContexts, null,
                    accumulatedDurationMs, loopStartMs);

            List<ReferenceChunkResponse> references = ReferenceUtils.mergeReferences(effectiveRetrieval.getChunks(), extraReferences);

            AgentRun run = runBuilder
                    .status(terminalStatus)
                    .updatedAt(LocalDateTime.now())
                    .build();

            long loopDurationMs = accumulatedDurationMs + (System.currentTimeMillis() - loopStartMs);
            RunUsage baseUsage = new RunUsage(llmCalls, inputTokens, outputTokens, cachedTokens, reasoningTokens, loopDurationMs);
            java.math.BigDecimal costUsd = costCalculator == null
                    ? java.math.BigDecimal.ZERO
                    : costCalculator.estimate(baseUsage);
            RunUsage usage = new RunUsage(llmCalls, inputTokens, outputTokens, cachedTokens, reasoningTokens,
                    loopDurationMs, costUsd);
            int cacheHitRate = inputTokens > 0 ? Math.round(cachedTokens * 100f / inputTokens) : 0;
            log.info("Agent loop finished: runId={}, status={}, steps={}, llmCalls={}, "
                            + "inputTokens={} (cached={}, hitRate={}%), outputTokens={} (reasoning={}), loopDurationMs={}",
                    initialRun.getRunId(), terminalStatus, steps.size(), llmCalls,
                    inputTokens, cachedTokens, cacheHitRate, outputTokens, reasoningTokens, loopDurationMs);

            return AgentRuntimeResult.builder()
                    .run(run)
                    .plan(plan)
                    .currentActionKey(currentActionKey)
                    .completedTaskKeys(List.copyOf(completedTaskKeys))
                    .steps(steps)
                    .toolCalls(toolCalls)
                    .references(references)
                    .retrievalResult(effectiveRetrieval)
                    .supplementalContexts(List.copyOf(supplementalContexts))
                    .finalInstruction(finalInstruction)
                    .answerMode(answerMode)
                    .usage(usage)
                    .build();
        } catch (RuntimeException | Error postLoopFailure) {
            log.error("Agent post-loop finalization failed: runId={}",
                    initialRun.getRunId(), postLoopFailure);
            markRunFailedQuietly(initialRun.getRunId(), postLoopFailure);
            throw postLoopFailure;
        }
    }

    /**
     * 尽力把 run 落成 FAILED 终态，且绝不让落库失败掩盖原始异常。
     *
     * <p>调用点都在异常路径上：此时用户真正需要的是原始错误（planner 超时、DB 故障等），
     * 终结状态只是兜底。若 completeRun 再失败，记录并把异常挂到原始异常上。</p>
     */
    private void markRunFailedQuietly(String runId, Throwable original) {
        try {
            agentRunStore.completeRun(runId, "FAILED", null);
        } catch (RuntimeException persistFailure) {
            original.addSuppressed(persistFailure);
            log.error("Failed to persist FAILED status for runId={}", runId, persistFailure);
        }
    }

    /**
     * 取走并落库当前 run 的全部插话。
     *
     * <p>每条插话落成一条 {@code steering} 步骤（status=INFO）：Planner 的
     * ObservationBuilder 会把 stepType + observationSummary 渲染进下一轮输入，
     * 从而让模型看到「用户刚补充了什么」。同时通过监听器发 SSE 事件供前端即时展示。</p>
     */
    private void drainSteeringMessages(String runId,
                                        int stepIndex,
                                        List<AgentStep> steps,
                                        AgentRuntimeListener listener) {
        if (steeringQueue == null) {
            return;
        }
        List<AgentSteeringQueue.SteeringMessage> messages = steeringQueue.drain(runId);
        for (AgentSteeringQueue.SteeringMessage message : messages) {
            AgentStep step = AgentStep.builder()
                    .runId(runId)
                    .stepIndex(stepIndex)
                    .stepType("steering")
                    .reason("User sent a steering message while the run was in progress.")
                    .observationSummary("用户插话（本轮决策必须优先考虑）：" + message.message())
                    .status("INFO")
                    .durationMs(0L)
                    .build();
            steps.add(step);
            agentRunStore.appendStep(step);
            listener.onStepCompleted(step);
            listener.onSteering(runId, message.message());
        }
    }

    /**
     * 把钩子视图相对真实 steps 新增的合成步（典型为压缩摘要步）追加回真实 steps，
     * 持久化到 agent_step 并通知监听器。
     *
     * <p>用对象同一性（{@code ==}）判重而非 equals：钩子返回视图中的保留步骤就是
     * 真实 steps 里的同一批对象，只有钩子新建的合成步不在其中。回写后，下一轮
     * 钩子才能在候选集合里看到上次摘要，从而触发防重与增量合并而不是重新全量摘要。</p>
     *
     * <p>step_index 说明：agent_step 表对 (run_id, step_index) 无唯一约束（查询按
     * step_index ASC, id ASC 排序），合成步沿用钩子给的索引（复用被压缩步骤的索引）
     * 不会插入失败，也刻意不占用未来的循环步号，避免与后续真实步骤冲突。</p>
     */
    private void syncSyntheticSteps(List<AgentStep> plannerView,
                                    List<AgentStep> steps,
                                    String runId,
                                    AgentRuntimeListener listener) {
        if (plannerView == steps || plannerView == null) {
            return;
        }
        for (AgentStep synthetic : plannerView) {
            boolean alreadyTracked = false;
            for (AgentStep real : steps) {
                if (real == synthetic) {
                    alreadyTracked = true;
                    break;
                }
            }
            if (alreadyTracked) {
                continue;
            }
            try {
                synthetic.setRunId(runId);
                steps.add(synthetic);
                agentRunStore.appendStep(synthetic);
                listener.onStepCompleted(synthetic);
            } catch (Exception persistException) {
                // 合成步回写失败只影响下一轮增量摘要的效率（退化为重新全量摘要），不阻断主循环
                log.warn("Failed to persist synthetic hook step (runId={}): {}",
                        runId, persistException.getMessage());
            }
        }
    }

    /**
     * 组装并持久化一份运行快照。
     *
     * <p>参数看着多，但都是循环内真实的可变状态；集中在一个方法里，
     * 比在循环各处零散写 UPDATE 更容易保证「字段没有漏存」。</p>
     *
     * <p>快照写失败不会中断运行（{@link AgentRunStore#saveCheckpoint} 内部吞掉异常）：
     * 可恢复性是增强能力，不能反过来成为主链路的故障源。</p>
     */
    private void saveCheckpoint(AgentRunState.AgentRunStateBuilder base,
                                List<AgentPlanItem> plan,
                                String currentActionKey,
                                Set<String> completedTaskKeys,
                                List<Map<String, Object>> skippedTaskKeys,
                                List<String> unresolvedTaskKeys,
                                Map<String, Integer> toolCallsPerTask,
                                int guardBlockCount,
                                int approvalBlockCount,
                                Set<String> budgetExhaustedTaskKeys,
                                String answerMode,
                                String finalInstruction,
                                boolean loopCompleted,
                                String terminalStatus,
                                int lastStepIndex,
                                int llmCalls,
                                int inputTokens,
                                int outputTokens,
                                int cachedTokens,
                                int reasoningTokens,
                                boolean anyHardFailure,
                                List<ToolCallTraceResponse> toolCalls,
                                List<ReferenceChunkResponse> extraReferences,
                                List<String> supplementalContexts,
                                List<PendingToolCall> pendingToolCalls,
                                long accumulatedDurationMs,
                                long loopStartMs) {
        try {
            AgentRunState state = base
                    .plan(plan == null ? List.of() : new ArrayList<>(plan))
                    .currentActionKey(currentActionKey)
                    .completedTaskKeys(new ArrayList<>(completedTaskKeys))
                    .skippedTaskKeys(new ArrayList<>(skippedTaskKeys))
                    .unresolvedTaskKeys(new ArrayList<>(unresolvedTaskKeys))
                    .toolCallsPerTask(new LinkedHashMap<>(toolCallsPerTask))
                    .guardBlockCount(guardBlockCount)
                    .approvalBlockCount(approvalBlockCount)
                    .budgetExhaustedTaskKeys(new ArrayList<>(budgetExhaustedTaskKeys))
                    .answerMode(answerMode)
                    .finalInstruction(finalInstruction)
                    .loopCompleted(loopCompleted)
                    .terminalStatus(terminalStatus)
                    .lastStepIndex(lastStepIndex)
                    .llmCalls(llmCalls)
                    .inputTokens(inputTokens)
                    .outputTokens(outputTokens)
                    .cachedTokens(cachedTokens)
                    .reasoningTokens(reasoningTokens)
                    .accumulatedDurationMs(accumulatedDurationMs + (System.currentTimeMillis() - loopStartMs))
                    .anyHardFailure(anyHardFailure)
                    .toolCalls(new ArrayList<>(toolCalls))
                    .extraReferences(new ArrayList<>(extraReferences))
                    .supplementalContexts(new ArrayList<>(supplementalContexts))
                    .pendingToolCalls(pendingToolCalls)
                    .build();
            agentRunStore.saveCheckpoint(state);
        } catch (Exception checkpointException) {
            // 快照组装/写入失败都不能影响主循环：可恢复性是增强能力，不是正确性前提。
            log.warn("Failed to build checkpoint: {}", checkpointException.getMessage());
        }
    }

    private Map<String, Object> withTaskKey(Map<String, Object> arguments, String taskKey) {
        if (!StringUtils.hasText(taskKey)) {
            return arguments;
        }
        Map<String, Object> result = new LinkedHashMap<>(arguments);
        result.put("taskKey", taskKey);
        return result;
    }

    private PlannerDecision decideNextAction(ChatRequest request,
                                             List<ChatMessage> history,
                                             RetrievalResult retrievalResult,
                                             List<AgentStep> steps,
                                             List<AgentPlanItem> existingPlan,
                                             Set<String> completedTaskKeys) {
        List<AgentStep> workingSteps = new ArrayList<>(steps);
        PlannerDecision lastDecision = null;
        List<AgentPlanItem> lastActivePlan = existingPlan;
        for (int guardAttempt = 0; guardAttempt < 2; guardAttempt++) {
            PlannerDecision decision = callWithTimeout(plannerTimeoutMs, "planner decision",
                    () -> agentPlannerService.decide(request, history, retrievalResult.getChunks(), workingSteps));
            lastDecision = decision;
            if (decision == null) {
                return null;
            }
            List<AgentPlanItem> activePlan = decision.getPlan().isEmpty() ? existingPlan : decision.getPlan();
            lastActivePlan = activePlan;
            if (!isPrematureTerminalDecision(decision, activePlan, completedTaskKeys, workingSteps)) {
                return decision;
            }
            workingSteps.add(buildPlannerGuardStep(workingSteps, activePlan, completedTaskKeys));
        }
        return buildForcedContinuationDecision(lastDecision, lastActivePlan, completedTaskKeys);
    }

    /**
     * 在超时守卫执行器上运行任务并限时等待结果。
     *
     * <p>超时异常消息刻意包含 "timeout" 关键字：{@link #classifyFailure} 依赖消息文本
     * 把失败归类为 {@code ToolFailureType.TIMEOUT}，从而给模型「缩小范围重试」的正确引导。
     */
    private <T> T callWithTimeout(long timeoutMs, String what, Supplier<T> task) {
        return callWithTimeout(timeoutMs, what, null, task);
    }

    /**
     * 在超时守卫执行器上运行任务并限时等待结果；候选期间每 200ms 检查一次取消信号，
     * 让「用户停止」能在工具执行中途生效，而不是等工具跑完整个超时。
     */
    private <T> T callWithTimeout(long timeoutMs, String what, AtomicBoolean cancelSignal, Supplier<T> task) {
        // 虚拟线程**不继承**父线程的 ThreadLocal：必须显式把归属用户带进执行线程，
        // 否则工具内的 UserIdHolder.get() 返回 null，撞上 SearchRequest.of 的
        // fail-closed 校验（2026-09-28 真机复现：agent_step 两条 kb_lookup 均 FAILED，
        // cause = ownerUserId is required for retrieval，整轮 Agent 检索等于不可用）。
        // 取值必须在**当前线程**完成——get() 优先读显式绑定、回退 Sa-Token 上下文，
        // 到了工作线程里这两条路都会断。
        // 反向验证过：临时回滚此改动，AgentRuntimeServiceTest 的
        // callWithTimeout_shouldCarryUserIdIntoWorkerThread 立即以 "but was: null" 失败。
        Long ownerUserId = UserIdHolder.get();
        Map<String, String> parentMdc = MDC.getCopyOfContextMap();
        Future<T> future = timeoutExecutor.submit(() -> {
            UserIdHolder.set(ownerUserId);
            if (parentMdc != null) {
                MDC.setContextMap(parentMdc);
            }
            try {
                return task.get();
            } finally {
                UserIdHolder.clear();
                MDC.clear();
            }
        });
        long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        try {
            while (true) {
                // 取消优先于继续等待：用户停止后尽快中断工作线程并返回
                if (cancelSignal != null && cancelSignal.get()) {
                    future.cancel(true);
                    throw new CancellationException(what + " cancelled by user");
                }
                long remainingNanos = deadlineNanos - System.nanoTime();
                if (remainingNanos <= 0) {
                    future.cancel(true);
                    throw new IllegalStateException(what + " timeout after " + timeoutMs + "ms");
                }
                try {
                    return future.get(Math.min(remainingNanos, TimeUnit.MILLISECONDS.toNanos(200)),
                            TimeUnit.NANOSECONDS);
                } catch (TimeoutException pollAgain) {
                    // 短轮询：下一轮重新检查取消信号与总超时
                }
            }
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause() == null ? ex : ex.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException(cause);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(what + " interrupted while waiting", ex);
        }
    }

    private boolean isPrematureTerminalDecision(PlannerDecision decision,
                                                List<AgentPlanItem> activePlan,
                                                Set<String> completedTaskKeys,
                                                List<AgentStep> steps) {
        if (decision == null || activePlan == null || activePlan.size() <= 1) {
            return false;
        }
        if (!decision.shouldFinish() && !decision.shouldRespondWithGap()) {
            return false;
        }
        // 守卫按 taskKey 逐任务判定进展（A1）。旧实现「任一次成功工具调用」即短路整个守卫：
        // 任务 1 成功后跳过任务 2..N 直接收尾不再被拦，守卫基本失效。
        // 现在只有「该任务自己没有任何成功工具活动」才构成过早收尾——
        // 同时避免另一方向的误伤：模型始终停留在同一任务上把它做完
        // （completedTaskKeys 依赖任务切换标记，可能一个任务都没标完成），
        // 该任务的成功工具活动使其不被拦截，收尾判断仍被信任。
        for (int index = 0; index < activePlan.size() - 1; index++) {
            AgentPlanItem task = activePlan.get(index);
            if (task == null || !StringUtils.hasText(task.getKey()) || completedTaskKeys.contains(task.getKey())) {
                continue;
            }
            if (!hasSuccessfulToolActivity(steps, task.getKey())) {
                return true;
            }
        }
        return false;
    }

    /** 指定任务名下是否存在成功的工具调用（按步骤 arguments.taskKey 归属，而非全局任一成功） */
    private boolean hasSuccessfulToolActivity(List<AgentStep> steps, String taskKey) {
        if (steps == null || steps.isEmpty() || !StringUtils.hasText(taskKey)) {
            return false;
        }
        return steps.stream().anyMatch(step -> step != null
                && "tool_call".equalsIgnoreCase(step.getStepType())
                && "SUCCESS".equalsIgnoreCase(step.getStatus())
                && taskKey.equals(step.getArguments() == null ? null : step.getArguments().get("taskKey")));
    }

    private String resolveTerminalTaskKey(List<AgentPlanItem> activePlan, String fallbackTaskKey) {
        if (activePlan == null || activePlan.isEmpty()) {
            return fallbackTaskKey;
        }
        String finalTaskKey = activePlan.get(activePlan.size() - 1).getKey();
        return StringUtils.hasText(finalTaskKey) ? finalTaskKey : fallbackTaskKey;
    }

    private AgentStep buildPlannerGuardStep(List<AgentStep> steps,
                                            List<AgentPlanItem> activePlan,
                                            Set<String> completedTaskKeys) {
        List<String> blockingTaskKeys = activePlan.stream()
                .limit(Math.max(0, activePlan.size() - 1L))
                .filter(task -> task != null && StringUtils.hasText(task.getKey()) && !completedTaskKeys.contains(task.getKey()))
                .map(AgentPlanItem::getKey)
                .toList();
        int nextIndex = steps.stream()
                .map(AgentStep::getStepIndex)
                .filter(Objects::nonNull)
                .max(Integer::compareTo)
                .orElse(0) + 1;
        return AgentStep.builder()
                .stepIndex(nextIndex)
                .stepType("planner_guard")
                .arguments(Map.of("blockingTaskKeys", blockingTaskKeys))
                .reason("Planner attempted to finish early while non-final tasks remained unfinished.")
                .observationSummary("Finish was blocked because unfinished tasks remain: " + String.join(", ", blockingTaskKeys)
                        + ". You MUST now call an action tool to make progress on them. "
                        + "Do not call submit_plan alone, and do not finish again.")
                .status("BLOCKED")
                .durationMs(0L)
                .build();
    }

    private PlannerDecision buildForcedContinuationDecision(PlannerDecision lastDecision,
                                                            List<AgentPlanItem> activePlan,
                                                            Set<String> completedTaskKeys) {
        AgentPlanItem unfinishedTask = findEarliestUnfinishedNonFinalTask(activePlan, completedTaskKeys);
        if (unfinishedTask == null) {
            return lastDecision;
        }

        PlannerDecision fallback = new PlannerDecision();
        fallback.setPlan(activePlan == null ? List.of() : List.copyOf(activePlan));
        com.nailinai.ragent.agent.dto.PlannerCurrentAction action = new com.nailinai.ragent.agent.dto.PlannerCurrentAction();
        action.setTaskKey(unfinishedTask.getKey());
        action.setAction("respond_with_gap");
        action.setResponse("还有计划中的任务尚未执行，当前结果不足以完整收尾。");
        action.setReason("Planner repeatedly tried to finish before executing all non-final tasks.");
        fallback.setCurrentAction(action);
        return fallback;
    }

    private AgentPlanItem findEarliestUnfinishedNonFinalTask(List<AgentPlanItem> activePlan,
                                                             Set<String> completedTaskKeys) {
        if (activePlan == null || activePlan.size() <= 1) {
            return null;
        }
        for (int index = 0; index < activePlan.size() - 1; index++) {
            AgentPlanItem task = activePlan.get(index);
            if (task != null && StringUtils.hasText(task.getKey()) && !completedTaskKeys.contains(task.getKey())) {
                return task;
            }
        }
        return null;
    }

    private boolean samePlan(List<AgentPlanItem> left, List<AgentPlanItem> right) {
        if (left == null || right == null) {
            return Objects.equals(left, right);
        }
        if (left.size() != right.size()) {
            return false;
        }
        for (int index = 0; index < left.size(); index++) {
            AgentPlanItem leftItem = left.get(index);
            AgentPlanItem rightItem = right.get(index);
            if (!Objects.equals(leftItem.getKey(), rightItem.getKey())
                    || !Objects.equals(leftItem.getTitle(), rightItem.getTitle())
                    || !Objects.equals(leftItem.getDescription(), rightItem.getDescription())) {
                return false;
            }
        }
        return true;
    }

    private void markTaskCompleted(Set<String> completedTaskKeys, String taskKey) {
        if (StringUtils.hasText(taskKey)) {
            completedTaskKeys.add(taskKey);
        }
    }

    /**
     * 合并模型在 finish 中显式声明的任务结果。
     *
     * <p>已完成声明是补充证据（模型可能知道某个任务在更早的步骤里已经做完了），
     * 跳过声明则承载「为什么没单独执行」——这正是轨迹可审计的关键：
     * 有了它，运行结束后才能区分「信息已被覆盖，合理跳过」与「忘了做」。
     */
    private void applyDeclaredTaskOutcome(PlannerDecision decision,
                                          Set<String> completedTaskKeys,
                                          List<Map<String, Object>> skippedTaskKeys) {
        if (decision.getCompletedTaskKeys() != null) {
            completedTaskKeys.addAll(decision.getCompletedTaskKeys());
        }
        if (decision.getSkippedTaskKeys() == null || decision.getSkippedTaskKeys().isEmpty()) {
            return;
        }
        Set<String> existingKeys = skippedTaskKeys.stream()
                .map(item -> String.valueOf(item.get("key")))
                .collect(java.util.stream.Collectors.toSet());
        for (Map<String, Object> item : decision.getSkippedTaskKeys()) {
            String key = item.get("key") == null ? null : String.valueOf(item.get("key"));
            if (StringUtils.hasText(key) && !existingKeys.contains(key)) {
                skippedTaskKeys.add(item);
                existingKeys.add(key);
            }
        }
    }

    /**
     * 计算「既未完成也未声明跳过」的任务：这是唯一真正需要关注的欠账。
     *
     * <p>不隐式补全——把它们显式暴露出来，比默默判定为完成更安全；
     * 服务端不替模型圆场，只负责如实记录。
     */
    private List<String> computeUnresolvedTaskKeys(List<AgentPlanItem> plan,
                                                   Set<String> completedTaskKeys,
                                                   List<Map<String, Object>> skippedTaskKeys) {
        if (plan == null || plan.isEmpty()) {
            return List.of();
        }
        Set<String> skippedKeys = skippedTaskKeys.stream()
                .map(item -> String.valueOf(item.get("key")))
                .collect(java.util.stream.Collectors.toSet());
        return plan.stream()
                .map(AgentPlanItem::getKey)
                .filter(StringUtils::hasText)
                .filter(key -> !completedTaskKeys.contains(key))
                .filter(key -> !skippedKeys.contains(key))
                .toList();
    }

    /** 结束步骤的落库参数：任务完成度全量留痕，便于事后审计与回归比对。 */
    private Map<String, Object> buildTerminalArguments(String currentActionKey,
                                                       Set<String> completedTaskKeys,
                                                       List<Map<String, Object>> skippedTaskKeys,
                                                       List<String> unresolvedTaskKeys) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("taskKey", currentActionKey == null ? "" : currentActionKey);
        arguments.put("completedTaskKeys", List.copyOf(completedTaskKeys));
        arguments.put("skippedTaskKeys", List.copyOf(skippedTaskKeys));
        arguments.put("unresolvedTaskKeys", List.copyOf(unresolvedTaskKeys));
        return arguments;
    }

    private boolean hasSuccessfulTaskActivity(List<AgentStep> steps, String taskKey) {
        if (!StringUtils.hasText(taskKey) || steps == null || steps.isEmpty()) {
            return false;
        }
        // 守卫步骤（SKIPPED）不构成「有效活动」：否则被拦下的任务会被误判为已完成
        return steps.stream().anyMatch(step -> taskKey.equals(step.getArguments() == null ? null : step.getArguments().get("taskKey"))
                && !"FAILED".equalsIgnoreCase(step.getStatus())
                && !"SKIPPED".equalsIgnoreCase(step.getStatus())
                && !"plan".equalsIgnoreCase(step.getStepType())
                && !"guard".equalsIgnoreCase(step.getStepType()));
    }

    /**
     * 选出下一个可推进的任务：既未完成、也未因预算封顶。
     *
     * <p>返回 {@code null} 表示没有可推进的任务（调用方据此收尾）。
     */
    private String resolveNextOpenTaskKey(List<AgentPlanItem> plan,
                                          Set<String> completedTaskKeys,
                                          Set<String> budgetExhaustedTaskKeys) {
        if (plan == null || plan.isEmpty()) {
            return null;
        }
        for (AgentPlanItem item : plan) {
            String key = item == null ? null : item.getKey();
            if (StringUtils.hasText(key)
                    && !completedTaskKeys.contains(key)
                    && !budgetExhaustedTaskKeys.contains(key)) {
                return key;
            }
        }
        return null;
    }

    /** 依次征询各钩子的工具闸门决策：任一拦截即生效（与 pi 的 beforeToolCall 语义一致）。 */
    private ToolGateDecision consultToolGates(String runId,
                                              String taskKey,
                                              String toolName,
                                              Map<String, Object> arguments,
                                              Map<String, Integer> toolCallsPerTask,
                                              int guardBlockCount,
                                              AgentRuntimeListener listener) {
        if (turnHooks.isEmpty()) {
            return ToolGateDecision.allow();
        }
        // 审批通道由当前请求的监听器提供：它天然携带本次连接的上下文（emitter、连接状态），
        // 因此策略不需要感知传输方式。监听器不具备确认能力时显式传 null，
        // 让策略走「没有可用通道」的判定，而不是让它在等待后才失败。
        ApprovalRequester approvalRequester = listener.supportsApproval()
                ? request -> listener.requestApproval(request)
                : null;
        ToolGateContext context = new ToolGateContext(
                runId,
                taskKey,
                toolName,
                arguments,
                StringUtils.hasText(taskKey) ? toolCallsPerTask.getOrDefault(taskKey, 0) : 0,
                guardBlockCount,
                approvalRequester
        );
        for (AgentTurnHook hook : turnHooks) {
            ToolGateDecision decision = hook.beforeToolCall(context);
            if (decision != null && decision.blocked()) {
                return decision;
            }
        }
        return ToolGateDecision.allow();
    }

    private String summaryFrom(String preferred, String fallback) {
        return StringUtils.hasText(preferred) ? preferred : fallback;
    }

    /**
     * 记录一次失败的工具步骤。
     *
     * <p>失败不抛断循环：产出结构化的失败步骤与 trace（含失败分类），
     * 让模型在下一轮据此调整策略——这正是 pi 在 6 个阶段都返回错误结果而非抛异常的做法。
     */
    private void appendFailedStep(AgentRun run,
                                  int stepIndex,
                                  PlannerDecision decision,
                                  Map<String, Object> arguments,
                                  String toolName,
                                  String toolCallId,
                                  String displayName,
                                  String source,
                                  ToolFailureType failureType,
                                  String observation,
                                  long durationMs,
                                  AgentRuntimeListener listener,
                                  List<AgentStep> steps,
                                  List<ToolCallTraceResponse> toolCalls) {
        ToolCallTraceResponse trace = ToolCallTraceResponse.builder()
                .toolName(toolName)
                .displayName(displayName)
                .source(source)
                .status("FAILED")
                .arguments(arguments)
                .summary(observation)
                .failureType(failureType.name())
                .durationMs(durationMs)
                .build();
        toolCalls.add(trace);
        listener.onToolResult(trace);

        AgentStep step = AgentStep.builder()
                .runId(run.getRunId())
                .stepIndex(stepIndex)
                .stepType("tool_call")
                .toolName(toolName)
                .toolCallId(toolCallId)
                .arguments(arguments)
                .reason(decision.getReason())
                .observationSummary(observation)
                .status("FAILED")
                .durationMs(durationMs)
                .build();
        steps.add(step);
        agentRunStore.appendStep(step);
        listener.onStepCompleted(step);
    }

    /**
     * 把异常归类到 {@link ToolFailureType}。
     *
     * <p>分类依据是「模型该怎么应对」，而不是异常类型本身：
     * 参数类错误让模型改参数，找不到工具让模型换工具，超时让模型缩小范围。
     */
    private ToolFailureType classifyFailure(Exception exception) {
        if (exception instanceof BusinessException businessException) {
            return switch (businessException.getErrorCode()) {
                case NOT_FOUND -> ToolFailureType.NOT_FOUND;
                case BAD_REQUEST -> ToolFailureType.INVALID_ARGUMENTS;
                default -> ToolFailureType.EXECUTION_ERROR;
            };
        }
        String message = rootMessage(exception);
        if (message != null && message.toLowerCase(Locale.ROOT).contains("timeout")) {
            return ToolFailureType.TIMEOUT;
        }
        return ToolFailureType.EXECUTION_ERROR;
    }

    /** 取最内层异常的信息：包装异常往往只有一句 "failed to call xxx"，真正的原因在最里面 */
    private String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current.getMessage();
    }

    /** 当前可用工具名列表，用于 NOT_FOUND 时告诉模型还有哪些可选 */
    private String availableToolNames() {
        return toolExecutorRegistry.listToolSpecs().stream()
                .map(ToolSpec::name)
                .collect(Collectors.joining(", "));
    }

    private boolean isCancelled(AtomicBoolean cancelSignal, String terminalStatus) {
        return cancelSignal != null && cancelSignal.get();
    }

    /** 幂等键落 agent_step.idempotency_key（VARCHAR(128)）：超长时用 SHA-256 前缀收敛。 */
    private String boundedIdempotencyKey(String runId, int stepIndex, String callKey) {
        String key = runId + ":" + stepIndex + ":" + callKey;
        if (key.length() <= 120) {
            return key;
        }
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(callKey.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return runId + ":" + stepIndex + ":" + hex.substring(0, 40);
        } catch (Exception ex) {
            return key.substring(0, 120);
        }
    }

    /**
     * 执行同一 Planner 决策轮返回的全部业务工具调用：
     * <ol>
     *   <li>按原序完成策略闸门（避免并发弹多个审批请求或跨过单任务预算）与执行器解析；</li>
     *   <li>单个可执行调用走既有单线程超时守卫，多个可执行调用在虚拟线程池中并发执行（显式透传 UserIdHolder 与 MDC）；</li>
     *   <li>严格按原始 {@code plannedCalls} 顺序提交步骤、轨迹、补充上下文、审计与任务预算。</li>
     * </ol>
     */
    private boolean executePlannedToolCalls(List<PlannedToolCall> plannedCalls,
                                            AgentRun initialRun,
                                            String runId,
                                            String rootRunId,
                                            int depth,
                                            int stepIndex,
                                            PlannerDecision decision,
                                            ChatRequest request,
                                            List<ChatMessage> history,
                                            RetrievalResult effectiveRetrieval,
                                            List<AgentPlanItem> plan,
                                            String currentActionKey,
                                            Set<String> completedTaskKeys,
                                            List<Map<String, Object>> skippedTaskKeys,
                                            List<String> unresolvedTaskKeys,
                                            Map<String, Integer> toolCallsPerTask,
                                            Set<String> budgetExhaustedTaskKeys,
                                            List<AgentStep> steps,
                                            List<ToolCallTraceResponse> toolCalls,
                                            List<ReferenceChunkResponse> extraReferences,
                                            List<String> supplementalContexts,
                                            AgentRuntimeListener listener,
                                            AgentRunState.AgentRunStateBuilder checkpointBase,
                                            long accumulatedDurationMs,
                                            long loopStartMs,
                                            BatchLoopState state,
                                            AtomicBoolean cancelSignal) {
        List<PreparedToolCall> preparedCalls = new ArrayList<>(plannedCalls.size());
        Map<String, Integer> reservedCallsPerTask = new LinkedHashMap<>(toolCallsPerTask);
        int tentativeGuardBlocks = state.guardBlockCount;
        int tentativeApprovalBlocks = state.approvalBlockCount;

        // 1. 顺序准备阶段：逐一咨询闸门（审批交互与预算递增需要有序判定）并解析执行器
        int preparedIndex = 0;
        for (PlannedToolCall planned : plannedCalls) {
            ToolGateDecision gateDecision = consultToolGates(
                    initialRun.getRunId(), currentActionKey, planned.toolName(),
                    planned.arguments(), reservedCallsPerTask, tentativeGuardBlocks, listener);
            if (gateDecision.blocked()) {
                boolean budgetRelated = gateDecision.category() == ToolGateDecision.Category.BUDGET;
                preparedCalls.add(PreparedToolCall.blocked(planned, gateDecision, budgetRelated));
                if (budgetRelated) {
                    tentativeGuardBlocks++;
                    if (tentativeGuardBlocks >= maxGuardBlocksPerRun) {
                        break;
                    }
                } else {
                    tentativeApprovalBlocks++;
                    if (tentativeApprovalBlocks >= maxApprovalBlocksPerRun) {
                        break;
                    }
                }
                continue;
            }

            try {
                ToolExecutor executor = toolExecutorRegistry.getRequired(planned.toolName());
                // 确定性幂等键：同一 run、同一步、同一调用在恢复前后必须得到同一个值，
                // 否则恢复时无法用 agent_step.idempotency_key 判断该调用是否已完成。
                // 批次序号恒定参与：部分网关会给同一响应的多个调用复用同一个 callId。
                int callOrdinal = preparedIndex++;
                String callKey = (StringUtils.hasText(planned.callId()) ? planned.callId() : planned.toolName())
                        + "#" + callOrdinal;
                String idempotencyKey = boundedIdempotencyKey(initialRun.getRunId(), stepIndex, callKey);
                preparedCalls.add(PreparedToolCall.ready(planned, executor, idempotencyKey));
            } catch (Exception exception) {
                preparedIndex++;
                preparedCalls.add(PreparedToolCall.lookupFailed(planned, exception));
            }
            if (StringUtils.hasText(currentActionKey)) {
                reservedCallsPerTask.merge(currentActionKey, 1, Integer::sum);
            }
        }

        // 2. 运行阶段：为全部可执行调用发送 RUNNING 事件、落检查点，再并发执行
        List<PreparedToolCall> runnable = preparedCalls.stream()
                .filter(PreparedToolCall::isReady)
                .toList();
        if (!runnable.isEmpty()) {
            // 并行批次可能有多个在飞调用：全部写入 checkpoint，恢复时逐个落 INTERRUPTED，
            // 不能只记录第一个（否则其余调用在恢复后既无记录也不会被执行）。
            long batchStartedAt = System.currentTimeMillis();
            List<PendingToolCall> pendingCalls = new ArrayList<>(runnable.size());
            for (PreparedToolCall slot : runnable) {
                pendingCalls.add(new PendingToolCall(
                        slot.executor().getToolName(),
                        new LinkedHashMap<>(slot.planned().arguments()),
                        currentActionKey,
                        stepIndex,
                        slot.idempotencyKey(),
                        batchStartedAt,
                        slot.planned().callId()));
            }
            saveCheckpoint(checkpointBase, plan, currentActionKey, completedTaskKeys,
                    skippedTaskKeys, unresolvedTaskKeys, toolCallsPerTask, state.guardBlockCount,
                    state.approvalBlockCount, budgetExhaustedTaskKeys, state.answerMode, state.finalInstruction,
                    false, state.terminalStatus, stepIndex, state.llmCalls, state.inputTokens,
                    state.outputTokens, state.cachedTokens, state.reasoningTokens,
                    state.anyHardFailure, toolCalls, extraReferences,
                    supplementalContexts,
                    pendingCalls,
                    accumulatedDurationMs, loopStartMs);

            for (PreparedToolCall slot : runnable) {
                AgentStep runningStep = AgentStep.builder()
                        .runId(initialRun.getRunId())
                        .stepIndex(stepIndex)
                        .stepType("tool_call")
                        .toolName(slot.executor().getToolName())
                        .toolCallId(slot.planned().callId())
                        .arguments(withTaskKey(slot.planned().arguments(), currentActionKey))
                        .reason(decision.getReason())
                        .status("RUNNING")
                        .durationMs(0L)
                        .build();
                listener.onStepStarted(runningStep);
            }

            if (runnable.size() == 1) {
                runSinglePreparedCall(runnable.get(0), request, history, effectiveRetrieval, runId, rootRunId, depth, listener, cancelSignal);
            } else {
                runPreparedCallsInParallel(runnable, request, history, effectiveRetrieval, runId, rootRunId, depth, listener, cancelSignal);
            }
        }

        // 3. 提交阶段：严格按原序落库、推送事件、累计预算
        for (PreparedToolCall slot : preparedCalls) {
            Map<String, Object> normalizedArguments = slot.planned().arguments();
            if (slot.kind() == PreparedKind.BLOCKED) {
                boolean budgetRelated = slot.budgetRelated();
                if (budgetRelated) {
                    state.guardBlockCount++;
                    if (StringUtils.hasText(currentActionKey)) {
                        budgetExhaustedTaskKeys.add(currentActionKey);
                    }
                } else {
                    state.approvalBlockCount++;
                }
                AgentStep guardStep = AgentStep.builder()
                        .runId(initialRun.getRunId())
                        .stepIndex(stepIndex)
                        .stepType("guard")
                        .toolName(slot.planned().toolName())
                        .toolCallId(slot.planned().callId())
                        .arguments(withTaskKey(normalizedArguments, currentActionKey))
                        .reason(budgetRelated
                                ? "Tool call blocked by gate policy: per-task budget exceeded."
                                : "Tool call blocked by gate policy: approval not granted.")
                        .observationSummary(slot.gateDecision().reason())
                        .status("SKIPPED")
                        .durationMs(0L)
                        .build();
                steps.add(guardStep);
                agentRunStore.appendStep(guardStep);
                listener.onStepCompleted(guardStep);
                listener.onPlanUpdated(initialRun.getRunId(), plan, currentActionKey,
                        List.copyOf(completedTaskKeys), List.copyOf(skippedTaskKeys), List.copyOf(unresolvedTaskKeys));

                if (budgetRelated && state.guardBlockCount >= maxGuardBlocksPerRun) {
                    state.terminalStatus = "PARTIAL";
                    state.finalInstruction = "单任务工具调用已达上限，请基于已获得的信息给出尽可能完整的回答，"
                            + "并明确指出哪些子问题尚未解决。";
                    return true;
                }
                if (!budgetRelated && state.approvalBlockCount >= maxApprovalBlocksPerRun) {
                    state.terminalStatus = "PARTIAL";
                    state.finalInstruction = "本次运行中有工具调用未获得授权，请基于已获得的信息给出尽可能完整的回答，"
                            + "并明确说明哪些步骤因缺少授权而没有执行。";
                    return true;
                }
                continue;
            }

            if (slot.kind() == PreparedKind.LOOKUP_FAILED) {
                ToolFailureType failureType = classifyFailure(slot.lookupException());
                String observation = failureType.toObservation(
                        slot.planned().toolName(), rootMessage(slot.lookupException()), availableToolNames());
                appendFailedStep(initialRun, stepIndex, decision,
                        withTaskKey(normalizedArguments, currentActionKey),
                        slot.planned().toolName(), slot.planned().callId(),
                        slot.planned().toolName(), "unknown",
                        failureType, observation, 0L, listener, steps, toolCalls);
                if (StringUtils.hasText(currentActionKey)) {
                    toolCallsPerTask.merge(currentActionKey, 1, Integer::sum);
                }
                listener.onPlanUpdated(initialRun.getRunId(), plan, currentActionKey,
                        List.copyOf(completedTaskKeys), List.copyOf(skippedTaskKeys), List.copyOf(unresolvedTaskKeys));
                continue;
            }

            ToolExecutor executor = slot.executor();
            ExecutedToolOutcome outcome = slot.outcome();
            String status = "SUCCESS";
            String observationSummary;
            ToolCallTraceResponse toolTrace = null;
            long durationMs = outcome == null ? 0L : outcome.durationMs();

            if (outcome != null && outcome.error() == null) {
                ToolExecutionResult toolResult = outcome.result();
                observationSummary = summaryFrom(toolResult.getObservation(), toolResult.getSummary());
                if (toolResult.getTrace() != null) {
                    toolTrace = toolResult.getTrace();
                    toolCalls.add(toolTrace);
                    status = StringUtils.hasText(toolTrace.getStatus()) ? toolTrace.getStatus() : status;
                }
                if (toolResult.getReferences() != null && !toolResult.getReferences().isEmpty()) {
                    extraReferences.addAll(toolResult.getReferences());
                }
                if (StringUtils.hasText(toolResult.getSupplementalContext())) {
                    supplementalContexts.add(toolResult.getSupplementalContext().trim());
                    state.answerMode = "rag+tool";
                }
                if (toolResult.getChildUsage() != null) {
                    RunUsage childUsage = toolResult.getChildUsage();
                    state.llmCalls += childUsage.llmCalls();
                    state.inputTokens += childUsage.inputTokens();
                    state.outputTokens += childUsage.outputTokens();
                    state.cachedTokens += childUsage.cachedTokens();
                    state.reasoningTokens += childUsage.reasoningTokens();
                }
            } else {
                Exception exception = outcome != null ? outcome.error() : new IllegalStateException("Tool execution produced no result");
                ToolFailureType failureType = classifyFailure(exception);
                status = "FAILED";
                observationSummary = failureType.toObservation(
                        executor.getToolName(), rootMessage(exception), availableToolNames());
                state.anyHardFailure = true;
                toolTrace = ToolCallTraceResponse.builder()
                        .toolName(executor.getToolName())
                        .displayName(executor.getDisplayName())
                        .source(executor.getSource())
                        .status("FAILED")
                        .arguments(normalizedArguments)
                        .summary(observationSummary)
                        .failureType(failureType.name())
                        .durationMs(durationMs)
                        .build();
                toolCalls.add(toolTrace);
            }

            if (toolTrace != null) {
                listener.onToolResult(toolTrace);
            }

            AgentStep step = AgentStep.builder()
                    .runId(initialRun.getRunId())
                    .stepIndex(stepIndex)
                    .stepType("tool_call")
                    .toolName(executor.getToolName())
                    .toolCallId(slot.planned().callId())
                    .arguments(withTaskKey(normalizedArguments, currentActionKey))
                    .reason(decision.getReason())
                    .observationSummary(observationSummary)
                    .status(status)
                    .durationMs(durationMs)
                    .idempotencyKey(slot.idempotencyKey())
                    .build();
            steps.add(step);
            agentRunStore.appendStep(step);
            listener.onStepCompleted(step);
            listener.onPlanUpdated(initialRun.getRunId(), plan, currentActionKey,
                    List.copyOf(completedTaskKeys), List.copyOf(skippedTaskKeys), List.copyOf(unresolvedTaskKeys));
            if (auditService != null) {
                Map<String, Object> detail = new LinkedHashMap<>();
                detail.put("taskKey", currentActionKey == null ? "" : currentActionKey);
                detail.put("durationMs", step.getDurationMs());
                if (toolTrace != null && toolTrace.getFailureType() != null) {
                    detail.put("failureType", toolTrace.getFailureType());
                }
                auditService.record("tool.call", "tool", executor.getToolName(), status, detail);
            }
            if (StringUtils.hasText(currentActionKey)) {
                toolCallsPerTask.merge(currentActionKey, 1, Integer::sum);
            }
        }
        return false;
    }

    private void runSinglePreparedCall(PreparedToolCall slot,
                                       ChatRequest request,
                                       List<ChatMessage> history,
                                       RetrievalResult effectiveRetrieval,
                                       String runId,
                                       String rootRunId,
                                       int depth,
                                       AgentRuntimeListener listener,
                                       AtomicBoolean cancelSignal) {
        long startTime = System.currentTimeMillis();
        ToolExecutor executor = slot.executor();
        long timeoutMs = effectiveToolTimeoutMs(executor);
        try {
            ToolExecutionResult result = callWithTimeout(timeoutMs, "tool \"" + executor.getToolName() + "\" execution",
                    cancelSignal,
                    () -> executeWithTelemetry(executor, slot.planned().arguments(),
                            request, history, effectiveRetrieval, runId, rootRunId, depth, listener, cancelSignal));
            slot.setOutcome(ExecutedToolOutcome.success(result, System.currentTimeMillis() - startTime));
        } catch (Exception exception) {
            slot.setOutcome(ExecutedToolOutcome.failure(exception, System.currentTimeMillis() - startTime));
        }
    }

    private void runPreparedCallsInParallel(List<PreparedToolCall> runnable,
                                            ChatRequest request,
                                            List<ChatMessage> history,
                                            RetrievalResult effectiveRetrieval,
                                            String runId,
                                            String rootRunId,
                                            int depth,
                                            AgentRuntimeListener listener,
                                            AtomicBoolean cancelSignal) {
        Long ownerUserId = UserIdHolder.get();
        Map<String, String> parentMdc = MDC.getCopyOfContextMap();
        List<InFlightToolCall> inFlight = new ArrayList<>(runnable.size());

        for (PreparedToolCall slot : runnable) {
            ToolExecutor executor = slot.executor();
            long timeoutMs = effectiveToolTimeoutMs(executor);
            long startTime = System.currentTimeMillis();
            long deadlineEpochMs = startTime + timeoutMs;
            Future<ExecutedToolOutcome> future = timeoutExecutor.submit(() -> {
                UserIdHolder.set(ownerUserId);
                if (parentMdc != null) {
                    MDC.setContextMap(parentMdc);
                }
                try {
                    ToolExecutionResult result = executeWithTelemetry(executor, slot.planned().arguments(),
                            request, history, effectiveRetrieval, runId, rootRunId, depth, listener, cancelSignal);
                    return ExecutedToolOutcome.success(result, System.currentTimeMillis() - startTime);
                } catch (Exception exception) {
                    return ExecutedToolOutcome.failure(exception, System.currentTimeMillis() - startTime);
                } finally {
                    UserIdHolder.clear();
                    MDC.clear();
                }
            });
            inFlight.add(new InFlightToolCall(slot, future, startTime, timeoutMs, deadlineEpochMs));
        }

        for (InFlightToolCall item : inFlight) {
            // 分片等待：每 200ms 检查取消信号与总超时，用户停止不必等工具跑满超时
            while (item.slot().outcome() == null) {
                if (cancelSignal != null && cancelSignal.get()) {
                    item.future().cancel(true);
                    item.slot().setOutcome(ExecutedToolOutcome.failure(
                            new CancellationException("tool \"" + item.slot().executor().getToolName() + "\" cancelled by user"),
                            System.currentTimeMillis() - item.startTime()));
                    break;
                }
                long remainingMs = Math.max(1L, item.deadlineEpochMs() - System.currentTimeMillis());
                try {
                    item.slot().setOutcome(item.future().get(Math.min(remainingMs, 200L), TimeUnit.MILLISECONDS));
                } catch (TimeoutException ex) {
                    if (System.currentTimeMillis() >= item.deadlineEpochMs()) {
                        item.future().cancel(true);
                        Exception timeoutEx = new IllegalStateException(
                                "tool \"" + item.slot().executor().getToolName() + "\" execution timeout after " + item.timeoutMs() + "ms", ex);
                        item.slot().setOutcome(ExecutedToolOutcome.failure(timeoutEx, System.currentTimeMillis() - item.startTime()));
                    }
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                    Exception error = cause instanceof Exception exception ? exception : new IllegalStateException(cause);
                    item.slot().setOutcome(ExecutedToolOutcome.failure(error, System.currentTimeMillis() - item.startTime()));
                } catch (CancellationException ex) {
                    item.slot().setOutcome(ExecutedToolOutcome.failure(ex, System.currentTimeMillis() - item.startTime()));
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    for (InFlightToolCall remaining : inFlight) {
                        remaining.future().cancel(true);
                    }
                    item.slot().setOutcome(ExecutedToolOutcome.failure(
                            new IllegalStateException("tool \"" + item.slot().executor().getToolName() + "\" interrupted while waiting", ex),
                            System.currentTimeMillis() - item.startTime()));
                    break;
                }
            }
        }
    }

    private ToolExecutionResult executeWithTelemetry(ToolExecutor executor,
                                                     Map<String, Object> arguments,
                                                     ChatRequest request,
                                                     List<ChatMessage> history,
                                                     RetrievalResult effectiveRetrieval,
                                                     String runId,
                                                     String rootRunId,
                                                     int depth,
                                                     AgentRuntimeListener listener,
                                                     AtomicBoolean cancelSignal) {
        Supplier<ToolExecutionResult> action = () -> executor.execute(
                arguments,
                ToolContext.builder()
                        .request(request)
                        .history(history)
                        .retrievedChunks(effectiveRetrieval.getChunks())
                        .parentRunId(runId)
                        .rootRunId(rootRunId)
                        .depth(depth)
                        .runtimeListener(listener)
                        .cancelSignal(cancelSignal)
                        .build()
        );
        return telemetry == null
                ? action.get()
                : telemetry.traceTool(executor.getToolName(), executor.getSource(), action);
    }

    private long effectiveToolTimeoutMs(ToolExecutor executor) {
        return Math.max(toolTimeoutMs, executor == null ? 0L : executor.getExecutionTimeoutMs());
    }

    /** 判断是否为「本轮仅更新计划、无实际动作」的继续信号 */
    private boolean isContinueDecision(PlannerDecision decision) {
        return decision != null && "continue".equalsIgnoreCase(decision.getAction());
    }

    /** 一次 Planner 决策内待执行的工具调用（主调用与同响应的附加调用统一表示） */
    private record PlannedToolCall(String callId, String toolName, Map<String, Object> arguments) {
    }

    private enum PreparedKind {
        BLOCKED,
        LOOKUP_FAILED,
        READY
    }

    private static final class PreparedToolCall {
        private final PreparedKind kind;
        private final PlannedToolCall planned;
        private final ToolGateDecision gateDecision;
        private final boolean budgetRelated;
        private final Exception lookupException;
        private final ToolExecutor executor;
        private final String idempotencyKey;
        private ExecutedToolOutcome outcome;

        private PreparedToolCall(PreparedKind kind,
                                 PlannedToolCall planned,
                                 ToolGateDecision gateDecision,
                                 boolean budgetRelated,
                                 Exception lookupException,
                                 ToolExecutor executor,
                                 String idempotencyKey) {
            this.kind = kind;
            this.planned = planned;
            this.gateDecision = gateDecision;
            this.budgetRelated = budgetRelated;
            this.lookupException = lookupException;
            this.executor = executor;
            this.idempotencyKey = idempotencyKey;
        }

        static PreparedToolCall blocked(PlannedToolCall planned, ToolGateDecision decision, boolean budgetRelated) {
            return new PreparedToolCall(PreparedKind.BLOCKED, planned, decision, budgetRelated, null, null, null);
        }

        static PreparedToolCall lookupFailed(PlannedToolCall planned, Exception ex) {
            return new PreparedToolCall(PreparedKind.LOOKUP_FAILED, planned, null, false, ex, null, null);
        }

        static PreparedToolCall ready(PlannedToolCall planned, ToolExecutor executor, String idempotencyKey) {
            return new PreparedToolCall(PreparedKind.READY, planned, null, false, null, executor, idempotencyKey);
        }

        PreparedKind kind() {
            return kind;
        }

        PlannedToolCall planned() {
            return planned;
        }

        ToolGateDecision gateDecision() {
            return gateDecision;
        }

        boolean budgetRelated() {
            return budgetRelated;
        }

        Exception lookupException() {
            return lookupException;
        }

        ToolExecutor executor() {
            return executor;
        }

        String idempotencyKey() {
            return idempotencyKey;
        }

        boolean isReady() {
            return kind == PreparedKind.READY;
        }

        ExecutedToolOutcome outcome() {
            return outcome;
        }

        void setOutcome(ExecutedToolOutcome outcome) {
            this.outcome = outcome;
        }
    }

    private record ExecutedToolOutcome(ToolExecutionResult result, Exception error, long durationMs) {
        static ExecutedToolOutcome success(ToolExecutionResult result, long durationMs) {
            return new ExecutedToolOutcome(result, null, durationMs);
        }

        static ExecutedToolOutcome failure(Exception error, long durationMs) {
            return new ExecutedToolOutcome(null, error, durationMs);
        }
    }

    private record InFlightToolCall(PreparedToolCall slot,
                                    Future<ExecutedToolOutcome> future,
                                    long startTime,
                                    long timeoutMs,
                                    long deadlineEpochMs) {
    }

    private static final class BatchLoopState {
        int guardBlockCount;
        int approvalBlockCount;
        String answerMode;
        String terminalStatus;
        String finalInstruction;
        boolean anyHardFailure;
        int llmCalls;
        int inputTokens;
        int outputTokens;
        int cachedTokens;
        int reasoningTokens;

        BatchLoopState(int guardBlockCount,
                       int approvalBlockCount,
                       String answerMode,
                       String terminalStatus,
                       String finalInstruction,
                       boolean anyHardFailure,
                       int llmCalls,
                       int inputTokens,
                       int outputTokens,
                       int cachedTokens,
                       int reasoningTokens) {
            this.guardBlockCount = guardBlockCount;
            this.approvalBlockCount = approvalBlockCount;
            this.answerMode = answerMode;
            this.terminalStatus = terminalStatus;
            this.finalInstruction = finalInstruction;
            this.anyHardFailure = anyHardFailure;
            this.llmCalls = llmCalls;
            this.inputTokens = inputTokens;
            this.outputTokens = outputTokens;
            this.cachedTokens = cachedTokens;
            this.reasoningTokens = reasoningTokens;
        }
    }

    /**
     * 单次运行的附加选项。
     *
     * @param maxSteps    本 run 的步数上限；<=0 表示沿用全局 app.agent.max-steps（只会收紧，不会被放大）
     * @param parentRunId 父 run id（顶层为 null）
     * @param rootRunId   最顶层 run id；为 null 时由运行时用自身 runId 填充
     * @param depth       层级（顶层 0）；子代理执行器据此阻止无限递归
     */
    public record RunOptions(int maxSteps, String parentRunId, String rootRunId, int depth) {

        public static RunOptions topLevel() {
            return new RunOptions(0, null, null, 0);
        }
    }
}
