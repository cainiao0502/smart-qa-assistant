package com.nailinai.ragent.chat.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nailinai.ragent.chat.service.FeedbackService;
import com.nailinai.ragent.dto.request.FeedbackRequest;
import com.nailinai.ragent.dto.response.FeedbackResponse;
import com.nailinai.ragent.entity.AgentRunEntity;
import com.nailinai.ragent.entity.RunFeedback;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.framework.util.JsonUtils;
import com.nailinai.ragent.mapper.AgentRunMapper;
import com.nailinai.ragent.mapper.RunFeedbackMapper;
import com.nailinai.ragent.user.context.UserIdHolder;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Service
public class FeedbackServiceImpl implements FeedbackService {

    private static final Logger log = LoggerFactory.getLogger(FeedbackServiceImpl.class);

    private final RunFeedbackMapper feedbackMapper;
    private final AgentRunMapper agentRunMapper;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;

    public FeedbackServiceImpl(RunFeedbackMapper feedbackMapper,
                               AgentRunMapper agentRunMapper,
                               ObjectMapper objectMapper,
                               MeterRegistry meterRegistry) {
        this.feedbackMapper = feedbackMapper;
        this.agentRunMapper = agentRunMapper;
        this.objectMapper = objectMapper;
        this.meterRegistry = meterRegistry;
    }

    @Override
    public FeedbackResponse submit(String runId, FeedbackRequest request) {
        Long userId = requireUser();
        AgentRunEntity run = requireOwnedRun(runId, userId);
        if (request == null || request.getRating() == null
                || (request.getRating() != 1 && request.getRating() != -1)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "rating must be 1 or -1");
        }

        RunFeedback feedback = new RunFeedback();
        feedback.setRunId(run.getRunId());
        feedback.setUserId(userId);
        feedback.setRating(request.getRating());
        feedback.setReasonCodesJson(JsonUtils.toJson(
                request.getReasonCodes() == null ? List.of() : request.getReasonCodes()));
        feedback.setComment(truncate(request.getComment(), 2000));
        feedbackMapper.upsert(feedback);

        meterRegistry.counter("chat.feedback.total",
                "rating", request.getRating() == 1 ? "up" : "down").increment();
        log.info("Feedback submitted: runId={}, userId={}, rating={}", runId, userId, request.getRating());
        return toResponse(feedback);
    }

    @Override
    public FeedbackResponse get(String runId) {
        Long userId = requireUser();
        RunFeedback feedback = feedbackMapper.selectByRunAndUser(runId, userId);
        return feedback == null ? null : toResponse(feedback);
    }

    @Override
    public List<Map<String, Object>> exportNegativeCandidates(LocalDateTime since, int limit) {
        return feedbackMapper.selectNegativeCandidates(
                since == null ? LocalDateTime.now().minusDays(30) : since,
                Math.max(1, Math.min(limit, 500)));
    }

    private Long requireUser() {
        Long userId = UserIdHolder.get();
        if (userId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "未登录或登录已过期");
        }
        return userId;
    }

    /**
     * 反馈必须归属 run 的所有者；owner 为 NULL 的历史 run 也拒绝（fail-closed），
     * 避免用「历史数据」成为跨用户写反馈的口子。
     */
    private AgentRunEntity requireOwnedRun(String runId, Long userId) {
        if (!StringUtils.hasText(runId)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "runId is required");
        }
        AgentRunEntity run = agentRunMapper.selectByRunId(runId);
        if (run == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "agent run not found");
        }
        if (run.getOwnerUserId() == null || !run.getOwnerUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权评价该运行");
        }
        return run;
    }

    private FeedbackResponse toResponse(RunFeedback feedback) {
        List<String> reasons;
        try {
            reasons = StringUtils.hasText(feedback.getReasonCodesJson())
                    ? objectMapper.readValue(feedback.getReasonCodesJson(), new TypeReference<List<String>>() {
                    })
                    : List.of();
        } catch (Exception ex) {
            log.warn("failed to parse feedback reason codes: {}", feedback.getReasonCodesJson());
            reasons = List.of();
        }
        return FeedbackResponse.builder()
                .runId(feedback.getRunId())
                .rating(feedback.getRating())
                .reasonCodes(reasons)
                .comment(feedback.getComment())
                .updatedAt(feedback.getUpdatedAt())
                .build();
    }

    private String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength);
    }
}