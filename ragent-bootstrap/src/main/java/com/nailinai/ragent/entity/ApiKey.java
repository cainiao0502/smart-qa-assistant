package com.nailinai.ragent.entity;

import com.nailinai.ragent.framework.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * API Key 记录。
 *
 * <p>不保存原始 key：{@code keyHash = SHA-256(rawKey)}；原始值只在创建响应返回一次。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class ApiKey extends BaseEntity {

    private Long userId;
    private String name;
    /** 用于列表展示的前缀（含 {@code sk-rag-}） */
    private String keyPrefix;
    private String keyHash;
    /** 空格分隔的 scope，例如 {@code chat:write} */
    private String scopes;
    private LocalDateTime lastUsedAt;
    private LocalDateTime expiresAt;
    private LocalDateTime revokedAt;
}