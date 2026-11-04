package com.nailinai.ragent.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class CreateModelCandidateRequest {

    @NotBlank(message = "role is required")
    @Pattern(regexp = "primary|utility|judge", message = "role must be primary, utility or judge")
    private String role;

    @NotBlank(message = "provider is required")
    @Size(max = 64, message = "provider must not exceed 64 characters")
    private String provider;

    @NotBlank(message = "baseUrl is required")
    @Size(max = 512, message = "baseUrl must not exceed 512 characters")
    private String baseUrl;

    @NotBlank(message = "apiKey is required")
    private String apiKey;

    @NotBlank(message = "model is required")
    @Size(max = 128, message = "model must not exceed 128 characters")
    private String model;

    @Min(value = 1, message = "priority must be >= 1")
    @Max(value = 10000, message = "priority must be <= 10000")
    private Integer priority = 100;

    private Boolean enabled = true;
}