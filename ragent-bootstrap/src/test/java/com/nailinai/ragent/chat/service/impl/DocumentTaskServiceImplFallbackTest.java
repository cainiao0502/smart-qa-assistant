package com.nailinai.ragent.chat.service.impl;

import com.nailinai.ragent.chat.service.ChunkMetadataMapper;
import com.nailinai.ragent.chat.service.ContextualEnrichmentService;
import com.nailinai.ragent.chat.service.DocumentParser;
import com.nailinai.ragent.chat.service.ParsedDocument;
import com.nailinai.ragent.chat.service.TextChunker;
import com.nailinai.ragent.entity.Document;
import com.nailinai.ragent.entity.DocumentChunk;
import com.nailinai.ragent.entity.DocumentTask;
import com.nailinai.ragent.enums.DocumentStatus;
import com.nailinai.ragent.enums.TaskProgress;
import com.nailinai.ragent.enums.TaskStatus;
import com.nailinai.ragent.infra.embedding.EmbeddingClient;
import com.nailinai.ragent.mapper.DocumentChunkMapper;
import com.nailinai.ragent.mapper.DocumentMapper;
import com.nailinai.ragent.mapper.DocumentTaskMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DocumentTaskServiceImplFallbackTest {

    private static final Long DOC_ID = 10L;
    private static final String PARSED_TEXT = "alpha guide\nbeta setup";

    private DocumentTaskMapper taskMapper;
    private DocumentMapper documentMapper;
    private DocumentChunkMapper chunkMapper;
    private EmbeddingClient embeddingClient;
    private PlatformTransactionManager transactionManager;
    private DocumentTaskServiceImpl service;
    private final List<List<DocumentChunk>> insertedBatches = new ArrayList<>();

    @BeforeEach
    void setUp() {
        taskMapper = mock(DocumentTaskMapper.class);
        documentMapper = mock(DocumentMapper.class);
        chunkMapper = mock(DocumentChunkMapper.class);
        embeddingClient = mock(EmbeddingClient.class);
        transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenAnswer(invocation -> new SimpleTransactionStatus());

        DocumentParser parser = mock(DocumentParser.class);
        when(parser.parseStructured(any())).thenReturn(ParsedDocument.of(PARSED_TEXT));
        TextChunker chunker = mock(TextChunker.class);
        when(chunker.split(anyString())).thenReturn(List.of("alpha guide", "beta setup"));
        doAnswer(invocation -> {
            List<DocumentChunk> chunks = invocation.getArgument(0);
            insertedBatches.add(List.copyOf(chunks));
            return chunks.size();
        }).when(chunkMapper).batchInsert(anyList());

        service = new DocumentTaskServiceImpl(taskMapper, documentMapper, chunkMapper,
                parser, chunker, embeddingClient, mock(ContextualEnrichmentService.class),
                new ChunkMetadataMapper(), transactionManager, 2);
        service.setContextualConcurrency(1);
    }

    @Test
    @DisplayName("新文档在向量模型不可用时成功保存关键词切片并提示降级")
    void embeddingFailure_shouldPersistKeywordChunksAndCompleteTask() {
        when(documentMapper.selectById(DOC_ID)).thenReturn(document(DocumentStatus.UPLOADED, null));
        when(embeddingClient.embedBatch(anyList())).thenThrow(new IllegalStateException("embedding unavailable"));

        service.executeSync(1L, DOC_ID, false);

        assertThat(insertedBatches).hasSize(1);
        List<DocumentChunk> chunks = insertedBatches.get(0);
        assertThat(chunks).extracting(DocumentChunk::getChunkText)
                .containsExactly("alpha guide", "beta setup");
        assertThat(chunks).allSatisfy(chunk -> {
            assertThat(chunk.getDocId()).isEqualTo(DOC_ID);
            assertThat(chunk.getKbId()).isEqualTo(2L);
            assertThat(chunk.getChunkTokens()).isNotBlank();
            assertThat(chunk.getEmbeddingLiteral()).isNull();
        });
        assertThat(chunks.get(0).getChunkTokens()).contains("alpha", "guide");
        assertThat(chunks.get(1).getChunkTokens()).contains("beta", "setup");
        assertThat(lastDocumentUpdate().getStatus()).isEqualTo(DocumentStatus.INDEXED);
        assertThat(lastDocumentUpdate().getContent()).isEqualTo(PARSED_TEXT);
        DocumentTask completed = lastTaskUpdate(1L);
        assertThat(completed.getStatus()).isEqualTo(TaskStatus.SUCCESS);
        assertThat(completed.getProgress()).isEqualTo(TaskProgress.INDEXING);
        assertThat(completed.getErrorMessage()).isNull();
        assertThat(completed.getWarningMessage()).contains("关键词索引");
        verify(chunkMapper).deleteByDocId(DOC_ID);
        verify(transactionManager).commit(any());
    }

    @Test
    @DisplayName("已有索引强制重建时向量失败保留原切片和全文")
    void reindexEmbeddingFailure_shouldPreserveExistingIndexAndContent() {
        when(documentMapper.selectById(DOC_ID)).thenReturn(document(DocumentStatus.INDEXED, "old indexed content"));
        when(embeddingClient.embedBatch(anyList())).thenThrow(new IllegalStateException("embedding unavailable"));

        service.executeSync(1L, DOC_ID, true);

        verifyNoInteractions(chunkMapper);
        verifyNoInteractions(transactionManager);
        assertThat(lastDocumentUpdate().getStatus()).isEqualTo(DocumentStatus.INDEXED);
        assertThat(lastDocumentUpdate().getContent()).isEqualTo("old indexed content");
        DocumentTask completed = lastTaskUpdate(1L);
        assertThat(completed.getStatus()).isEqualTo(TaskStatus.SUCCESS);
        assertThat(completed.getErrorMessage()).isNull();
        assertThat(completed.getWarningMessage()).contains("保留原有索引");
    }

    @Test
    @DisplayName("关键词索引文档在向量恢复后强制重建成功并清除降级提示")
    void forceReindexAfterRecovery_shouldReplaceKeywordChunksWithVectors() {
        when(documentMapper.selectById(DOC_ID)).thenReturn(document(DocumentStatus.UPLOADED, null));
        when(embeddingClient.embedBatch(anyList()))
                .thenThrow(new IllegalStateException("embedding unavailable"))
                .thenReturn(List.of(List.of(0.1f, 0.2f), List.of(0.3f, 0.4f)));

        service.executeSync(1L, DOC_ID, false);
        service.executeSync(2L, DOC_ID, true);

        assertThat(insertedBatches).hasSize(2);
        assertThat(insertedBatches.get(0)).allSatisfy(chunk ->
                assertThat(chunk.getEmbeddingLiteral()).isNull());
        assertThat(insertedBatches.get(1)).extracting(DocumentChunk::getEmbeddingLiteral)
                .containsExactly("[0.1,0.2]", "[0.3,0.4]");
        assertThat(lastDocumentUpdate().getStatus()).isEqualTo(DocumentStatus.INDEXED);
        assertThat(lastDocumentUpdate().getContent()).isEqualTo(PARSED_TEXT);
        assertThat(lastTaskUpdate(1L).getWarningMessage()).contains("关键词索引");
        DocumentTask recovered = lastTaskUpdate(2L);
        assertThat(recovered.getStatus()).isEqualTo(TaskStatus.SUCCESS);
        assertThat(recovered.getErrorMessage()).isNull();
        assertThat(recovered.getWarningMessage()).isNull();
        verify(chunkMapper, times(2)).deleteByDocId(DOC_ID);
        verify(transactionManager, times(2)).commit(any());
    }

    private Document document(DocumentStatus status, String content) {
        Document document = new Document();
        document.setId(DOC_ID);
        document.setKbId(2L);
        document.setName("manual.txt");
        document.setFileType("txt");
        document.setStoragePath("uploads/manual.txt");
        document.setStatus(status);
        document.setContent(content);
        return document;
    }

    private Document lastDocumentUpdate() {
        ArgumentCaptor<Document> captor = ArgumentCaptor.forClass(Document.class);
        verify(documentMapper, atLeastOnce()).update(captor.capture());
        return captor.getValue();
    }

    private DocumentTask lastTaskUpdate(Long taskId) {
        ArgumentCaptor<DocumentTask> captor = ArgumentCaptor.forClass(DocumentTask.class);
        verify(taskMapper, atLeastOnce()).update(captor.capture());
        return captor.getAllValues().stream()
                .filter(task -> taskId.equals(task.getId()))
                .reduce((first, second) -> second)
                .orElseThrow();
    }
}
