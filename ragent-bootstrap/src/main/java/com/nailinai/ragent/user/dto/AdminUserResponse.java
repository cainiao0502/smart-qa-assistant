package com.nailinai.ragent.user.dto;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/** 管理端用户视图：只暴露管理所需字段，永不返回 passwordHash。 */
@Data
@Builder
public class AdminUserResponse {

    private Long id;
    private String username;
    /** admin / user */
    private String role;
    private Boolean enabled;
    /** 当前是否处于登录失败锁定期内 */
    private Boolean locked;
    private Integer failedLoginAttempts;
    private LocalDateTime lockedUntil;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
