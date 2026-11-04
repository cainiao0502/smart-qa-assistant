package com.nailinai.ragent.entity;

import com.nailinai.ragent.framework.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class AuditLog extends BaseEntity {

    private Long actorUserId;
    private String action;
    private String resourceType;
    private String resourceId;
    /** 参数摘要的 SHA-256，避免把完整参数（可能含敏感信息）落库 */
    private String argsHash;
    private String resultStatus;
    private String traceId;
    /** 脱敏后的补充信息 JSON */
    private String detailJson;
}