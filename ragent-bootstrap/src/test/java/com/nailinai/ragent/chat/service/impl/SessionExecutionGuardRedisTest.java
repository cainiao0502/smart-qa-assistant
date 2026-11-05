package com.nailinai.ragent.chat.service.impl;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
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

    @Test
    @DisplayName("释放失败时保留 token，下一次 release 仍能删掉 Redis key")
    void releaseFailure_shouldRetainTokenAndRetry() {
        when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        assertThat(guard.tryAcquire("session-3")).isTrue();
        doThrow(new RuntimeException("redis down")).doReturn(1L)
                .when(redisTemplate).execute(any(), anyList(), anyString());

        guard.release("session-3");
        guard.release("session-3");

        verify(redisTemplate, times(2)).execute(any(), anyList(), anyString());
    }

    @Test
    @DisplayName("续租：token 仍是自己时延长 TTL")
    void renewLease_whenTokenMatches_shouldExtendLease() {
        when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        assertThat(guard.tryAcquire("session-4")).isTrue();
        ArgumentCaptor<String> tokenCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).setIfAbsent(
                eq("ragent:lock:session:session-4"), tokenCaptor.capture(), any(Duration.class));
        doReturn(1L).when(redisTemplate).execute(any(), anyList(), anyString(), anyString());

        guard.renewLease("session-4", tokenCaptor.getValue());

        verify(redisTemplate).execute(
                any(), anyList(), eq(tokenCaptor.getValue()), eq("60"));
    }

    @Test
    @DisplayName("续租发现锁已丢失：停止续租并丢弃 token，不再误删他人的锁")
    void renewLease_whenLeaseLost_shouldStopAndDropToken() {
        when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        assertThat(guard.tryAcquire("session-5")).isTrue();
        ArgumentCaptor<String> tokenCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).setIfAbsent(
                eq("ragent:lock:session:session-5"), tokenCaptor.capture(), any(Duration.class));
        doReturn(0L).when(redisTemplate).execute(any(), anyList(), anyString(), anyString());

        guard.renewLease("session-5", tokenCaptor.getValue());
        guard.release("session-5");

        verify(redisTemplate, times(1)).execute(any(), anyList(), anyString(), anyString());
    }

    @AfterEach
    void tearDown() {
        guard.shutdown();
    }
}