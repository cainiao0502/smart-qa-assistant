package com.nailinai.ragent.controller;

import com.nailinai.ragent.chat.service.FeedbackService;
import com.nailinai.ragent.dto.response.MetricsOverviewResponse;
import com.nailinai.ragent.dto.response.MetricsTimeseriesPoint;
import com.nailinai.ragent.dto.response.UsageSummaryResponse;
import com.nailinai.ragent.framework.common.Result;
import com.nailinai.ragent.metrics.MetricsService;
import com.nailinai.ragent.user.context.UserContext;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 用量与质量看板。
 *
 * <p>{@code /api/admin/**} 由全局拦截器做 admin 校验；{@code /api/me/usage}
 * 只返回当前登录用户自己的运行数据，不需要管理员。</p>
 *
 * <p>时间参数用 ISO-8601 本地时间（如 {@code 2026-11-01T00:00:00}）；缺省为最近 7 天。</p>
 */
@RestController
@RequestMapping("/api")
public class MetricsController {

    private final MetricsService metricsService;
    private final FeedbackService feedbackService;

    public MetricsController(MetricsService metricsService, FeedbackService feedbackService) {
        this.metricsService = metricsService;
        this.feedbackService = feedbackService;
    }

    @GetMapping("/admin/metrics/overview")
    public Result<MetricsOverviewResponse> overview(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to) {
        return Result.success(metricsService.overview(from, to));
    }

    @GetMapping("/admin/metrics/timeseries")
    public Result<List<MetricsTimeseriesPoint>> timeseries(
            @RequestParam(defaultValue = "runs") String metric,
            @RequestParam(defaultValue = "day") String bucket,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to) {
        return Result.success(metricsService.timeseries(metric, bucket, from, to));
    }

    /** 管理员查看或导出近期负反馈样本（供离线评估集回流） */
    @GetMapping("/admin/metrics/negative-feedback")
    public Result<List<Map<String, Object>>> negativeFeedback(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime since,
            @RequestParam(defaultValue = "200") int limit) {
        return Result.success(feedbackService.exportNegativeCandidates(since, limit));
    }

    @GetMapping("/me/usage")
    public Result<UsageSummaryResponse> myUsage(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to) {
        return Result.success(metricsService.userUsage(UserContext.currentUserId(), from, to));
    }
}