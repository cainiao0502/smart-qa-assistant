package com.nailinai.ragent.agent;

import com.nailinai.ragent.agent.dto.AgentPlanItem;
import com.nailinai.ragent.agent.dto.AgentRun;
import com.nailinai.ragent.agent.dto.AgentRuntimeResult;
import com.nailinai.ragent.agent.dto.AgentStep;
import com.nailinai.ragent.agent.dto.PlannerCurrentAction;
import com.nailinai.ragent.agent.dto.PlannerDecision;
import com.nailinai.ragent.agent.dto.ToolExecutionResult;
import com.nailinai.ragent.agent.tool.ToolExecutor;
import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.dto.response.RetrievalResult;
import com.nailinai.ragent.dto.response.ToolCallTraceResponse;
import com.nailinai.ragent.entity.DocumentChunk;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.infra.chat.ToolSpec;
import com.nailinai.ragent.observability.CostCalculator;
import com.nailinai.ragent.user.context.UserIdHolder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AgentRuntimeService 多步执行循环的单元测试。
 *
 * <p>覆盖：正常 finish、工具调用闭环、工具失败降级、Planner 返回空、
 * 取消信号、最大步数兜底、过早终止保护（planner_guard）、信息缺口响应。
 */
@ExtendWith(MockitoExtension.class)
class AgentRuntimeServiceTest {

    @Mock
    private AgentPlannerService agentPlannerService;
    @Mock
    private ToolExecutorRegistry toolExecutorRegistry;
    @Mock
    private AgentRunStore agentRunStore;

    private AgentRuntimeService service;

    @BeforeEach
    void setUp() {
        service = new AgentRuntimeService(agentPlannerService, toolExecutorRegistry, agentRunStore, 6, 30000, 60000);
    }

    @Test
    @DisplayName("工具执行线程必须继承归属用户：UserIdHolder 是 ThreadLocal，虚拟线程不继承它")
    void callWithTimeout_shouldCarryUserIdIntoWorkerThread() {
        // 2026-09-28 真机回归：kb_lookup 在 timeoutExecutor 的虚拟线程里执行时
        // UserIdHolder.get() 返回 null，撞上 SearchRequest.of 的 fail-closed 校验，
        // 整轮 Agent 检索全部失败（agent_step 记录 cause = ownerUserId is required）。
        // 本用例锁死「归属用户必须被带进工作线程」这条性质。
        UserIdHolder.set(42L);
        try {
            Object carried = ReflectionTestUtils.invokeMethod(
                    service, "callWithTimeout", 5_000L, "probe", (Supplier<Object>) UserIdHolder::get);
            assertThat(carried)
                    .as("工作线程内必须能读到归属用户，否则工具侧检索会被 fail-closed 拒绝")
                    .isEqualTo(42L);
        } finally {
            UserIdHolder.clear();
        }
    }

    @Test
    @DisplayName("Planner 直接 finish：运行成功并携带最终指令")
    void plannerDecidesFinish_shouldCompleteSuccessfully() {
        PlannerDecision decision = finishDecision("task_final", "这是最终回答", planOf("task_final"));
        when(agentPlannerService.decide(any(), any(), any(), anyList())).thenReturn(decision);

        AgentRuntimeResult result = service.run(buildRequest(), List.of(), buildRetrievalResult());

        assertThat(result.getRun().getStatus()).isEqualTo("SUCCESS");
        assertThat(result.getFinalInstruction()).isEqualTo("这是最终回答");
        assertThat(result.getSteps())
                .anyMatch(step -> "finish".equals(step.getStepType()) && "SUCCESS".equals(step.getStatus()));
        verify(agentRunStore).createRun(any());
    }

    @Test
    @DisplayName("循环后收尾装配失败：run 落 FAILED，原始异常不被吞")
    void postLoopFailure_shouldMarkRunFailedAndRethrow() {
        PlannerDecision decision = finishDecision("task_final", "这是最终回答", planOf("task_final"));
        when(agentPlannerService.decide(any(), any(), any(), anyList())).thenReturn(decision);
        CostCalculator costCalculator = mock(CostCalculator.class);
        when(costCalculator.estimate(any())).thenThrow(new IllegalStateException("pricing down"));
        service.setCostCalculator(costCalculator);

        assertThatThrownBy(() -> service.run(buildRequest(), List.of(), buildRetrievalResult()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("pricing down");

        ArgumentCaptor<AgentRun> runCaptor = ArgumentCaptor.forClass(AgentRun.class);
        verify(agentRunStore).createRun(runCaptor.capture());
        verify(agentRunStore).completeRun(runCaptor.getValue().getRunId(), "FAILED", null);
    }

    @Test
    @DisplayName("落 FAILED 终态本身失败时，仍抛出原始异常并把 DB 错误挂到 suppressed")
    void failureToPersistFailedStatus_shouldNotMaskOriginal() {
        PlannerDecision decision = finishDecision("task_final", "这是最终回答", planOf("task_final"));
        when(agentPlannerService.decide(any(), any(), any(), anyList())).thenReturn(decision);
        CostCalculator costCalculator = mock(CostCalculator.class);
        when(costCalculator.estimate(any())).thenThrow(new IllegalStateException("pricing down"));
        service.setCostCalculator(costCalculator);
        doThrow(new RuntimeException("db down"))
                .when(agentRunStore).completeRun(anyString(), eq("FAILED"), any());

        assertThatThrownBy(() -> service.run(buildRequest(), List.of(), buildRetrievalResult()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("pricing down")
                .satisfies(ex -> assertThat(ex.getSuppressed())
                        .extracting(Throwable::getMessage)
                        .contains("db down"));
    }

    @Test
    @DisplayName("工具调用后 finish：工具被真实执行、轨迹被记录、补充上下文被带回")
    void toolCallThenFinish_shouldExecuteToolAndTrace() {
        PlannerDecision toolDecision = toolCallDecision("task_1", "kb_lookup", Map.of("query", "问题"));
        // finish 决策只带最终任务，避免被 planner_guard 判定为过早终止
        PlannerDecision finishDecision = finishDecision("task_final", "综合回答", planOf("task_final"));
        when(agentPlannerService.decide(any(), any(), any(), anyList()))
                .thenReturn(toolDecision, finishDecision);

        ToolExecutor executor = mock(ToolExecutor.class);
        when(executor.getToolName()).thenReturn("kb_lookup");
        ToolCallTraceResponse trace = ToolCallTraceResponse.builder()
                .toolName("kb_lookup")
                .displayName("KB Lookup")
                .source("builtin")
                .status("SUCCESS")
                .arguments(Map.of("query", "问题"))
                .summary("检索到 2 条切片")
                .durationMs(12L)
                .build();
        when(executor.execute(anyMap(), any())).thenReturn(
                ToolExecutionResult.builder()
                        .trace(trace)
                        .summary("检索到 2 条切片")
                        .supplementalContext("补充的检索上下文")
                        .build());
        when(toolExecutorRegistry.getRequired("kb_lookup")).thenReturn(executor);

        AgentRuntimeResult result = service.run(buildRequest(), List.of(), buildRetrievalResult());

        assertThat(result.getRun().getStatus()).isEqualTo("SUCCESS");
        assertThat(result.getToolCalls()).hasSize(1);
        assertThat(result.getToolCalls().get(0).getToolName()).isEqualTo("kb_lookup");
        assertThat(result.getSupplementalContexts()).containsExactly("补充的检索上下文");
        assertThat(result.getAnswerMode()).isEqualTo("rag+tool");
        verify(executor).execute(anyMap(), any());
    }

    @Test
    @DisplayName("工具执行失败：运行标记为 PARTIAL，失败轨迹被记录且不中断循环")
    void toolFailure_shouldMarkPartialAndRecordFailedTrace() {
        PlannerDecision toolDecision = toolCallDecision("task_1", "kb_lookup", Map.of("query", "问题"));
        PlannerDecision finishDecision = finishDecision("task_final", "尽力回答", planOf("task_1", "task_final"));
        when(agentPlannerService.decide(any(), any(), any(), anyList()))
                .thenReturn(toolDecision, finishDecision);

        ToolExecutor executor = mock(ToolExecutor.class);
        when(executor.getToolName()).thenReturn("kb_lookup");
        when(executor.getDisplayName()).thenReturn("KB Lookup");
        when(executor.getSource()).thenReturn("builtin");
        when(executor.execute(anyMap(), any())).thenThrow(new RuntimeException("tool exploded"));
        when(toolExecutorRegistry.getRequired("kb_lookup")).thenReturn(executor);

        AgentRuntimeResult result = service.run(buildRequest(), List.of(), buildRetrievalResult());

        assertThat(result.getRun().getStatus()).isEqualTo("PARTIAL");
        assertThat(result.getToolCalls()).hasSize(1);
        assertThat(result.getToolCalls().get(0).getStatus()).isEqualTo("FAILED");
        assertThat(result.getSteps())
                .anyMatch(step -> "tool_call".equals(step.getStepType()) && "FAILED".equals(step.getStatus()));
    }

    @Test
    @DisplayName("模型请求不存在的工具：不打断循环，记录 NOT_FOUND 失败步骤并回灌可用工具")
    void unknownTool_shouldRecordNotFoundWithoutBreakingLoop() {
        PlannerDecision toolDecision = toolCallDecision("task_1", "kb_explode", Map.of("query", "问题"));
        PlannerDecision finishDecision = finishDecision("task_final", "尽力回答", planOf("task_1", "task_final"));
        when(agentPlannerService.decide(any(), any(), any(), anyList()))
                .thenReturn(toolDecision, finishDecision);

        when(toolExecutorRegistry.getRequired("kb_explode"))
                .thenThrow(new BusinessException(ErrorCode.NOT_FOUND, "tool not found: kb_explode"));
        when(toolExecutorRegistry.listToolSpecs())
                .thenReturn(List.of(ToolSpec.of("kb_lookup", "检索", Map.of())));

        AgentRuntimeResult result = service.run(buildRequest(), List.of(), buildRetrievalResult());

        // 关键点：整轮 run 不能因为一个不存在的工具名而失败
        assertThat(result.getToolCalls()).hasSize(1);
        assertThat(result.getToolCalls().get(0).getFailureType()).isEqualTo("NOT_FOUND");
        assertThat(result.getToolCalls().get(0).getSummary())
                .contains("does not exist")
                .contains("kb_lookup");
        // 终态语义（2026-09 收紧）：未知工具失败不算硬失败——它只是模型走错了路，
        // 模型随后改用可用工具并正常 finish 时，run 状态应为 SUCCESS 而非 PARTIAL。
        // 真实的工具执行失败/超时才保留 PARTIAL。
        assertThat(result.getRun().getStatus()).isEqualTo("SUCCESS");
    }

    @Test
    @DisplayName("Planner 返回 null：循环安全结束，状态保持 SUCCESS")
    void plannerReturnsNull_shouldEndLoopSafely() {
        when(agentPlannerService.decide(any(), any(), any(), anyList())).thenReturn(null);

        AgentRuntimeResult result = service.run(buildRequest(), List.of(), buildRetrievalResult());

        assertThat(result.getRun().getStatus()).isEqualTo("SUCCESS");
        assertThat(result.getSteps()).isEmpty();
    }

    @Test
    @DisplayName("收到取消信号：运行标记为 CANCELLED")
    void cancelSignal_shouldMarkCancelled() {
        AtomicBoolean cancel = new AtomicBoolean(true);

        AgentRuntimeResult result = service.run(
                buildRequest(), List.of(), buildRetrievalResult(), AgentRuntimeListener.NOOP, cancel);

        assertThat(result.getRun().getStatus()).isEqualTo("CANCELLED");
        assertThat(result.getFinalInstruction()).contains("取消");
    }

    @Test
    @DisplayName("工具执行中途取消：等待中的调用被中断，运行标记为 CANCELLED")
    void cancelDuringToolExecution_shouldInterruptInFlightCall() throws Exception {
        PlannerDecision toolDecision = toolCallDecision("task_1", "kb_lookup", Map.of("query", "问题"));
        when(agentPlannerService.decide(any(), any(), any(), anyList())).thenReturn(toolDecision);

        ToolExecutor executor = mock(ToolExecutor.class);
        when(executor.getToolName()).thenReturn("kb_lookup");
        java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
        when(executor.execute(anyMap(), any())).thenAnswer(invocation -> {
            started.countDown();
            try {
                Thread.sleep(30_000);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new RuntimeException("interrupted", ex);
            }
            return ToolExecutionResult.builder().summary("late").build();
        });
        when(toolExecutorRegistry.getRequired("kb_lookup")).thenReturn(executor);

        AtomicBoolean cancel = new AtomicBoolean(false);
        Thread canceller = new Thread(() -> {
            try {
                started.await(5, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            cancel.set(true);
        });
        canceller.start();

        long begin = System.currentTimeMillis();
        AgentRuntimeResult result = service.run(buildRequest(), List.of(), buildRetrievalResult(),
                AgentRuntimeListener.NOOP, cancel);
        long elapsed = System.currentTimeMillis() - begin;
        canceller.join(1_000);

        assertThat(result.getRun().getStatus()).isEqualTo("CANCELLED");
        assertThat(elapsed).isLessThan(5_000L);
    }

    @Test
    @DisplayName("达到最大步数仍未 finish：标记 PARTIAL 并提示不确定性")
    void maxStepsReached_shouldMarkPartial() {
        PlannerDecision toolDecision = toolCallDecision("task_1", "kb_lookup", Map.of("query", "问题"));
        when(agentPlannerService.decide(any(), any(), any(), anyList())).thenReturn(toolDecision);

        ToolExecutor executor = mock(ToolExecutor.class);
        when(executor.getToolName()).thenReturn("kb_lookup");
        when(executor.execute(anyMap(), any())).thenReturn(
                ToolExecutionResult.builder().summary("ok").build());
        when(toolExecutorRegistry.getRequired("kb_lookup")).thenReturn(executor);

        AgentRuntimeResult result = service.run(buildRequest(), List.of(), buildRetrievalResult());

        assertThat(result.getRun().getStatus()).isEqualTo("PARTIAL");
        assertThat(result.getFinalInstruction()).contains("max step limit");
        assertThat(result.getSteps()).hasSize(6);
    }

    @Test
    @DisplayName("Planner 连续两次试图提前 finish：被 planner_guard 拦截后强制转为信息缺口响应")
    void repeatedPrematureFinish_shouldBeBlockedByGuard() {
        PlannerDecision prematureFinish = finishDecision("task_final", "提前结束", planOf("task_1", "task_final"));
        when(agentPlannerService.decide(any(), any(), any(), anyList())).thenReturn(prematureFinish);

        AgentRuntimeResult result = service.run(buildRequest(), List.of(), buildRetrievalResult());

        // 非最终任务未完成时不允许 finish，兜底转为 respond_with_gap
        assertThat(result.getAnswerMode()).isEqualTo("respond_with_gap");
        assertThat(result.getRun().getStatus()).isEqualTo("SUCCESS");
    }

    @Test
    @DisplayName("A1 回归：任务1成功后跳过任务2直接 finish——守卫按 taskKey 判定，不被「任一成功调用」短路")
    void guard_shouldNotBeBypassedByUnrelatedSuccessfulToolCall() {
        // task_1 真实执行成功；随后模型无视未执行的 task_2 直接收尾。
        // 旧实现：任一成功工具调用即放行 finish（守卫失效）；
        // 新实现：task_2 名下没有任何成功工具活动，finish 被拦、强制转为信息缺口。
        PlannerDecision toolOnTask1 = toolCallDecision("task_1", "kb_lookup", Map.of("query", "问题"));
        toolOnTask1.setPlan(planOf("task_1", "task_2", "task_final"));
        PlannerDecision prematureFinish = finishDecision("task_final", "提前结束",
                planOf("task_1", "task_2", "task_final"));
        when(agentPlannerService.decide(any(), any(), any(), anyList()))
                .thenReturn(toolOnTask1, prematureFinish);

        ToolExecutor executor = mock(ToolExecutor.class);
        when(executor.getToolName()).thenReturn("kb_lookup");
        when(executor.execute(anyMap(), any())).thenReturn(
                ToolExecutionResult.builder().summary("ok").build());
        when(toolExecutorRegistry.getRequired("kb_lookup")).thenReturn(executor);

        AgentRuntimeResult result = service.run(buildRequest(), List.of(), buildRetrievalResult());

        assertThat(result.getAnswerMode()).isEqualTo("respond_with_gap");
    }

    @Test
    @DisplayName("计划中任务执行完成后 finish：completedTaskKeys 正确累积")
    void completedTasks_shouldBeTracked() {
        List<AgentPlanItem> plan = planOf("task_1", "task_final");
        PlannerDecision toolDecision = toolCallDecision("task_1", "kb_lookup", Map.of("query", "问题"));
        toolDecision.setPlan(plan);
        // 任务 task_1 已在上一轮成功执行，finish 决策仅保留最终任务，避免被判定为过早终止
        PlannerDecision finalFinish = finishDecision("task_final", "最终回答", planOf("task_final"));
        when(agentPlannerService.decide(any(), any(), any(), anyList()))
                .thenReturn(toolDecision, finalFinish);

        ToolExecutor executor = mock(ToolExecutor.class);
        when(executor.getToolName()).thenReturn("kb_lookup");
        when(executor.execute(anyMap(), any())).thenReturn(
                ToolExecutionResult.builder().summary("ok").build());
        when(toolExecutorRegistry.getRequired("kb_lookup")).thenReturn(executor);

        AgentRuntimeResult result = service.run(buildRequest(), List.of(), buildRetrievalResult());

        assertThat(result.getRun().getStatus()).isEqualTo("SUCCESS");
        // 工具任务 task_1 执行成功并在 finish 时被标记完成
        assertThat(result.getCompletedTaskKeys()).contains("task_1");
        assertThat(result.getFinalInstruction()).isEqualTo("最终回答");
    }

    @Test
    @DisplayName("信息缺口响应：answerMode 为 respond_with_gap 并携带缺口说明")
    void respondWithGap_shouldSetAnswerMode() {
        PlannerDecision gap = gapDecision("task_final", "当前信息不足以回答");
        when(agentPlannerService.decide(any(), any(), any(), anyList())).thenReturn(gap);

        AgentRuntimeResult result = service.run(buildRequest(), List.of(), buildRetrievalResult());

        assertThat(result.getAnswerMode()).isEqualTo("respond_with_gap");
        assertThat(result.getFinalInstruction()).isEqualTo("当前信息不足以回答");
    }

    @Test
    @DisplayName("同响应多个业务工具：全部按序执行并回灌观察，而不是只执行第一个")
    void multipleToolCallsInOneDecision_shouldExecuteAll() {
        PlannerDecision multiDecision = toolCallDecision("task_1", "kb_lookup", Map.of("query", "问题"));
        multiDecision.setAdditionalToolCalls(List.of(
                com.nailinai.ragent.infra.chat.ToolCall.of("call_2", "kb_catalog", Map.of())));
        PlannerDecision finishDecision = finishDecision("task_final", "综合回答", planOf("task_final"));
        when(agentPlannerService.decide(any(), any(), any(), anyList()))
                .thenReturn(multiDecision, finishDecision);

        ToolExecutor lookupExecutor = mock(ToolExecutor.class);
        when(lookupExecutor.getToolName()).thenReturn("kb_lookup");
        when(lookupExecutor.execute(anyMap(), any())).thenReturn(ToolExecutionResult.builder()
                .trace(ToolCallTraceResponse.builder()
                        .toolName("kb_lookup").displayName("KB Lookup").source("builtin")
                        .status("SUCCESS").summary("lookup ok").durationMs(5L).build())
                .summary("lookup ok")
                .build());
        when(toolExecutorRegistry.getRequired("kb_lookup")).thenReturn(lookupExecutor);

        ToolExecutor catalogExecutor = mock(ToolExecutor.class);
        when(catalogExecutor.getToolName()).thenReturn("kb_catalog");
        when(catalogExecutor.execute(anyMap(), any())).thenReturn(ToolExecutionResult.builder()
                .trace(ToolCallTraceResponse.builder()
                        .toolName("kb_catalog").displayName("KB Catalog").source("builtin")
                        .status("SUCCESS").summary("catalog ok").durationMs(5L).build())
                .summary("catalog ok")
                .build());
        when(toolExecutorRegistry.getRequired("kb_catalog")).thenReturn(catalogExecutor);

        AgentRuntimeResult result = service.run(buildRequest(), List.of(), buildRetrievalResult());

        assertThat(result.getRun().getStatus()).isEqualTo("SUCCESS");
        // 两个调用都真实执行，轨迹按序记录
        assertThat(result.getToolCalls()).extracting(ToolCallTraceResponse::getToolName)
                .containsExactly("kb_lookup", "kb_catalog");
        verify(lookupExecutor).execute(anyMap(), any());
        verify(catalogExecutor).execute(anyMap(), any());
        // 同一次决策的两个调用落在同一步（stepIndex 相同），轨迹按追加顺序展示
        List<AgentStep> toolSteps = result.getSteps().stream()
                .filter(step -> "tool_call".equals(step.getStepType()))
                .toList();
        assertThat(toolSteps).hasSize(2);
        assertThat(toolSteps.get(0).getToolName()).isEqualTo("kb_lookup");
        assertThat(toolSteps.get(1).getToolName()).isEqualTo("kb_catalog");
    }

    @Test
    @DisplayName("同响应多工具中主调用是 finish：附加调用被丢弃，不再执行工具")
    void finishWithAdditionalCalls_shouldDropExtras() {
        PlannerDecision decision = finishDecision("task_final", "直接收尾", planOf("task_final"));
        decision.setAdditionalToolCalls(List.of(
                com.nailinai.ragent.infra.chat.ToolCall.of("call_x", "kb_lookup", Map.of())));
        when(agentPlannerService.decide(any(), any(), any(), anyList())).thenReturn(decision);

        AgentRuntimeResult result = service.run(buildRequest(), List.of(), buildRetrievalResult());

        assertThat(result.getRun().getStatus()).isEqualTo("SUCCESS");
        assertThat(result.getToolCalls()).isEmpty();
        assertThat(result.getSteps()).noneMatch(step -> "tool_call".equals(step.getStepType()));
    }

    @Test
    @DisplayName("同响应多工具真正并发执行：总耗时显著低于串行之和，保持 UserIdHolder 与原序结果")
    void parallelToolCalls_shouldExecuteConcurrentlyAndPreserveOrderAndUserId() {
        PlannerDecision multiDecision = toolCallDecision("task_1", "slow_a", Map.of());
        multiDecision.getCurrentAction().setCallId("call_slow_a");
        multiDecision.setAdditionalToolCalls(List.of(
                com.nailinai.ragent.infra.chat.ToolCall.of("call_slow_b", "slow_b", Map.of())));
        PlannerDecision finishDecision = finishDecision("task_final", "完成", planOf("task_final"));
        when(agentPlannerService.decide(any(), any(), any(), anyList()))
                .thenReturn(multiDecision, finishDecision);

        List<Long> observedUsers = new CopyOnWriteArrayList<>();

        ToolExecutor slowA = mock(ToolExecutor.class);
        when(slowA.getToolName()).thenReturn("slow_a");
        when(slowA.execute(anyMap(), any())).thenAnswer(invocation -> {
            observedUsers.add(UserIdHolder.get());
            Thread.sleep(300);
            return ToolExecutionResult.builder()
                    .trace(ToolCallTraceResponse.builder()
                            .toolName("slow_a").displayName("Slow A").source("builtin")
                            .status("SUCCESS").summary("a ok").durationMs(300L).build())
                    .summary("a ok")
                    .build();
        });
        when(toolExecutorRegistry.getRequired("slow_a")).thenReturn(slowA);

        ToolExecutor slowB = mock(ToolExecutor.class);
        when(slowB.getToolName()).thenReturn("slow_b");
        when(slowB.execute(anyMap(), any())).thenAnswer(invocation -> {
            observedUsers.add(UserIdHolder.get());
            Thread.sleep(300);
            return ToolExecutionResult.builder()
                    .trace(ToolCallTraceResponse.builder()
                            .toolName("slow_b").displayName("Slow B").source("builtin")
                            .status("SUCCESS").summary("b ok").durationMs(300L).build())
                    .summary("b ok")
                    .build();
        });
        when(toolExecutorRegistry.getRequired("slow_b")).thenReturn(slowB);

        UserIdHolder.set(99L);
        long start = System.currentTimeMillis();
        AgentRuntimeResult result;
        try {
            result = service.run(buildRequest(), List.of(), buildRetrievalResult());
        } finally {
            UserIdHolder.clear();
        }
        long elapsed = System.currentTimeMillis() - start;

        assertThat(result.getRun().getStatus()).isEqualTo("SUCCESS");
        assertThat(elapsed).isLessThan(550L);
        assertThat(observedUsers).containsExactlyInAnyOrder(99L, 99L);
        assertThat(result.getToolCalls()).extracting(ToolCallTraceResponse::getToolName)
                .containsExactly("slow_a", "slow_b");
        List<AgentStep> toolSteps = result.getSteps().stream()
                .filter(step -> "tool_call".equals(step.getStepType()))
                .toList();
        assertThat(toolSteps).hasSize(2);
        assertThat(toolSteps.get(0).getToolCallId()).isEqualTo("call_slow_a");
        assertThat(toolSteps.get(1).getToolCallId()).isEqualTo("call_slow_b");
    }

    @Test
    @DisplayName("同响应多工具遇到单任务预算上限：仅放行预算内的首个调用，后续超额调用被守卫拦截")
    void parallelToolCalls_shouldRespectPerTaskBudgetHookSequentiallyInPreparePhase() {
        service.setTurnHooks(List.of(new PerTaskToolBudgetHook(1)));

        PlannerDecision multiDecision = toolCallDecision("task_1", "kb_lookup", Map.of("query", "q1"));
        multiDecision.setAdditionalToolCalls(List.of(
                com.nailinai.ragent.infra.chat.ToolCall.of("call_2", "kb_catalog", Map.of())));
        PlannerDecision finishDecision = finishDecision("task_final", "综合回答", planOf("task_final"));
        when(agentPlannerService.decide(any(), any(), any(), anyList()))
                .thenReturn(multiDecision, finishDecision);

        ToolExecutor lookupExecutor = mock(ToolExecutor.class);
        when(lookupExecutor.getToolName()).thenReturn("kb_lookup");
        when(lookupExecutor.execute(anyMap(), any())).thenReturn(
                ToolExecutionResult.builder().summary("lookup ok").build());
        when(toolExecutorRegistry.getRequired("kb_lookup")).thenReturn(lookupExecutor);

        AgentRuntimeResult result = service.run(buildRequest(), List.of(), buildRetrievalResult());

        assertThat(result.getSteps())
                .anyMatch(step -> "tool_call".equals(step.getStepType())
                        && "kb_lookup".equals(step.getToolName())
                        && "SUCCESS".equals(step.getStatus()));
        assertThat(result.getSteps())
                .anyMatch(step -> "guard".equals(step.getStepType())
                        && "kb_catalog".equals(step.getToolName())
                        && "SKIPPED".equals(step.getStatus()));
    }

    @Test
    @DisplayName("子代理 token 用量汇总进父运行 RunUsage，且工具独立超时可覆盖默认值")
    void childUsage_shouldRollUpIntoParentRunUsage() {
        PlannerDecision subDecision = toolCallDecision("task_1", "spawn_subagent", Map.of("goal", "子任务"));
        PlannerDecision finishDecision = finishDecision("task_final", "综合回答", planOf("task_final"));
        when(agentPlannerService.decide(any(), any(), any(), anyList()))
                .thenReturn(subDecision, finishDecision);

        ToolExecutor subExecutor = mock(ToolExecutor.class);
        when(subExecutor.getToolName()).thenReturn("spawn_subagent");
        when(subExecutor.getExecutionTimeoutMs()).thenReturn(180_000L);
        when(subExecutor.execute(anyMap(), any())).thenReturn(
                ToolExecutionResult.builder()
                        .summary("子代理完成")
                        .observation("子代理结论")
                        .childUsage(new com.nailinai.ragent.agent.dto.RunUsage(3, 400, 120, 200, 10, 5000L))
                        .build());
        when(toolExecutorRegistry.getRequired("spawn_subagent")).thenReturn(subExecutor);

        AgentRuntimeResult result = service.run(buildRequest(), List.of(), buildRetrievalResult());

        assertThat(result.getRun().getStatus()).isEqualTo("SUCCESS");
        assertThat(result.getUsage().llmCalls()).isEqualTo(5); // 2 parent planner + 3 child
        assertThat(result.getUsage().inputTokens()).isEqualTo(400);
        assertThat(result.getUsage().outputTokens()).isEqualTo(120);
        assertThat(result.getUsage().cachedTokens()).isEqualTo(200);
        assertThat(result.getUsage().reasoningTokens()).isEqualTo(10);
    }

    private ChatRequest buildRequest() {
        ChatRequest request = new ChatRequest();
        request.setSessionId("sess-1");
        request.setKbId(1L);
        request.setQuestion("测试问题");
        return request;
    }

    private RetrievalResult buildRetrievalResult() {
        DocumentChunk chunk = new DocumentChunk();
        chunk.setId(1L);
        chunk.setKbId(1L);
        chunk.setChunkText("测试切片内容");
        return RetrievalResult.builder().chunks(List.of(chunk)).build();
    }

    private List<AgentPlanItem> planOf(String... keys) {
        return java.util.Arrays.stream(keys)
                .map(key -> {
                    AgentPlanItem item = new AgentPlanItem();
                    item.setKey(key);
                    item.setTitle(key);
                    item.setDescription(key);
                    return item;
                })
                .toList();
    }

    private PlannerDecision finishDecision(String taskKey, String response, List<AgentPlanItem> plan) {
        PlannerDecision decision = new PlannerDecision();
        decision.setPlan(plan);
        PlannerCurrentAction action = new PlannerCurrentAction();
        action.setTaskKey(taskKey);
        action.setAction("finish");
        action.setResponse(response);
        action.setReason("task finished");
        decision.setCurrentAction(action);
        return decision;
    }

    private PlannerDecision toolCallDecision(String taskKey, String tool, Map<String, Object> arguments) {
        PlannerDecision decision = new PlannerDecision();
        decision.setPlan(List.of());
        PlannerCurrentAction action = new PlannerCurrentAction();
        action.setTaskKey(taskKey);
        action.setAction("tool_call");
        action.setTool(tool);
        action.setArguments(arguments);
        action.setReason("need more info");
        decision.setCurrentAction(action);
        return decision;
    }

    private PlannerDecision gapDecision(String taskKey, String response) {
        PlannerDecision decision = new PlannerDecision();
        decision.setPlan(List.of());
        PlannerCurrentAction action = new PlannerCurrentAction();
        action.setTaskKey(taskKey);
        action.setAction("respond_with_gap");
        action.setResponse(response);
        action.setReason("information gap");
        decision.setCurrentAction(action);
        return decision;
    }
}
