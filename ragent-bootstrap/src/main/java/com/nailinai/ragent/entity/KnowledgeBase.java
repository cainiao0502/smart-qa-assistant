package com.nailinai.ragent.entity;

import com.nailinai.ragent.framework.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class KnowledgeBase extends BaseEntity {

    private String name;
    private String description;
    private Long ownerUserId;
    /** 普通用户是否可检索；仅管理员可改，默认 false。 */
    private Boolean userRetrievable;
}
