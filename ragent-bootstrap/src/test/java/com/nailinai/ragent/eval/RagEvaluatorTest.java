package com.nailinai.ragent.eval;

import com.nailinai.ragent.chat.retrieve.DedupPostProcessor;
import com.nailinai.ragent.chat.retrieve.SearchChannel;
import com.nailinai.ragent.chat.retrieve.SearchPostProcessor;
import com.nailinai.ragent.chat.retrieve.SearchRequest;
import com.nailinai.ragent.chat.retrieve.SearchResult;
import com.nailinai.ragent.entity.DocumentChunk;
import com.nailinai.ragent.infra.chat.ChatClient;
import com.nailinai.ragent.infra.embedding.EmbeddingClient;
import com.nailinai.ragent.user.context.UserIdHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * RagEvaluator 检索质量指标计算的单元测试。
 *
 * <p>注意：消融修复后，evaluate 的 rerank=true 分支不再复用 defaultRetriever，
 * 而是显式构造开启重排的检索器并真实调用通道，因此这里直接 stub 通道的
 * {@code search()}，让指标计算在真实检索装配上执行。</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RagEvaluatorTest {

    @Mock
    private EmbeddingClient embeddingClient;
    @Mock
    private ChatClient chatClient;
    @Mock
    private SearchChannel dummyChannel;
    @Mock
    private SearchPostProcessor failingProcessor;

    @BeforeEach
    void setUp() {
        // 评估链路走真实 RetrievalServiceImpl：ownerUserId 已 fail-closed，
        // 单测里模拟离线路径的显式绑定（对应生产中 RagEvaluationRunner 解析库 owner 后的绑定）
        UserIdHolder.set(1L);
        when(embeddingClient.embed(anyString())).thenReturn(List.of(0.1f));
        when(dummyChannel.name()).thenReturn("vector");
    }

    @AfterEach
    void tearDown() {
        UserIdHolder.clear();
    }

    @Test
    @DisplayName("返回 2 条且全部命中期望文档：recall=1.0 precision=1.0")
    void partialHit_shouldComputeMetrics() {
        when(dummyChannel.search(any())).thenReturn(List.of(
                result("aaa.txt"),
                result("task.txt")));
        RagEvaluator evaluator = new RagEvaluator(embeddingClient, chatClient, List.of(dummyChannel), List.of(new DedupPostProcessor()));

        RagEvaluationSet set = new RagEvaluationSet(1L, 4, List.of(
                new RagEvaluationQuery("问题", List.of("aaa.txt", "task.txt"), null)));
        EvaluationReport report = evaluator.evaluate(set, false, true);

        EvaluationMetrics metrics = report.queries().get(0).metrics();
        assertThat(metrics.hitCount()).isEqualTo(2);
        assertThat(metrics.expectedCount()).isEqualTo(2);
        assertThat(metrics.retrievedCount()).isEqualTo(2);
        assertThat(metrics.recallAtK()).isEqualTo(1.0);
        assertThat(metrics.precisionAtK()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("检索结果不包含期望文档：recall=0")
    void noHit_shouldReturnZeroRecall() {
        when(dummyChannel.search(any())).thenReturn(List.of(
                result("other.txt")));
        RagEvaluator evaluator = new RagEvaluator(embeddingClient, chatClient, List.of(dummyChannel), List.of(new DedupPostProcessor()));

        RagEvaluationSet set = new RagEvaluationSet(1L, 4, List.of(
                new RagEvaluationQuery("问题", List.of("aaa.txt"), null)));
        EvaluationReport report = evaluator.evaluate(set, false, true);

        assertThat(report.queries().get(0).metrics().recallAtK()).isEqualTo(0.0);
        assertThat(report.queries().get(0).metrics().hitCount()).isZero();
    }

    @Test
    @DisplayName("期望文档为空：recall 定义为 1.0")
    void emptyExpected_shouldBePerfectRecall() {
        when(dummyChannel.search(any())).thenReturn(List.of(
                result("aaa.txt")));
        RagEvaluator evaluator = new RagEvaluator(embeddingClient, chatClient, List.of(dummyChannel), List.of(new DedupPostProcessor()));

        RagEvaluationSet set = new RagEvaluationSet(1L, 4, List.of(
                new RagEvaluationQuery("问题", List.of(), null)));
        EvaluationReport report = evaluator.evaluate(set, false, true);

        assertThat(report.queries().get(0).metrics().recallAtK()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("文档名包含匹配：UUID 前缀的真实文档名也能命中关键词")
    void documentNameContains_shouldMatch() {
        when(dummyChannel.search(any())).thenReturn(List.of(
                result("6bebfaa8-3d54-4870-8b02-2eeca0ea47f3-aaa.txt")));
        RagEvaluator evaluator = new RagEvaluator(embeddingClient, chatClient, List.of(dummyChannel), List.of(new DedupPostProcessor()));

        RagEvaluationSet set = new RagEvaluationSet(1L, 4, List.of(
                new RagEvaluationQuery("问题", List.of("aaa.txt"), null)));
        EvaluationReport report = evaluator.evaluate(set, false, true);

        assertThat(report.queries().get(0).metrics().hitCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("返回名是期望名的无关短子串：不再误判命中")
    void shortRetrievedName_shouldNotMatch() {
        // 旧实现双向 contains：期望 "long-report.txt" vs 返回名 "t" 会被误判命中。
        // 修复后只允许「期望名出现在返回名中」的方向。
        when(dummyChannel.search(any())).thenReturn(List.of(
                result("t")));
        RagEvaluator evaluator = new RagEvaluator(embeddingClient, chatClient, List.of(dummyChannel), List.of(new DedupPostProcessor()));

        RagEvaluationSet set = new RagEvaluationSet(1L, 4, List.of(
                new RagEvaluationQuery("问题", List.of("long-report.txt"), null)));
        EvaluationReport report = evaluator.evaluate(set, false, true);

        assertThat(report.queries().get(0).metrics().hitCount()).isZero();
    }

    @Test
    @DisplayName("多查询汇总：recall 取各条均值")
    void aggregate_shouldAverageAcrossQueries() {
        when(dummyChannel.search(any()))
                .thenReturn(List.of(result("aaa.txt")))
                .thenReturn(List.of(result("unrelated.txt")));
        RagEvaluator evaluator = new RagEvaluator(embeddingClient, chatClient, List.of(dummyChannel), List.of(new DedupPostProcessor()));

        RagEvaluationSet set = new RagEvaluationSet(1L, 4, List.of(
                new RagEvaluationQuery("问题1", List.of("aaa.txt"), null),
                new RagEvaluationQuery("问题2", List.of("task.txt"), null)));
        EvaluationReport report = evaluator.evaluate(set, false, true);

        assertThat(report.queries()).hasSize(2);
        // 2 条查询：1 命中 + 0 命中，期望各 1 → 汇总 recall = 0.5
        assertThat(report.summary().hitCount()).isEqualTo(1);
        assertThat(report.summary().expectedCount()).isEqualTo(2);
        assertThat(report.summary().recallAtK()).isEqualTo(0.5);
    }

    @Test
    @DisplayName("首个相关文档排第 1：MRR=1、NDCG=1")
    void firstRelevantAtRankOne_shouldHavePerfectMrrAndNdcg() {
        when(dummyChannel.search(any())).thenReturn(List.of(
                result("aaa.txt"), result("other.txt")));
        RagEvaluator evaluator = new RagEvaluator(embeddingClient, chatClient, List.of(dummyChannel), List.of(new DedupPostProcessor()));

        RagEvaluationSet set = new RagEvaluationSet(1L, 4, List.of(
                new RagEvaluationQuery("问题", List.of("aaa.txt"), null)));
        EvaluationMetrics metrics = evaluator.evaluate(set, false, false).queries().get(0).metrics();

        assertThat(metrics.mrrAtK()).isEqualTo(1.0);
        assertThat(metrics.ndcgAtK()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("相关文档排第 2：MRR=0.5，NDCG=1/log2(3)")
    void relevantAtRankTwo_shouldComputeMrrAndNdcg() {
        when(dummyChannel.search(any())).thenReturn(List.of(
                result("other.txt"), result("aaa.txt")));
        RagEvaluator evaluator = new RagEvaluator(embeddingClient, chatClient, List.of(dummyChannel), List.of(new DedupPostProcessor()));

        RagEvaluationSet set = new RagEvaluationSet(1L, 4, List.of(
                new RagEvaluationQuery("问题", List.of("aaa.txt"), null)));
        EvaluationMetrics metrics = evaluator.evaluate(set, false, false).queries().get(0).metrics();

        assertThat(metrics.mrrAtK()).isEqualTo(0.5);
        assertThat(metrics.ndcgAtK()).isCloseTo(1.0 / (Math.log(3) / Math.log(2)), within(1e-9));
    }

    @Test
    @DisplayName("无命中：MRR=0、NDCG=0")
    void noHit_shouldHaveZeroMrrAndNdcg() {
        when(dummyChannel.search(any())).thenReturn(List.of(result("other.txt")));
        RagEvaluator evaluator = new RagEvaluator(embeddingClient, chatClient, List.of(dummyChannel), List.of(new DedupPostProcessor()));

        RagEvaluationSet set = new RagEvaluationSet(1L, 4, List.of(
                new RagEvaluationQuery("问题", List.of("aaa.txt"), null)));
        EvaluationMetrics metrics = evaluator.evaluate(set, false, false).queries().get(0).metrics();

        assertThat(metrics.mrrAtK()).isZero();
        assertThat(metrics.ndcgAtK()).isZero();
    }

    @Test
    @DisplayName("多查询汇总：MRR/NDCG 取各条均值（macro）")
    void aggregate_shouldAverageMrrAndNdcg() {
        when(dummyChannel.search(any()))
                .thenReturn(List.of(result("aaa.txt")))
                .thenReturn(List.of(result("other.txt"), result("task.txt")));
        RagEvaluator evaluator = new RagEvaluator(embeddingClient, chatClient, List.of(dummyChannel), List.of(new DedupPostProcessor()));

        RagEvaluationSet set = new RagEvaluationSet(1L, 4, List.of(
                new RagEvaluationQuery("问题1", List.of("aaa.txt"), null),
                new RagEvaluationQuery("问题2", List.of("task.txt"), null)));
        EvaluationReport report = evaluator.evaluate(set, false, false);

        // 第 1 条 MRR=1；第 2 条 MRR=0.5 → 均值 0.75
        assertThat(report.summary().mrrAtK()).isCloseTo(0.75, within(1e-9));
        // 第 1 条 NDCG=1；第 2 条 NDCG=1/log2(3) → 均值 (1 + 0.6309)/2
        assertThat(report.summary().ndcgAtK())
                .isCloseTo((1.0 + 1.0 / (Math.log(3) / Math.log(2))) / 2.0, within(1e-9));
    }

    @Test
    @DisplayName("连续失败达到上限：抛 EvaluationAbortedException 中止整轮（防止系统性故障伪装成召回全零）")
    void consecutiveFailures_shouldAbortWholeRound() {
        // 通道故障和 embedding 不可用可降级，处理器故障仍会中断整条检索。
        when(failingProcessor.process(anyList(), any())).thenThrow(new IllegalStateException("retrieval pipeline unavailable"));
        RagEvaluator evaluator = new RagEvaluator(embeddingClient, chatClient, List.of(dummyChannel), List.of(failingProcessor));
        evaluator.setMaxConsecutiveFailures(2);

        RagEvaluationSet set = new RagEvaluationSet(1L, 4, List.of(
                new RagEvaluationQuery("问题1", List.of("aaa.txt"), null),
                new RagEvaluationQuery("问题2", List.of("aaa.txt"), null),
                new RagEvaluationQuery("问题3", List.of("aaa.txt"), null)));

        assertThatThrownBy(() -> evaluator.evaluate(set, false, true))
                .isInstanceOf(EvaluationAbortedException.class)
                .hasMessageContaining("系统性故障");
    }

    @Test
    @DisplayName("零星失败未达连续上限：只跳过失败条，评估继续")
    void scatteredFailures_shouldNotAbort() {
        when(failingProcessor.process(anyList(), any()))
                .thenThrow(new IllegalStateException("temporary pipeline failure"))
                .thenReturn(List.of(result("aaa.txt")))
                .thenThrow(new IllegalStateException("temporary pipeline failure"))
                .thenReturn(List.of(result("aaa.txt")));
        RagEvaluator evaluator = new RagEvaluator(embeddingClient, chatClient, List.of(dummyChannel), List.of(failingProcessor));
        evaluator.setMaxConsecutiveFailures(2);

        RagEvaluationSet set = new RagEvaluationSet(1L, 4, List.of(
                new RagEvaluationQuery("问题1", List.of("aaa.txt"), null),
                new RagEvaluationQuery("问题2", List.of("aaa.txt"), null),
                new RagEvaluationQuery("问题3", List.of("aaa.txt"), null),
                new RagEvaluationQuery("问题4", List.of("aaa.txt"), null)));
        EvaluationReport report = evaluator.evaluate(set, false, true);

        assertThat(report.queries()).hasSize(2);
        assertThat(report.queries()).extracting(query -> query.query().question())
                .containsExactly("问题2", "问题4");
        assertThat(report.summary().recallAtK()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("embedding 不可用时继续评估关键词召回")
    void embeddingUnavailable_shouldEvaluateKeywordFallback() {
        when(embeddingClient.embed(anyString())).thenThrow(new IllegalStateException("embedding unavailable"));
        when(dummyChannel.name()).thenReturn("keyword");
        when(dummyChannel.search(any())).thenReturn(List.of(result("aaa.txt")));
        RagEvaluator evaluator = new RagEvaluator(embeddingClient, chatClient, List.of(dummyChannel), List.of(new DedupPostProcessor()));
        evaluator.setMaxConsecutiveFailures(1);

        RagEvaluationSet set = new RagEvaluationSet(1L, 4, List.of(
                new RagEvaluationQuery("问题", List.of("aaa.txt"), null)));
        EvaluationReport report = evaluator.evaluate(set, false, true);

        assertThat(report.queries()).hasSize(1);
        assertThat(report.summary().recallAtK()).isEqualTo(1.0);
        ArgumentCaptor<SearchRequest> requestCaptor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(dummyChannel).search(requestCaptor.capture());
        assertThat(requestCaptor.getValue().embeddingLiteral()).isNull();
        assertThat(requestCaptor.getValue().options().vectorEnabled()).isFalse();
    }

    private SearchResult result(String documentName) {
        DocumentChunk chunk = new DocumentChunk();
        chunk.setId(System.nanoTime());
        chunk.setDocumentName(documentName);
        return SearchResult.of("vector", chunk, 0.9);
    }
}
