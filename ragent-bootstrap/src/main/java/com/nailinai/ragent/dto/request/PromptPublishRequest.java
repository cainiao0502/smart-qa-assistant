package com.nailinai.ragent.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class PromptPublishRequest {

    @NotBlank(message = "content is required")
    private String content;

    @Size(max = 200, message = "note must not exceed 200 characters")
    private String note;
}