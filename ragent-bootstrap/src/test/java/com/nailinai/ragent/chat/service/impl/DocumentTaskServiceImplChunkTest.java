package com.nailinai.ragent.chat.service.impl;

import com.nailinai.ragent.chat.service.ChunkMetadataMapper;
import com.nailinai.ragent.chat.service.ContextualEnrichmentService;
import com.nailinai.ragent.entity.Document;
import com.nailinai.ragent.entity.DocumentChunk;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DocumentTaskServiceImplChunkTest {

    private DocumentTaskServiceImpl service() {
        return new DocumentTaskServiceImpl(
                null, null, null, null, null, null, null,
                new ChunkMetadataMapper(),
                mock(PlatformTransactionManager.class), 2);
    }

    @Test
    @DisplayName("context 只进入索引输入，chunk_text 保留原文")
    void buildChunks_shouldKeepOriginalTextAndUseContextForIndexInput() {
        Document document = new Document();
        document.setId(1L);
        document.setKbId(2L);
        document.setName("doc.md");

        List<DocumentChunk> chunks = service().buildChunks(
                document,
                List.of("alpha", "beta"),
                List.of(List.of(0.1f, 0.2f), List.of(0.3f, 0.4f)),
                List.of("CTX-CHAPTER-1", ""),
                List.of("{\"page\":1,\"type\":\"text\"}", "{\"page\":2,\"type\":\"text\"}"));

        assertThat(chunks).hasSize(2);
        assertThat(chunks.get(0).getChunkText()).isEqualTo("alpha");
        assertThat(chunks.get(0).getContextHeader()).isEqualTo("CTX-CHAPTER-1");
        assertThat(chunks.get(0).getChunkTokens()).contains("ctx");
        assertThat(chunks.get(0).getChunkTokens()).contains("alpha");

        assertThat(chunks.get(1).getChunkText()).isEqualTo("beta");
        assertThat(chunks.get(1).getContextHeader()).isEmpty();
        assertThat(chunks.get(1).getChunkTokens()).doesNotContain("ctx");
        assertThat(chunks.get(1).getChunkTokens()).contains("beta");
    }

    @Test
    @DisplayName("context 缺失（未启用）：索引输入回落为原文")
    void buildChunks_withoutContext_shouldUseOriginalText() {
        Document document = new Document();
        document.setId(1L);
        document.setKbId(2L);
        document.setName("doc.md");

        List<DocumentChunk> chunks = service().buildChunks(
                document,
                List.of("alpha"),
                List.of(List.of(0.1f, 0.2f)),
                null,
                null);

        assertThat(chunks.get(0).getContextHeader()).isNull();
        assertThat(chunks.get(0).getChunkTokens()).contains("alpha");
    }

    @Test
    @DisplayName("Contextual Retrieval 并发补全：首片预热缓存后其余切片并发完成，顺序与失败兜底均严格正确")
    void enrichChunks_shouldPrimeFirstChunkAndRunRemainingConcurrentlyInOrder() {
        ContextualEnrichmentService enrichmentService = mock(ContextualEnrichmentService.class);
        List<String> recordedOrder = Collections.synchronizedList(new ArrayList<>());
        when(enrichmentService.buildContext(anyString(), anyString(), anyString())).thenAnswer(invocation -> {
            String chunk = invocation.getArgument(2);
            recordedOrder.add(chunk);
            if ("c2".equals(chunk)) {
                throw new RuntimeException("transient failure");
            }
            Thread.sleep(200);
            return "ctx-" + chunk;
        });

        DocumentTaskServiceImpl svc = new DocumentTaskServiceImpl(
                null, null, null, null, null, null, enrichmentService,
                new ChunkMetadataMapper(), mock(PlatformTransactionManager.class), 2);
        svc.setContextualConcurrency(4);

        long start = System.currentTimeMillis();
        List<String> result = svc.enrichChunks("doc.md", "full text", List.of("c0", "c1", "c2", "c3", "c4"));
        long elapsed = System.currentTimeMillis() - start;

        assertThat(result).containsExactly("ctx-c0", "ctx-c1", "", "ctx-c3", "ctx-c4");
        assertThat(recordedOrder.get(0)).isEqualTo("c0");
        // 串行 5*200 = 1000ms，预热首片 + 4 并发仅需 ~400ms
        assertThat(elapsed).isLessThan(750L);
    }
}