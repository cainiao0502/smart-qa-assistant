package com.nailinai.ragent.dto.response;

import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;

/** 普通用户查看自己的用量（GET /api/me/usage）。 */
@Data
@Builder
public class UsageSummaryResponse {

    private long runs;
    private long inputTokens;
    private long outputTokens;
    private BigDecimal costUsd;
    private double avgDurationMs;
    private double p95DurationMs;
    private String from;
    private String to;
}