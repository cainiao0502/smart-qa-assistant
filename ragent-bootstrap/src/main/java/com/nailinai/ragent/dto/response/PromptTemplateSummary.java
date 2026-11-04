package com.nailinai.ragent.dto.response;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.Set;

@Data
@Builder
public class PromptTemplateSummary {

    private String key;
    private String label;
    private Integer activeVersion;
    private boolean customized;
    private LocalDateTime updatedAt;
    private Set<String> requiredVariables;
    private Set<String> allowedVariables;
}