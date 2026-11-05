package com.nailinai.ragent.config;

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
 * 含敏感配置的接口禁止中间层缓存。
 *
 * <p>MCP 配置响应即使已脱敏，也会暴露第三方服务地址、命令与键名；
 * 加 {@code Cache-Control: no-store} 避免代理/浏览器把管理端响应写入磁盘缓存。</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 30)
public class NoStoreHeaderFilter extends OncePerRequestFilter {

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path == null || !(path.startsWith("/api/mcp") || path.startsWith("/api/api-keys"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Pragma", "no-cache");
        filterChain.doFilter(request, response);
    }
}
