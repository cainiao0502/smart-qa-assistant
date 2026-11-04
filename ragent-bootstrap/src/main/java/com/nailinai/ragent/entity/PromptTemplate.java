package com.nailinai.ragent.entity;

import com.nailinai.ragent.framework.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * Prompt 模板的版本化记录。
 *
 * <p>同一 {@code templateKey} 下版本号递增，只有一条 {@code ACTIVE}；归档版本保留用于回滚。
 * 内容不 seed，无 ACTIVE 行时由 {@code PromptDefaults} 提供默认值。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class PromptTemplate extends BaseEntity {

    private String templateKey;
    private Integer version;
    private String content;
    private String checksum;
    private String status;
    private String note;
    private Long createdBy;
    private LocalDateTime activatedAt;
}