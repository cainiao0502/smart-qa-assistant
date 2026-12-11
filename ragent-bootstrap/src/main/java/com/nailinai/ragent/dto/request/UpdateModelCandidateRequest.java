package com.nailinai.ragent.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class UpdateModelCandidateRequest {

    @NotBlank(message = "role is required")
    @Pattern(regexp = "primary|utility|judge|embedding",
            message = "role must be primary, utility, judge or embedding")
    private String role;

    @NotBlank(message = "provider is required")
    @Size(max = 64, message = "provider must not exceed 64 characters")
    private String provider;

    @NotBlank(message = "baseUrl is required")
    @Size(max = 512, message = "baseUrl must not exceed 512 characters")
    private String baseUrl;

    /** 为空 = 保留原密钥；非空 = 重新加密覆盖。 */
    private String apiKey;

    /** true = 清除密钥（与 apiKey 同时出现时以清除为准）。 */
    private boolean clearApiKey;

    @NotBlank(message = "model is required")
    @Size(max = 128, message = "model must not exceed 128 characters")
    private String model;

    @Pattern(regexp = "OPENAI|ANTHROPIC", message = "protocol must be OPENAI or ANTHROPIC")
    private String protocol = "OPENAI";

    @Pattern(regexp = "CHAT|EMBEDDING", message = "capability must be CHAT or EMBEDDING")
    private String capability = "CHAT";

    @Min(value = 1, message = "dimension must be >= 1")
    @Max(value = 65536, message = "dimension must be <= 65536")
    private Integer dimension;

    @Min(value = 1, message = "priority must be >= 1")
    @Max(value = 10000, message = "priority must be <= 10000")
    private Integer priority = 100;

    private Boolean enabled = true;
}