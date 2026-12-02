package com.nailinai.ragent.agent;

import com.nailinai.ragent.agent.dto.AgentRun;
import com.nailinai.ragent.chat.service.RetrievalService;
import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.dto.response.RetrievalResult;
import com.nailinai.ragent.entity.DocumentChunk;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatAgentOrchestratorAdaptiveTest {

    @Mock
    private RetrievalService retrievalService;
    @Mock
    private AgentRuntimeService agentRuntimeService;
    @Mock
    private FinalAnswerComposer finalAnswerComposer;
    @Mock
    private AgentRunStore agentRunStore;
    @Mock
    private AgentRuntimeListener listener;

    @Test
    @DisplayName("prepareAdaptive 命中快路径时跳过 AgentRuntimeService 并落库 run 记录")
    void prepareAdaptive_fastPathShouldSkipAgentLoopAndPersistRun() {
        ChatAgentOrchestrator orchestrator = new ChatAgentOrchestrator(
                retrievalService, agentRuntimeService, finalAnswerComposer, 4, 0.6);
        orchestrator.setAdaptiveRagPolicy(new AdaptiveRagPolicy(true, 0.50, 0.25, 160));
        orchestrator.setAgentRunStore(agentRunStore);

        DocumentChunk chunk = new DocumentChunk();
        chunk.setDocId(11L);
        chunk.setDocumentName("deploy.pdf");
        chunk.setFileType("pdf");
        chunk.setChunkIndex(2);
        chunk.setChunkText("开放 8080 端口。");
        chunk.setScore(0.86);

        RetrievalResult retrieval = RetrievalResult.builder()
                .originalQuery("开放什么端口")
                .effectiveQuery("开放什么端口")
                .reranked(false)
                .chunks(List.of(chunk))
                .build();

        when(finalAnswerComposer.buildPrompt(any(), any(), any())).thenReturn("fast-prompt");

        ChatRequest request = new ChatRequest();
        request.setKbId(1L);
        request.setSessionId("sess-1");
        request.setQuestion("开放什么端口？");

        ChatAgentOrchestrator.ToolOrchestrationResult result = orchestrator.prepareAdaptive(
                request, List.of(), retrieval, listener, new AtomicBoolean(false));

        verifyNoInteractions(agentRuntimeService);
        verify(agentRunStore).createRun(argThat((AgentRun run) ->
                "sess-1".equals(run.getSessionId()) && Long.valueOf(1L).equals(run.getKbId())));
        verify(listener).onRunCreated(any());

        assertThat(result.getAnswerMode()).isEqualTo("rag_fast");
        assertThat(result.getRunStatus()).isEqualTo("SUCCESS");
        assertThat(result.getFinalPrompt()).isEqualTo("fast-prompt");
        assertThat(result.getReferences()).hasSize(1);
        assertThat(result.getAgentSteps()).isEmpty();
    }
}
