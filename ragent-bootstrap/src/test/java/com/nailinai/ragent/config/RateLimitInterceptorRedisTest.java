package com.nailinai.ragent.config;

import com.nailinai.ragent.user.context.UserIdHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RateLimitInterceptorRedisTest {

    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOperations;
    private RateLimitInterceptor interceptor;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        UserIdHolder.clear();
        redisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        interceptor = new RateLimitInterceptor(10, 60, 20, 60, 10, 60, 60, 60);
        interceptor.setStringRedisTemplate(redisTemplate);
        interceptor.setBackend("redis");
    }

    @AfterEach
    void tearDown() {
        UserIdHolder.clear();
    }

    @Test
    @DisplayName("Redis 固定窗口：超过阈值返回 429，未超过放行")
    void redisWindow_shouldLimit() {
        when(valueOperations.increment(anyString())).thenReturn(1L, 11L);

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/chat");
        request.setRemoteAddr("1.2.3.4");
        MockHttpServletResponse first = new MockHttpServletResponse();
        MockHttpServletResponse second = new MockHttpServletResponse();

        assertThat(interceptor.preHandle(request, first, new Object())).isTrue();
        assertThat(interceptor.preHandle(request, second, new Object())).isFalse();
        assertThat(second.getStatus()).isEqualTo(429);
    }

    @Test
    @DisplayName("Redis 故障：回退本地计数，不阻断请求")
    void redisFailure_shouldFallbackToMemory() {
        when(valueOperations.increment(anyString())).thenThrow(new RuntimeException("redis down"));

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/chat");
        request.setRemoteAddr("1.2.3.5");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(interceptor.preHandle(request, response, new Object())).isTrue();
    }
}