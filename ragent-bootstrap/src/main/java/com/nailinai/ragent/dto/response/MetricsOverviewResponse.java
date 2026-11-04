package com.nailinai.ragent.dto.response;

import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;

/** 管理员仪表盘概览：运行量、成功率、成本、延迟与反馈。 */
@Data
@Builder
public class MetricsOverviewResponse {

    private long runs;
    /** SUCCESS / PARTIAL / CANCELLED：有产出的结束 */
    private long completed;
    private long failed;
    /** completed / runs；无运行时为 0 */
    private double successRate;
    private long inputTokens;
    private long outputTokens;
    private BigDecimal costUsd;
    private double avgDurationMs;
    private double p95DurationMs;
    private long positiveFeedback;
    private long negativeFeedback;
    /** positive / (positive + negative)；无反馈时为 0 */
    private double positiveRate;
    /** 查询时间范围（ISO-8601），前端用于展示口径 */
    private String from;
    private String to;
}