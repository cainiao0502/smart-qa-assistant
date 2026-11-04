package com.nailinai.ragent.metrics;

import com.nailinai.ragent.dto.response.MetricsOverviewResponse;
import com.nailinai.ragent.dto.response.MetricsTimeseriesPoint;
import com.nailinai.ragent.dto.response.UsageSummaryResponse;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.mapper.MetricsMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 仪表盘聚合服务。
 *
 * <p>口径与边界：</p>
 * <ul>
 *   <li>时间范围默认最近 7 天；最长 90 天（防止一次查询拖垮库/返回巨量时间点）；</li>
 *   <li>metric / bucket 走白名单，非法值直接 400，不做「猜你想查什么」；</li>
 *   <li>成功率分母是 runs（含 RUNNING / INTERRUPTED），所以进行中的运行会拉低成功率——
 *       这是有意的：看板要反映「用户发起后真实拿到结果的比例」，而不是只统计已结束的。</li>
 * </ul>
 */
@Service
public class MetricsServiceImpl implements MetricsService {

    private static final Set<String> ALLOWED_METRICS = Set.of("runs", "tokens", "cost", "feedback");
    private static final Set<String> ALLOWED_BUCKETS = Set.of("hour", "day");
    private static final int DEFAULT_DAYS = 7;
    private static final int MAX_DAYS = 90;

    private final MetricsMapper metricsMapper;

    public MetricsServiceImpl(MetricsMapper metricsMapper) {
        this.metricsMapper = metricsMapper;
    }

    @Override
    public MetricsOverviewResponse overview(LocalDateTime from, LocalDateTime to) {
        TimeRange range = resolveRange(from, to);
        Map<String, Object> run = metricsMapper.selectRunOverview(range.from(), range.to());
        Map<String, Object> feedback = metricsMapper.selectFeedbackOverview(range.from(), range.to());

        long runs = longValue(run, "runs");
        long completed = longValue(run, "completed");
        long failed = longValue(run, "failed");
        long positive = longValue(feedback, "positive");
        long negative = longValue(feedback, "negative");
        return MetricsOverviewResponse.builder()
                .runs(runs)
                .completed(completed)
                .failed(failed)
                .successRate(runs == 0 ? 0.0 : round((double) completed / runs))
                .inputTokens(longValue(run, "inputTokens"))
                .outputTokens(longValue(run, "outputTokens"))
                .costUsd(decimalValue(run, "costUsd"))
                .avgDurationMs(doubleValue(run, "avgDurationMs"))
                .p95DurationMs(doubleValue(run, "p95DurationMs"))
                .positiveFeedback(positive)
                .negativeFeedback(negative)
                .positiveRate(positive + negative == 0 ? 0.0 : round((double) positive / (positive + negative)))
                .from(range.from().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                .to(range.to().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                .build();
    }

    @Override
    public List<MetricsTimeseriesPoint> timeseries(String metric, String bucket,
                                                   LocalDateTime from, LocalDateTime to) {
        String normalizedMetric = metric == null ? "runs" : metric.trim().toLowerCase(Locale.ROOT);
        if (!ALLOWED_METRICS.contains(normalizedMetric)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "unsupported metric: " + metric + " (allowed: runs, tokens, cost, feedback)");
        }
        String normalizedBucket = bucket == null ? "day" : bucket.trim().toLowerCase(Locale.ROOT);
        if (!ALLOWED_BUCKETS.contains(normalizedBucket)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "unsupported bucket: " + bucket + " (allowed: hour, day)");
        }
        TimeRange range = resolveRange(from, to);
        List<Map<String, Object>> rows = switch (normalizedMetric) {
            case "tokens" -> metricsMapper.selectTokenSeries(normalizedBucket, range.from(), range.to());
            case "cost" -> metricsMapper.selectCostSeries(normalizedBucket, range.from(), range.to());
            case "feedback" -> metricsMapper.selectFeedbackSeries(normalizedBucket, range.from(), range.to());
            default -> metricsMapper.selectRunCountSeries(normalizedBucket, range.from(), range.to());
        };
        List<MetricsTimeseriesPoint> points = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            points.add(new MetricsTimeseriesPoint(bucketLabel(row.get("bucket")), doubleValue(row, "value")));
        }
        return points;
    }

    @Override
    public UsageSummaryResponse userUsage(Long userId, LocalDateTime from, LocalDateTime to) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "login required");
        }
        TimeRange range = resolveRange(from, to);
        Map<String, Object> row = metricsMapper.selectUserUsage(userId, range.from(), range.to());
        return UsageSummaryResponse.builder()
                .runs(longValue(row, "runs"))
                .inputTokens(longValue(row, "inputTokens"))
                .outputTokens(longValue(row, "outputTokens"))
                .costUsd(decimalValue(row, "costUsd"))
                .avgDurationMs(doubleValue(row, "avgDurationMs"))
                .p95DurationMs(doubleValue(row, "p95DurationMs"))
                .from(range.from().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                .to(range.to().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                .build();
    }

    private TimeRange resolveRange(LocalDateTime from, LocalDateTime to) {
        LocalDateTime end = to == null ? LocalDateTime.now() : to;
        LocalDateTime start = from == null ? end.minusDays(DEFAULT_DAYS) : from;
        if (!start.isBefore(end)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "from must be before to");
        }
        if (Duration.between(start, end).toDays() > MAX_DAYS) {
            start = end.minusDays(MAX_DAYS);
        }
        return new TimeRange(start, end);
    }

    private long longValue(Map<String, Object> row, String key) {
        Object value = value(row, key);
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private double doubleValue(Map<String, Object> row, String key) {
        Object value = value(row, key);
        return value instanceof Number number ? number.doubleValue() : 0.0;
    }

    private BigDecimal decimalValue(Map<String, Object> row, String key) {
        Object value = value(row, key);
        return value instanceof BigDecimal decimal ? decimal : BigDecimal.ZERO;
    }

    /** 键名大小写不敏感：不同 JDBC/别名引用方式下 Map 的 key 大小写不稳定。 */
    private Object value(Map<String, Object> row, String key) {
        if (row == null) {
            return null;
        }
        Object direct = row.get(key);
        if (direct != null) {
            return direct;
        }
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            if (key.equalsIgnoreCase(entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    private String bucketLabel(Object value) {
        if (value instanceof LocalDateTime localDateTime) {
            return localDateTime.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toLocalDateTime().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        }
        return value == null ? "" : String.valueOf(value);
    }

    private double round(double value) {
        return Math.round(value * 10000d) / 10000d;
    }

    private record TimeRange(LocalDateTime from, LocalDateTime to) {
    }
}