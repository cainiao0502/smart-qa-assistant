package com.nailinai.ragent.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 敏感配置的 AES-GCM 加解密（模型候选 API Key、MCP 第三方凭据等）。
 *
 * <p>{@code APP_CONFIG_SECRET} 必须是 Base64 编码的 32 字节；密文格式
 * {@code v1:base64(iv(12) || ciphertext)}，AAD 由调用方传入的上下文串绑定
 * （模型候选为 {@code model_candidate:{id}}，MCP 为 {@code mcp:{id}:{field}}）。
 * 未配置/格式非法时只允许使用 env 配置；任何写密钥或读取密文的路径都 fail-closed。</p>
 */
@Component
public class ConfigSecretCipher {

    private static final String PREFIX = "v1:";
    private static final int KEY_BYTES = 32;
    private static final int IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;

    private final SecretKeySpec key;
    private final String configurationError;
    private final SecureRandom secureRandom = new SecureRandom();

    public ConfigSecretCipher(@Value("${app.config.secret:}") String secret) {
        SecretKeySpec parsedKey = null;
        String error = null;
        if (!StringUtils.hasText(secret)) {
            error = "APP_CONFIG_SECRET is not configured";
        } else {
            try {
                byte[] decoded = Base64.getDecoder().decode(secret.trim());
                if (decoded.length != KEY_BYTES) {
                    error = "APP_CONFIG_SECRET must be Base64-encoded 32 bytes";
                } else {
                    parsedKey = new SecretKeySpec(decoded, "AES");
                }
            } catch (IllegalArgumentException ex) {
                error = "APP_CONFIG_SECRET must be Base64-encoded 32 bytes";
            }
        }
        this.key = parsedKey;
        this.configurationError = error;
    }

    public boolean isConfigured() {
        return key != null;
    }

    public void requireConfigured() {
        if (key == null) {
            throw new ConfigSecretMissingException(configurationError);
        }
    }

    public String encrypt(String plaintext, long candidateId) {
        return encrypt(plaintext, "model_candidate:" + candidateId);
    }

    /** 通用加密：aadContext 绑定密文用途，解密时必须一致。 */
    public String encrypt(String plaintext, String aadContext) {
        requireConfigured();
        if (!StringUtils.hasText(plaintext)) {
            throw new IllegalArgumentException("secret must not be blank");
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            secureRandom.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            cipher.updateAAD(aad(aadContext));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
            return PREFIX + Base64.getEncoder().encodeToString(combined);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to encrypt secret", ex);
        }
    }

    public String decrypt(String encrypted, long candidateId) {
        return decrypt(encrypted, "model_candidate:" + candidateId);
    }

    /** 通用解密：aadContext 必须与加密时一致。 */
    public String decrypt(String encrypted, String aadContext) {
        requireConfigured();
        if (!StringUtils.hasText(encrypted) || !encrypted.startsWith(PREFIX)) {
            throw new IllegalStateException("Unsupported encrypted secret format");
        }
        try {
            byte[] combined = Base64.getDecoder().decode(encrypted.substring(PREFIX.length()));
            if (combined.length <= IV_BYTES) {
                throw new IllegalStateException("Encrypted secret is truncated");
            }
            byte[] iv = new byte[IV_BYTES];
            System.arraycopy(combined, 0, iv, 0, IV_BYTES);
            byte[] ciphertext = new byte[combined.length - IV_BYTES];
            System.arraycopy(combined, IV_BYTES, ciphertext, 0, ciphertext.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            cipher.updateAAD(aad(aadContext));
            return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            // 不把密文/密钥拼进消息：只保留失败类型
            throw new IllegalStateException("Failed to decrypt secret", ex);
        }
    }

    /** 列表展示用掩码：保留前 4/后 4 字符，短 key 全掩码。 */
    public static String mask(String plaintext) {
        if (!StringUtils.hasText(plaintext)) {
            return null;
        }
        String trimmed = plaintext.trim();
        if (trimmed.length() <= 8) {
            return "****";
        }
        return trimmed.substring(0, 4) + "****" + trimmed.substring(trimmed.length() - 4);
    }

    private byte[] aad(String aadContext) {
        return aadContext.getBytes(StandardCharsets.UTF_8);
    }
}