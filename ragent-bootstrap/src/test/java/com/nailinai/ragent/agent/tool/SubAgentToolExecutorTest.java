package com.nailinai.ragent.agent.tool;

import com.nailinai.ragent.agent.AgentRunStore;
import com.nailinai.ragent.agent.AgentRuntimeListener;
import com.nailinai.ragent.agent.AgentRuntimeService;
import com.nailinai.ragent.agent.ApprovalOutcome;
import com.nailinai.ragent.agent.FinalAnswerComposer;
import com.nailinai.ragent.agent.dto.AgentRun;
import com.nailinai.ragent.agent.dto.AgentRuntimeResult;
import com.nailinai.ragent.agent.dto.ApprovalRequest;
import com.nailinai.ragent.agent.dto.RunUsage;
import com.nailinai.ragent.agent.dto.ToolContext;
import com.nailinai.ragent.agent.dto.ToolExecutionResult;
import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.dto.response.ToolCallTraceResponse;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 子代理执行器：层级限制、步数收紧、父子关联与结论回灌。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SubAgentToolExecutorTest {

    @Mock
    private AgentRuntimeService agentRuntimeService;
    @Mock
    private FinalAnswerComposer finalAnswerComposer;
    @Mock
    private AgentRunStore agentRunStore;

    private SubAgentToolExecutor executor;

    @BeforeEach
    void setUp() {
        executor = new SubAgentToolExecutor(agentRuntimeService, finalAnswerComposer, agentRunStore, 2, 3);
    }

    @Test
    @DisplayName("成功路径：子 run 带 parent_run_id 与收紧后的步数，结论回灌父 Agent")
    void execute_shouldRunChildWithParentAndBudget() {
        AgentRuntimeResult childResult = childResult();
        when(agentRuntimeService.run(any(), anyList(), any(), any(AgentRuntimeListener.class), any(),
                any(AgentRuntimeService.RunOptions.class))).thenReturn(childResult);
        when(finalAnswerComposer.buildPrompt(any(), anyList(), any())).thenReturn("child-prompt");
        when(finalAnswerComposer.composeAnswer("child-prompt")).thenReturn("子代理结论");

        ToolExecutionResult result = executor.execute(
                Map.of("goal", "统计 2026 年的所有订单", "maxSteps", 99),
                context(0));

        assertThat(result.getObservation()).contains("子代理结论");
        assertThat(result.getSupplementalContext()).isEqualTo("子代理结论");

        ArgumentCaptor<AgentRuntimeService.RunOptions> optionsCaptor =
                ArgumentCaptor.forClass(AgentRuntimeService.RunOptions.class);
        verify(agentRuntimeService).run(any(), anyList(), any(), any(AgentRuntimeListener.class), any(),
                optionsCaptor.capture());
        AgentRuntimeService.RunOptions options = optionsCaptor.getValue();
        assertThat(options.parentRunId()).isEqualTo("run_parent");
        assertThat(options.rootRunId()).isEqualTo("run_root");
        assertThat(options.depth()).isEqualTo(1);
        // 请求 99 步也只能拿到执行器配置的 3 步
        assertThat(options.maxSteps()).isEqualTo(3);

        verify(agentRunStore).completeRun(eq("run_child"), eq("SUCCESS"), eq("子代理结论"), any(RunUsage.class));
        assertThat(result.getChildUsage()).isEqualTo(childResult.getUsage());
        assertThat(executor.getExecutionTimeoutMs()).isEqualTo(180_000L);
    }

    @Test
    @DisplayName("透传子代理工具进度与人工审批，且子代理计划变更不污染父代理")
    void childListener_shouldBridgeToolProgressAndApprovalWithoutLeakingPlan() {
        executor.setSubagentTimeoutMs(240_000L);
        assertThat(executor.getExecutionTimeoutMs()).isEqualTo(240_000L);

        ToolCallTraceResponse childTrace = ToolCallTraceResponse.builder()
                .toolName("kb_lookup").status("SUCCESS").summary("child lookup").build();
        List<ToolCallTraceResponse> parentReceivedTraces = new java.util.ArrayList<>();
        java.util.concurrent.atomic.AtomicBoolean parentPlanTouched = new java.util.concurrent.atomic.AtomicBoolean(false);
        AgentRuntimeListener parentListener = new AgentRuntimeListener() {
            @Override
            public void onToolResult(ToolCallTraceResponse trace) {
                parentReceivedTraces.add(trace);
            }

            @Override
            public void onPlanUpdated(String runId, List<com.nailinai.ragent.agent.dto.AgentPlanItem> plan,
                                      String currentActionKey, List<String> completedTaskKeys,
                                      List<Map<String, Object>> skippedTaskKeys, List<String> unresolvedTaskKeys) {
                parentPlanTouched.set(true);
            }

            @Override
            public boolean supportsApproval() {
                return true;
            }

            @Override
            public ApprovalOutcome requestApproval(ApprovalRequest request) {
                return ApprovalOutcome.APPROVED;
            }
        };

        when(agentRuntimeService.run(any(), anyList(), any(), any(AgentRuntimeListener.class), any(),
                any(AgentRuntimeService.RunOptions.class))).thenAnswer(invocation -> {
            AgentRuntimeListener bridged = invocation.getArgument(3);
            bridged.onPlanUpdated("run_child", List.of(), "task_1", List.of(), List.of(), List.of());
            bridged.onToolResult(childTrace);
            assertThat(bridged.supportsApproval()).isTrue();
            assertThat(bridged.requestApproval(new ApprovalRequest(
                    "run_child", "mcp_write", "MCP Write", "mcp:srv", Map.of(), "write operation")))
                    .isEqualTo(ApprovalOutcome.APPROVED);
            return childResult();
        });
        when(finalAnswerComposer.buildPrompt(any(), anyList(), any())).thenReturn("child-prompt");
        when(finalAnswerComposer.composeAnswer("child-prompt")).thenReturn("子代理结论");

        ToolContext ctx = context(0);
        ctx.setRuntimeListener(parentListener);
        executor.execute(Map.of("goal", "核对报表"), ctx);

        assertThat(parentReceivedTraces).containsExactly(childTrace);
        assertThat(parentPlanTouched.get()).isFalse();
    }

    @Test
    @DisplayName("层级达到上限：拒绝继续套娃并给出可操作提示")
    void execute_atMaxDepth_shouldReject() {
        assertThatThrownBy(() -> executor.execute(Map.of("goal", "再拆一层"), context(2)))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.BAD_REQUEST))
                .hasMessageContaining("嵌套深度");
    }

    @Test
    @DisplayName("空 goal：参数错误，不创建子 run")
    void execute_blankGoal_shouldReject() {
        assertThatThrownBy(() -> executor.execute(Map.of(), context(0)))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.BAD_REQUEST));
    }

    private ToolContext context(int depth) {
        ChatRequest request = new ChatRequest();
        request.setSessionId("sess-1");
        request.setQuestion("父问题");
        request.setKbId(1L);
        return ToolContext.builder()
                .request(request)
                .history(List.of())
                .retrievedChunks(List.of())
                .parentRunId("run_parent")
                .rootRunId("run_root")
                .depth(depth)
                .build();
    }

    private AgentRuntimeResult childResult() {
        return AgentRuntimeResult.builder()
                .run(AgentRun.builder()
                        .runId("run_child")
                        .sessionId("run_parent:sub:abc")
                        .userGoal("统计 2026 年的所有订单")
                        .status("SUCCESS")
                        .parentRunId("run_parent")
                        .build())
                .plan(List.of())
                .steps(List.of())
                .references(List.of())
                .usage(new RunUsage(2, 100, 50, 0, 0, 1234L, BigDecimal.ZERO))
                .build();
    }
}