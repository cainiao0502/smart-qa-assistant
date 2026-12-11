package com.nailinai.ragent.infra.router;

import com.nailinai.ragent.infra.embedding.EmbeddingClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Embedding 路由热替换：新候选原子生效，空候选被拒绝。 */
class EmbeddingRouterReloadTest {

    @Test
    @DisplayName("reloadCandidates 后使用新候选")
    void reloadSwitchesCandidates() {
        EmbeddingClient first = mock(EmbeddingClient.class);
        when(first.embed("q")).thenReturn(List.of(1.0f));
        EmbeddingClient second = mock(EmbeddingClient.class);
        when(second.embed("q")).thenReturn(List.of(2.0f));

        EmbeddingRouter router = new EmbeddingRouter(List.of(first), new ModelHealthStore());
        assertThat(router.embed("q")).containsExactly(1.0f);

        router.reloadCandidates(List.of(second));
        assertThat(router.embed("q")).containsExactly(2.0f);
        assertThat(router.candidateCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("空候选被拒绝，避免运行时静默不可用")
    void emptyCandidatesRejected() {
        EmbeddingRouter router = new EmbeddingRouter(
                List.of(mock(EmbeddingClient.class)), new ModelHealthStore());

        assertThatThrownBy(() -> router.reloadCandidates(List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
