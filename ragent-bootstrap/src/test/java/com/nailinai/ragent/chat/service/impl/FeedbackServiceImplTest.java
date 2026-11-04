package com.nailinai.ragent.chat.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nailinai.ragent.dto.request.FeedbackRequest;
import com.nailinai.ragent.dto.response.FeedbackResponse;
import com.nailinai.ragent.entity.AgentRunEntity;
import com.nailinai.ragent.entity.RunFeedback;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.mapper.AgentRunMapper;
import com.nailinai.ragent.mapper.RunFeedbackMapper;
import com.nailinai.ragent.user.context.UserIdHolder;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FeedbackServiceImplTest {

    private RunFeedbackMapper feedbackMapper;
    private AgentRunMapper agentRunMapper;
    private SimpleMeterRegistry meterRegistry;
    private FeedbackServiceImpl service;

    @BeforeEach
    void setUp() {
        feedbackMapper = mock(RunFeedbackMapper.class);
        agentRunMapper = mock(AgentRunMapper.class);
        meterRegistry = new SimpleMeterRegistry();
        service = new FeedbackServiceImpl(feedbackMapper, agentRunMapper, new ObjectMapper(), meterRegistry);
        UserIdHolder.set(7L);
    }

    @AfterEach
    void tearDown() {
        UserIdHolder.clear();
    }

    private AgentRunEntity ownedRun() {
        AgentRunEntity run = new AgentRunEntity();
        run.setRunId("run_1");
        run.setOwnerUserId(7L);
        return run;
    }

    @Test
    @DisplayName("提交反馈：upsert 落库并写入 chat.feedback.total")
    void submit_shouldUpsertAndCount() {
        when(agentRunMapper.selectByRunId("run_1")).thenReturn(ownedRun());
        FeedbackRequest request = new FeedbackRequest();
        request.setRating(-1);
        request.setReasonCodes(List.of("citation_wrong"));
        request.setComment("引用不对");

        FeedbackResponse response = service.submit("run_1", request);

        ArgumentCaptor<RunFeedback> captor = ArgumentCaptor.forClass(RunFeedback.class);
        verify(feedbackMapper).upsert(captor.capture());
        assertThat(captor.getValue().getRating()).isEqualTo(-1);
        assertThat(captor.getValue().getReasonCodesJson()).contains("citation_wrong");
        assertThat(response.getRating()).isEqualTo(-1);
        assertThat(meterRegistry.get("chat.feedback.total").tag("rating", "down").counter().count())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("他人 run：拒绝写反馈（fail-closed）")
    void submit_otherUsersRun_shouldForbidden() {
        AgentRunEntity run = ownedRun();
        run.setOwnerUserId(99L);
        when(agentRunMapper.selectByRunId("run_1")).thenReturn(run);

        FeedbackRequest request = new FeedbackRequest();
        request.setRating(1);

        assertThatThrownBy(() -> service.submit("run_1", request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无权");
    }

    @Test
    @DisplayName("历史 run owner 为 NULL：同样拒绝（不给历史数据开跨用户口子）")
    void submit_nullOwner_shouldForbidden() {
        AgentRunEntity run = ownedRun();
        run.setOwnerUserId(null);
        when(agentRunMapper.selectByRunId("run_1")).thenReturn(run);

        FeedbackRequest request = new FeedbackRequest();
        request.setRating(1);

        assertThatThrownBy(() -> service.submit("run_1", request))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("非法 rating：拒绝")
    void submit_invalidRating_shouldBadRequest() {
        when(agentRunMapper.selectByRunId("run_1")).thenReturn(ownedRun());
        FeedbackRequest request = new FeedbackRequest();
        request.setRating(0);

        assertThatThrownBy(() -> service.submit("run_1", request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("rating");
    }

    @Test
    @DisplayName("查询反馈：不存在时返回 null")
    void get_missing_shouldReturnNull() {
        when(feedbackMapper.selectByRunAndUser("run_1", 7L)).thenReturn(null);
        assertThat(service.get("run_1")).isNull();
    }

    @Test
    @DisplayName("查询反馈：解析原因标签")
    void get_shouldParseReasonCodes() {
        RunFeedback feedback = new RunFeedback();
        feedback.setRunId("run_1");
        feedback.setRating(1);
        feedback.setReasonCodesJson("[\"helpful\"]");
        when(feedbackMapper.selectByRunAndUser("run_1", 7L)).thenReturn(feedback);

        assertThat(service.get("run_1").getReasonCodes()).containsExactly("helpful");
    }

    @Test
    @DisplayName("导出负反馈候选：默认时间窗与上限收敛")
    void exportNegativeCandidates_shouldDelegateWithBoundedLimit() {
        when(feedbackMapper.selectNegativeCandidates(any(), anyInt()))
                .thenReturn(List.of());

        assertThat(service.exportNegativeCandidates(null, 10_000)).isEmpty();
        verify(feedbackMapper).selectNegativeCandidates(any(), eq(500));
    }
}