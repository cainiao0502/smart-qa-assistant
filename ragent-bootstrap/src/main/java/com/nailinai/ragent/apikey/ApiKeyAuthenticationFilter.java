package com.nailinai.ragent.apikey;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nailinai.ragent.config.RateLimitInterceptor;
import com.nailinai.ragent.openai.OpenAiErrors;
import com.nailinai.ragent.user.context.UserIdHolder;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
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
    @Value("${spring.ai.mcp.server.enabled:false}")
    private boolean inboundMcpEnabled;
    /** filter 阶段限流（MVC 拦截器对 401 之前就被拦下的请求不生效）；单测可为 null */
    private RateLimitInterceptor rateLimitInterceptor;

    public ApiKeyAuthenticationFilter(ApiKeyService apiKeyService, ObjectMapper objectMapper) {
        this.apiKeyService = apiKeyService;
        this.objectMapper = objectMapper;
    }

    @Autowired(required = false)
    public void setRateLimitInterceptor(RateLimitInterceptor rateLimitInterceptor) {
        this.rateLimitInterceptor = rateLimitInterceptor;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath();
        // 预检请求不带 Authorization，交给 CORS 处理
        return !isProtectedPath(path) || "OPTIONS".equalsIgnoreCase(request.getMethod());
    }

    /**
     * 受 API Key 保护的路径：
     * - `/v1/**` OpenAI 兼容接口；
     * - `/mcp`、`/mcp/**` 入站 MCP Server；
     * - `/mcp-tools/**` 工具回放端点（springdoc 会把 MCP 请求的 Authorization 转发到这里）。
     */
    private static boolean isProtectedPath(String path) {
        return path != null && (path.startsWith("/v1/") || isInboundMcpPath(path));
    }

    private static boolean isInboundMcpPath(String path) {
        return path != null && (path.equals("/mcp")
                || path.startsWith("/mcp/")
                || path.equals("/mcp-tools")
                || path.startsWith("/mcp-tools/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String path = request.getServletPath();
        if (isInboundMcpPath(path) && !inboundMcpEnabled) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        String rawKey = extractBearerToken(request);
        ApiKeyPrincipal principal = apiKeyService.authenticate(rawKey);
        if (principal == null) {
            // 无效 key 在进入 MVC 之前就被拒绝：必须在这里按来源 IP 限流，
            // 否则匿名客户端可以无限次猜测/撞库，每次都要查一次数据库。
            if (rateLimitInterceptor != null
                    && !rateLimitInterceptor.allowAnonymous("api-key-auth", request.getRemoteAddr())) {
                OpenAiErrors.write(response, 429, objectMapper,
                        "Too many failed authentication attempts", "rate_limit_error", "rate_limit_exceeded");
                return;
            }
            OpenAiErrors.write(response, 401, objectMapper,
                    "Invalid or expired API key", "invalid_request_error", "invalid_api_key");
            return;
        }
        boolean requiresChatScope = COMPLETIONS_PATH.equals(path)
                || isInboundMcpPath(path);
        if (requiresChatScope && !principal.hasScope("chat:write")) {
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
