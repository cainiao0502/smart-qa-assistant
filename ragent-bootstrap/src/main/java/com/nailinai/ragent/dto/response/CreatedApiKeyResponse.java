package com.nailinai.ragent.dto.response;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 创建响应：{@code apiKey} 只在这里返回一次，后续接口只给 {@code keyPrefix}。
 */
@Data
@Builder
public class CreatedApiKeyResponse {

    private Long id;
    private String name;
    private String keyPrefix;
    private String scopes;
    private LocalDateTime lastUsedAt;
    private LocalDateTime expiresAt;
    private LocalDateTime revokedAt;
    private LocalDateTime createdAt;
    /** 原始 key，仅创建时返回一次 */
    private String apiKey;
}