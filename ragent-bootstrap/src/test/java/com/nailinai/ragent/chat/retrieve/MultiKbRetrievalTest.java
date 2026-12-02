package com.nailinai.ragent.chat.retrieve;

import com.nailinai.ragent.chat.service.impl.RetrievalServiceImpl;
import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.dto.response.RetrievalResult;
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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MultiKbRetrievalTest {

    @Mock
    private EmbeddingClient embeddingClient;
    @Mock
    private ChatClient chatClient;
    @Mock
    private MultiChannelRetriever multiChannelRetriever;
    @Mock
    private NeighborContextExpander neighborContextExpander;
    @Mock
    private DocumentChunkMapper documentChunkMapper;

    @AfterEach
    void tearDown() {
        UserIdHolder.clear();
    }

    @Test
    @DisplayName("ChatRequest#resolvedKbIds 兼容单值 kbId 与保序去重的多值 kbIds")
    void chatRequestResolvedKbIds_shouldPreserveOrderAndDeduplicate() {
        ChatRequest singleOnly = new ChatRequest();
        singleOnly.setKbId(3L);
        assertThat(singleOnly.resolvedKbIds()).containsExactly(3L);
        assertThat(singleOnly.primaryKbId()).isEqualTo(3L);

        ChatRequest multi = new ChatRequest();
        multi.setKbIds(java.util.Arrays.asList(5L, null, 2L, 5L));
        assertThat(multi.resolvedKbIds()).containsExactly(5L, 2L);
        assertThat(multi.primaryKbId()).isEqualTo(5L);

        ChatRequest empty = new ChatRequest();
        assertThat(empty.resolvedKbIds()).isEmpty();
        assertThat(empty.primaryKbId()).isNull();
    }

    @Test
    @DisplayName("RetrievalServiceImpl 传入多个 kbIds 时向多通道传递多库 SearchRequest")
    void retrievalService_multiKbShouldBuildMultiSearchRequest() {
        when(embeddingClient.embed(anyString())).thenReturn(List.of(0.2f, 0.8f));
        when(multiChannelRetriever.retrieve(any(), any(), any())).thenReturn(List.of());
        when(neighborContextExpander.expand(any(), anyList(), any())).thenReturn(List.of());

        RetrievalServiceImpl service = new RetrievalServiceImpl(
                embeddingClient, chatClient, multiChannelRetriever, neighborContextExpander, false, 16);

        ChatRequest request = new ChatRequest();
        request.setKbIds(List.of(2L, 5L));
        request.setQuestion("联合检索问题");
        UserIdHolder.set(9L);

        RetrievalResult result = service.retrieve(request, 4, 0.4);
        assertThat(result).isNotNull();

        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(multiChannelRetriever).retrieve(captor.capture(), any(), any());
        assertThat(captor.getValue().resolvedKbIds()).containsExactly(2L, 5L);
        assertThat(captor.getValue().kbId()).isEqualTo(2L);
    }

    @Test
    @DisplayName("VectorSearchChannel 与 KeywordSearchChannel 在多库下调用 IN SQL 查询")
    void channels_shouldRouteToMultiKbMapperWhenMultipleKbsProvided() {
        VectorSearchChannel vectorChannel = new VectorSearchChannel(documentChunkMapper, true, 2, 2);
        KeywordSearchChannel keywordChannel = new KeywordSearchChannel(documentChunkMapper, true, 2);

        DocumentChunk hit1 = chunk(2L, 10L, 0, 0.9);
        DocumentChunk hit2 = chunk(5L, 20L, 1, 0.8);
        when(documentChunkMapper.selectTopKByKbIds(eq(List.of(2L, 5L)), eq("[0.1,0.2]"),
                any(), any(), any(), eq(8), eq(7L))).thenReturn(List.of(hit1));
        when(documentChunkMapper.selectTopKByKeywordInKbs(eq(List.of(2L, 5L)), anyString(),
                any(), any(), any(), eq(8), eq(7L))).thenReturn(List.of(hit2));

        SearchRequest multiReq = SearchRequest.ofMulti(
                List.of(2L, 5L), "部署端口", "[0.1,0.2]", 4, null, null, null, 7L, null);

        List<SearchResult> vectorResults = vectorChannel.search(multiReq);
        List<SearchResult> keywordResults = keywordChannel.search(multiReq);

        assertThat(vectorResults).hasSize(1);
        assertThat(vectorResults.get(0).chunk().getKbId()).isEqualTo(2L);
        assertThat(keywordResults).hasSize(1);
        assertThat(keywordResults.get(0).chunk().getKbId()).isEqualTo(5L);
    }

    @Test
    @DisplayName("NeighborContextExpander 按切片自身 kbId 扩展跨库上下文")
    void neighborExpander_shouldUseEachChunksOwnKbId() {
        NeighborContextExpander expander = new NeighborContextExpander(documentChunkMapper, true, 1);

        DocumentChunk c1 = chunk(2L, 10L, 1, 0.9);
        c1.setChunkText("片段A");
        DocumentChunk c2 = chunk(5L, 20L, 1, 0.85);
        c2.setChunkText("片段B");

        when(documentChunkMapper.selectByDocIdAndChunkIndexes(eq(2L), eq(10L), anyList()))
                .thenReturn(List.of(c1));
        when(documentChunkMapper.selectByDocIdAndChunkIndexes(eq(5L), eq(20L), anyList()))
                .thenReturn(List.of(c2));

        List<DocumentChunk> expanded = expander.expand(2L, List.of(c1, c2), null);

        assertThat(expanded).hasSize(2);
        verify(documentChunkMapper).selectByDocIdAndChunkIndexes(eq(2L), eq(10L), anyList());
        verify(documentChunkMapper).selectByDocIdAndChunkIndexes(eq(5L), eq(20L), anyList());
    }

    private DocumentChunk chunk(Long kbId, Long docId, int index, double score) {
        DocumentChunk c = new DocumentChunk();
        c.setKbId(kbId);
        c.setDocId(docId);
        c.setChunkIndex(index);
        c.setScore(score);
        c.setDocumentName("doc-" + docId + ".md");
        return c;
    }
}
