package com.nailinai.ragent.dto.response;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class KnowledgeBaseResponse {

    private Long id;
    private String name;
    private String description;
    private LocalDateTime createdAt;
    /** 当前登录用户在该库上的角色：OWNER / EDITOR / VIEWER */
    private String role;
    private Long ownerUserId;
    /** 普通用户是否可检索（管理员开关） */
    private Boolean userRetrievable;
}
