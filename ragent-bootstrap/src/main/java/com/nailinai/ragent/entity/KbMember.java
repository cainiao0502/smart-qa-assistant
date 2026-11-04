package com.nailinai.ragent.entity;

import lombok.Data;

import java.time.LocalDateTime;

/** 知识库成员（owner 之外的用户），role 取 VIEWER / EDITOR。 */
@Data
public class KbMember {

    private Long kbId;
    private Long userId;
    private String role;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}