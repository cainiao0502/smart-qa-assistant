package com.nailinai.ragent.chat.service.impl;

import com.nailinai.ragent.chat.service.ChunkMetadataMapper;
import com.nailinai.ragent.chat.service.ContextualEnrichmentService;
import com.nailinai.ragent.chat.service.DocumentParser;
import com.nailinai.ragent.chat.service.ParsedDocument;
import com.nailinai.ragent.chat.service.TextChunker;
import com.nailinai.ragent.entity.Document;
import com.nailinai.ragent.enums.DocumentStatus;
import com.nailinai.ragent.infra.embedding.EmbeddingClient;
import com.nailinai.ragent.mapper.DocumentChunkMapper;
import com.nailinai.ragent.mapper.DocumentMapper;
import com.nailinai.ragent.mapper.DocumentTaskMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DocumentTaskServiceImplFailureTest {

    private DocumentTaskMapper documentTaskMapper;
    private DocumentMapper documentMapper;
    private DocumentParser documentParser;
    private TextChunker textChunker;
    private DocumentTaskServiceImpl service;

    @BeforeEach
    void setUp() {
        documentTaskMapper = mock(DocumentTaskMapper.class);
        documentMapper = mock(DocumentMapper.class);
        documentParser = mock(DocumentParser.class);
        textChunker = mock(TextChunker.class);
        service = new DocumentTaskServiceImpl(
                documentTaskMapper,
                documentMapper,
                mock(DocumentChunkMapper.class),
                documentParser,
                textChunker,
                mock(EmbeddingClient.class),
                mock(ContextualEnrichmentService.class),
                mock(ChunkMetadataMapper.class),
                mock(PlatformTransactionManager.class),
                1024);
    }

    @Test
    @DisplayName("解析失败时保留数据库中已有的全文，不把它覆盖成 null")
    void parseFailure_shouldPreservePreviouslyStoredContent() {
        Document document = document("old text");
        when(documentMapper.selectById(10L)).thenReturn(document);
        when(documentParser.parseStructured(any())).thenThrow(new IllegalStateException("broken file"));

        service.executeSync(1L, 10L, true);

        Document persisted = lastDocumentUpdate();
        assertThat(persisted.getContent()).isEqualTo("old text");
        assertThat(persisted.getStatus()).isEqualTo(DocumentStatus.FAILED);
        assertThat(persisted.getErrorMessage()).contains("broken file");
    }

    @Test
    @DisplayName("解析成功但后续步骤失败时，写入的是本次解析出的新全文")
    void postParseFailure_shouldStoreParsedText() {
        Document document = document("old text");
        when(documentMapper.selectById(10L)).thenReturn(document);
        when(documentParser.parseStructured(any())).thenReturn(ParsedDocument.of("new text"));
        when(textChunker.split(anyString())).thenThrow(new IllegalStateException("chunk failed"));

        service.executeSync(1L, 10L, true);

        Document persisted = lastDocumentUpdate();
        assertThat(persisted.getContent()).isEqualTo("new text");
        assertThat(persisted.getStatus()).isEqualTo(DocumentStatus.FAILED);
    }

    private Document document(String content) {
        Document document = new Document();
        document.setId(10L);
        document.setKbId(2L);
        document.setName("manual.txt");
        document.setFileType("txt");
        document.setStoragePath("uploads/manual.txt");
        document.setContent(content);
        document.setStatus(DocumentStatus.INDEXED);
        return document;
    }

    private Document lastDocumentUpdate() {
        ArgumentCaptor<Document> captor = ArgumentCaptor.forClass(Document.class);
        verify(documentMapper, org.mockito.Mockito.atLeastOnce()).update(captor.capture());
        List<Document> updates = captor.getAllValues();
        return updates.get(updates.size() - 1);
    }
}
