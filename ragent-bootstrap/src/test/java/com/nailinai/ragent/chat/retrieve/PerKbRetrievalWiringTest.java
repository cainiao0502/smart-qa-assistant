package com.nailinai.ragent.chat.retrieve;

import com.nailinai.ragent.chat.service.impl.RetrievalServiceImpl;
import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.entity.DocumentChunk;
import com.nailinai.ragent.infra.chat.ChatClient;
import com.nailinai.ragent.infra.embedding.EmbeddingClient;
import com.nailinai.ragent.mapper.DocumentChunkMapper;
import com.nailinai.ragent.user.context.UserIdHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PerKbRetrievalWiringTest {

    @Mock
    private EmbeddingClient embeddingClient;
    @Mock
    private ChatClient chatClient;
    @Mock
    private MultiChannelRetriever multiChannelRetriever;
    @Mock
    private NeighborContextExpander neighborContextExpander;
    @Mock
    private KbRetrievalConfigService kbRetrievalConfigService;
    @Mock
    private DocumentChunkMapper documentChunkMapper;

    @AfterEach
    void tearDown() {
        UserIdHolder.clear();
    }

    @Test
    @DisplayName("RetrievalServiceImpl 把有效配置传入通道、上下文与 adjacent expander")
    void retrievalServiceAppliesEffectiveConfig() {
        EffectiveRetrievalConfig config = config();
        when(kbRetrievalConfigService.resolve(1L, null, null, 4, 0.4)).thenReturn(config);
        when(embeddingClient.embed(anyString())).thenReturn(List.of(0.1f, 0.2f));
        when(multiChannelRetriever.retrieve(any(), any(), any())).thenReturn(List.of());
        when(neighborContextExpander.expand(eq(1L), anyList(), same(config))).thenReturn(List.of());

        RetrievalServiceImpl service = new RetrievalServiceImpl(
                embeddingClient, chatClient, multiChannelRetriever, neighborContextExpander, false, 16);
        service.setKbRetrievalConfigService(kbRetrievalConfigService);

        ChatRequest request = new ChatRequest();
        request.setKbId(1L);
        request.setQuestion("问题");
        UserIdHolder.set(9L);
        service.retrieve(request, 4, 0.4);

        ArgumentCaptor<SearchRequest> requestCaptor = ArgumentCaptor.forClass(SearchRequest.class);
        ArgumentCaptor<SearchContext> contextCaptor = ArgumentCaptor.forClass(SearchContext.class);
        verify(multiChannelRetriever).retrieve(requestCaptor.capture(), contextCaptor.capture(), any());

        SearchRequest captured = requestCaptor.getValue();
        assertThat(captured.topK()).isEqualTo(7);
        assertThat(captured.options()).isNotNull();
        assertThat(captured.options().vectorEnabled()).isFalse();
        assertThat(captured.options().candidateMultiplier()).isEqualTo(5);
        SearchContext context = contextCaptor.getValue();
        assertThat(context.scoreThreshold()).isEqualTo(0.3);
        assertThat(context.config()).isSameAs(config);
        verify(neighborContextExpander).expand(eq(1L), anyList(), same(config));
    }

    @Test
    @DisplayName("关闭向量通道时不再查库")
    void vectorChannelHonorsDisable() {
        VectorSearchChannel channel = new VectorSearchChannel(documentChunkMapper, true, 3, 2);
        SearchRequest request = SearchRequest.of(1L, "问题", "[0.1,0.2]", 4,
                null, null, null, 1L, new RetrievalOptions(false, true, 5));

        assertThat(channel.search(request)).isEmpty();
        verifyNoInteractions(documentChunkMapper);
    }

    @Test
    @DisplayName("关闭关键词通道时不再查库")
    void keywordChannelHonorsDisable() {
        KeywordSearchChannel channel = new KeywordSearchChannel(documentChunkMapper, true, 3);
        SearchRequest request = SearchRequest.of(1L, "问题", null, 4,
                null, null, null, 1L, new RetrievalOptions(true, false, 5));

        assertThat(channel.search(request)).isEmpty();
        verifyNoInteractions(documentChunkMapper);
    }

    @Test
    @DisplayName("每 KB 多样性上限生效")
    void diversityHonorsEffectiveConfig() {
        DocDiversityPostProcessor processor = new DocDiversityPostProcessor(0);
        DocumentChunk first = chunk(1L, 0);
        DocumentChunk second = chunk(1L, 1);
        SearchContext context = SearchContext.of("q", "q", 4, 0.0, diversityConfig(1));

        List<SearchResult> result = processor.process(
                List.of(SearchResult.of("vector", first, 0.9), SearchResult.of("vector", second, 0.8)),
                context);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).chunk()).isSameAs(first);
    }

    @Test
    @DisplayName("每 KB 关键词阈值生效")
    void thresholdHonorsEffectiveKeywordMinScore() {
        ThresholdFilterPostProcessor processor = new ThresholdFilterPostProcessor(0.0, 0.0);
        SearchContext context = SearchContext.of("q", "q", 4, 0.4, keywordThresholdConfig(0.5));

        List<SearchResult> result = processor.process(
                List.of(SearchResult.of(KeywordSearchChannel.CHANNEL_NAME, chunk(1L, 0), 0.4)),
                context);

        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("关闭重排时保持上游顺序")
    void rerankHonorsDisable() {
        RerankPostProcessor processor = new RerankPostProcessor(true, 0.75, 0.25, false, "weighted");
        SearchResult result = SearchResult.of(VectorSearchChannel.CHANNEL_NAME, chunk(1L, 0), 0.9);
        SearchContext context = SearchContext.of("q", "q", 4, 0.0, rerankDisabledConfig());

        assertThat(processor.process(List.of(result), context)).containsExactly(result);
        assertThat(result.chunk().getRerankScore()).isNull();
    }

    @Test
    @DisplayName("每 KB 关闭上下文扩展时不触达 mapper")
    void expanderHonorsDisable() {
        NeighborContextExpander expander = new NeighborContextExpander(documentChunkMapper, true, 1);
        DocumentChunk chunk = chunk(1L, 0);
        List<DocumentChunk> chunks = List.of(chunk);

        List<DocumentChunk> result = expander.expand(1L, chunks, contextExpansionDisabledConfig());

        assertThat(result).isSameAs(chunks);
        verifyNoInteractions(documentChunkMapper);
    }

    private EffectiveRetrievalConfig config() {
        return new EffectiveRetrievalConfig(
                7, 0.3, false, false, true, 0.2, 1, false, 5, false, 0.1, true, 2);
    }

    private EffectiveRetrievalConfig diversityConfig(int maxPerDoc) {
        return new EffectiveRetrievalConfig(
                4, 0.4, false, true, true, 0.0, maxPerDoc, true, 3, false, 0.0, true, 1);
    }

    private EffectiveRetrievalConfig keywordThresholdConfig(double minScore) {
        return new EffectiveRetrievalConfig(
                4, 0.4, false, true, true, minScore, 0, true, 3, false, 0.0, true, 1);
    }

    private EffectiveRetrievalConfig rerankDisabledConfig() {
        return new EffectiveRetrievalConfig(
                4, 0.4, false, true, true, 0.0, 0, false, 3, false, 0.0, true, 1);
    }

    private EffectiveRetrievalConfig contextExpansionDisabledConfig() {
        return new EffectiveRetrievalConfig(
                4, 0.4, false, true, true, 0.0, 0, true, 3, false, 0.0, false, 1);
    }

    private DocumentChunk chunk(Long docId, int index) {
        DocumentChunk chunk = new DocumentChunk();
        chunk.setId((long) index + 1);
        chunk.setDocId(docId);
        chunk.setChunkIndex(index);
        chunk.setDocumentName("doc.txt");
        chunk.setChunkText("text-" + index);
        return chunk;
    }
}