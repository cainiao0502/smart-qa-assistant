package com.nailinai.ragent.apikey;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nailinai.ragent.user.context.UserIdHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ApiKeyAuthenticationFilterTest {

    private final ApiKeyService apiKeyService = mock(ApiKeyService.class);
    private final ApiKeyAuthenticationFilter filter =
            new ApiKeyAuthenticationFilter(apiKeyService, new ObjectMapper());

    @AfterEach
    void clearHolder() {
        UserIdHolder.clear();
    }

    @Test
    @DisplayName("有效 key：绑定 userId，请求结束后清理")
    void validKey_shouldBindAndClearUser() throws Exception {
        when(apiKeyService.authenticate("sk-rag-good"))
                .thenReturn(new ApiKeyPrincipal(1L, 7L, "chat:write"));
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v1/chat/completions");
        request.addHeader("Authorization", "Bearer sk-rag-good");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<Long> boundUser = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> boundUser.set(UserIdHolder.get()));

        assertThat(boundUser.get()).isEqualTo(7L);
        assertThat(UserIdHolder.get()).isNull();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("无效/缺失 key：401 + OpenAI 错误 envelope，且不进入链路")
    void invalidKey_shouldReturn401() throws Exception {
        when(apiKeyService.authenticate(any())).thenReturn(null);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v1/chat/completions");
        request.addHeader("Authorization", "Bearer sk-rag-bad");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean invoked = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> invoked.set(true));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("invalid_api_key");
        assertThat(invoked).isFalse();
    }

    @Test
    @DisplayName("scope 不足：completions 返回 403")
    void insufficientScope_shouldReturn403() throws Exception {
        when(apiKeyService.authenticate("sk-rag-models"))
                .thenReturn(new ApiKeyPrincipal(2L, 7L, "models:read"));
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v1/chat/completions");
        request.addHeader("Authorization", "Bearer sk-rag-models");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> { });

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentAsString()).contains("insufficient_scope");
    }

    @Test
    @DisplayName("/mcp 与 /mcp-tools 也要求 API Key（入站 MCP 不能裸奔）")
    void mcpPaths_shouldRequireApiKey() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean invoked = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> invoked.set(true));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("invalid_api_key");
        assertThat(invoked).isFalse();
    }

    @Test
    @DisplayName("非 /v1 与 OPTIONS 预检：直接放行")
    void nonV1AndOptions_shouldPassThrough() throws Exception {
        MockHttpServletRequest apiRequest = new MockHttpServletRequest("GET", "/api/kb");
        MockHttpServletResponse apiResponse = new MockHttpServletResponse();
        AtomicBoolean apiInvoked = new AtomicBoolean(false);
        filter.doFilter(apiRequest, apiResponse, (req, res) -> apiInvoked.set(true));

        MockHttpServletRequest optionsRequest = new MockHttpServletRequest("OPTIONS", "/v1/chat/completions");
        MockHttpServletResponse optionsResponse = new MockHttpServletResponse();
        AtomicBoolean optionsInvoked = new AtomicBoolean(false);
        filter.doFilter(optionsRequest, optionsResponse, (req, res) -> optionsInvoked.set(true));

        assertThat(apiInvoked).isTrue();
        assertThat(optionsInvoked).isTrue();
        verifyNoInteractions(apiKeyService);
    }

    @Test
    @DisplayName("scheme 大小写兼容：bearer 也能认证")
    void bearerScheme_shouldBeCaseInsensitive() throws Exception {
        when(apiKeyService.authenticate("sk-rag-good"))
                .thenReturn(new ApiKeyPrincipal(1L, 7L, "chat:write"));
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v1/models");
        request.addHeader("Authorization", "bearer sk-rag-good");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean invoked = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> invoked.set(true));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(invoked).isTrue();
    }
}