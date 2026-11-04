package com.nailinai.ragent.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 仪表盘时间序列上的一个桶（day/hour）。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MetricsTimeseriesPoint {

    /** 桶起点（ISO-8601） */
    private String bucket;
    private double value;
}