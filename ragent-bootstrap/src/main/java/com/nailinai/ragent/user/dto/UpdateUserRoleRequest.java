package com.nailinai.ragent.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

@Data
public class UpdateUserRoleRequest {

    @NotBlank(message = "角色不能为空")
    @Pattern(regexp = "(?i)admin|user", message = "角色必须是 admin 或 user")
    private String role;
}
