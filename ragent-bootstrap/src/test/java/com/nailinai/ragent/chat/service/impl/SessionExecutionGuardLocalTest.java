package com.nailinai.ragent.chat.service.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 本地锁模式的淘汰语义：容量到上限时只能淘汰空闲锁，
 * 否则同一会话会出现两个并发执行者。
 */
class SessionExecutionGuardLocalTest {

    @Test
    @DisplayName("LRU 满载时不得淘汰仍被其他线程持有的会话锁")
    void heldLockMustNotBeEvicted() throws Exception {
        SessionExecutionGuard guard = new SessionExecutionGuard();
        guard.setMode("local");

        AtomicBoolean holderAcquired = new AtomicBoolean(false);
        CountDownLatch holderReady = new CountDownLatch(1);
        CountDownLatch releaseHolder = new CountDownLatch(1);
        Thread holder = new Thread(() -> {
            holderAcquired.set(guard.tryAcquire("hot"));
            holderReady.countDown();
            try {
                releaseHolder.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            } finally {
                guard.release("hot");
            }
        }, "session-holder");
        holder.start();
        assertThat(holderReady.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(holderAcquired).isTrue();

        // 撑满并超过 MAX_LOCKS，触发多次淘汰
        for (int i = 0; i < 5000; i++) {
            String sessionId = "idle-" + i;
            assertThat(guard.tryAcquire(sessionId)).isTrue();
            guard.release(sessionId);
        }

        // 被持有的 hot 仍应阻塞其他线程
        assertThat(guard.tryAcquire("hot")).isFalse();

        releaseHolder.countDown();
        holder.join(5000);
        assertThat(guard.tryAcquire("hot")).isTrue();
        guard.release("hot");
    }
}
