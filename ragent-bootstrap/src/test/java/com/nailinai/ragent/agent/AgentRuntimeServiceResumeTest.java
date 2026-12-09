package com.nailinai.ragent.agent;

import com.nailinai.ragent.agent.dto.AgentPlanItem;
import com.nailinai.ragent.agent.dto.AgentRunState;
import com.nailinai.ragent.agent.dto.AgentRuntimeResult;
import com.nailinai.ragent.agent.dto.AgentStep;
import com.nailinai.ragent.agent.dto.PendingToolCall;
import com.nailinai.ragent.agent.dto.PlannerCurrentAction;
import com.nailinai.ragent.agent.dto.PlannerDecision;
import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.dto.response.RetrievalResult;
import com.nailinai.ragent.infra.chat.TokenUsage;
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
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Agent checkpoint/resume 的运行时行为测试。
 *
 * <p>锁死四条性质：
 * <ol>
 *   <li>恢复不重新 createRun，且 Planner 能看到已落库的步骤；</li>
 *   <li>步号从 lastStepIndex+1 继续，已用过的 token 用量不丢失；</li>
 *   <li>中断时在飞的工具调用不自动重放——落 INTERRUPTED 步骤并计入任务预算；</li>
 *   <li>主循环已收尾的快照恢复时不再调 Planner，直接沿用收尾指令与终态。</li>
 * </ol>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AgentRuntimeServiceResumeTest {

    @Mock
    private AgentPlannerService agentPlannerService;
    @Mock
    private ToolExecutorRegistry toolExecutorRegistry;
    @Mock
    private AgentRunStore agentRunStore;

    private AgentRuntimeService service;

    @BeforeEach
    void setUp() {
        service = new AgentRuntimeService(agentPlannerService, toolExecutorRegistry, agentRunStore, 8, 30000, 60000);
    }

    @Test
    @DisplayName("恢复：不重建 run，Planner 看到已落库步骤，步号从 lastStepIndex+1 继续")
    void resume_shouldContinueFromCheckpointWithoutRecreatingRun() {
        AgentRunState state = baseState(2);
        List<AgentStep> existing = List.of(step(1, "tool_call", "SUCCESS"), step(2, "tool_call", "SUCCESS"));
        when(agentPlannerService.decide(any(), any(), any(), anyList()))
                .thenReturn(finishDecision("task_final", "继续后的回答"));

        AgentRuntimeResult result = service.resume(state, existing, List.of(), AgentRuntimeListener.NOOP, null);

        verify(agentRunStore, never()).createRun(any());
        verify(agentPlannerService).decide(any(), any(), any(),
                org.mockito.ArgumentMatchers.argThat(steps -> steps.size() == 2));
        assertThat(result.getSteps()).anyMatch(s -> "finish".equals(s.getStepType())
                && Integer.valueOf(3).equals(s.getStepIndex()));
        assertThat(result.getRun().getRunId()).isEqualTo("run_resume");
    }

    @Test
    @DisplayName("恢复：历史用量与新用量累加，不因重启把已花的 token 归零")
    void resume_shouldAccumulateUsage() {
        AgentRunState state = baseState(1);
        state.setLlmCalls(4);
        state.setInputTokens(1000);
        state.setOutputTokens(200);
        state.setCachedTokens(600);
        state.setReasoningTokens(50);
        PlannerDecision finish = finishDecision("task_final", "回答");
        finish.setUsage(new TokenUsage(300, 80, 100, 10));
        when(agentPlannerService.decide(any(), any(), any(), anyList())).thenReturn(finish);

        AgentRuntimeResult result = service.resume(state, List.of(step(1, "tool_call", "SUCCESS")),
                List.of(), AgentRuntimeListener.NOOP, null);

        assertThat(result.getUsage().llmCalls()).isEqualTo(5);
        assertThat(result.getUsage().inputTokens()).isEqualTo(1300);
        assertThat(result.getUsage().outputTokens()).isEqualTo(280);
        assertThat(result.getUsage().cachedTokens()).isEqualTo(700);
        assertThat(result.getUsage().reasoningTokens()).isEqualTo(60);
    }

    @Test
    @DisplayName("恢复：中断时在飞的工具不重放，落 INTERRUPTED 步骤并计入该任务预算")
    void resume_shouldNotReplayInFlightTool() {
        AgentRunState state = baseState(2);
        state.setPendingToolCall(PendingToolCall.builder()
                .toolName("mcp_write_file")
                .arguments(Map.of("path", "/tmp/a"))
                .taskKey("task_1")
                .stepIndex(2)
                .idempotencyKey("run_resume:2:abc")
                .startedAtEpochMs(123L)
                .build());
        when(agentPlannerService.decide(any(), any(), any(), anyList()))
                .thenReturn(finishDecision("task_final", "回答"));

        AgentRuntimeResult result = service.resume(state, List.of(), List.of(),
                AgentRuntimeListener.NOOP, null);

        AgentStep interrupted = result.getSteps().stream()
                .filter(s -> "INTERRUPTED".equalsIgnoreCase(s.getStatus()))
                .findFirst()
                .orElseThrow();
        assertThat(interrupted.getToolName()).isEqualTo("mcp_write_file");
        assertThat(interrupted.getIdempotencyKey()).isEqualTo("run_resume:2:abc");
        assertThat(interrupted.getObservationSummary()).contains("结果未知");
        // 工具没有被真正执行：注册表不应被查询
        verify(toolExecutorRegistry, never()).getRequired(any());

        ArgumentCaptor<AgentRunState> captor = ArgumentCaptor.forClass(AgentRunState.class);
        verify(agentRunStore, atLeastOnce()).saveCheckpoint(captor.capture());
        assertThat(captor.getAllValues())
                .anyMatch(saved -> saved.getToolCallsPerTask() != null
                        && Integer.valueOf(1).equals(saved.getToolCallsPerTask().get("task_1")));
    }

    @Test
    @DisplayName("恢复：并行批次的多个在飞调用逐个落 INTERRUPTED，已完成的调用不重复")
    void resume_shouldHandleAllPendingCallsOfParallelBatch() {
        AgentRunState state = baseState(3);
        state.setPendingToolCalls(List.of(
                PendingToolCall.builder()
                        .toolName("mcp_write_a").arguments(Map.of()).taskKey("task_1")
                        .stepIndex(3).idempotencyKey("run_resume:3:call-a")
                        .startedAtEpochMs(1L).toolCallId("call-a").build(),
                PendingToolCall.builder()
                        .toolName("mcp_write_b").arguments(Map.of()).taskKey("task_1")
                        .stepIndex(3).idempotencyKey("run_resume:3:call-b")
                        .startedAtEpochMs(1L).toolCallId("call-b").build()));
        // call-a 已有完成步骤：恢复时不应再补 INTERRUPTED
        List<AgentStep> existing = List.of(AgentStep.builder()
                .runId("run_resume").stepIndex(3).stepType("tool_call").status("SUCCESS")
                .idempotencyKey("run_resume:3:call-a").durationMs(1L).build());
        when(agentPlannerService.decide(any(), any(), any(), anyList()))
                .thenReturn(finishDecision("task_final", "回答"));

        AgentRuntimeResult result = service.resume(state, existing, List.of(),
                AgentRuntimeListener.NOOP, null);

        List<String> interruptedTools = result.getSteps().stream()
                .filter(s -> "INTERRUPTED".equalsIgnoreCase(s.getStatus()))
                .map(AgentStep::getToolName)
                .toList();
        assertThat(interruptedTools).containsExactly("mcp_write_b");
    }

    @Test
    @DisplayName("恢复已收尾的主循环：跳过 Planner，沿用快照里的终态与收尾指令")
    void resumeCompletedLoop_shouldSkipPlannerAndKeepTerminalState() {
        AgentRunState state = baseState(4);
        state.setLoopCompleted(true);
        state.setTerminalStatus("PARTIAL");
        state.setFinalInstruction("预算用尽，请基于已有信息回答。");
        state.setAnswerMode("rag+tool");
        state.setCompletedTaskKeys(List.of("task_1"));

        AgentRuntimeResult result = service.resume(state,
                List.of(step(1, "tool_call", "SUCCESS"), step(4, "finish", "SUCCESS")),
                List.of(), AgentRuntimeListener.NOOP, null);

        verify(agentPlannerService, never()).decide(any(), any(), any(), anyList());
        assertThat(result.getRun().getStatus()).isEqualTo("PARTIAL");
        assertThat(result.getFinalInstruction()).isEqualTo("预算用尽，请基于已有信息回答。");
        assertThat(result.getAnswerMode()).isEqualTo("rag+tool");
        assertThat(result.getCompletedTaskKeys()).containsExactly("task_1");
    }

    @Test
    @DisplayName("每步结束都写快照：最后一份快照标记 loopCompleted 且携带最终指令")
    void checkpoint_shouldBeMarkedCompletedAfterLoop() {
        when(agentPlannerService.decide(any(), any(), any(), anyList()))
                .thenReturn(finishDecision("task_final", "最终回答"));

        service.run(buildRequest(), List.of(), RetrievalResult.builder().chunks(List.of()).build());

        ArgumentCaptor<AgentRunState> captor = ArgumentCaptor.forClass(AgentRunState.class);
        verify(agentRunStore, atLeastOnce()).saveCheckpoint(captor.capture());
        AgentRunState last = captor.getAllValues().get(captor.getAllValues().size() - 1);
        assertThat(last.isLoopCompleted()).isTrue();
        assertThat(last.getFinalInstruction()).isEqualTo("最终回答");
        assertThat(last.getLastStepIndex()).isEqualTo(1);
        assertThat(last.getRequest().getSessionId()).isEqualTo("sess-1");
    }

    private AgentRunState baseState(int lastStepIndex) {
        return AgentRunState.builder()
                .runId("run_resume")
                .ownerUserId(1L)
                .request(buildRequest())
                .retrievalResult(RetrievalResult.builder().chunks(List.of()).build())
                .plan(List.of())
                .lastStepIndex(lastStepIndex)
                .terminalStatus("SUCCESS")
                .build();
    }

    private ChatRequest buildRequest() {
        ChatRequest request = new ChatRequest();
        request.setSessionId("sess-1");
        request.setQuestion("继续完成");
        return request;
    }

    private AgentStep step(int index, String type, String status) {
        return AgentStep.builder()
                .runId("run_resume")
                .stepIndex(index)
                .stepType(type)
                .status(status)
                .durationMs(1L)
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