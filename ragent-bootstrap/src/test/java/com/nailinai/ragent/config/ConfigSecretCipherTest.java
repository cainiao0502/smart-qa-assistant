package com.nailinai.ragent.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConfigSecretCipherTest {

    private static final String SECRET = Base64.getEncoder()
            .encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));

    @Test
    @DisplayName("未配置 secret：isConfigured=false，读写 fail-closed")
    void missingSecretFailsClosed() {
        ConfigSecretCipher cipher = new ConfigSecretCipher("");

        assertThat(cipher.isConfigured()).isFalse();
        assertThatThrownBy(cipher::requireConfigured)
                .isInstanceOf(ConfigSecretMissingException.class)
                .hasMessageContaining("not configured");
        assertThatThrownBy(() -> cipher.encrypt("sk-test", 1L))
                .isInstanceOf(ConfigSecretMissingException.class);
    }

    @Test
    @DisplayName("非法 secret（长度/Base64）不启用加密")
    void invalidSecretIsRejected() {
        assertThat(new ConfigSecretCipher("not-base64").isConfigured()).isFalse();
        assertThat(new ConfigSecretCipher(Base64.getEncoder()
                .encodeToString("too-short".getBytes(StandardCharsets.UTF_8))).isConfigured()).isFalse();
    }

    @Test
    @DisplayName("AES-GCM 加解密 roundtrip，密文带版本前缀且不含明文")
    void encryptDecryptRoundTrip() {
        ConfigSecretCipher cipher = new ConfigSecretCipher(SECRET);

        String encrypted = cipher.encrypt("sk-rag-secret", 42L);

        assertThat(encrypted).startsWith("v1:");
        assertThat(encrypted).doesNotContain("sk-rag-secret");
        assertThat(cipher.decrypt(encrypted, 42L)).isEqualTo("sk-rag-secret");
    }

    @Test
    @DisplayName("AAD 绑定候选 id：换 id 解密失败")
    void aadBindsCandidateId() {
        ConfigSecretCipher cipher = new ConfigSecretCipher(SECRET);
        String encrypted = cipher.encrypt("sk-rag-secret", 42L);

        assertThatThrownBy(() -> cipher.decrypt(encrypted, 43L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Failed to decrypt");
    }

    @Test
    @DisplayName("篡改密文解密失败，不泄露密文内容")
    void tamperedCiphertextFails() {
        ConfigSecretCipher cipher = new ConfigSecretCipher(SECRET);
        String encrypted = cipher.encrypt("sk-rag-secret", 42L);
        String tampered = encrypted.substring(0, encrypted.length() - 2) + "AA";

        assertThatThrownBy(() -> cipher.decrypt(tampered, 42L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Failed to decrypt");
    }

    @Test
    @DisplayName("掩码只保留前 4/后 4 字符")
    void maskKeepsEdgesOnly() {
        assertThat(ConfigSecretCipher.mask("sk-rag-1234567890")).isEqualTo("sk-r****7890");
        assertThat(ConfigSecretCipher.mask("short")).isEqualTo("****");
        assertThat(ConfigSecretCipher.mask("")).isNull();
    }
}