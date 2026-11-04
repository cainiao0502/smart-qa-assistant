package com.nailinai.ragent.dto.response;

import lombok.Builder;
import lombok.Data;

import java.util.Set;

@Data
@Builder
public class PromptPreviewResponse {

    private String rendered;
    private Set<String> missingVariables;
}