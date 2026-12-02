package com.nailinai.ragent.agent.dto;

import lombok.Builder;
import lombok.Data;

import java.util.Map;

@Data
@Builder
public class AgentStep {

    private String runId;
    private Integer stepIndex;
    private String stepType;
    private String toolName;
    private String toolCallId;
    private Map<String, Object> arguments;
    private String reason;
    private String observationSummary;
    private String status;
    private Long durationMs;
    /**
     * 工具调用的幂等键（runId:stepIndex:uuid）。
     *
     * <p>进程在工具执行期间被杀掉时，checkpoint 里会留下 pendingToolCall；
     * 恢复时通过该键判断「这一步到底有没有跑完」，避免把已完成的调用重放成第二次副作用。</p>
     */
    private String idempotencyKey;
}
