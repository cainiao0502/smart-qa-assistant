package com.nailinai.ragent.user.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class UpdateUserStatusRequest {

    @NotNull(message = "enabled 不能为空")
    private Boolean enabled;
}
