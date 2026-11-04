package com.nailinai.ragent.chat.service;

import com.nailinai.ragent.dto.request.FeedbackRequest;
import com.nailinai.ragent.dto.response.FeedbackResponse;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public interface FeedbackService {

    FeedbackResponse submit(String runId, FeedbackRequest request);

    FeedbackResponse get(String runId);

    /** 负反馈候选（join agent_run 取问题/回答），供评估集回流脚本使用 */
    List<Map<String, Object>> exportNegativeCandidates(LocalDateTime since, int limit);
}