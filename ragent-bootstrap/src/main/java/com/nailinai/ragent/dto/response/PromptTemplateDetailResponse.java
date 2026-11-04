package com.nailinai.ragent.dto.response;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Data
@Builder
public class PromptTemplateDetailResponse {

    private String key;
    private String label;
    private Integer activeVersion;
    private boolean customized;
    private String content;
    private String defaultContent;
    private Set<String> requiredVariables;
    private Set<String> allowedVariables;
    private LocalDateTime updatedAt;
    private List<PromptTemplateVersionResponse> versions;
}