package com.nailinai.ragent.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nailinai.ragent.agent.dto.AgentRun;
import com.nailinai.ragent.agent.dto.AgentRunState;
import com.nailinai.ragent.agent.dto.AgentStep;
import com.nailinai.ragent.agent.dto.RunUsage;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.dto.response.AgentRunDetailResponse;
import com.nailinai.ragent.entity.AgentRunEntity;
import com.nailinai.ragent.entity.AgentStepEntity;
import com.nailinai.ragent.mapper.AgentRunMapper;
import com.nailinai.ragent.mapper.AgentStepMapper;
import com.nailinai.ragent.framework.util.JsonUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.util.StringUtils;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Service
public class AgentRunStore {

    private static final Logger log = LoggerFactory.getLogger(AgentRunStore.class);

    private final AgentRunMapper agentRunMapper;
    private final AgentStepMapper agentStepMapper;
    private final AgentStepHistoryService agentStepHistoryService;
    private final ObjectMapper objectMapper;

    /** 单测兼容构造器：不依赖 Spring 的 ObjectMapper（快照读写测试用 4 参构造器） */
    public AgentRunStore(AgentRunMapper agentRunMapper,
                         AgentStepMapper agentStepMapper,
                         AgentStepHistoryService agentStepHistoryService) {
        this(agentRunMapper, agentStepMapper, agentStepHistoryService,
                new ObjectMapper().findAndRegisterModules());
    }

    @Autowired
    public AgentRunStore(AgentRunMapper agentRunMapper,
                         AgentStepMapper agentStepMapper,
                         AgentStepHistoryService agentStepHistoryService,
                         ObjectMapper objectMapper) {
        this.agentRunMapper = agentRunMapper;
        this.agentStepMapper = agentStepMapper;
        this.agentStepHistoryService = agentStepHistoryService;
        // 快照里含 LocalDateTime（检索切片时间戳）：在注入实例的副本上显式注册可用模块，
        // 不依赖调用方是否恰好配置了 JavaTimeModule。
        this.objectMapper = objectMapper.copy().findAndRegisterModules();
    }

    public void createRun(AgentRun run) {
        AgentRunEntity entity = new AgentRunEntity();
        entity.setRunId(run.getRunId());
        entity.setSessionId(run.getSessionId());
        entity.setKbId(run.getKbId());
        entity.setUserGoal(run.getUserGoal());
        entity.setStatus(run.getStatus());
        entity.setFinalAnswer(run.getFinalAnswer());
        entity.setOwnerUserId(run.getOwnerUserId());
        entity.setTraceId(run.getTraceId());
        entity.setParentRunId(run.getParentRunId());
        agentRunMapper.insert(entity);
    }

    public void appendStep(AgentStep step) {
        AgentStepEntity entity = new AgentStepEntity();
        entity.setRunId(step.getRunId());
        entity.setStepIndex(step.getStepIndex());
        entity.setStepType(step.getStepType());
        entity.setToolName(step.getToolName());
        entity.setToolCallId(truncateCallId(step.getToolCallId()));
        entity.setArgumentsJson(toJsonObject(step.getArguments()));
        entity.setReason(step.getReason());
        entity.setObservationSummary(step.getObservationSummary());
        entity.setStatus(step.getStatus());
        entity.setDurationMs(step.getDurationMs());
        entity.setIdempotencyKey(step.getIdempotencyKey());
        agentStepMapper.insert(entity);
    }

    // ------------------------------------------------------------------
    // checkpoint / resume
    // ------------------------------------------------------------------

    /**
     * 写入快照并刷新心跳。
     *
     * <p>失败只记日志不抛出：checkpoint 是「让下一次崩溃可恢复」的增强路径，
     * 不能反过来成为让当前运行失败的故障点。</p>
     */
    public void saveCheckpoint(AgentRunState state) {
        if (state == null || !StringUtils.hasText(state.getRunId())) {
            return;
        }
        try {
            int updated = agentRunMapper.updateCheckpoint(
                    state.getRunId(), objectMapper.writeValueAsString(state), LocalDateTime.now());
            if (updated == 0) {
                log.warn("saveCheckpoint: no row updated for runId={}", state.getRunId());
            }
        } catch (Exception exception) {
            log.warn("saveCheckpoint failed for runId={}: {}", state.getRunId(), exception.getMessage(), exception);
        }
    }

    /** 读取快照；不存在或解析失败返回 null（调用方按「不可恢复」处理）。 */
    public AgentRunState loadCheckpoint(String runId) {
        if (!StringUtils.hasText(runId)) {
            return null;
        }
        AgentRunEntity run = agentRunMapper.selectByRunId(runId);
        if (run == null || !StringUtils.hasText(run.getStateJson())) {
            return null;
        }
        try {
            AgentRunState state = objectMapper.readValue(run.getStateJson(), AgentRunState.class);
            if (state == null || state.getVersion() != AgentRunState.CURRENT_VERSION) {
                log.warn("loadCheckpoint: unsupported state version for runId={}", runId);
                return null;
            }
            return state;
        } catch (Exception exception) {
            log.warn("loadCheckpoint failed for runId={}: {}", runId, exception.getMessage());
            return null;
        }
    }

    public AgentRunEntity getRun(String runId) {
        return agentRunMapper.selectByRunId(runId);
    }

    public List<AgentStep> getSteps(String runId) {
        return agentStepHistoryService.getSteps(runId);
    }

    /** @return true 表示本次调用真正把 run 从 INTERRUPTED 置为 RUNNING；false 表示状态已被并发修改 */
    public boolean markResumed(String runId) {
        return agentRunMapper.markResumed(runId) > 0;
    }

    /** @return 被标记为 INTERRUPTED 的 run 数量 */
    public int markStaleRunsInterrupted(Duration staleAfter) {
        LocalDateTime cutoff = LocalDateTime.now().minus(staleAfter);
        return agentRunMapper.markStaleInterrupted(cutoff);
    }

    /** @return 被标记为 INTERRUPTED 的 run 数量 */
    public int markAllRunningInterrupted() {
        return agentRunMapper.markAllRunningInterrupted();
    }

    public void completeRun(String runId, String status, String finalAnswer) {
        completeRun(runId, status, finalAnswer, null);
    }

    /**
     * 完成运行并落库成本/耗时统计。
     *
     * <p>统计信息与状态写在同一条 UPDATE 里，避免"状态已结束但统计还没写"的中间态；
     * usage 为 null 时（异常路径）对应列保持原值。
     */
    public void completeRun(String runId, String status, String finalAnswer, RunUsage usage) {
        AgentRunEntity entity = new AgentRunEntity();
        entity.setRunId(runId);
        entity.setStatus(status);
        entity.setFinalAnswer(finalAnswer);
        if (usage != null) {
            entity.setDurationMs(usage.loopDurationMs());
            entity.setLlmCalls(usage.llmCalls());
            entity.setInputTokens(usage.inputTokens());
            entity.setOutputTokens(usage.outputTokens());
            entity.setCachedTokens(usage.cachedTokens());
            entity.setReasoningTokens(usage.reasoningTokens());
            entity.setCostUsd(usage.costUsd());
        }
        int updated = agentRunMapper.updateResult(entity);
        if (updated == 0) {
            log.warn("completeRun: no row updated for runId={}", runId);
        }
    }

    public AgentRunDetailResponse getRunDetail(String runId) {
        if (!StringUtils.hasText(runId)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "runId is required");
        }
        AgentRunEntity run = agentRunMapper.selectByRunId(runId);
        if (run == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "agent run not found");
        }
        List<AgentStep> steps = agentStepHistoryService.getSteps(runId);
        List<com.nailinai.ragent.agent.dto.AgentPlanItem> plan = agentStepHistoryService.extractLatestPlan(steps);
        String currentActionKey = agentStepHistoryService.extractCurrentActionKey(steps);
        List<String> completedTaskKeys = agentStepHistoryService.extractCompletedTaskKeys(steps);
        return AgentRunDetailResponse.builder()
                .runId(run.getRunId())
                .sessionId(run.getSessionId())
                .kbId(run.getKbId())
                .userGoal(run.getUserGoal())
                .status(run.getStatus())
                .finalAnswer(run.getFinalAnswer())
                .ownerUserId(run.getOwnerUserId())
                .traceId(run.getTraceId())
                .parentRunId(run.getParentRunId())
                .agentPlan(plan)
                .currentActionKey(currentActionKey)
                .completedTaskKeys(completedTaskKeys)
                .createdAt(run.getCreatedAt())
                .updatedAt(run.getUpdatedAt())
                .steps(steps)
                .usage(toUsage(run))
                .build();
    }

    /** 把 agent_run 的成本列还原为 RunUsage；历史行全 NULL 时返回 EMPTY，避免调用方到处判空。 */
    private RunUsage toUsage(AgentRunEntity run) {
        if (run.getLlmCalls() == null
                && run.getInputTokens() == null
                && run.getOutputTokens() == null
                && run.getCachedTokens() == null
                && run.getReasoningTokens() == null
                && run.getDurationMs() == null) {
            return RunUsage.EMPTY;
        }
        return new RunUsage(
                intValue(run.getLlmCalls()),
                intValue(run.getInputTokens()),
                intValue(run.getOutputTokens()),
                intValue(run.getCachedTokens()),
                intValue(run.getReasoningTokens()),
                longValue(run.getDurationMs()),
                run.getCostUsd() == null ? java.math.BigDecimal.ZERO : run.getCostUsd());
    }

    private int intValue(Integer value) {
        return value == null ? 0 : value;
    }

    private long longValue(Long value) {
        return value == null ? 0L : value;
    }

    private String toJsonObject(Map<String, Object> arguments) {
        return arguments == null ? "{}" : JsonUtils.toJson(arguments);
    }

    private String truncateCallId(String toolCallId) {
        if (!StringUtils.hasText(toolCallId)) {
            return null;
        }
        String trimmed = toolCallId.trim();
        return trimmed.length() <= 64 ? trimmed : trimmed.substring(0, 64);
    }
}
