package com.nailinai.ragent.dto.response;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class ModelCandidateResponse {

    private Long id;
    private String role;
    private String provider;
    private String baseUrl;
    private String model;
    /** OPENAI / ANTHROPIC */
    private String protocol;
    /** CHAT / EMBEDDING */
    private String capability;
    /** Embedding 维度；CHAT 候选为空 */
    private Integer dimension;
    /** 只返回掩码，永不返回密文或原始 key。 */
    private String apiKeyMask;
    private Integer priority;
    private Boolean enabled;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}