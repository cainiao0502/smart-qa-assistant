package com.nailinai.ragent.agent;

import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.dto.response.RetrievalResult;
import com.nailinai.ragent.entity.DocumentChunk;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Adaptive RAG 快路径判定策略。
 *
 * <p>对于「单跳、无技能/Agent 强制开启、非目录盘点/表格聚合、且首轮检索已命中高置信度切片」
 * 的常规知识库问答，直接跳过多轮 Planner 循环进入 {@link FinalAnswerComposer} 流式生成，
 * 将首字延迟从多轮 LLM 调用降至单次流式响应。</p>
 */
@Component
public class AdaptiveRagPolicy {

    private static final Set<String> TABULAR_TYPES = Set.of("xlsx", "xls", "csv", "tsv");

    private static final Pattern MULTI_HOP_OR_COMPARISON = Pattern.compile(
            "(分别|各自|对比|比较|差异|区别|不同点|优缺点|顺便|除此之外|以及.*(如何|怎么)|先.*再)");

    private static final Pattern CATALOG_OR_OVERVIEW = Pattern.compile(
            "(有哪些(文档|文件)|文档(列表|清单)|目录结构|主要(内容|覆盖)|能(帮我|做)什么|典型问题|库是否为空)");

    private static final Pattern TABLE_AGGREGATION = Pattern.compile(
            "(总计|合计|求和|平均值|均值|最大值|最小值|有多少行|总数|统计一下|排名|按.+分组|表格筛选)");

    private final boolean enabled;
    private final double minScore;
    private final double minRerankScore;
    private final int maxQuestionChars;

    public AdaptiveRagPolicy(
            @Value("${app.rag.adaptive-fast-path.enabled:true}") boolean enabled,
            @Value("${app.rag.adaptive-fast-path.min-score:0.50}") double minScore,
            @Value("${app.rag.adaptive-fast-path.min-rerank-score:0.25}") double minRerankScore,
            @Value("${app.rag.adaptive-fast-path.max-question-chars:160}") int maxQuestionChars) {
        this.enabled = enabled;
        this.minScore = Math.max(0.0, Math.min(1.0, minScore));
        this.minRerankScore = Math.max(0.0, minRerankScore);
        this.maxQuestionChars = Math.max(20, maxQuestionChars);
    }

    public boolean shouldUseFastPath(ChatRequest request, RetrievalResult retrievalResult) {
        if (!enabled || request == null || retrievalResult == null) {
            return false;
        }
        if (Boolean.TRUE.equals(request.getAgentEnabled())) {
            return false;
        }
        if (request.getSkillNames() != null && !request.getSkillNames().isEmpty()) {
            return false;
        }
        if (request.resolvedKbIds().isEmpty()) {
            return false;
        }
        List<DocumentChunk> chunks = retrievalResult.getChunks();
        if (chunks == null || chunks.isEmpty()) {
            return false;
        }
        if (containsTabularChunk(chunks)) {
            return false;
        }
        if (isComplexQuestion(request.getQuestion())) {
            return false;
        }
        return hasStrongEvidence(chunks, retrievalResult.isReranked());
    }

    private boolean isComplexQuestion(String rawQuestion) {
        if (!StringUtils.hasText(rawQuestion)) {
            return true;
        }
        String question = rawQuestion.trim();
        if (question.length() > maxQuestionChars) {
            return true;
        }
        if (countQuestionMarks(question) >= 2) {
            return true;
        }
        return MULTI_HOP_OR_COMPARISON.matcher(question).find()
                || CATALOG_OR_OVERVIEW.matcher(question).find()
                || TABLE_AGGREGATION.matcher(question).find();
    }

    private int countQuestionMarks(String question) {
        int count = 0;
        for (int i = 0; i < question.length(); i++) {
            char c = question.charAt(i);
            if (c == '?' || c == '？') {
                count++;
            }
        }
        return count;
    }

    private boolean containsTabularChunk(List<DocumentChunk> chunks) {
        for (DocumentChunk chunk : chunks) {
            if (chunk == null || !StringUtils.hasText(chunk.getFileType())) {
                continue;
            }
            if (TABULAR_TYPES.contains(chunk.getFileType().trim().toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private boolean hasStrongEvidence(List<DocumentChunk> chunks, boolean reranked) {
        for (DocumentChunk chunk : chunks) {
            if (chunk == null) {
                continue;
            }
            if (reranked && chunk.getRerankScore() != null) {
                if (chunk.getRerankScore() >= minRerankScore) {
                    return true;
                }
                continue;
            }
            if (chunk.getScore() != null && chunk.getScore() >= minScore) {
                return true;
            }
        }
        return false;
    }
}
