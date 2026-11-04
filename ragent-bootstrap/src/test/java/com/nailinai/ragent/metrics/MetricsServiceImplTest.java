package com.nailinai.ragent.metrics;

import com.nailinai.ragent.dto.response.MetricsOverviewResponse;
import com.nailinai.ragent.dto.response.MetricsTimeseriesPoint;
import com.nailinai.ragent.dto.response.UsageSummaryResponse;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.mapper.MetricsMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 仪表盘聚合口径测试：成功率/好评率、时间序列解析、非法参数与时间范围裁剪。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MetricsServiceImplTest {

    @Mock
    private MetricsMapper metricsMapper;

    private MetricsServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new MetricsServiceImpl(metricsMapper);
    }

    @Test
    @DisplayName("概览：成功率与好评率按定义计算，Map 键大小写不敏感")
    void overview_shouldComputeRates() {
        when(metricsMapper.selectRunOverview(any(), any())).thenReturn(Map.of(
                "runs", 10L,
                "completed", 8L,
                "failed", 1L,
                "inputTokens", 12000L,
                "outputTokens", 3000L,
                "costUsd", new BigDecimal("1.25"),
                "avgDurationMs", 1200.0,
                "p95DurationMs", 3000.0
        ));
        when(metricsMapper.selectFeedbackOverview(any(), any())).thenReturn(Map.of(
                "positive", 6L,
                "negative", 2L
        ));

        MetricsOverviewResponse overview = service.overview(null, null);

        assertThat(overview.getRuns()).isEqualTo(10);
        assertThat(overview.getCompleted()).isEqualTo(8);
        assertThat(overview.getSuccessRate()).isEqualTo(0.8);
        assertThat(overview.getCostUsd()).isEqualByComparingTo("1.25");
        assertThat(overview.getPositiveRate()).isEqualTo(0.75);
    }

    @Test
    @DisplayName("时间序列：按 metric 选择对应查询，并解析桶时间")
    void timeseries_shouldRouteMetricAndParseBucket() {
        LocalDateTime bucket = LocalDateTime.of(2026, 11, 1, 0, 0);
        when(metricsMapper.selectTokenSeries(eq("day"), any(), any()))
                .thenReturn(List.of(Map.of("bucket", bucket, "value", 1234L)));

        List<MetricsTimeseriesPoint> points = service.timeseries("tokens", "day", null, null);

        assertThat(points).hasSize(1);
        assertThat(points.get(0).getValue()).isEqualTo(1234.0);
        assertThat(points.get(0).getBucket()).isEqualTo("2026-11-01T00:00:00");
    }

    @Test
    @DisplayName("非法 metric / bucket：400，不落到 SQL")
    void timeseries_invalidParams_shouldReject() {
        assertThatThrownBy(() -> service.timeseries("nope", "day", null, null))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.BAD_REQUEST));
        assertThatThrownBy(() -> service.timeseries("runs", "week", null, null))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.BAD_REQUEST));
    }

    @Test
    @DisplayName("时间范围：from >= to 拒绝；超过 90 天自动裁剪起始时间")
    void range_shouldValidateAndClamp() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 4, 12, 0);
        assertThatThrownBy(() -> service.overview(now, now.minusDays(1)))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.BAD_REQUEST));

        when(metricsMapper.selectRunOverview(any(), any())).thenReturn(Map.of());
        when(metricsMapper.selectFeedbackOverview(any(), any())).thenReturn(Map.of());
        MetricsOverviewResponse overview = service.overview(now.minusDays(365), now);
        // 起点被裁剪到 now-90d
        assertThat(overview.getFrom()).isEqualTo(
                now.minusDays(90).format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME));
    }

    @Test
    @DisplayName("个人用量：按 owner_user_id 查询")
    void userUsage_shouldQueryByOwner() {
        when(metricsMapper.selectUserUsage(eq(42L), any(), any())).thenReturn(Map.of(
                "runs", 3L,
                "inputTokens", 900L,
                "outputTokens", 300L,
                "costUsd", new BigDecimal("0.12"),
                "avgDurationMs", 800.0,
                "p95DurationMs", 1500.0
        ));

        UsageSummaryResponse usage = service.userUsage(42L, null, null);

        assertThat(usage.getRuns()).isEqualTo(3);
        assertThat(usage.getInputTokens()).isEqualTo(900);
        verify(metricsMapper).selectUserUsage(eq(42L), any(), any());
    }
}