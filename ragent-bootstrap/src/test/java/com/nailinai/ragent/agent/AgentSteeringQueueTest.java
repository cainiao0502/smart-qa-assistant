package com.nailinai.ragent.agent;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 插话队列：投递、排空、上限与清理。
 */
class AgentSteeringQueueTest {

    @Test
    @DisplayName("投递后按 FIFO 顺序排空，并清空队列")
    void offerThenDrain_shouldReturnInOrder() {
        AgentSteeringQueue queue = new AgentSteeringQueue(5);
        assertThat(queue.offer("run-1", "先查 2026 年")).isTrue();
        assertThat(queue.offer("run-1", "不要删除文件")).isTrue();

        List<AgentSteeringQueue.SteeringMessage> drained = queue.drain("run-1");

        assertThat(drained).extracting(AgentSteeringQueue.SteeringMessage::message)
                .containsExactly("先查 2026 年", "不要删除文件");
        assertThat(queue.queueSize("run-1")).isZero();
        assertThat(queue.drain("run-1")).isEmpty();
    }

    @Test
    @DisplayName("不同 run 的插话互不串号")
    void queuesAreIsolatedByRunId() {
        AgentSteeringQueue queue = new AgentSteeringQueue(5);
        queue.offer("run-a", "A 的插话");
        queue.offer("run-b", "B 的插话");

        assertThat(queue.drain("run-a")).extracting(AgentSteeringQueue.SteeringMessage::message)
                .containsExactly("A 的插话");
        assertThat(queue.drain("run-b")).extracting(AgentSteeringQueue.SteeringMessage::message)
                .containsExactly("B 的插话");
    }

    @Test
    @DisplayName("超过上限后拒绝新插话，避免连发淹没模型上下文")
    void offerBeyondLimit_shouldBeRejected() {
        AgentSteeringQueue queue = new AgentSteeringQueue(2);
        assertThat(queue.offer("run-1", "1")).isTrue();
        assertThat(queue.offer("run-1", "2")).isTrue();
        assertThat(queue.offer("run-1", "3")).isFalse();
        assertThat(queue.drain("run-1")).hasSize(2);
    }

    @Test
    @DisplayName("空 runId / 空消息不入队")
    void blankInput_shouldBeRejected() {
        AgentSteeringQueue queue = new AgentSteeringQueue(5);
        assertThat(queue.offer(null, "x")).isFalse();
        assertThat(queue.offer("run-1", "  ")).isFalse();
    }

    @Test
    @DisplayName("clear 清掉该 run 的所有残留插话")
    void clear_shouldRemoveQueue() {
        AgentSteeringQueue queue = new AgentSteeringQueue(5);
        queue.offer("run-1", "x");
        queue.clear("run-1");
        assertThat(queue.queueSize("run-1")).isZero();
    }
}