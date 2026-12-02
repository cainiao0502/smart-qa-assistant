package com.nailinai.ragent.agent;

import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.dto.response.RetrievalResult;
import com.nailinai.ragent.entity.DocumentChunk;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AdaptiveRagPolicyTest {

    private final AdaptiveRagPolicy policy = new AdaptiveRagPolicy(true, 0.50, 0.25, 160);

    @Test
    @DisplayName("单跳简单 KB 问答且高置信检索命中：命中快路径")
    void simpleStrongHit_shouldUseFastPath() {
        ChatRequest request = kbRequest("部署需要开放哪些端口？");
        RetrievalResult retrieval = RetrievalResult.builder()
                .reranked(false)
                .chunks(List.of(chunk("pdf", 0.78, null)))
                .build();

        assertThat(policy.shouldUseFastPath(request, retrieval)).isTrue();
    }

    @Test
    @DisplayName("开启 cross-encoder 时按 rerankScore 门禁放行高分候选")
    void rerankedStrongHit_shouldUseFastPath() {
        ChatRequest request = kbRequest("HNSW 索引参数默认值是多少？");
        RetrievalResult retrieval = RetrievalResult.builder()
                .reranked(true)
                .chunks(List.of(chunk("md", 0.41, 0.42)))
                .build();

        assertThat(policy.shouldUseFastPath(request, retrieval)).isTrue();
    }

    @Test
    @DisplayName("低分检索或空检索回退完整 Agent 循环")
    void weakOrEmptyHit_shouldBypassFastPath() {
        ChatRequest request = kbRequest("怎么处理超时错误？");
        RetrievalResult weak = RetrievalResult.builder()
                .reranked(false)
                .chunks(List.of(chunk("pdf", 0.41, null)))
                .build();
        RetrievalResult empty = RetrievalResult.builder()
                .chunks(List.of())
                .build();

        assertThat(policy.shouldUseFastPath(request, weak)).isFalse();
        assertThat(policy.shouldUseFastPath(request, empty)).isFalse();
    }

    @Test
    @DisplayName("开启 agentEnabled、选择 Skill、多跳/对比/目录/表格问题均走完整 Agent 循环")
    void complexOrToolBoundQueries_shouldBypassFastPath() {
        RetrievalResult strong = RetrievalResult.builder()
                .reranked(false)
                .chunks(List.of(chunk("md", 0.90, null)))
                .build();

        ChatRequest agentReq = kbRequest("部署端口是多少？");
        agentReq.setAgentEnabled(true);
        assertThat(policy.shouldUseFastPath(agentReq, strong)).isFalse();

        ChatRequest skillReq = kbRequest("部署端口是多少？");
        skillReq.setSkillNames(List.of("codeagent"));
        assertThat(policy.shouldUseFastPath(skillReq, strong)).isFalse();

        assertThat(policy.shouldUseFastPath(kbRequest("对比方案 A 和方案 B 的差异有哪些？"), strong)).isFalse();
        assertThat(policy.shouldUseFastPath(kbRequest("知识库里有哪些文档？"), strong)).isFalse();
        assertThat(policy.shouldUseFastPath(kbRequest("第一个问题是什么？第二个问题呢？"), strong)).isFalse();
        assertThat(policy.shouldUseFastPath(kbRequest("各部门合计预算总计是多少？"), strong)).isFalse();

        RetrievalResult tabularHit = RetrievalResult.builder()
                .reranked(false)
                .chunks(List.of(chunk("xlsx", 0.95, null)))
                .build();
        assertThat(policy.shouldUseFastPath(kbRequest("第 3 行金额是多少？"), tabularHit)).isFalse();
    }

    private ChatRequest kbRequest(String question) {
        ChatRequest request = new ChatRequest();
        request.setKbId(1L);
        request.setSessionId("sess-1");
        request.setQuestion(question);
        return request;
    }

    private DocumentChunk chunk(String fileType, Double score, Double rerankScore) {
        DocumentChunk chunk = new DocumentChunk();
        chunk.setDocId(11L);
        chunk.setDocumentName("guide." + fileType);
        chunk.setFileType(fileType);
        chunk.setChunkIndex(0);
        chunk.setChunkText("默认端口为 8080。");
        chunk.setScore(score);
        chunk.setRerankScore(rerankScore);
        return chunk;
    }
}
