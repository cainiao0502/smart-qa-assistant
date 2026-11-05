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
 * loopback / 私网 / link-local（含云元数据 169.254.169.254）/ 组播 / IPv6 ULA，
 * 以及容易被忽略的网段：CGNAT 100.64/10、IPv4-mapped IPv6、NAT64/6to4/Teredo。</p>
 *
 * <p><b>关于 DNS rebinding：</b>校验与 {@code HttpClient} 连接都由本 JVM 的
 * {@link InetAddress} 缓存承担解析，正缓存 TTL（默认 30s）内的第二次解析会复用
 * 已校验的地址，因此「检查时公网、连接时内网」的窗口被限制在缓存过期瞬间。
 * 要彻底消除需要自定义 DNS 解析器/连接器（java.net.http 不支持按请求固定目标 IP，
 * 而改写 URI 为 IP 会破坏 TLS SNI 与 vhost），当前风险为管理员配置面，暂按此处理。</p>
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
        return isBlockedBytes(address.getAddress());
    }

    private boolean isBlockedBytes(byte[] bytes) {
        if (bytes.length == 4) {
            return isBlockedIpv4(bytes);
        }
        if (bytes.length != 16) {
            return false;
        }
        // IPv4-mapped IPv6（::ffff:a.b.c.d）：内嵌的是 IPv4，必须按 IPv4 规则再判一次，
        // 否则 ::ffff:127.0.0.1 会绕过 isLoopbackAddress 的判断
        boolean mapped = true;
        for (int i = 0; i < 10; i++) {
            if (bytes[i] != 0) {
                mapped = false;
                break;
            }
        }
        if (mapped && (bytes[10] & 0xff) == 0xff && (bytes[11] & 0xff) == 0xff) {
            return isBlockedIpv4(new byte[]{bytes[12], bytes[13], bytes[14], bytes[15]});
        }
        // 未指定地址 ::
        boolean allZero = true;
        for (byte b : bytes) {
            if (b != 0) {
                allZero = false;
                break;
            }
        }
        if (allZero) {
            return true;
        }
        // IPv6 ULA fc00::/7
        if ((bytes[0] & 0xfe) == 0xfc) {
            return true;
        }
        // NAT64 64:ff9b::/96 与 6to4 2002::/16 可内嵌任意 IPv4（含内网）
        if ((bytes[0] & 0xff) == 0x00 && (bytes[1] & 0xff) == 0x64
                && (bytes[2] & 0xff) == 0xff && (bytes[3] & 0xff) == 0x9b) {
            return true;
        }
        if ((bytes[0] & 0xff) == 0x20 && (bytes[1] & 0xff) == 0x02) {
            return true;
        }
        // Teredo 2001:0000::/32
        return (bytes[0] & 0xff) == 0x20 && (bytes[1] & 0xff) == 0x01
                && bytes[2] == 0 && bytes[3] == 0;
    }

    private boolean isBlockedIpv4(byte[] bytes) {
        int a = bytes[0] & 0xff;
        int b = bytes[1] & 0xff;
        int c = bytes[2] & 0xff;
        // 0.0.0.0/8（本网络）
        if (a == 0) {
            return true;
        }
        // 100.64.0.0/10（CGNAT，isSiteLocalAddress 不覆盖）
        if (a == 100 && b >= 64 && b <= 127) {
            return true;
        }
        // 198.18.0.0/15（基准测试网段）
        if (a == 198 && (b == 18 || b == 19)) {
            return true;
        }
        // 192.0.0.0/24（IETF 协议分配）
        if (a == 192 && b == 0 && c == 0) {
            return true;
        }
        // 255.255.255.255 广播
        return a == 255 && b == 255 && c == 255;
    }
}