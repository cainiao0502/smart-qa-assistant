package com.nailinai.ragent.agent;

import com.nailinai.ragent.agent.dto.AgentPlanItem;
import com.nailinai.ragent.agent.dto.AgentRun;
import com.nailinai.ragent.agent.dto.AgentRuntimeResult;
import com.nailinai.ragent.agent.dto.AgentStep;
import com.nailinai.ragent.agent.dto.PlannerCurrentAction;
import com.nailinai.ragent.agent.dto.PlannerDecision;
import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.dto.response.RetrievalResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 运行中插话：消息必须在下一轮 Planner 决策前进入轨迹，并被监听器转发到 SSE。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AgentRuntimeServiceSteeringTest {

    @Mock
    private AgentPlannerService agentPlannerService;
    @Mock
    private ToolExecutorRegistry toolExecutorRegistry;
    @Mock
    private AgentRunStore agentRunStore;

    private AgentRuntimeService service;
    private AgentSteeringQueue steeringQueue;

    @BeforeEach
    void setUp() {
        steeringQueue = new AgentSteeringQueue(5);
        service = new AgentRuntimeService(agentPlannerService, toolExecutorRegistry, agentRunStore, 8, 30000, 60000);
        service.setSteeringQueue(steeringQueue);
    }

    @Test
    @DisplayName("插话落成 steering 步骤进入 Planner 视图，并通过监听器发出")
    void steeringMessage_shouldReachPlannerAndListener() {
        AtomicReference<String> steeredMessage = new AtomicReference<>();
        // 模拟真实时序：客户端从 onRunCreated 获知 runId 后 POST /steer
        AgentRuntimeListener listener = new AgentRuntimeListener() {
            @Override
            public void onRunCreated(AgentRun run) {
                assertThat(steeringQueue.offer(run.getRunId(), "只查 2026 年的数据")).isTrue();
            }

            @Override
            public void onSteering(String runId, String message) {
                steeredMessage.set(message);
            }
        };
        when(agentPlannerService.decide(any(), any(), any(), anyList()))
                .thenReturn(finishDecision("task_final", "按插话回答"));

        AgentRuntimeResult result = service.run(buildRequest(), List.of(), buildRetrievalResult(), listener);

        assertThat(steeredMessage.get()).isEqualTo("只查 2026 年的数据");
        assertThat(result.getSteps())
                .anyMatch(step -> "steering".equals(step.getStepType())
                        && step.getObservationSummary().contains("只查 2026 年的数据"));

        ArgumentCaptor<List<AgentStep>> stepsCaptor = ArgumentCaptor.forClass(List.class);
        verify(agentPlannerService).decide(any(), any(), any(), stepsCaptor.capture());
        assertThat(stepsCaptor.getValue())
                .anyMatch(step -> "steering".equals(step.getStepType()));

        // 运行结束后队列必须清空，避免串到下一次运行
        assertThat(steeringQueue.queueSize(result.getRun().getRunId())).isZero();
    }

    private ChatRequest buildRequest() {
        ChatRequest request = new ChatRequest();
        request.setSessionId("sess-1");
        request.setQuestion("问题");
        return request;
    }

    private RetrievalResult buildRetrievalResult() {
        return RetrievalResult.builder()
                .originalQuery("问题")
                .effectiveQuery("问题")
                .chunks(List.of())
                .build();
    }

    private PlannerDecision finishDecision(String taskKey, String response) {
        AgentPlanItem item = new AgentPlanItem();
        item.setKey(taskKey);
        item.setTitle(taskKey);
        item.setDescription(taskKey);

        PlannerCurrentAction action = new PlannerCurrentAction();
        action.setAction("finish");
        action.setTaskKey(taskKey);
        action.setResponse(response);
        action.setReason("done");

        PlannerDecision decision = new PlannerDecision();
        decision.setPlan(List.of(item));
        decision.setCurrentAction(action);
        return decision;
    }
}