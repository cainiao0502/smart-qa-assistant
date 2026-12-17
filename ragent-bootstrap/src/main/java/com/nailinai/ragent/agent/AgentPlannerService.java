package com.nailinai.ragent.agent;

import com.nailinai.ragent.agent.dto.AgentPlanItem;
import com.nailinai.ragent.agent.dto.AgentStep;
import com.nailinai.ragent.agent.dto.PlannerCurrentAction;
import com.nailinai.ragent.agent.dto.PlannerDecision;
import com.nailinai.ragent.config.ContextBudgetProperties;
import com.nailinai.ragent.feature.FeatureFlagService;
import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.entity.ChatMessage;
import com.nailinai.ragent.entity.DocumentChunk;
import com.nailinai.ragent.framework.util.JsonUtils;
import com.nailinai.ragent.framework.util.TextTruncator;
import com.nailinai.ragent.framework.util.TokenEstimateUtils;
import com.nailinai.ragent.infra.chat.ChatClient;
import com.nailinai.ragent.infra.observability.GenAiTelemetry;
import com.nailinai.ragent.memory.UserMemoryService;
import com.nailinai.ragent.kb.KnowledgeBaseAccessService;
import com.nailinai.ragent.infra.chat.ChatResponse;
import com.nailinai.ragent.infra.chat.LlmRequest;
import com.nailinai.ragent.infra.chat.ToolCall;
import com.nailinai.ragent.infra.chat.ToolSpec;
import com.nailinai.ragent.skill.SkillRegistry;
import com.nailinai.ragent.user.context.UserIdHolder;
import com.nailinai.ragent.util.PromptBudget;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Agent 决策器（Planner）。
 *
 * <p><b>协议</b>：走 provider 原生 function calling，不再让模型输出 JSON 文本再由代码解析。
 * 控制流本身也纳入工具协议：
 * <ul>
 *   <li>{@link #TOOL_SUBMIT_PLAN}——提交/更新执行计划（对应过去的 {@code plan} 字段）</li>
 *   <li>{@link #TOOL_FINISH}——进入最终回答阶段（对应过去的 {@code finish} / {@code respond_with_gap}）</li>
 * </ul>
 * 业务动作则由 {@code ToolExecutorRegistry} 声明的工具承担（kb_* / MCP / Skill）。
 *
 * <p>返回类型仍为 {@link PlannerDecision}，因此调用方 {@code AgentRuntimeService} 的循环、
 * 计划稳定性校验与 planner_guard 逻辑无需改动。
 */
@Service
public class AgentPlannerService {

    private static final Logger log = LoggerFactory.getLogger(AgentPlannerService.class);

    /** 控制类工具：提交执行计划 */
    static final String TOOL_SUBMIT_PLAN = "submit_plan";
    /** 控制类工具：结束本轮并进入最终回答 */
    static final String TOOL_FINISH = "finish";

    /** planner 上下文里单条历史步骤 observation 的字符上限（工具层给全量，上下文层负责裁剪）；<=0 不裁剪 */
    private int stepObservationContextChars = 800;

    /**
     * planner 上下文里检索切片的最大条数；<=0 不限（跟随 {@code app.rag.top-k}）。
     *
     * <p>这是「条目级」上限，与 {@code app.rag.top-k}（回答链路的条数）刻意解耦：
     * planner 只需要够判断的信息，不需要看到全部切片。但两者必须一起调——
     * 调大 top-k 而不动这里，Planner 仍只看到前 N 条，调试时会误以为检索没生效（A2）。
     */
    private int maxRetrievalChunks = 4;

    /** planner 上下文取用的最近历史消息条数；<=0 不限 */
    private int maxHistoryMessages = 4;

    /** planner 提示词模板固定文字的 token 预留（分节标签等） */
    private static final int TEMPLATE_OVERHEAD_TOKENS = 300;

    /**
     * planner 单次决策的输出上限。
     *
     * <p>决策输出是一个工具调用/计划 JSON，几百 token 量级；2048 给 submit_plan
     * 的完整任务列表留足空间，同时防失控生成。请求带上该值后，预算公式里的
     * 输出预留才与供应商约束对齐（此前从未设置，上限是未知数）。
     */
    private static final int PLANNER_MAX_OUTPUT_TOKENS = 2048;

    private static final ToolSpec SUBMIT_PLAN_SPEC = ToolSpec.of(
            TOOL_SUBMIT_PLAN,
            "提交或更新本轮的执行计划。首次决策必须先调用本工具发布计划；计划确实需要变化时再次调用。",
            PlannerControlSchemas.submitPlanSchema()
    );

    private static final ToolSpec FINISH_SPEC = ToolSpec.of(
            TOOL_FINISH,
            "当已获得的信息足以回答用户问题时调用，表示结束工具调用阶段并进入最终回答。若信息不足、需要向用户说明缺口，则将 gap 设为 true。"
                    + "计划不必逐项执行：若某个计划任务的信息已被前面步骤的观察覆盖、或判断无需单独执行，"
                    + "请在 skippedTaskKeys 中声明该任务 key 与原因；已实际执行完成的任务可列入 completedTaskKeys。"
                    + "未声明且未执行的任务会被记录为「未解决」，请如实申报，不要虚报完成。",
            PlannerControlSchemas.finishSchema()
    );

    private final ChatClient chatClient;
    private final ToolExecutorRegistry toolExecutorRegistry;
    private final SkillRegistry skillRegistry;
    private KnowledgeBaseAccessService knowledgeBaseAccessService;

    /**
     * 上下文预算配置。
     *
     * <p>以 setter 注入并允许缺省：单元测试直接 new 时按「不裁剪」处理——
     * 与 {@code ChatServiceImpl#setApprovalRegistry} 同一约定。
     */
    private ContextBudgetProperties contextBudget;

    /** 可观测性门面：单测直接 new 时为 null，埋点退化为直通 */
    private GenAiTelemetry telemetry;
    /** 长期记忆注入（可选） */
    private UserMemoryService userMemoryService;
    private FeatureFlagService featureFlagService;

    public AgentPlannerService(ChatClient chatClient,
                               ToolExecutorRegistry toolExecutorRegistry,
                               SkillRegistry skillRegistry) {
        this.chatClient = chatClient;
        this.toolExecutorRegistry = toolExecutorRegistry;
        this.skillRegistry = skillRegistry;
    }

    @Autowired
    public void setKnowledgeBaseAccessService(KnowledgeBaseAccessService knowledgeBaseAccessService) {
        this.knowledgeBaseAccessService = knowledgeBaseAccessService;
    }

    @Autowired(required = false)
    public void setContextBudget(ContextBudgetProperties contextBudget) {
        this.contextBudget = contextBudget;
    }

    @Autowired(required = false)
    public void setTelemetry(GenAiTelemetry telemetry) {
        this.telemetry = telemetry;
    }

    @Autowired(required = false)
    public void setUserMemoryService(UserMemoryService userMemoryService) {
        this.userMemoryService = userMemoryService;
    }

    @Autowired(required = false)
    public void setFeatureFlagService(FeatureFlagService featureFlagService) {
        this.featureFlagService = featureFlagService;
    }

    /**
     * Planner 上下文视图的三个口径（A2）：此前硬编码 800 字 / 4 条历史 / 4 个切片，
     * 与 compaction 的 trigger-chars（总量口径）各管一段互不感知，调 top-k 时尤易迷惑。
     * 以 setter 注入并允许缺省：单元测试直接 new 时按类内默认值工作。
     */
    @Autowired(required = false)
    public void setPlannerViewLimits(
            @Value("${app.agent.planner.step-observation-chars:800}") int stepObservationChars,
            @Value("${app.agent.planner.retrieval-chunks:4}") int retrievalChunks,
            @Value("${app.agent.planner.history-messages:4}") int historyMessages) {
        this.stepObservationContextChars = stepObservationChars;
        this.maxRetrievalChunks = retrievalChunks;
        this.maxHistoryMessages = historyMessages;
    }

    public PlannerDecision decide(ChatRequest request,
                                  List<ChatMessage> history,
                                  List<DocumentChunk> retrievedChunks,
                                  List<AgentStep> priorSteps) {
        boolean canReadDocumentContent = canReadDocumentContent(request);
        String systemPrompt = buildSystemPrompt(canReadDocumentContent);
        // 工具声明也要占窗口：schema 多了以后能占几千 token，漏算会让「预算够用」的判断失真
        List<ToolSpec> toolSpecs = buildToolSpecs(request, canReadDocumentContent);
        List<Map<String, Object>> messages = buildPlannerMessages(
                request, history, retrievedChunks, priorSteps, systemPrompt, toolSpecs);

        // planner 输出只是一个工具调用决策，2048 足够容纳 submit_plan 的完整 JSON；
        // 上限同时是失控止损闸——并让 isTruncatedWithToolCalls 的截断防护真正可能触发
        LlmRequest llmRequest = LlmRequest.withTools(messages, toolSpecs, PLANNER_MAX_OUTPUT_TOKENS);
        ChatResponse response = telemetry == null
                ? chatClient.chat(llmRequest)
                : telemetry.traceChat(chatClient.name(), chatClient.model(), llmRequest,
                        () -> chatClient.chat(llmRequest));
        logEstimateDeviation(messages, toolSpecs, response);
        PlannerDecision decision = toDecision(response, priorSteps);
        if (decision != null) {
            // 用量随决策一起回传：主循环据此累计「本轮循环花了多少 token」
            decision.setUsage(response.usage());
        }
        return decision;
    }

    /**
     * 记录「估算输入 token」与「供应商返回的真实 input token」的偏差。
     *
     * <p>本项目没有真实 tokenizer，预算靠 {@link TokenEstimateUtils} 估算，而
     * {@code app.context-budget.safety-ratio} 就是为估算误差留的余量——这个值到底该配多少
     * 不该靠猜。供应商的 usage 是 ground truth，把偏差打出来跑几轮即可按真实分布校准。
     *
     * <p>估算口径与实际口径都包含 system prompt、全量多轮 messages 与工具 schema；供应商的
     * inputTokens 含缓存命中部分（缓存同样占窗口），正是需要比较的对象。
     *
     * <p>只在与估算偏离较大时打 INFO：正常偏差不打日志，避免每次决策刷一行噪声。
     */
    private void logEstimateDeviation(List<Map<String, Object>> messages,
                                      List<ToolSpec> toolSpecs,
                                      ChatResponse response) {
        if (response == null || response.usage() == null || response.usage().inputTokens() <= 0) {
            return;
        }
        int estimated = estimateMessagesTokens(messages) + toolSchemaTokens(toolSpecs);
        if (estimated <= 0) {
            return;
        }
        int actual = response.usage().inputTokens();
        double ratio = (double) estimated / actual;
        if (ratio < 0.8 || ratio > 1.5) {
            log.info("Prompt token estimate deviates from provider usage: estimated={}, actual={}, ratio={} "
                            + "— recalibrate app.context-budget.safety-ratio if this recurs",
                    estimated, actual, String.format(Locale.ROOT, "%.2f", ratio));
        }
    }

    // ------------------------------------------------------------------
    // 工具声明
    // ------------------------------------------------------------------

    private List<ToolSpec> buildToolSpecs(ChatRequest request, boolean canReadDocumentContent) {
        List<ToolSpec> specs = new ArrayList<>();
        specs.add(SUBMIT_PLAN_SPEC);
        specs.add(FINISH_SPEC);

        List<ToolSpec> businessTools = toolExecutorRegistry.listToolSpecs();
        if (request.resolvedKbIds().isEmpty()) {
            // 通用助手模式：直接把知识库工具从声明中摘掉，
            // 比过去「在 prompt 里叮嘱模型不要用」要靠得住。
            businessTools = businessTools.stream()
                    .filter(spec -> !isKnowledgeTool(spec.name()))
                    .toList();
        } else if (!canReadDocumentContent) {
            businessTools = businessTools.stream()
                    .filter(spec -> !isDocumentContentTool(spec.name()))
                    .toList();
        }
        specs.addAll(businessTools);
        return List.copyOf(specs);
    }

    private boolean canReadDocumentContent(ChatRequest request) {
        List<Long> kbIds = request.resolvedKbIds();
        if (kbIds.isEmpty() || knowledgeBaseAccessService == null) {
            return false;
        }
        Long userId = UserIdHolder.get();
        return kbIds.stream().allMatch(kbId ->
                knowledgeBaseAccessService.canReadDocumentContent(kbId, userId));
    }

    private boolean isDocumentContentTool(String toolName) {
        return "kb_catalog".equals(toolName)
                || "document_detail".equals(toolName)
                || "table_query".equals(toolName);
    }

    private boolean isKnowledgeTool(String toolName) {
        return "kb_lookup".equals(toolName)
                || "kb_catalog".equals(toolName)
                || "document_detail".equals(toolName)
                || "table_query".equals(toolName);
    }

    // ------------------------------------------------------------------
    // 响应 → 决策
    // ------------------------------------------------------------------

    private PlannerDecision toDecision(ChatResponse response, List<AgentStep> priorSteps) {
        List<AgentPlanItem> existingPlan = extractLatestPlan(priorSteps);

        // 输出被 max_tokens 截断时，工具调用的 arguments 是残缺 JSON，绝不可执行。
        // 参照 pi 的 failToolCallsFromTruncatedMessage：直接拦截，要求模型重新发起。
        if (isTruncatedWithToolCalls(response)) {
            return terminalDecision(
                    existingPlan,
                    "上一次工具调用因输出长度限制被截断，参数不完整。请缩小参数规模后重新发起该调用。",
                    "Tool call was truncated by max_tokens; arguments may be incomplete.",
                    true
            );
        }

        Set<String> completedTaskKeys = extractCompletedTaskKeys(priorSteps);

        List<AgentPlanItem> plan = existingPlan;
        String planReason = null;
        boolean planSubmitted = false;
        List<ToolCall> businessCalls = new ArrayList<>();

        for (ToolCall call : response.toolCalls()) {
            if (TOOL_SUBMIT_PLAN.equals(call.name())) {
                planSubmitted = true;
                List<AgentPlanItem> submitted = parsePlanTasks(call.arguments());
                if (!submitted.isEmpty()) {
                    plan = stabilizePlan(submitted, existingPlan);
                }
                String reason = asText(call.arguments().get("reason"));
                if (StringUtils.hasText(reason)) {
                    planReason = reason;
                }
                continue;
            }
            businessCalls.add(call);
        }

        // 本轮动作：finish 优先于业务工具
        ToolCall actionCall = businessCalls.stream()
                .filter(call -> TOOL_FINISH.equals(call.name()))
                .findFirst()
                .orElse(businessCalls.isEmpty() ? null : businessCalls.get(0));

        // 同响应的其余业务调用：模型常在一轮里发起多个相互独立的调用（原生并行工具调用协议），
        // 运行时会按序执行它们并全部回灌观察。主调用是 finish 时其余调用直接丢弃——
        // finish 表示模型认为信息已足够，不应再执行新工具。
        List<ToolCall> additionalCalls = List.of();
        if (actionCall != null && !TOOL_FINISH.equals(actionCall.name()) && businessCalls.size() > 1) {
            additionalCalls = businessCalls.stream()
                    .filter(call -> call != actionCall)
                    .toList();
        }

        if (actionCall == null) {
            // 只提交了计划、且没有文本输出 → 本轮「无动作」，应进入下一轮而不是收尾。
            //
            // 这是模型常见的行为：把「提交计划」与「选择工具」分成两次调用。
            // 若在此判为 finish，会立刻被 planner_guard 拦截，重试后整轮放弃，
            // 用户最终拿到「信息不足」的空回答——即使工具完全可用。
            if (planSubmitted && !response.hasContent()) {
                return continueDecision(plan);
            }
            // 模型直接给出文本作答 → 收尾
            return terminalDecision(
                    plan,
                    response.hasContent() ? response.content() : null,
                    planReason != null ? planReason : "Planner produced no further action.",
                    false
            );
        }

        if (TOOL_FINISH.equals(actionCall.name())) {
            Map<String, Object> arguments = actionCall.arguments();
            boolean gap = Boolean.TRUE.equals(arguments.get("gap"));
            String instruction = asText(arguments.get("response"));
            String reason = asText(arguments.get("reason"));

            PlannerDecision decision = terminalDecision(
                    plan,
                    instruction,
                    StringUtils.hasText(reason) ? reason : "Planner decided to finish.",
                    gap
            );
            String taskKey = asText(arguments.get("taskKey"));
            if (StringUtils.hasText(taskKey)) {
                decision.getCurrentAction().setTaskKey(taskKey);
            }
            // 计划完成度的显式声明：跳过本身是正当的（信息可能已被前面步骤覆盖），
            // 但必须留痕，否则轨迹上无法区分「有意跳过」与「漏做」。
            decision.setCompletedTaskKeys(parseStringList(arguments.get("completedTaskKeys")));
            decision.setSkippedTaskKeys(parseSkipList(arguments.get("skippedTaskKeys")));
            return decision;
        }

        return toolCallDecision(actionCall, additionalCalls, plan, completedTaskKeys);
    }

    /**
     * 构造「本轮无动作、继续下一步」的决策。
     *
     * <p>用于模型单独提交计划、尚未选择工具的情况：此时既没有工具可执行，
     * 也不该结束循环，只能让运行时进入下一轮。
     */
    private PlannerDecision continueDecision(List<AgentPlanItem> plan) {
        PlannerDecision decision = new PlannerDecision();
        decision.setPlan(plan == null ? List.of() : List.copyOf(plan));

        PlannerCurrentAction action = new PlannerCurrentAction();
        action.setAction("continue");
        action.setReason("A plan was submitted without an action tool; continuing to the next step.");
        decision.setCurrentAction(action);
        return decision;
    }

    private PlannerDecision terminalDecision(List<AgentPlanItem> plan,
                                             String instruction,
                                             String reason,
                                             boolean gap) {
        PlannerDecision decision = new PlannerDecision();
        decision.setPlan(plan == null ? List.of() : List.copyOf(plan));

        PlannerCurrentAction action = new PlannerCurrentAction();
        action.setAction(gap ? "respond_with_gap" : "finish");
        action.setTaskKey(resolveTerminalTaskKey(plan));
        action.setResponse(instruction);
        action.setReason(reason);
        decision.setCurrentAction(action);
        return decision;
    }

    private PlannerDecision toolCallDecision(ToolCall call,
                                             List<ToolCall> additionalCalls,
                                             List<AgentPlanItem> plan,
                                             Set<String> completedTaskKeys) {
        PlannerDecision decision = new PlannerDecision();
        decision.setPlan(plan == null ? List.of() : List.copyOf(plan));

        PlannerCurrentAction action = new PlannerCurrentAction();
        action.setAction("tool_call");
        action.setCallId(call.id());
        action.setTool(call.name());
        action.setArguments(new LinkedHashMap<>(call.arguments()));
        action.setTaskKey(resolveCurrentTaskKey(plan, completedTaskKeys));
        action.setReason(buildToolCallReason(call, additionalCalls));
        decision.setAdditionalToolCalls(additionalCalls == null ? List.of() : List.copyOf(additionalCalls));
        decision.setCurrentAction(action);
        return decision;
    }

    /**
     * 拼接本轮工具调用的说明文字。
     *
     * <p>同一响应中的多个业务工具调用会按序全部执行（见 {@code additionalToolCalls}），
     * 说明文字告知模型这一事实，让它敢于在下一轮继续发起并行调用，而不是误以为
     * 只有第一个调用生效。</p>
     */
    private String buildToolCallReason(ToolCall call, List<ToolCall> additionalCalls) {
        StringBuilder reason = new StringBuilder("Planner selected tool " + call.name() + ".");
        if (additionalCalls != null && !additionalCalls.isEmpty()) {
            reason.append(" ")
                    .append(additionalCalls.size())
                    .append(" additional tool call(s) from the same response will be executed right after this one: ")
                    .append(additionalCalls.stream().map(ToolCall::name).collect(Collectors.joining(", ")))
                    .append(".");
        }
        return reason.toString();
    }

    /**
     * 判断本轮响应是否为「被 max_tokens 截断且含工具调用」。
     *
     * <p>截断时 {@code arguments} 是残缺 JSON，解析会降级为空参数——若照常执行，
     * 工具会收到错误参数并抛出难以定位的异常，因此必须拦在决策阶段。
     */
    private boolean isTruncatedWithToolCalls(ChatResponse response) {
        return "length".equalsIgnoreCase(response.finishReason()) && response.hasToolCalls();
    }

    private List<AgentPlanItem> parsePlanTasks(Map<String, Object> arguments) {
        Object rawTasks = arguments == null ? null : arguments.get("tasks");
        if (!(rawTasks instanceof List<?> list) || list.isEmpty()) {
            return List.of();
        }
        List<AgentPlanItem> tasks = new ArrayList<>();
        for (Object rawItem : list) {
            if (!(rawItem instanceof Map<?, ?> map)) {
                continue;
            }
            Object titleValue = map.get("title");
            if (!(titleValue instanceof String title) || !StringUtils.hasText(title)) {
                continue;
            }
            Object keyValue = map.get("key");
            Object descriptionValue = map.get("description");

            AgentPlanItem item = new AgentPlanItem();
            item.setKey(keyValue instanceof String key && StringUtils.hasText(key)
                    ? key.trim()
                    : "task_" + (tasks.size() + 1));
            item.setTitle(title.trim());
            item.setDescription(descriptionValue instanceof String description ? description.trim() : "");
            tasks.add(item);
        }
        return List.copyOf(tasks);
    }

    // ------------------------------------------------------------------
    // prompt 组装
    // ------------------------------------------------------------------

    private String buildSystemPrompt(boolean canReadDocumentContent) {
        String documentToolInstructions = canReadDocumentContent
                ? """
                    - Use kb_catalog when the user asks what documents exist in the knowledge base, whether the knowledge base is empty, or when you need an inventory before choosing a document.
                    - Use document_detail after kb_catalog when you need to inspect one specific document more deeply.
                    - Use table_query when the knowledge base contains Excel (.xlsx/.xls) or CSV/TSV files and the user asks to inspect columns, filter rows, rank/sort records, or calculate sums/averages/counts.
                    - For questions like "这个知识库能帮我解决哪些典型问题", "这个库主要覆盖什么内容", or "这个知识库能做什么", do not answer from filenames alone. Inspect 1 to 3 representative documents with document_detail before finishing.
                    """
                : "- Do not use kb_catalog, document_detail, or table_query. Use kb_lookup for the selected knowledge base and answer from permitted retrieval results.\n";
        String base = """
                You are the planner of a lightweight tool-use agent.
                Decide the single next action for this turn.

                Workflow:
                - On the first decision, call %s to publish a plan with 2 to 5 tasks, AND call your first action tool in the SAME turn (parallel tool calls are supported and expected).
                - Never call %s on its own: a turn that only submits a plan makes no progress.
                - Then call action tools (a knowledge tool, an MCP tool, or %s). You may issue SEVERAL INDEPENDENT action tools in the SAME turn — they will all be executed in parallel and their observations returned together in order. When a call depends on the result of a previous one, issue it alone and wait for its observation.
                - Call %s again only when the plan genuinely needs to change.

                Planning rules:
                - Every task must have a stable key like "task_1", "task_2".
                - Include the final answer as the last task in the plan.
                - Keep existing task keys and ordering stable; only append new tasks when truly necessary, and never silently drop earlier tasks.
                - currentTaskKey must point to one task in the plan.
                - Do not call %s while there are unfinished non-final tasks in the plan.
                - When calling %s, taskKey must be the final answer task.
                - Prefer %s only when the retrieved knowledge and previous tool observations are enough for every required task.
                %s
                - Use kb_lookup when the current retrieved context is too broad or still insufficient.
                - Use an MCP tool only when the user clearly needs external system data or that tool's capability.
                - If a tool just failed or gave weak results, either try one different tool or call %s with gap=true.
                - Avoid repeating the exact same tool call unless there is a clear reason.
                - For latest/current/recent questions, rely on the date given in the context instead of guessing an older year.
                """.formatted(
                TOOL_SUBMIT_PLAN,
                TOOL_SUBMIT_PLAN,
                TOOL_FINISH,
                TOOL_SUBMIT_PLAN,
                TOOL_FINISH,
                TOOL_FINISH,
                TOOL_FINISH,
                documentToolInstructions,
                TOOL_FINISH
        );
        String memories = userMemoryService == null ? "" : userMemoryService.promptMemories();
        return memories.isBlank()
                ? base
                : base + "\n\n<user_memory>\n" + memories + "\n</user_memory>";
    }

    private List<Map<String, Object>> buildPlannerMessages(ChatRequest request,
                                                             List<ChatMessage> history,
                                                             List<DocumentChunk> chunks,
                                                             List<AgentStep> priorSteps,
                                                             String systemPrompt,
                                                             List<ToolSpec> toolSpecs) {
        String initialUserContent = buildStableInitialContext(
                request, history, chunks, systemPrompt, toolSpecs);

        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", systemPrompt));
        messages.add(Map.of("role", "user", "content", initialUserContent));

        if (priorSteps == null || priorSteps.isEmpty()) {
            return List.copyOf(messages);
        }

        List<List<Map<String, Object>>> replayTurns = buildReplayTurns(priorSteps);
        String tailStateContent = buildTailStateMessage(priorSteps, replayTurns);

        int fixedTokens = TokenEstimateUtils.estimate(systemPrompt)
                + TokenEstimateUtils.estimate(initialUserContent)
                + TokenEstimateUtils.estimate(tailStateContent)
                + toolSchemaTokens(toolSpecs);
        List<List<Map<String, Object>>> fittedTurns = trimReplayTurnsToBudget(replayTurns, fixedTokens);

        for (List<Map<String, Object>> turn : fittedTurns) {
            messages.addAll(turn);
        }

        // 若尾条恰好也是回放阶段的用户类消息（如最新一条 steering/compaction），合并到同一 user 消息，
        // 同时保持 M1（初始稳定上下文）绝不被改写以最大化前缀缓存命中率。
        if (messages.size() > 2) {
            Map<String, Object> lastMsg = messages.get(messages.size() - 1);
            if ("user".equals(lastMsg.get("role"))) {
                Map<String, Object> merged = new LinkedHashMap<>(lastMsg);
                merged.put("content", String.valueOf(lastMsg.get("content")) + "\n\n" + tailStateContent);
                messages.set(messages.size() - 1, Map.copyOf(merged));
                return List.copyOf(messages);
            }
        }

        messages.add(Map.of("role", "user", "content", tailStateContent));
        return List.copyOf(messages);
    }

    /**
     * 构造跨轮次完全不变的初始用户上下文（Message 1）。
     *
     * <p>只包含本轮固定的背景信息（模式提示、日期、历史对话、问题、初检切片、技能目录）；
     * 可变的计划状态与步骤观察全部移至其后的原生多轮 {@code assistant/tool} 消息与末尾状态消息，
     * 从而确保 {@code [system, user(initial)] + tools} 在多轮迭代中字节级一致，最大化 provider 前缀缓存命中率。
     */
    private String buildStableInitialContext(ChatRequest request,
                                             List<ChatMessage> history,
                                             List<DocumentChunk> chunks,
                                             String systemPrompt,
                                             List<ToolSpec> toolSpecs) {
        List<ChatMessage> safeHistory = history == null ? List.of() : history;
        int historyLimit = maxHistoryMessages > 0 ? maxHistoryMessages : safeHistory.size();
        String historyText = safeHistory.stream()
                .skip(Math.max(0, safeHistory.size() - historyLimit))
                .map(message -> message.getRole() + ": " + message.getContent())
                .collect(Collectors.joining("\n"));

        // 一片一个段落：超限时丢的是整片引用，而不是把某个切片从中间切断
        List<DocumentChunk> safeChunks = chunks == null ? List.of() : chunks;
        int chunkLimit = maxRetrievalChunks > 0 ? maxRetrievalChunks : safeChunks.size();
        List<String> chunkBlocks = safeChunks.stream()
                .limit(chunkLimit)
                .map(chunk -> {
                    String source = chunk.getDocumentName() == null ? "unknown" : chunk.getDocumentName();
                    return "[%s#%s] %s".formatted(source, chunk.getChunkIndex(), chunk.getChunkText());
                })
                .toList();

        // 渐进式披露第一层：只注入技能目录（名称+描述），正文由模型按需调 load_skill 加载。
        String skillContext = "";
        if (featureFlagService == null || featureFlagService.get().skillsEnabled()) {
            skillContext = skillRegistry.renderSkillCatalog(request.getSkillNames());
            if (!StringUtils.hasText(skillContext)) {
                skillContext = skillRegistry.renderFullSkillCatalog();
            }
        }
        String modeHint = request.resolvedKbIds().isEmpty()
                ? "- General assistant mode: no knowledge base is selected, so knowledge-base tools are not available. For direct coding/writing/planning requests, prefer calling " + TOOL_FINISH + " right away instead of inventing prerequisite tasks.\n"
                : "";
        String todayDate = LocalDate.now().toString();

        // 只有「证据类」内容进预算集合；system prompt、提问与工具表计入 reservedInputTokens。
        List<PromptBudget.Section> sections = new ArrayList<>();
        if (StringUtils.hasText(historyText)) {
            sections.add(PromptBudget.Section.of("history", PromptBudget.P_HISTORY, historyText));
        }
        for (String block : chunkBlocks) {
            sections.add(PromptBudget.Section.of("retrieval", PromptBudget.P_RETRIEVAL, block));
        }
        if (StringUtils.hasText(skillContext)) {
            sections.add(PromptBudget.Section.of("skill", PromptBudget.P_SKILL, skillContext));
        }

        PromptBudget.Result budget = applyContextBudget(
                systemPrompt,
                toolSpecs,
                List.of(modeHint, todayDate, blankAs(request.getQuestion(), "")),
                sections);
        String budgetedHistory = budget.groupText("history");
        String budgetedContext = budget.groupText("retrieval");
        String budgetedSkills = budget.groupText("skill");

        return """
                %sToday is %s.

                Conversation history:
                %s

                User question:
                %s

                Current retrieved context:
                %s

                Selected skills:
                %s""".formatted(
                modeHint,
                todayDate,
                budgetedHistory.isBlank() ? "(empty)" : budgetedHistory,
                blankAs(request.getQuestion(), ""),
                budgetedContext.isBlank() ? "(empty)" : budgetedContext,
                budgetedSkills.isBlank() ? "(none)" : budgetedSkills
        );
    }

    /**
     * 把历史运行步骤映射为 OpenAI 原生多轮消息块（按 turn 为原子单元）：
     * <ul>
     *   <li>同 {@code stepIndex} 的 {@code tool_call/guard} 步骤合并为一条 {@code assistant(tool_calls)}
     *       + 顺序匹配的 N 条 {@code tool(tool_call_id, content)} 消息；</li>
     *   <li>{@code compaction/steering} 转为语义清晰的 {@code user} 消息；</li>
     *   <li>{@code plan} 步骤不在中间回放，统一在末尾状态消息展示最新计划。</li>
     * </ul>
     */
    private List<List<Map<String, Object>>> buildReplayTurns(List<AgentStep> priorSteps) {
        List<List<Map<String, Object>>> turns = new ArrayList<>();
        int groupSequence = 0;
        int index = 0;
        while (index < priorSteps.size()) {
            AgentStep step = priorSteps.get(index);
            if (step == null || "plan".equalsIgnoreCase(step.getStepType())) {
                index++;
                continue;
            }
            String stepType = step.getStepType();
            if ("compaction".equalsIgnoreCase(stepType)) {
                turns.add(List.of(Map.of(
                        "role", "user",
                        "content", "[Compacted summary of earlier steps]\n" + blankAs(step.getObservationSummary(), "-")
                )));
                index++;
                continue;
            }
            if ("steering".equalsIgnoreCase(stepType)) {
                turns.add(List.of(Map.of(
                        "role", "user",
                        "content", "[User steering]\n" + blankAs(step.getObservationSummary(), "-")
                )));
                index++;
                continue;
            }
            if (("tool_call".equalsIgnoreCase(stepType) || "guard".equalsIgnoreCase(stepType))
                    && StringUtils.hasText(step.getToolName())) {
                List<AgentStep> group = new ArrayList<>();
                group.add(step);
                Integer groupStepIndex = step.getStepIndex();
                index++;
                while (index < priorSteps.size() && groupStepIndex != null) {
                    AgentStep next = priorSteps.get(index);
                    if (next == null
                            || !groupStepIndex.equals(next.getStepIndex())
                            || !("tool_call".equalsIgnoreCase(next.getStepType()) || "guard".equalsIgnoreCase(next.getStepType()))
                            || !StringUtils.hasText(next.getToolName())) {
                        break;
                    }
                    group.add(next);
                    index++;
                }

                List<Map<String, Object>> assistantToolCalls = new ArrayList<>(group.size());
                List<Map<String, Object>> toolMessages = new ArrayList<>(group.size());
                for (int pos = 0; pos < group.size(); pos++) {
                    AgentStep item = group.get(pos);
                    String callId = StringUtils.hasText(item.getToolCallId())
                            ? item.getToolCallId().trim()
                            : "call_step_" + (groupStepIndex == null ? 0 : groupStepIndex)
                                    + "_" + groupSequence + "_" + pos;

                    Map<String, Object> functionNode = new LinkedHashMap<>();
                    functionNode.put("name", item.getToolName());
                    functionNode.put("arguments", serializeToolArguments(item.getArguments()));

                    Map<String, Object> callEntry = new LinkedHashMap<>();
                    callEntry.put("id", callId);
                    callEntry.put("type", "function");
                    callEntry.put("function", Map.copyOf(functionNode));
                    assistantToolCalls.add(Map.copyOf(callEntry));

                    Map<String, Object> toolMsg = new LinkedHashMap<>();
                    toolMsg.put("role", "tool");
                    toolMsg.put("tool_call_id", callId);
                    toolMsg.put("content", formatToolObservation(item));
                    toolMessages.add(toolMsg);
                }

                Map<String, Object> assistantMsg = new LinkedHashMap<>();
                assistantMsg.put("role", "assistant");
                assistantMsg.put("content", null);
                assistantMsg.put("tool_calls", List.copyOf(assistantToolCalls));

                List<Map<String, Object>> turnMessages = new ArrayList<>(1 + toolMessages.size());
                turnMessages.add(assistantMsg);
                turnMessages.addAll(toolMessages);
                turns.add(turnMessages);
                groupSequence++;
                continue;
            }

            turns.add(List.of(Map.of(
                    "role", "user",
                    "content", "[Recorded step] type=%s | tool=%s | status=%s | observation=%s".formatted(
                            blankAs(stepType, "-"),
                            blankAs(step.getToolName(), "-"),
                            blankAs(step.getStatus(), "-"),
                            blankAs(truncateForContext(step.getObservationSummary()), "-"))
            )));
            index++;
        }
        return turns;
    }

    private String buildTailStateMessage(List<AgentStep> priorSteps,
                                         List<List<Map<String, Object>>> replayTurns) {
        List<AgentPlanItem> latestPlan = extractLatestPlan(priorSteps);
        Set<String> completedTaskKeys = extractCompletedTaskKeys(priorSteps);

        String latestPlanText = latestPlan.isEmpty()
                ? "(empty)"
                : latestPlan.stream()
                .map(task -> "- %s | %s | %s".formatted(
                        blankAs(task.getKey(), "-"),
                        blankAs(task.getTitle(), "-"),
                        blankAs(task.getDescription(), "-")
                ))
                .collect(Collectors.joining("\n"));
        String completedTaskText = completedTaskKeys.isEmpty()
                ? "(none)"
                : String.join(", ", completedTaskKeys);

        StringBuilder tail = new StringBuilder();
        tail.append("Current runtime state:\n");
        tail.append("Existing plan:\n").append(latestPlanText).append("\n\n");
        tail.append("Completed task keys:\n").append(completedTaskText);
        if (replayTurns.isEmpty() && !latestPlan.isEmpty()) {
            tail.append("\n\nThe plan has been updated without executing an action tool yet; invoke the next action tool or finish as appropriate.");
        }
        return tail.toString();
    }

    private List<List<Map<String, Object>>> trimReplayTurnsToBudget(List<List<Map<String, Object>>> replayTurns,
                                                                      int fixedTokens) {
        if (replayTurns.isEmpty() || contextBudget == null || !contextBudget.isEnabled()) {
            return replayTurns;
        }
        int totalBudget = contextBudget.policy(fixedTokens + TEMPLATE_OVERHEAD_TOKENS).budgetTokens();
        if (totalBudget <= 0) {
            return List.of(List.of(Map.of(
                    "role", "user",
                    "content", "[Omitted %d earlier turn(s) due to context budget]".formatted(replayTurns.size())
            )));
        }

        int usedTokens = 0;
        int startIndex = replayTurns.size();
        for (int idx = replayTurns.size() - 1; idx >= 0; idx--) {
            int turnTokens = estimateTurnTokens(replayTurns.get(idx));
            if (startIndex < replayTurns.size() && usedTokens + turnTokens > totalBudget) {
                break;
            }
            usedTokens += turnTokens;
            startIndex = idx;
            if (usedTokens >= totalBudget) {
                break;
            }
        }

        List<List<Map<String, Object>>> kept = new ArrayList<>();
        if (startIndex > 0) {
            kept.add(List.of(Map.of(
                    "role", "user",
                    "content", "[Omitted %d earlier turn(s) due to context budget]".formatted(startIndex)
            )));
            log.warn("Planner replay turns trimmed by context budget: omittedTurns={}, keptTurns={}, budgetTokens={}",
                    startIndex, replayTurns.size() - startIndex, totalBudget);
        }
        for (int idx = startIndex; idx < replayTurns.size(); idx++) {
            kept.add(replayTurns.get(idx));
        }
        return kept;
    }

    private String serializeToolArguments(Map<String, Object> arguments) {
        if (arguments == null || arguments.isEmpty()) {
            return "{}";
        }
        Map<String, Object> filtered = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : arguments.entrySet()) {
            if (!"taskKey".equals(entry.getKey())) {
                filtered.put(entry.getKey(), entry.getValue());
            }
        }
        return JsonUtils.toJson(filtered);
    }

    private String formatToolObservation(AgentStep step) {
        String observation = blankAs(truncateForContext(step.getObservationSummary()), "-");
        if ("guard".equalsIgnoreCase(step.getStepType())) {
            return "[BLOCKED BY POLICY | status=" + blankAs(step.getStatus(), "SKIPPED") + "] " + observation;
        }
        return "[status=" + blankAs(step.getStatus(), "SUCCESS") + "] " + observation;
    }

    private int estimateTurnTokens(List<Map<String, Object>> turn) {
        int tokens = 0;
        for (Map<String, Object> msg : turn) {
            tokens += estimateMessageTokens(msg);
        }
        return tokens;
    }

    private int estimateMessagesTokens(List<Map<String, Object>> messages) {
        if (messages == null) {
            return 0;
        }
        int tokens = 0;
        for (Map<String, Object> msg : messages) {
            tokens += estimateMessageTokens(msg);
        }
        return tokens;
    }

    private int estimateMessageTokens(Map<String, Object> msg) {
        if (msg == null) {
            return 0;
        }
        int tokens = 4;
        Object content = msg.get("content");
        if (content instanceof String text) {
            tokens += TokenEstimateUtils.estimate(text);
        }
        Object toolCalls = msg.get("tool_calls");
        if (toolCalls != null) {
            tokens += TokenEstimateUtils.estimate(JsonUtils.toJson(toolCalls));
        }
        return tokens;
    }

    /**
     * 按上下文预算装配 planner 初始上下文的可裁段落。
     *
     * @param fixedParts 不参与分配但占窗口的固定文本（模式提示 / 日期 / 用户提问）
     */
    private PromptBudget.Result applyContextBudget(String systemPrompt,
                                                   List<ToolSpec> toolSpecs,
                                                   List<String> fixedParts,
                                                   List<PromptBudget.Section> sections) {
        if (contextBudget == null || !contextBudget.isEnabled()) {
            return PromptBudget.assemble(PromptBudget.Policy.unbounded(), sections);
        }
        int reservedInputTokens = TokenEstimateUtils.estimate(systemPrompt);
        for (String fixed : fixedParts) {
            reservedInputTokens += TokenEstimateUtils.estimate(fixed);
        }
        // 工具 schema 也占窗口：声明多了以后能占几千 token，漏算会让「预算够用」的判断失真
        reservedInputTokens += toolSchemaTokens(toolSpecs);
        reservedInputTokens += TEMPLATE_OVERHEAD_TOKENS;

        PromptBudget.Result result = PromptBudget.assemble(contextBudget.policy(reservedInputTokens), sections);
        if (result.degraded()) {
            log.warn("Planner context degraded by context budget: window={}, budget={}, used={} | {}",
                    contextBudget.getWindowTokens(), result.budgetTokens(), result.usedTokens(), result.summary());
        }
        return result;
    }

    /**
     * 工具 schema 占用的 token 估算。
     *
     * <p>预算预留与「估算 vs 真实」偏差统计共用同一口径——两处若各写一份，
     * 校准出来的系数就对不上了。
     */
    private int toolSchemaTokens(List<ToolSpec> toolSpecs) {
        int tokens = 0;
        for (ToolSpec spec : toolSpecs) {
            tokens += TokenEstimateUtils.estimate(spec.name())
                    + TokenEstimateUtils.estimate(spec.description())
                    + TokenEstimateUtils.estimate(String.valueOf(spec.parameters()));
        }
        return tokens;
    }

    // ------------------------------------------------------------------
    // 计划提取与稳定性
    // ------------------------------------------------------------------

    /**
     * 合并新提交的计划与既有计划：保留既有顺序与 taskKey，仅追加新任务，
     * 并确保最终回答任务始终位于末位。
     */
    private List<AgentPlanItem> stabilizePlan(List<AgentPlanItem> incomingPlan, List<AgentPlanItem> existingPlan) {
        if ((incomingPlan == null || incomingPlan.isEmpty()) && (existingPlan == null || existingPlan.isEmpty())) {
            return List.of();
        }
        if (incomingPlan == null || incomingPlan.isEmpty()) {
            return existingPlan == null ? List.of() : List.copyOf(existingPlan);
        }
        if (existingPlan == null || existingPlan.isEmpty()) {
            return List.copyOf(incomingPlan);
        }

        Map<String, AgentPlanItem> mergedByKey = new LinkedHashMap<>();
        for (AgentPlanItem task : existingPlan) {
            if (task != null && StringUtils.hasText(task.getKey())) {
                mergedByKey.put(task.getKey(), copyTask(task));
            }
        }
        for (AgentPlanItem task : incomingPlan) {
            if (task != null && StringUtils.hasText(task.getKey())) {
                mergedByKey.put(task.getKey(), copyTask(task));
            }
        }

        String finalTaskKey = incomingPlan.get(incomingPlan.size() - 1).getKey();
        List<String> orderedKeys = new ArrayList<>();
        for (AgentPlanItem task : existingPlan) {
            if (task != null && StringUtils.hasText(task.getKey()) && !task.getKey().equals(finalTaskKey)) {
                orderedKeys.add(task.getKey());
            }
        }
        for (AgentPlanItem task : incomingPlan) {
            if (task != null && StringUtils.hasText(task.getKey())
                    && !task.getKey().equals(finalTaskKey) && !orderedKeys.contains(task.getKey())) {
                orderedKeys.add(task.getKey());
            }
        }
        if (StringUtils.hasText(finalTaskKey)) {
            orderedKeys.add(finalTaskKey);
        }

        List<AgentPlanItem> stabilized = new ArrayList<>();
        for (String key : orderedKeys) {
            AgentPlanItem task = mergedByKey.get(key);
            if (task != null) {
                stabilized.add(task);
            }
        }
        return List.copyOf(stabilized);
    }

    private List<AgentPlanItem> extractLatestPlan(List<AgentStep> priorSteps) {
        if (priorSteps == null || priorSteps.isEmpty()) {
            return List.of();
        }
        for (int index = priorSteps.size() - 1; index >= 0; index--) {
            AgentStep step = priorSteps.get(index);
            if (step == null || !"plan".equalsIgnoreCase(step.getStepType()) || step.getArguments() == null) {
                continue;
            }
            Object rawTasks = step.getArguments().get("tasks");
            if (!(rawTasks instanceof List<?> rawList)) {
                continue;
            }
            List<AgentPlanItem> tasks = new ArrayList<>();
            for (Object rawItem : rawList) {
                if (rawItem instanceof AgentPlanItem existingItem && StringUtils.hasText(existingItem.getTitle())) {
                    tasks.add(copyTask(existingItem));
                    continue;
                }
                if (!(rawItem instanceof Map<?, ?> rawMap)) {
                    continue;
                }
                Object key = rawMap.get("key");
                Object title = rawMap.get("title");
                Object description = rawMap.get("description");
                if (!(title instanceof String titleText) || !StringUtils.hasText(titleText)) {
                    continue;
                }
                AgentPlanItem item = new AgentPlanItem();
                item.setKey(key instanceof String keyText && StringUtils.hasText(keyText) ? keyText : null);
                item.setTitle(titleText);
                item.setDescription(description instanceof String descriptionText ? descriptionText : "");
                tasks.add(item);
            }
            if (!tasks.isEmpty()) {
                return List.copyOf(tasks);
            }
        }
        return List.of();
    }

    private Set<String> extractCompletedTaskKeys(List<AgentStep> priorSteps) {
        if (priorSteps == null || priorSteps.isEmpty()) {
            return Set.of();
        }
        Set<String> completedTaskKeys = new LinkedHashSet<>();
        String activeTaskKey = null;
        boolean activeTaskHasSuccess = false;
        for (AgentStep step : priorSteps) {
            if (step == null || step.getArguments() == null) {
                continue;
            }
            Object rawTaskKey = step.getArguments().get("taskKey");
            if (!(rawTaskKey instanceof String taskKey) || !StringUtils.hasText(taskKey)) {
                continue;
            }
            if (StringUtils.hasText(activeTaskKey) && !activeTaskKey.equals(taskKey) && activeTaskHasSuccess) {
                completedTaskKeys.add(activeTaskKey);
            }
            if (!taskKey.equals(activeTaskKey)) {
                activeTaskKey = taskKey;
                activeTaskHasSuccess = false;
            }
            if (!"FAILED".equalsIgnoreCase(step.getStatus())
                    && !"SKIPPED".equalsIgnoreCase(step.getStatus())
                    && !"plan".equalsIgnoreCase(step.getStepType())) {
                activeTaskHasSuccess = true;
            }
            if ("finish".equalsIgnoreCase(step.getStepType()) || "respond_with_gap".equalsIgnoreCase(step.getStepType())) {
                completedTaskKeys.add(taskKey);
            }
        }
        return completedTaskKeys;
    }

    private String resolveCurrentTaskKey(List<AgentPlanItem> plan, Set<String> completedTaskKeys) {
        if (plan == null || plan.isEmpty()) {
            return null;
        }
        for (int index = 0; index < plan.size() - 1; index++) {
            AgentPlanItem task = plan.get(index);
            if (task != null && StringUtils.hasText(task.getKey()) && !completedTaskKeys.contains(task.getKey())) {
                return task.getKey();
            }
        }
        return resolveTerminalTaskKey(plan);
    }

    private String resolveTerminalTaskKey(List<AgentPlanItem> plan) {
        if (plan == null || plan.isEmpty()) {
            return null;
        }
        return plan.get(plan.size() - 1).getKey();
    }

    private AgentPlanItem copyTask(AgentPlanItem task) {
        AgentPlanItem copy = new AgentPlanItem();
        copy.setKey(task.getKey());
        copy.setTitle(task.getTitle());
        copy.setDescription(task.getDescription());
        return copy;
    }

    private String asText(Object value) {
        return value instanceof String text && StringUtils.hasText(text) ? text.trim() : null;
    }

    /** 解析字符串数组参数（如 finish 的 completedTaskKeys），非法元素直接丢弃。 */
    private List<String> parseStringList(Object value) {
        if (!(value instanceof List<?> raw)) {
            return List.of();
        }
        return raw.stream()
                .map(this::asText)
                .filter(StringUtils::hasText)
                .distinct()
                .toList();
    }

    /**
     * 解析 finish 的 skippedTaskKeys：元素为 {key, reason}。
     *
     * <p>reason 允许缺失（记为「未说明原因」），但 key 缺失的条目直接丢弃——
     * 没有任务标识的声明无法用于完成度核算。
     */
    private List<Map<String, Object>> parseSkipList(Object value) {
        if (!(value instanceof List<?> raw)) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : raw) {
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            String key = asText(map.get("key"));
            if (!StringUtils.hasText(key)) {
                continue;
            }
            String reason = asText(map.get("reason"));
            Map<String, Object> normalized = new LinkedHashMap<>();
            normalized.put("key", key);
            normalized.put("reason", reason == null ? "未说明原因" : reason);
            result.add(normalized);
        }
        return result;
    }

    /**
     * 渲染历史步骤时压缩 observation。
     *
     * <p>工具层现在会给出完整内容（见 {@code ObservationBuilder}），若在 planner 上下文中
     * 原样累积，多步之后 prompt 会迅速膨胀。裁剪发生在上下文层，而不是让工具层预先丢信息。
     */
    private String truncateForContext(String observation) {
        int limit = stepObservationContextChars > 0 ? stepObservationContextChars : Integer.MAX_VALUE;
        return TextTruncator.truncateHead(observation, limit, 15).content();
    }

    private String blankAs(String value, String fallback) {
        return StringUtils.hasText(value) ? value : fallback;
    }
}
