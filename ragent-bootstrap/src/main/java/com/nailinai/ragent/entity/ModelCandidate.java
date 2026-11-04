package com.nailinai.ragent.entity;

import com.nailinai.ragent.framework.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * DB 管理的聊天模型候选。
 *
 * <p>密钥只存 AES-GCM 密文与掩码；原始 key 仅在创建/更新请求中出现，不落库、不回显。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class ModelCandidate extends BaseEntity {

    public static final String ROLE_PRIMARY = "primary";
    public static final String ROLE_UTILITY = "utility";
    public static final String ROLE_JUDGE = "judge";

    private String role;
    private String provider;
    private String baseUrl;
    private String apiKeyCipher;
    private String apiKeyMask;
    private String model;
    private Integer priority;
    private Boolean enabled;
    private Long createdBy;
}