package com.nailinai.ragent.entity;

import com.nailinai.ragent.framework.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
public class UserMemory extends BaseEntity {

    private Long userId;
    private String memoryType;
    private String content;
    private BigDecimal confidence;
    private String sourceRunId;
    private LocalDateTime lastUsedAt;
    private LocalDateTime expiresAt;
}