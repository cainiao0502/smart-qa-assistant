package com.nailinai.ragent.apikey;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nailinai.ragent.openai.OpenAiErrors;
import com.nailinai.ragent.user.context.UserIdHolder;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * `/v1/**` 的 API Key 认证。
 *
 * <p>只处理 `/v1/`，不触碰 `/api/**` 的 sa-token 链路；成功后把 userId 写入
 * {@link UserIdHolder}，供 ChatService/审计/限流在请求线程内使用。SSE 控制器
 * 需要在请求线程取到 userId 后再绑定到异步线程，模式与 `ChatController` 一致。</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class ApiKeyAuthenticationFilter extends OncePerRequestFilter {

    private static final String COMPLETIONS_PATH = "/v1/chat/completions";

    private final ApiKeyService apiKeyService;
    private final ObjectMapper objectMapper;

    public ApiKeyAuthenticationFilter(ApiKeyService apiKeyService, ObjectMapper objectMapper) {
        this.apiKeyService = apiKeyService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        // 预检请求不带 Authorization，交给 CORS 处理
        return !path.startsWith("/v1/") || "OPTIONS".equalsIgnoreCase(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String rawKey = extractBearerToken(request);
        ApiKeyPrincipal principal = apiKeyService.authenticate(rawKey);
        if (principal == null) {
            OpenAiErrors.write(response, 401, objectMapper,
                    "Invalid or expired API key", "invalid_request_error", "invalid_api_key");
            return;
        }
        String path = request.getRequestURI();
        if (COMPLETIONS_PATH.equals(path) && !principal.hasScope("chat:write")) {
            OpenAiErrors.write(response, 403, objectMapper,
                    "API key does not have chat:write scope", "permission_error", "insufficient_scope");
            return;
        }

        request.setAttribute("ragent.apiKeyId", principal.keyId());
        request.setAttribute("ragent.apiKeyUserId", principal.userId());
        UserIdHolder.set(principal.userId());
        try {
            filterChain.doFilter(request, response);
        } finally {
            UserIdHolder.clear();
        }
    }

    private static String extractBearerToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null) {
            return null;
        }
        String value = header.trim();
        if (value.length() <= 7 || !value.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return null;
        }
        return value.substring(7).trim();
    }
}