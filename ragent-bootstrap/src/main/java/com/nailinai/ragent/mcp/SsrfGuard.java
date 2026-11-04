package com.nailinai.ragent.mcp;

import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * MCP HTTP/SSE 地址的 SSRF 防护。
 *
 * <p>管理员配置的 MCP Server 是「受信输入」不成立：配置可能被误填、被低权限账号篡改，
 * 或 server 返回的 SSE endpoint 指向内网。这里在每次请求前解析 DNS 并阻断
 * loopback / 私网 / link-local（含云元数据 169.254.169.254）/ 组播 / IPv6 ULA。</p>
 *
 * <p>{@code app.mcp.ssrf-allowlist} 可按主机名精确放行内网自建 MCP；不支持 CIDR，
 * 避免把「放行一个内网服务」扩大成「放行整个私网」。</p>
 */
@Component
public class SsrfGuard {

    private static final Logger log = LoggerFactory.getLogger(SsrfGuard.class);

    private final List<String> allowlist;

    public SsrfGuard(@Value("${app.mcp.ssrf-allowlist:}") String allowlist) {
        this.allowlist = Arrays.stream(allowlist == null ? new String[0] : allowlist.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(value -> value.toLowerCase(Locale.ROOT))
                .toList();
    }

    public void assertSafe(String url) {
        if (url == null || url.isBlank()) {
            return;
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "MCP URL is invalid: " + url);
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "MCP URL scheme must be http/https: " + url);
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "MCP URL host is missing: " + url);
        }
        if (isAllowlisted(host)) {
            return;
        }
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            for (InetAddress address : addresses) {
                if (isBlocked(address)) {
                    log.warn("Blocked SSRF attempt to host={} address={}", host, address.getHostAddress());
                    throw new BusinessException(ErrorCode.BAD_REQUEST,
                            "MCP URL points to a private or local address and is blocked: " + host);
                }
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "MCP URL host cannot be resolved safely: " + host);
        }
    }

    private boolean isAllowlisted(String host) {
        String normalized = host.toLowerCase(Locale.ROOT);
        return allowlist.stream().anyMatch(allowed ->
                normalized.equals(allowed) || normalized.endsWith("." + allowed));
    }

    private boolean isBlocked(InetAddress address) {
        if (address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        // IPv6 ULA fc00::/7
        return bytes.length == 16 && (bytes[0] & 0xfe) == 0xfc;
    }
}