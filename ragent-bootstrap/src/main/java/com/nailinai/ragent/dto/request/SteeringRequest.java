package com.nailinai.ragent.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 运行中插话请求：只影响当前 run 的后续决策，不改变系统提示与审批策略。 */
@Data
public class SteeringRequest {

    @NotBlank(message = "message is required")
    @Size(max = 500, message = "message must be at most 500 characters")
    private String message;
}