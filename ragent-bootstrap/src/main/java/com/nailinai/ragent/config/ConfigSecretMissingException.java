package com.nailinai.ragent.config;

/**
 * {@code APP_CONFIG_SECRET} 未配置或格式非法。
 *
 * <p>写模型密钥、reload DB 候选时抛出；控制器映射为 503。启动期读到 DB 候选时抛出会让
 * 应用启动失败（fail-closed），绝不静默回落到 env 模型。</p>
 */
public class ConfigSecretMissingException extends RuntimeException {

    public ConfigSecretMissingException(String message) {
        super(message);
    }
}