package com.nailinai.ragent.dto.response;

import lombok.Builder;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
@Builder
public class ModelReloadResponse {

    /** db / mixed / env */
    private String source;
    private int primaryCount;
    private int embeddingCount;
    private Map<String, Integer> roleCounts;
    private List<String> warnings;
}