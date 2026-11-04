package com.nailinai.ragent.agent;

import com.nailinai.ragent.agent.dto.AgentRunState;
import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.dto.response.RetrievalResult;
import com.nailinai.ragent.entity.AgentRunEntity;
import com.nailinai.ragent.entity.DocumentChunk;
import com.nailinai.ragent.mapper.AgentRunMapper;
import com.nailinai.ragent.mapper.AgentStepMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AgentRunStore 的 checkpoint 读写与启动恢复测试。
 *
 * <p>重点锁死「快照能原样读回」：state_json 里嵌了请求、检索结果、切片时间戳等
 * 多层结构，序列化只要少注册一个模块（JavaTimeModule）就会在恢复时炸掉。</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AgentRunStoreCheckpointTest {

    @Mock
    private AgentRunMapper agentRunMapper;
    @Mock
    private AgentStepMapper agentStepMapper;
    @Mock
    private AgentStepHistoryService agentStepHistoryService;

    private AgentRunStore store;

    @BeforeEach
    void setUp() {
        store = new AgentRunStore(agentRunMapper, agentStepMapper, agentStepHistoryService);
    }

    @Test
    @DisplayName("saveCheckpoint 把完整快照写入 state_json（含请求与检索切片）")
    void saveCheckpoint_shouldSerializeFullState() {
        AgentRunState state = fullState();

        store.saveCheckpoint(state);

        ArgumentCaptor<String> jsonCaptor = ArgumentCaptor.forClass(String.class);
        verify(agentRunMapper).updateCheckpoint(eq("run_1"), jsonCaptor.capture(), any(LocalDateTime.class));
        String json = jsonCaptor.getValue();
        assertThat(json).contains("\"runId\":\"run_1\"");
        assertThat(json).contains("\"sessionId\":\"sess-1\"");
        assertThat(json).contains("切片正文");
        assertThat(json).contains("\"lastStepIndex\":3");
    }

    @Test
    @DisplayName("loadCheckpoint 能把 saveCheckpoint 写出的 JSON 原样读回")
    void loadCheckpoint_shouldRoundTripState() {
        AgentRunState state = fullState();
        ArgumentCaptor<String> jsonCaptor = ArgumentCaptor.forClass(String.class);
        store.saveCheckpoint(state);
        verify(agentRunMapper).updateCheckpoint(eq("run_1"), jsonCaptor.capture(), any(LocalDateTime.class));

        AgentRunEntity entity = new AgentRunEntity();
        entity.setRunId("run_1");
        entity.setStateJson(jsonCaptor.getValue());
        when(agentRunMapper.selectByRunId("run_1")).thenReturn(entity);

        AgentRunState restored = store.loadCheckpoint("run_1");

        assertThat(restored).isNotNull();
        assertThat(restored.getRunId()).isEqualTo("run_1");
        assertThat(restored.getVersion()).isEqualTo(AgentRunState.CURRENT_VERSION);
        assertThat(restored.getRequest().getQuestion()).isEqualTo("继续");
        assertThat(restored.getRetrievalResult().getChunks()).hasSize(1);
        assertThat(restored.getRetrievalResult().getChunks().get(0).getChunkText()).isEqualTo("切片正文");
        assertThat(restored.getLastStepIndex()).isEqualTo(3);
        assertThat(restored.getToolCallsPerTask()).containsEntry("task_1", 2);
        assertThat(restored.isLoopCompleted()).isFalse();
    }

    @Test
    @DisplayName("快照版本不匹配：返回 null，拒绝按新语义解释旧数据")
    void loadCheckpoint_shouldRejectUnknownVersion() {
        AgentRunEntity entity = new AgentRunEntity();
        entity.setRunId("run_old");
        entity.setStateJson("{\"version\":99,\"runId\":\"run_old\"}");
        when(agentRunMapper.selectByRunId("run_old")).thenReturn(entity);

        assertThat(store.loadCheckpoint("run_old")).isNull();
    }

    @Test
    @DisplayName("损坏的 state_json：返回 null 而不是抛异常打断恢复流程")
    void loadCheckpoint_shouldReturnNullOnCorruptedJson() {
        AgentRunEntity entity = new AgentRunEntity();
        entity.setRunId("run_bad");
        entity.setStateJson("{not-json");
        when(agentRunMapper.selectByRunId("run_bad")).thenReturn(entity);

        assertThat(store.loadCheckpoint("run_bad")).isNull();
    }

    @Test
    @DisplayName("saveCheckpoint 的 DB 故障被吞掉：可恢复性不能反过来阻断当前运行")
    void saveCheckpoint_shouldSwallowDatabaseFailure() {
        when(agentRunMapper.updateCheckpoint(anyString(), anyString(), any(LocalDateTime.class)))
                .thenThrow(new RuntimeException("db down"));

        store.saveCheckpoint(fullState());
        // 没有异常抛出即通过
    }

    @Test
    @DisplayName("stale 恢复按心跳阈值调用 UPDATE；单实例全量恢复走另一条 SQL")
    void recovery_shouldUseConfiguredStrategy() {
        store.markStaleRunsInterrupted(Duration.ofMinutes(5));
        verify(agentRunMapper).markStaleInterrupted(any(LocalDateTime.class));

        store.markAllRunningInterrupted();
        verify(agentRunMapper).markAllRunningInterrupted();
    }

    private AgentRunState fullState() {
        ChatRequest request = new ChatRequest();
        request.setSessionId("sess-1");
        request.setQuestion("继续");
        request.setKbId(2L);

        DocumentChunk chunk = new DocumentChunk();
        chunk.setDocId(1L);
        chunk.setChunkText("切片正文");
        chunk.setCreatedAt(LocalDateTime.of(2026, 1, 1, 0, 0));

        return AgentRunState.builder()
                .runId("run_1")
                .ownerUserId(1L)
                .request(request)
                .retrievalResult(RetrievalResult.builder()
                        .originalQuery("继续")
                        .effectiveQuery("继续")
                        .chunks(List.of(chunk))
                        .build())
                .plan(List.of())
                .lastStepIndex(3)
                .toolCallsPerTask(java.util.Map.of("task_1", 2))
                .terminalStatus("RUNNING")
                .build();
    }
}