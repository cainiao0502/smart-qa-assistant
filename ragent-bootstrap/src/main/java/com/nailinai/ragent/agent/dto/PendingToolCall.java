package com.nailinai.ragent.agent.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 中断时仍在执行中的工具调用。
 *
 * <p>持久化到 agent_run.state_json：进程在工具执行期间被杀掉时，重启后能知道
 * 「上一次运行停在哪个工具上」。恢复策略刻意不做自动重放——调用可能已经产生
 * 副作用（写操作、外部系统变更），重放有重复执行风险；运行时改为落一条
 * INTERRUPTED 步骤，把「结果未知」如实告诉模型，由模型先核实再决定是否重试。</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PendingToolCall {

    private String toolName;
    private Map<String, Object> arguments;
    private String taskKey;
    private Integer stepIndex;
    /** runId:stepIndex:uuid，同时写入 agent_step.idempotency_key 用于恢复期识别 */
    private String idempotencyKey;
    private Long startedAtEpochMs;
    /** 原生 function calling 协议中的调用标识，用于恢复后回灌 role=tool 轨迹 */
    private String toolCallId;

    public PendingToolCall(String toolName,
                           Map<String, Object> arguments,
                           String taskKey,
                           Integer stepIndex,
                           String idempotencyKey,
                           Long startedAtEpochMs) {
        this(toolName, arguments, taskKey, stepIndex, idempotencyKey, startedAtEpochMs, null);
    }
}