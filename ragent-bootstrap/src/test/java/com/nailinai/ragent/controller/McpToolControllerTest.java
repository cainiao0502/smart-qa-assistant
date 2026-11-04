package com.nailinai.ragent.controller;

import com.nailinai.ragent.agent.dto.ToolContext;
import com.nailinai.ragent.agent.dto.ToolExecutionResult;
import com.nailinai.ragent.agent.tool.DocumentDetailToolExecutor;
import com.nailinai.ragent.agent.tool.KnowledgeBaseCatalogToolExecutor;
import com.nailinai.ragent.agent.tool.KnowledgeBaseLookupToolExecutor;
import com.nailinai.ragent.dto.response.ReferenceChunkResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class McpToolControllerTest {

    private final KnowledgeBaseLookupToolExecutor lookup = mock(KnowledgeBaseLookupToolExecutor.class);
    private final KnowledgeBaseCatalogToolExecutor catalog = mock(KnowledgeBaseCatalogToolExecutor.class);
    private final DocumentDetailToolExecutor detail = mock(DocumentDetailToolExecutor.class);
    private final McpToolController controller = new McpToolController(lookup, catalog, detail);

    @Test
    @DisplayName("kb_catalog：构造 kbId 上下文并透传工具结果")
    void catalog_shouldPassKbIdAndMapResult() {
        ToolExecutionResult result = result("empty");
        when(catalog.execute(anyMap(), any())).thenReturn(result);

        Map<String, Object> body = controller.kbCatalog(12L);

        assertThat(body).containsEntry("summary", "empty").containsEntry("content", "ctx");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<ToolContext> contextCaptor = ArgumentCaptor.forClass(ToolContext.class);
        verify(catalog).execute(anyMap(), contextCaptor.capture());
        assertThat(contextCaptor.getValue().getRequest().getKbId()).isEqualTo(12L);
    }

    @Test
    @DisplayName("kb_lookup：query/topK/scoreThreshold 进入参数，kbId 进入上下文")
    void lookup_shouldMapArguments() {
        when(lookup.execute(anyMap(), any())).thenReturn(result("hits"));
        controller.kbLookup(12L, "量子退火", 6, 0.4);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> argsCaptor = ArgumentCaptor.forClass(Map.class);
        ArgumentCaptor<ToolContext> contextCaptor = ArgumentCaptor.forClass(ToolContext.class);
        verify(lookup).execute(argsCaptor.capture(), contextCaptor.capture());
        assertThat(argsCaptor.getValue()).containsEntry("query", "量子退火")
                .containsEntry("topK", 6)
                .containsEntry("scoreThreshold", 0.4);
        assertThat(contextCaptor.getValue().getRequest().getKbId()).isEqualTo(12L);
    }

    @Test
    @DisplayName("document_detail：docId / documentName 都可选")
    void detail_shouldOnlyPassProvidedArguments() {
        when(detail.execute(anyMap(), any())).thenReturn(result("detail"));
        controller.documentDetail(12L, 9L, null);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> argsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(detail).execute(argsCaptor.capture(), any());
        assertThat(argsCaptor.getValue()).containsEntry("docId", 9L);
        assertThat(argsCaptor.getValue()).doesNotContainKey("documentName");
    }

    private static ToolExecutionResult result(String summary) {
        return ToolExecutionResult.builder()
                .summary(summary)
                .supplementalContext("ctx")
                .references(List.of(ReferenceChunkResponse.builder().docId(1L).build()))
                .rawResult(Map.of("documentCount", 1))
                .build();
    }
}