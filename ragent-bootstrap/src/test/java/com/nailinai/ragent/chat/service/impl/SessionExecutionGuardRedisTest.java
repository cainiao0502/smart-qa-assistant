package com.nailinai.ragent.chat.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SessionExecutionGuardRedisTest {

    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOperations;
    private SessionExecutionGuard guard;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        guard = new SessionExecutionGuard();
        guard.setStringRedisTemplate(redisTemplate);
        guard.setMode("redis");
        guard.setLeaseSeconds(60);
        guard.setInstanceId("instance-1");
    }

    @Test
    @DisplayName("Redis 模式：SET NX 成功/失败决定抢占结果")
    void redisTryAcquire_shouldRespectSetNxResult() {
        when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenReturn(true, false);

        assertThat(guard.tryAcquire("session-1")).isTrue();
        assertThat(guard.tryAcquire("session-1")).isFalse();
    }

    @Test
    @DisplayName("Redis 故障：回退本地锁，不抛异常")
    void redisFailure_shouldFallbackToLocal() {
        when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenThrow(new RuntimeException("redis down"));

        assertThat(guard.tryAcquire("session-2")).isTrue();
        guard.release("session-2");
    }
}