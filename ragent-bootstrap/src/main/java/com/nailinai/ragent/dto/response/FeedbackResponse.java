package com.nailinai.ragent.dto.response;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
public class FeedbackResponse {

    private String runId;
    private Integer rating;
    private List<String> reasonCodes;
    private String comment;
    private LocalDateTime updatedAt;
}