package com.nailinai.ragent.agent;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * 运行中插话（steering）队列。
 *
 * <p>Agent 循环是「决策 → 工具 → 决策」的长流程，用户经常在中途意识到该补充一个约束
 * （"只查 2026 年的"、"先别删，改成只读"）。没有插话通道时只能取消重来，前面几步的
 * token 与工具副作用全部浪费。这里把插话暂存到 runId 队列，运行时在下一轮 Planner
 * 决策前统一取出，作为一条 steering 步骤进入轨迹——模型下一轮就能看到。</p>
 *
 * <p>刻意做成进程内队列（默认单实例部署）：插话是低延迟交互，跨实例还要引入 Redis
 * 与路由约束；需要时再按 {@code app.lock.mode=redis} 的同一套基础扩展。</p>
 */
@Service
public class AgentSteeringQueue {

    private final Map<String, ConcurrentLinkedQueue<SteeringMessage>> queues = new ConcurrentHashMap<>();
    private final int maxMessagesPerRun;

    public AgentSteeringQueue(@Value("${app.agent.steering.max-messages:5}") int maxMessagesPerRun) {
        this.maxMessagesPerRun = Math.max(1, maxMessagesPerRun);
    }

    /**
     * 投递一条插话。
     *
     * @return false 表示队列已满（运行接近收尾时用户连发大量消息）
     */
    public boolean offer(String runId, String message) {
        if (!StringUtils.hasText(runId) || !StringUtils.hasText(message)) {
            return false;
        }
        ConcurrentLinkedQueue<SteeringMessage> queue =
                queues.computeIfAbsent(runId, key -> new ConcurrentLinkedQueue<>());
        // size() 是弱一致快照：并发下可能略微超限，但插话是低风险输入，
        // 不为此引入锁把整条交互串行化
        if (queue.size() >= maxMessagesPerRun) {
            return false;
        }
        queue.add(new SteeringMessage(message.trim(), System.currentTimeMillis()));
        return true;
    }

    /** 取走当前已排队的全部插话；没有则返回空列表。 */
    public List<SteeringMessage> drain(String runId) {
        ConcurrentLinkedQueue<SteeringMessage> queue = queues.get(runId);
        if (queue == null) {
            return List.of();
        }
        List<SteeringMessage> drained = new ArrayList<>();
        SteeringMessage message;
        while ((message = queue.poll()) != null) {
            drained.add(message);
        }
        if (queue.isEmpty()) {
            queues.remove(runId, queue);
        }
        return drained;
    }

    /** 运行结束时清空：避免 runId 泄漏与「下次同 id 运行收到旧插话」。 */
    public void clear(String runId) {
        if (runId != null) {
            queues.remove(runId);
        }
    }

    public int queueSize(String runId) {
        ConcurrentLinkedQueue<SteeringMessage> queue = queues.get(runId);
        return queue == null ? 0 : queue.size();
    }

    public record SteeringMessage(String message, long receivedAtEpochMs) {
    }
}