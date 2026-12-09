package com.nailinai.ragent.infra.router;

import com.nailinai.ragent.infra.embedding.EmbeddingClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Embedding 路由的向量空间一致性：只有同模型候选才允许互为备份。
 */
class EmbeddingRouterTest {

    @Test
    @DisplayName("跨模型候选不做故障转移：首选失败直接报错，不调用另一向量空间的模型")
    void embed_shouldNotFailoverAcrossModels() {
        EmbeddingClient primary = mock(EmbeddingClient.class);
        when(primary.name()).thenReturn("p1");
        when(primary.model()).thenReturn("model-a");
        when(primary.embed("x")).thenThrow(new IllegalStateException("down"));

        EmbeddingClient other = mock(EmbeddingClient.class);
        when(other.name()).thenReturn("p2");
        when(other.model()).thenReturn("model-b");

        EmbeddingRouter router = new EmbeddingRouter(List.of(primary, other), new ModelHealthStore());

        assertThatThrownBy(() -> router.embed("x")).isInstanceOf(IllegalStateException.class);
        verify(other, never()).embed(anyString());
    }

    @Test
    @DisplayName("同模型候选可以故障转移")
    void embed_shouldFailoverWithinSameModel() {
        EmbeddingClient primary = mock(EmbeddingClient.class);
        when(primary.name()).thenReturn("p1");
        when(primary.model()).thenReturn("model-a");
        when(primary.embed("x")).thenThrow(new IllegalStateException("down"));

        EmbeddingClient backup = mock(EmbeddingClient.class);
        when(backup.name()).thenReturn("p2");
        when(backup.model()).thenReturn("model-a");
        when(backup.embed("x")).thenReturn(List.of(0.1f, 0.2f));

        EmbeddingRouter router = new EmbeddingRouter(List.of(primary, backup), new ModelHealthStore());

        assertThat(router.embed("x")).containsExactly(0.1f, 0.2f);
    }
}
