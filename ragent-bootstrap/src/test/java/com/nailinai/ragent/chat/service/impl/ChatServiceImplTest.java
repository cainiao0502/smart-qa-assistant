package com.nailinai.ragent.chat.service.impl;

import com.nailinai.ragent.agent.AgentRunStore;
import com.nailinai.ragent.agent.AgentRuntimeListener;
import com.nailinai.ragent.agent.AgentSteeringQueue;
import com.nailinai.ragent.agent.ChatAgentOrchestrator;
import com.nailinai.ragent.agent.FinalAnswerComposer;
import com.nailinai.ragent.agent.dto.AgentRun;
import com.nailinai.ragent.agent.dto.AgentRunState;
import com.nailinai.ragent.agent.dto.AgentStep;
import com.nailinai.ragent.chat.service.ChatStreamSink;
import com.nailinai.ragent.entity.AgentRunEntity;
import com.nailinai.ragent.chat.guardrail.GuardrailManager;
import com.nailinai.ragent.chat.guardrail.GuardrailResult;
import com.nailinai.ragent.chat.intent.IntentClassifier;
import com.nailinai.ragent.chat.intent.IntentDecision;
import com.nailinai.ragent.chat.intent.Intent;
import com.nailinai.ragent.chat.intent.IntentRouter;
import com.nailinai.ragent.chat.service.MemoryService;
import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.dto.response.ChatResponse;
import com.nailinai.ragent.dto.response.RetrievalResult;
import com.nailinai.ragent.entity.ChatMessage;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.infra.chat.ChatClient;
import com.nailinai.ragent.mapper.ChatMessageMapper;
import com.nailinai.ragent.user.context.UserIdHolder;
import com.nailinai.ragent.util.CitationValidator;
import com.nailinai.ragent.util.PromptBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.concurrent.ScheduledExecutorService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ChatServiceImpl 聊天主链路的单元测试。
 *
 * <p>覆盖：护栏拦截（BAD_REQUEST）、会话并发冲突（CONFLICT）、
 * CLARIFY / DIRECT / AGENT 三种路由分支、Agent 编排失败时运行状态回写。
 */
@ExtendWith(MockitoExtension.class)
class ChatServiceImplTest {

    @Mock
    private MemoryService memoryService;
    @Mock
    private ChatAgentOrchestrator chatAgentOrchestrator;
    @Mock
    private FinalAnswerComposer finalAnswerComposer;
    @Mock
    private AgentRunStore agentRunStore;
    @Mock
    private PromptBuilder promptBuilder;
    @Mock
    private ChatClient chatClient;
    @Mock
    private ChatMessageMapper chatMessageMapper;
    @Mock
    private IntentClassifier intentClassifier;
    @Mock
    private IntentRouter intentRouter;
    @Mock
    private SessionExecutionGuard sessionExecutionGuard;
    @Mock
    private ContextWindowManager contextWindowManager;
    @Mock
    private GuardrailManager guardrailManager;
    @Mock
    private ScheduledExecutorService sseHeartbeatExecutor;

    private ChatServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ChatServiceImpl(
                memoryService, chatAgentOrchestrator, finalAnswerComposer, agentRunStore,
                promptBuilder, chatClient, chatMessageMapper,
                intentClassifier, intentRouter, sessionExecutionGuard, contextWindowManager,
                guardrailManager, new CitationValidator(), sseHeartbeatExecutor, 4, 0.4, 6, false);
        lenient().when(contextWindowManager.trimHistory(any(), anyInt()))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    @DisplayName("护栏拒绝：抛出 BAD_REQUEST，且不触碰会话锁")
    void guardrailDenied_shouldThrowBadRequestBeforeLock() {
        when(guardrailManager.validate(any())).thenReturn(GuardrailResult.fail("输入包含疑似提示注入内容"));

        assertThatThrownBy(() -> service.chat(buildRequest()))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> {
                    BusinessException be = (BusinessException) ex;
                    assertThat(be.getErrorCode()).isEqualTo(ErrorCode.BAD_REQUEST);
                    assertThat(be.getMessage()).contains("注入");
                });
        verify(sessionExecutionGuard, never()).tryAcquire(anyString());
    }

    @Test
    @DisplayName("会话归属：他人 session 在写消息前被拒绝")
    void foreignSession_shouldBeRejectedBeforeWrite() {
        when(guardrailManager.validate(any())).thenReturn(GuardrailResult.pass());
        when(sessionExecutionGuard.tryAcquire(anyString())).thenReturn(true);
        ChatMessage foreign = new ChatMessage();
        foreign.setOwnerUserId(99L);
        when(memoryService.getRecentMessages(anyString(), anyInt())).thenReturn(List.of(foreign));
        UserIdHolder.set(7L);
        try {
            assertThatThrownBy(() -> service.chat(buildRequest()))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                            .isEqualTo(ErrorCode.NOT_FOUND));
            verify(memoryService, never()).saveUserMessage(anyString(), anyLong(), anyString());
        } finally {
            UserIdHolder.clear();
        }
    }

    @Test
    @DisplayName("会话正在处理：抛出 CONFLICT")
    void sessionBusy_shouldThrowConflict() {
        when(guardrailManager.validate(any())).thenReturn(GuardrailResult.pass());
        when(sessionExecutionGuard.tryAcquire(anyString())).thenReturn(false);

        assertThatThrownBy(() -> service.chat(buildRequest()))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(ErrorCode.CONFLICT));
    }

    @Test
    @DisplayName("CLARIFY 分支：返回澄清响应并持久化")
    void clarify_shouldReturnClarifyAndPersist() {
        when(guardrailManager.validate(any())).thenReturn(GuardrailResult.pass());
        when(sessionExecutionGuard.tryAcquire(anyString())).thenReturn(true);
        when(intentClassifier.classify(any())).thenReturn(IntentDecision.clarify("请补充说明"));
        when(intentRouter.route(any(), any(), any())).thenReturn(IntentRouter.RoutingOutcome.clarify("请补充说明"));

        ChatResponse response = service.chat(buildRequest());

        assertThat(response.getAnswerMode()).isEqualTo("clarify");
        assertThat(response.getClarification()).isEqualTo("请补充说明");
        verify(memoryService).saveAssistantMessage(anyString(), any(), any(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("DIRECT 分支：直连 LLM 返回 chat 回答")
    void direct_shouldReturnChatAnswer() {
        when(guardrailManager.validate(any())).thenReturn(GuardrailResult.pass());
        when(sessionExecutionGuard.tryAcquire(anyString())).thenReturn(true);
        when(intentClassifier.classify(any())).thenReturn(IntentDecision.system());
        when(intentRouter.route(any(), any(), any())).thenReturn(IntentRouter.RoutingOutcome.direct("direct-prompt"));
        when(promptBuilder.buildPrompt(any(), any(), any(), any(), any(), any(), anyBoolean()))
                .thenReturn("direct-prompt");
        when(chatClient.chat("direct-prompt")).thenReturn("直连回答");

        ChatResponse response = service.chat(buildRequest());

        assertThat(response.getAnswerMode()).isEqualTo("chat");
        assertThat(response.getAnswer()).isEqualTo("直连回答");
        verify(memoryService).saveAssistantMessage(anyString(), any(), any(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("AGENT 分支：编排完成并回写运行状态与引用")
    void agent_shouldCompleteRunAndPersist() {
        when(guardrailManager.validate(any())).thenReturn(GuardrailResult.pass());
        when(sessionExecutionGuard.tryAcquire(anyString())).thenReturn(true);
        when(intentClassifier.classify(any())).thenReturn(new IntentDecision(Intent.KB, null));

        ChatAgentOrchestrator.ToolOrchestrationResult orchestration = buildOrchestration();
        when(intentRouter.route(any(), any(), any())).thenReturn(IntentRouter.RoutingOutcome.agent(orchestration));
        when(finalAnswerComposer.composeAnswer(anyString())).thenReturn("编排回答");

        ChatResponse response = service.chat(buildRequest());

        assertThat(response.getRunId()).isEqualTo("run-1");
        assertThat(response.getRunStatus()).isEqualTo("SUCCESS");
        assertThat(response.getAnswer()).isEqualTo("编排回答");
        assertThat(response.getAnswerMode()).isEqualTo("agent");
        // 完成运行时会一并落库成本/耗时统计，因此走 4 参重载
        verify(agentRunStore).completeRun(
                org.mockito.ArgumentMatchers.eq("run-1"),
                org.mockito.ArgumentMatchers.eq("SUCCESS"),
                org.mockito.ArgumentMatchers.eq("编排回答"),
                any());
        verify(memoryService).saveAssistantMessage(anyString(), any(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("AGENT 编排失败：运行状态回写 FAILED 后抛出异常")
    void agentFailure_shouldMarkRunFailedAndRethrow() {
        when(guardrailManager.validate(any())).thenReturn(GuardrailResult.pass());
        when(sessionExecutionGuard.tryAcquire(anyString())).thenReturn(true);
        when(intentClassifier.classify(any())).thenReturn(new IntentDecision(Intent.KB, null));

        ChatAgentOrchestrator.ToolOrchestrationResult orchestration = buildOrchestration();
        when(intentRouter.route(any(), any(), any())).thenReturn(IntentRouter.RoutingOutcome.agent(orchestration));
        when(finalAnswerComposer.composeAnswer(anyString())).thenThrow(new RuntimeException("compose failed"));

        assertThatThrownBy(() -> service.chat(buildRequest()))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("compose failed");
        verify(agentRunStore).completeRun("run-1", "FAILED", null);
    }

    @Test
    @DisplayName("终态已写成功后落消息失败：不得把 SUCCESS 改写成 FAILED")
    void agentFailureAfterCompleteRun_shouldNotOverwriteSuccess() {
        when(guardrailManager.validate(any())).thenReturn(GuardrailResult.pass());
        when(sessionExecutionGuard.tryAcquire(anyString())).thenReturn(true);
        when(intentClassifier.classify(any())).thenReturn(new IntentDecision(Intent.KB, null));

        ChatAgentOrchestrator.ToolOrchestrationResult orchestration = buildOrchestration();
        when(intentRouter.route(any(), any(), any())).thenReturn(IntentRouter.RoutingOutcome.agent(orchestration));
        when(finalAnswerComposer.composeAnswer(anyString())).thenReturn("编排回答");
        doThrow(new RuntimeException("persist failed")).when(memoryService)
                .saveAssistantMessage(anyString(), any(), anyString(), anyString(), anyString(), anyString());

        assertThatThrownBy(() -> service.chat(buildRequest()))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("persist failed");

        verify(agentRunStore).completeRun(
                org.mockito.ArgumentMatchers.eq("run-1"),
                org.mockito.ArgumentMatchers.eq("SUCCESS"),
                org.mockito.ArgumentMatchers.eq("编排回答"),
                any());
        verify(agentRunStore, never()).completeRun(
                org.mockito.ArgumentMatchers.eq("run-1"),
                org.mockito.ArgumentMatchers.eq("FAILED"),
                org.mockito.ArgumentMatchers.nullable(String.class));
    }

    @Test
    @DisplayName("流式：运行已创建但路由装配失败时，仍把该 run 落为 FAILED")
    void streamFailureBeforeOrchestration_shouldCompleteCreatedRunFailed() {
        when(guardrailManager.validate(any())).thenReturn(GuardrailResult.pass());
        when(sessionExecutionGuard.tryAcquire(anyString())).thenReturn(true);
        when(memoryService.getRecentMessages(anyString(), anyInt())).thenReturn(List.of());
        when(intentClassifier.classify(any())).thenReturn(new IntentDecision(Intent.KB, null));
        when(intentRouter.route(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            AgentRuntimeListener listener = invocation.getArgument(3);
            listener.onRunCreated(AgentRun.builder().runId("run-stream").status("RUNNING").build());
            throw new IllegalStateException("route failed");
        });

        ChatStreamSink sink = mock(ChatStreamSink.class);
        service.streamChat(buildRequest(), sink);

        verify(agentRunStore).completeRun("run-stream", "FAILED", null);
        verify(sink).complete();
    }

    @Test
    @DisplayName("会话锁在异常路径下也会被释放")
    void sessionLock_shouldBeReleasedOnException() {
        when(guardrailManager.validate(any())).thenReturn(GuardrailResult.pass());
        when(sessionExecutionGuard.tryAcquire(anyString())).thenReturn(true);
        when(intentClassifier.classify(any())).thenThrow(new RuntimeException("classifier down"));

        assertThatThrownBy(() -> service.chat(buildRequest()))
                .isInstanceOf(RuntimeException.class);
        verify(sessionExecutionGuard).release(anyString());
    }

    @Test
    @DisplayName("恢复：非 INTERRUPTED 状态拒绝，且不占用会话锁")
    void resumeNotInterrupted_shouldThrowConflictBeforeLock() {
        AgentRunEntity run = buildRun("SUCCESS");
        when(agentRunStore.getRun("run-1")).thenReturn(run);
        when(memoryService.getSessionMessages("sess-1")).thenReturn(List.of());

        assertThatThrownBy(() -> service.resumeRun("run-1"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.CONFLICT));
        verify(sessionExecutionGuard, never()).tryAcquire(anyString());
    }

    @Test
    @DisplayName("恢复：上一次已保存助手消息时只补终态，不重复调用模型")
    void resumeWithExistingAnswer_shouldBeIdempotent() {
        AgentRunEntity run = buildRun("INTERRUPTED");
        when(agentRunStore.getRun("run-1")).thenReturn(run);
        when(memoryService.getSessionMessages("sess-1")).thenReturn(List.of());
        AgentRunState completedState = buildResumeState();
        completedState.setLoopCompleted(true);
        when(agentRunStore.loadCheckpoint("run-1")).thenReturn(completedState);
        when(agentRunStore.getSteps("run-1")).thenReturn(List.of());
        when(sessionExecutionGuard.tryAcquire(anyString())).thenReturn(true);
        ChatMessage saved = new ChatMessage();
        saved.setContent("进程挂掉前已写入的回答");
        when(chatMessageMapper.selectAssistantByRunId("run-1")).thenReturn(saved);

        ChatResponse response = service.resumeRun("run-1");

        assertThat(response.getAnswer()).isEqualTo("进程挂掉前已写入的回答");
        verify(agentRunStore).completeRun(
                org.mockito.ArgumentMatchers.eq("run-1"),
                org.mockito.ArgumentMatchers.eq("SUCCESS"),
                org.mockito.ArgumentMatchers.eq("进程挂掉前已写入的回答"),
                any());
        verify(chatAgentOrchestrator, never()).resume(any(), any(), any(), any());
        verify(memoryService, never()).saveAssistantMessage(anyString(), any(), anyString(), anyString(), anyString(), anyString());
        verify(sessionExecutionGuard).release("sess-1");
    }

    @Test
    @DisplayName("恢复：已有助手消息但主循环未收尾（断线的部分答案）时继续恢复，不当成最终答案")
    void resumeWithPartialAnswer_shouldNotShortcut() {
        AgentRunEntity run = buildRun("INTERRUPTED");
        when(agentRunStore.getRun("run-1")).thenReturn(run);
        when(memoryService.getSessionMessages("sess-1")).thenReturn(List.of());
        when(agentRunStore.loadCheckpoint("run-1")).thenReturn(buildResumeState());
        when(agentRunStore.getSteps("run-1")).thenReturn(List.of());
        when(sessionExecutionGuard.tryAcquire(anyString())).thenReturn(true);
        ChatMessage partial = new ChatMessage();
        partial.setContent("断线时保存的半截回答");
        when(chatMessageMapper.selectAssistantByRunId("run-1")).thenReturn(partial);
        when(agentRunStore.markResumed("run-1")).thenReturn(true);
        when(chatAgentOrchestrator.resume(any(), any(), any(), any())).thenReturn(buildOrchestration());
        when(finalAnswerComposer.composeAnswer("final prompt")).thenReturn("最终回答");

        ChatResponse response = service.resumeRun("run-1");

        assertThat(response.getAnswer()).isEqualTo("最终回答");
        verify(chatAgentOrchestrator).resume(any(), any(), any(), any());
    }

    @Test
    @DisplayName("恢复：正常路径继续循环、落库回答并释放会话锁")
    void resume_shouldContinueRunAndPersistAnswer() {
        AgentRunEntity run = buildRun("INTERRUPTED");
        when(agentRunStore.getRun("run-1")).thenReturn(run);
        when(memoryService.getSessionMessages("sess-1")).thenReturn(List.of());
        when(agentRunStore.loadCheckpoint("run-1")).thenReturn(buildResumeState());
        when(agentRunStore.getSteps("run-1")).thenReturn(List.of(
                AgentStep.builder().runId("run-1").stepIndex(1).stepType("tool_call").status("SUCCESS").build()));
        when(sessionExecutionGuard.tryAcquire(anyString())).thenReturn(true);
        when(chatMessageMapper.selectAssistantByRunId("run-1")).thenReturn(null);
        when(agentRunStore.markResumed("run-1")).thenReturn(true);
        when(chatAgentOrchestrator.resume(any(), any(), any(), any())).thenReturn(buildOrchestration());
        when(finalAnswerComposer.composeAnswer("final prompt")).thenReturn("恢复后的回答");

        ChatResponse response = service.resumeRun("run-1");

        assertThat(response.getAnswer()).isEqualTo("恢复后的回答");
        assertThat(response.getRunStatus()).isEqualTo("SUCCESS");
        verify(agentRunStore).markResumed("run-1");
        verify(agentRunStore).completeRun(
                org.mockito.ArgumentMatchers.eq("run-1"),
                org.mockito.ArgumentMatchers.eq("SUCCESS"),
                org.mockito.ArgumentMatchers.eq("恢复后的回答"),
                any());
        verify(memoryService).saveAssistantMessage(
                org.mockito.ArgumentMatchers.eq("sess-1"),
                org.mockito.ArgumentMatchers.eq(1L),
                org.mockito.ArgumentMatchers.eq("run-1"),
                org.mockito.ArgumentMatchers.eq("恢复后的回答"),
                anyString(), anyString());
        verify(sessionExecutionGuard).release("sess-1");
    }

    @Test
    @DisplayName("恢复：加锁后状态已被并发改为 RUNNING 时返回 CONFLICT，不再重放")
    void resumeRace_shouldRecheckStatusInsideLock() {
        AgentRunEntity interrupted = buildRun("INTERRUPTED");
        AgentRunEntity running = buildRun("RUNNING");
        when(agentRunStore.getRun("run-1")).thenReturn(interrupted, running);
        when(memoryService.getSessionMessages("sess-1")).thenReturn(List.of());
        when(sessionExecutionGuard.tryAcquire(anyString())).thenReturn(true);

        assertThatThrownBy(() -> service.resumeRun("run-1"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.CONFLICT));
        verify(agentRunStore, never()).markResumed(anyString());
        verify(sessionExecutionGuard).release("sess-1");
    }

    @Test
    @DisplayName("恢复：条件更新失败（已被其他实例占用）时返回 CONFLICT 且不调用模型")
    void resumeAlreadyClaimed_shouldThrowConflict() {
        AgentRunEntity run = buildRun("INTERRUPTED");
        when(agentRunStore.getRun("run-1")).thenReturn(run);
        when(memoryService.getSessionMessages("sess-1")).thenReturn(List.of());
        when(agentRunStore.loadCheckpoint("run-1")).thenReturn(buildResumeState());
        when(agentRunStore.getSteps("run-1")).thenReturn(List.of());
        when(sessionExecutionGuard.tryAcquire(anyString())).thenReturn(true);
        when(agentRunStore.markResumed("run-1")).thenReturn(false);

        assertThatThrownBy(() -> service.resumeRun("run-1"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.CONFLICT));
        verify(chatAgentOrchestrator, never()).resume(any(), any(), any(), any());
        verify(sessionExecutionGuard).release("sess-1");
    }

    @Test
    @DisplayName("恢复：会话正被其他请求占用时返回 CONFLICT")
    void resumeSessionBusy_shouldThrowConflict() {
        AgentRunEntity run = buildRun("INTERRUPTED");
        when(agentRunStore.getRun("run-1")).thenReturn(run);
        when(memoryService.getSessionMessages("sess-1")).thenReturn(List.of());
        when(sessionExecutionGuard.tryAcquire(anyString())).thenReturn(false);

        assertThatThrownBy(() -> service.resumeRun("run-1"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.CONFLICT));
        verify(agentRunStore, never()).markResumed(anyString());
    }

    @Test
    @DisplayName("插话：运行中入队成功；运行已结束返回 CONFLICT")
    void steerRun_shouldEnqueueOnlyWhileRunning() {
        AgentSteeringQueue queue = new AgentSteeringQueue(5);
        service.setSteeringQueue(queue);

        AgentRunEntity running = buildRun("RUNNING");
        when(agentRunStore.getRun("run-1")).thenReturn(running);
        when(memoryService.getSessionMessages("sess-1")).thenReturn(List.of());

        assertThat(service.steerRun("run-1", "只查 2026 年")).isTrue();
        assertThat(queue.queueSize("run-1")).isEqualTo(1);

        AgentRunEntity finished = buildRun("SUCCESS");
        when(agentRunStore.getRun("run-2")).thenReturn(finished);
        assertThatThrownBy(() -> service.steerRun("run-2", "迟到的插话"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.CONFLICT));
    }

    @Test
    @DisplayName("多知识库请求：进入编排前对每个 kbIds 逐个校验读权限")
    void multiKbChat_shouldVerifyReadPermissionForAllKbIds() {
        com.nailinai.ragent.kb.KnowledgeBaseAccessService accessService =
                mock(com.nailinai.ragent.kb.KnowledgeBaseAccessService.class);
        service.setKbAccessService(accessService);
        when(guardrailManager.validate(any())).thenReturn(GuardrailResult.pass());
        when(accessService.requireReadable(1L, 7L))
                .thenReturn(new com.nailinai.ragent.entity.KnowledgeBase());
        doThrow(new BusinessException(ErrorCode.NOT_FOUND, "无权访问知识库"))
                .when(accessService).requireReadable(2L, 7L);

        ChatRequest multiReq = new ChatRequest();
        multiReq.setSessionId("sess-1");
        multiReq.setKbIds(List.of(1L, 2L));
        multiReq.setQuestion("联合问题");

        UserIdHolder.set(7L);
        try {
            assertThatThrownBy(() -> service.chat(multiReq))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                            .isEqualTo(ErrorCode.NOT_FOUND));
            verify(accessService).requireReadable(1L, 7L);
            verify(accessService).requireReadable(2L, 7L);
            verify(sessionExecutionGuard, never()).tryAcquire(anyString());
        } finally {
            UserIdHolder.clear();
        }
    }

    private AgentRunEntity buildRun(String status) {
        AgentRunEntity run = new AgentRunEntity();
        run.setRunId("run-1");
        run.setSessionId("sess-1");
        run.setStatus(status);
        // owner 为 NULL 时走会话消息归属校验；空会话直接放行（与 getRunDetail 同口径）
        run.setOwnerUserId(null);
        return run;
    }

    private AgentRunState buildResumeState() {
        ChatRequest request = buildRequest();
        return AgentRunState.builder()
                .runId("run-1")
                .request(request)
                .retrievalResult(RetrievalResult.builder()
                        .originalQuery("测试问题")
                        .effectiveQuery("测试问题")
                        .chunks(List.of())
                        .build())
                .plan(List.of())
                .lastStepIndex(1)
                .terminalStatus("SUCCESS")
                .build();
    }

    private ChatRequest buildRequest() {
        ChatRequest request = new ChatRequest();
        request.setSessionId("sess-1");
        request.setKbId(1L);
        request.setQuestion("测试问题");
        return request;
    }

    private ChatAgentOrchestrator.ToolOrchestrationResult buildOrchestration() {
        return ChatAgentOrchestrator.ToolOrchestrationResult.builder()
                .runId("run-1")
                .runStatus("SUCCESS")
                .finalPrompt("final prompt")
                .answerMode("agent")
                .retrievalResult(RetrievalResult.builder()
                        .originalQuery("测试问题")
                        .effectiveQuery("测试问题")
                        .queryRewritten(false)
                        .reranked(false)
                        .chunks(List.of())
                        .build())
                .references(List.of())
                .toolCalls(List.of())
                .agentPlan(List.of())
                .completedTaskKeys(List.of())
                .agentSteps(List.of())
                .build();
    }
}
