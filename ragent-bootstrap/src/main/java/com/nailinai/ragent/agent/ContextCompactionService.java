package com.nailinai.ragent.agent;

import com.nailinai.ragent.agent.dto.AgentStep;
import com.nailinai.ragent.config.ContextBudgetProperties;
import com.nailinai.ragent.framework.util.TokenEstimateUtils;
import com.nailinai.ragent.infra.chat.ChatClient;
import com.nailinai.ragent.infra.chat.ChatResponse;
import com.nailinai.ragent.infra.chat.LlmRequest;
import com.nailinai.ragent.infra.router.RoleChatClients;
import com.nailinai.ragent.prompt.PromptDefaults;
import com.nailinai.ragent.prompt.PromptTemplateKeys;
import com.nailinai.ragent.prompt.PromptTemplateService;
import com.nailinai.ragent.util.PromptBudget;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 上下文压缩轮间钩子——参考 pi {@code harness/compaction} 的设计，
 * 针对本项目「单轮问答、maxSteps 小、膨胀主因是步骤观察」的场景做了裁剪。
 *
 * <p><b>策略（对应 pi 的五个可借鉴点）：</b></p>
 * <ul>
 *   <li><b>保留最近原文</b>：最近 {@code keep-recent-steps} 步逐字保留（agent 的工作记忆），
 *       plan 步骤永远原样保留（Planner 依赖它提取既有计划）；</li>
 *   <li><b>结构化摘要模板</b>：目标 / 关键发现 / 重要数据 / 待办——
 *       明确要求数据点（docId、参数、数值）原样保留，防止压缩后后续步骤拿不到引用；</li>
 *   <li><b>增量更新</b>：旧摘要文本作为输入的一部分参与重摘（对应 pi 的 previousSummary），
 *       不从头重摘全部历史；</li>
 *   <li><b>防重复</b>：待摘要集合里没有新步骤时直接跳过；</li>
 *   <li><b>预留生成空间</b>：摘要请求显式设置 maxTokens，并要求摘要总长受限。</li>
 * </ul>
 *
 * <p><b>与 pi 的差异：</b>pi 面向长任务编码（几百轮 transcript），压缩对象是整个会话树；
 * 本项目单轮问答至多 {@code maxSteps} 步，膨胀主因是工具观察，故只压缩步骤视图，
 * 会话历史由 Planner 侧「仅取最近 4 条」天然受限。摘要失败时返回 {@code null} 降级，
 * 绝不阻断主循环。</p>
 */
@Service
@ConditionalOnProperty(prefix = "app.agent.compaction", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ContextCompactionService implements AgentTurnHook {

    private static final Logger log = LoggerFactory.getLogger(ContextCompactionService.class);

    private static final String STEP_TYPE_PLAN = "plan";
    private static final String STEP_TYPE_COMPACTION = "compaction";

    private final ChatClient chatClient;
    private final int triggerChars;
    private final int keepRecentSteps;
    private final int summaryMaxTokens;
    /** 压缩摘要走 utility 角色的模型（未配置时回落主模型）。setter 注入保持构造器签名不变 */
    private RoleChatClients roleChatClients;
    /** Prompt 配置中心；单测直接 new 时为 null，回落到 PromptDefaults */
    private PromptTemplateService promptTemplateService;
    /**
     * 摘要请求的输入预算。此前摘要是全链路唯一「输入无上限」的 LLM 调用：
     * 早期步骤观察最多可到数万字符，换小窗口模型时第一个 400 就是它。
     * 可空：单测直接 new 时保持旧行为；Spring 环境下必注入。
     */
    private ContextBudgetProperties contextBudgetProperties;

    public ContextCompactionService(ChatClient chatClient,
                                    @Value("${app.agent.compaction.trigger-chars:6000}") int triggerChars,
                                    @Value("${app.agent.compaction.keep-recent-steps:2}") int keepRecentSteps,
                                    @Value("${app.agent.compaction.summary-max-tokens:1024}") int summaryMaxTokens) {
        this.chatClient = chatClient;
        this.triggerChars = Math.max(500, triggerChars);
        this.keepRecentSteps = Math.max(1, keepRecentSteps);
        this.summaryMaxTokens = Math.max(256, summaryMaxTokens);
    }

    @Autowired(required = false)
    public void setRoleChatClients(RoleChatClients roleChatClients) {
        this.roleChatClients = roleChatClients;
    }

    @Autowired(required = false)
    public void setContextBudgetProperties(ContextBudgetProperties contextBudgetProperties) {
        this.contextBudgetProperties = contextBudgetProperties;
    }

    @Autowired(required = false)
    public void setPromptTemplateService(PromptTemplateService promptTemplateService) {
        this.promptTemplateService = promptTemplateService;
    }

    private String summarizationSystemPrompt() {
        return prompt(PromptTemplateKeys.AGENT_COMPACTION_SYSTEM);
    }

    private String summarizationUserTemplate() {
        return prompt(PromptTemplateKeys.AGENT_COMPACTION_USER);
    }

    private String prompt(String key) {
        return promptTemplateService != null
                ? promptTemplateService.get(key)
                : PromptDefaults.get(key);
    }

    private ChatClient summarizerClient() {
        return roleChatClients != null
                ? roleChatClients.forRole(RoleChatClients.ROLE_UTILITY)
                : chatClient;
    }

    /**
     * 最近一次 beforeTurn 期间摘要调用消耗的用量；本轮未做压缩则为 null。
     * 用 ThreadLocal 而非实例字段：本服务是单例，beforeTurn 与 lastTurnUsage 的读取
     * 都发生在同一条 run 线程上，实例字段会被并发 run 互相覆盖造成用量错账。
     */
    private final ThreadLocal<AgentTurnHook.TokenUsageReport> lastTurnUsage = new ThreadLocal<>();

    @Override
    public AgentTurnHook.TokenUsageReport lastTurnUsage() {
        return lastTurnUsage.get();
    }

    @Override
    public List<AgentStep> beforeTurn(List<AgentStep> priorSteps) {
        // 用量按「本轮」口径上报：进入本轮先清零，运行时在 beforeTurn 返回后立刻读取
        lastTurnUsage.remove();
        if (priorSteps == null || priorSteps.size() <= keepRecentSteps) {
            return null;
        }

        List<AgentStep> retained = new ArrayList<>();
        List<AgentStep> candidates = new ArrayList<>();
        int keepFrom = Math.max(0, priorSteps.size() - keepRecentSteps);
        int freshObservationChars = 0;

        for (int index = 0; index < priorSteps.size(); index++) {
            AgentStep step = priorSteps.get(index);
            String type = step.getStepType() == null ? "" : step.getStepType();
            if (index >= keepFrom) {
                retained.add(step);
                continue;
            }
            if (STEP_TYPE_PLAN.equals(type)) {
                // plan 步骤承载计划状态，Planner 的 extractLatestPlan 依赖它，必须原样保留
                retained.add(step);
                continue;
            }
            candidates.add(step);
            if (!STEP_TYPE_COMPACTION.equals(type)) {
                freshObservationChars += observationLength(step);
            }
        }

        // 防重复：候选里没有新步骤（只剩旧摘要）时，无事可做
        boolean hasFreshStep = candidates.stream().anyMatch(step -> !STEP_TYPE_COMPACTION.equals(step.getStepType()));
        if (!hasFreshStep) {
            return null;
        }

        int totalChars = candidates.stream().mapToInt(this::observationLength).sum();
        if (totalChars < triggerChars) {
            return null;
        }

        String summary;
        try {
            summary = summarize(candidates);
        } catch (Exception exception) {
            // 摘要失败绝不阻断主循环：沿用原视图，仅告警
            log.warn("Context compaction failed, fallback to full step view: {}", exception.getMessage());
            return null;
        }

        List<AgentStep> view = new ArrayList<>(retained);
        AgentStep compacted = AgentStep.builder()
                .runId(candidates.get(0).getRunId())
                .stepIndex(candidates.get(0).getStepIndex())
                .stepType(STEP_TYPE_COMPACTION)
                .reason("Context compaction: " + candidates.size() + " earlier steps summarized (~" + totalChars + " chars).")
                .observationSummary(summary)
                .status("SUCCESS")
                .durationMs(0L)
                .build();
        view.add(compacted);
        view.sort(Comparator.comparingInt(step -> step.getStepIndex() == null ? Integer.MAX_VALUE : step.getStepIndex()));

        log.info("Context compacted: {} steps ({} chars) -> 1 summary; kept {} recent/plan steps verbatim.",
                candidates.size(), totalChars, retained.size());
        return List.copyOf(view);
    }

    private int observationLength(AgentStep step) {
        int length = step.getObservationSummary() == null ? 0 : step.getObservationSummary().length();
        length += step.getReason() == null ? 0 : step.getReason().length();
        return length;
    }

    /**
     * 调 LLM 生成结构化摘要。旧摘要文本（若有）一并作为输入，实现 pi 式的增量更新。
     */
    private String summarize(List<AgentStep> candidates) {
        StringBuilder observations = new StringBuilder();
        for (AgentStep step : candidates) {
            if (STEP_TYPE_COMPACTION.equals(step.getStepType())) {
                observations.append("【此前摘要（请在此基础上合并更新）】\n")
                        .append(blankAs(step.getObservationSummary(), ""))
                        .append("\n\n");
                continue;
            }
            observations.append("步骤 ").append(step.getStepIndex())
                    .append(" [").append(blankAs(step.getToolName(), "action")).append("] ");
            if (StringUtils.hasText(step.getReason())) {
                observations.append("意图：").append(step.getReason()).append("。");
            }
            observations.append("观察：").append(blankAs(step.getObservationSummary(), "（无）")).append("\n\n");
        }

        String budgetedObservations = budgetObservations(observations.toString());
        if (!StringUtils.hasText(budgetedObservations)) {
            // 预算不足以保留任何观察时，发一个空摘要请求没有意义；交由上层降级为原视图，
            // Planner 侧还有 PromptBudget 兜底，不会因为这里放弃压缩就直接 400。
            throw new IllegalStateException("compaction observations were dropped by context budget");
        }

        LlmRequest request = new LlmRequest(
                List.of(
                        Map.of("role", "system", "content", summarizationSystemPrompt()),
                        Map.of("role", "user", "content",
                                summarizationUserTemplate().replace("{{observations}}", budgetedObservations))
                ),
                List.of(),
                "auto",
                0.2,
                summaryMaxTokens
        );
        ChatResponse response = summarizerClient().chat(request);
        // 记录本次摘要调用的真实用量：即使内容为空（随后抛异常降级），token 也已经消耗
        if (response != null && response.usage() != null && !response.usage().isEmpty()) {
            var usage = response.usage();
        lastTurnUsage.set(new AgentTurnHook.TokenUsageReport(1,
                    usage.inputTokens(), usage.outputTokens(),
                    usage.cachedTokens(), usage.reasoningTokens()));
        }
        if (response == null || !response.hasContent() || !StringUtils.hasText(response.content())) {
            throw new IllegalStateException("Summarization returned empty content");
        }
        return response.content().trim();
    }

    /**
     * 把早期步骤观察裁剪到「模型窗口 − 输出预留 − 固定提示词」之内。
     *
     * <p>固定提示词（system + user 模板骨架）与摘要输出 maxTokens 都计入预留；
     * 只有观察正文进入 PromptBudget 的可裁段落集合。裁剪遵循 PromptBudget 的统一留痕：
     * 被截断时追加「本节因超出上下文预算省略 N 字符」，避免模型把「没看到」当成「不存在」。</p>
     */
    private String budgetObservations(String observations) {
        if (contextBudgetProperties == null || !contextBudgetProperties.isEnabled()) {
            return observations;
        }
        int reservedInputTokens = TokenEstimateUtils.estimate(summarizationSystemPrompt())
                + TokenEstimateUtils.estimate(summarizationUserTemplate().replace("{{observations}}", ""));
        PromptBudget.Policy policy = contextBudgetProperties.policy(reservedInputTokens);
        PromptBudget.Result result = PromptBudget.assemble(
                policy,
                List.of(PromptBudget.Section.of("step_observations", PromptBudget.P_STEPS, observations)));
        if (result.degraded()) {
            log.warn("Compaction input trimmed by context budget: {}", result.summary());
        }
        return result.groupText("step_observations");
    }

    private String blankAs(String value, String fallback) {
        return StringUtils.hasText(value) ? value : fallback;
    }
}
