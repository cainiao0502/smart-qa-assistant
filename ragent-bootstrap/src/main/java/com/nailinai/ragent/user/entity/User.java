package com.nailinai.ragent.user.entity;

import com.nailinai.ragent.framework.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
public class User extends BaseEntity {

    private String username;
    private String passwordHash;
    private String role;
    /** 账号是否启用；停用后禁止登录并吊销会话与 API Key。 */
    private Boolean enabled;
    /** 连续登录失败次数；成功登录后清零。 */
    private Integer failedLoginAttempts;
    /** 锁定截止时间；为空或已过期表示未锁定。 */
    private LocalDateTime lockedUntil;
}