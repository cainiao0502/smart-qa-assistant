package com.nailinai.ragent.mcp;

import com.nailinai.ragent.framework.common.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SsrfGuardTest {

    @Test
    @DisplayName("loopback / 私网 / link-local / 云元数据：阻断")
    void privateAddresses_shouldBeBlocked() {
        SsrfGuard guard = new SsrfGuard("");

        assertThatThrownBy(() -> guard.assertSafe("http://127.0.0.1:8080/mcp"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> guard.assertSafe("http://10.0.0.1/mcp"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> guard.assertSafe("http://192.168.1.10/mcp"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> guard.assertSafe("http://169.254.169.254/latest/meta-data"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> guard.assertSafe("http://[::1]/mcp"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("公网字面地址：放行")
    void publicAddress_shouldPass() {
        assertThatCode(() -> new SsrfGuard("").assertSafe("https://8.8.8.8/mcp"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("allowlist 精确放行内网主机")
    void allowlistedHost_shouldPass() {
        assertThatCode(() -> new SsrfGuard("127.0.0.1, internal.example.com")
                .assertSafe("http://127.0.0.1:8080/mcp"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("非 http/https scheme：拒绝")
    void nonHttpScheme_shouldBeRejected() {
        assertThatThrownBy(() -> new SsrfGuard("").assertSafe("file:///etc/passwd"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> new SsrfGuard("").assertSafe("ftp://example.com/mcp"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("IPv4-mapped IPv6 与 CGNAT/特殊网段：同样阻断")
    void mappedAndSpecialRanges_shouldBeBlocked() {
        SsrfGuard guard = new SsrfGuard("");

        assertThatThrownBy(() -> guard.assertSafe("http://[::ffff:127.0.0.1]/mcp"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> guard.assertSafe("http://[::ffff:169.254.169.254]/mcp"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> guard.assertSafe("http://100.64.0.1/mcp"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> guard.assertSafe("http://198.18.0.1/mcp"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> guard.assertSafe("http://0.0.0.0/mcp"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> guard.assertSafe("http://[::]/mcp"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("公网 IPv6：放行")
    void publicIpv6_shouldPass() {
        assertThatCode(() -> new SsrfGuard("").assertSafe("https://[2001:4860:4860::8888]/mcp"))
                .doesNotThrowAnyException();
    }
}