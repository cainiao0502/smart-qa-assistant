package com.nailinai.ragent.metrics;

import com.nailinai.ragent.dto.response.MetricsOverviewResponse;
import com.nailinai.ragent.dto.response.MetricsTimeseriesPoint;
import com.nailinai.ragent.dto.response.UsageSummaryResponse;

import java.time.LocalDateTime;
import java.util.List;

public interface MetricsService {

    MetricsOverviewResponse overview(LocalDateTime from, LocalDateTime to);

    List<MetricsTimeseriesPoint> timeseries(String metric, String bucket, LocalDateTime from, LocalDateTime to);

    UsageSummaryResponse userUsage(Long userId, LocalDateTime from, LocalDateTime to);
}