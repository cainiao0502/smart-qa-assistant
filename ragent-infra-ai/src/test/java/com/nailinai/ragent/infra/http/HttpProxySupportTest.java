package com.nailinai.ragent.infra.http;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HttpProxySupportTest {

    @Test
    @DisplayName("NO_PROXY 匹配 localhost / 127.0.0.1 / 域名后缀 / 通配符")
    void bypassMatchesNoProxyEntries() {
        String noProxy = "localhost, 127.0.0.1, .local, internal.example.com, *";

        assertThat(HttpProxySupport.shouldBypassProxy("localhost", noProxy)).isTrue();
        assertThat(HttpProxySupport.shouldBypassProxy("127.0.0.1", noProxy)).isTrue();
        assertThat(HttpProxySupport.shouldBypassProxy("stub.local", noProxy)).isTrue();
        assertThat(HttpProxySupport.shouldBypassProxy("api.internal.example.com", noProxy)).isTrue();
        assertThat(HttpProxySupport.shouldBypassProxy("anything.example.com", "*")).isTrue();
    }

    @Test
    @DisplayName("不在 NO_PROXY 列表/空列表时不 bypass")
    void doesNotBypassUnlistedHosts() {
        assertThat(HttpProxySupport.shouldBypassProxy("api.openai.com", "localhost,127.0.0.1")).isFalse();
        assertThat(HttpProxySupport.shouldBypassProxy("localhost", "")).isFalse();
        assertThat(HttpProxySupport.shouldBypassProxy(null, "localhost")).isFalse();
    }

    @Test
    @DisplayName("hostOf 解析 URL 主机，非法 URL 返回 null")
    void hostOfParsesUrl() {
        assertThat(HttpProxySupport.hostOf("http://127.0.0.1:19090/v1")).isEqualTo("127.0.0.1");
        assertThat(HttpProxySupport.hostOf("not a url")).isNull();
        assertThat(HttpProxySupport.hostOf("")).isNull();
    }
}