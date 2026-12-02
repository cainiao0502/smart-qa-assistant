package com.nailinai.ragent.chat.retrieve;

import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 关键词检索的统一分词器：英文/数字词整词保留，中文片段切 2-gram。
 *
 * <p>独立成静态工具类的原因：分词结果是<strong>入库（chunk_tokens 列）与查询
 * （tsquery 构造）两侧的契约</strong>——两侧必须用同一实现，否则 tsv 索引静默失配、
 * 关键词通道召回归零。历史上曾直接把整句丢给 plainto_tsquery('simple', ...)，
 * PG 的 simple 分词器按空格切分，中文整段成为单个超长 token 无法命中任何 chunk，
 * 才演进出本应用层分词。任何一侧改动分词逻辑都必须同时重建索引并回填。</p>
 *
 * <p><b>入库保留词频（TF），查询过滤停用词后再截断：</b></p>
 * <ul>
 *   <li>{@link #toTokenString(String)} 面向入库（{@code chunk_tokens}），保留词频（单切片同一词
 *       上限 {@value #MAX_TERM_FREQ_PER_CHUNK} 次防异常重复刷屏），使 PostgreSQL {@code ts_rank_cd}
 *       能区分高频核心词与偶发提及；</li>
 *   <li>{@link #toTsQueryOr(String)} 面向查询（{@code tsquery}），先去除常见虚词/疑问词再截断到
 *       {@value #MAX_QUERY_TOKENS}（若全部为停用词则保守回退原 token 集），避免长问句被废词占满槽位。</li>
 * </ul>
 */
public final class KeywordTokenizer {

    /** 英文/数字/下划线/点整词，或连续汉字片段 */
    private static final Pattern TOKEN_PATTERN = Pattern.compile("[a-zA-Z0-9_.]+|[\\u4e00-\\u9fff]+");

    /**
     * 单次查询参与 tsquery 的最大 token 数。查询文本短，正常远达不到该值；
     * 只防异常超长输入撑爆 tsquery。<strong>入库侧不限量</strong>，见类注释。
     */
    public static final int MAX_QUERY_TOKENS = 24;

    /** 入库侧单个 token 在同一切片内的最大保留频次，防恶意重复词撑爆 tsv 向量。 */
    public static final int MAX_TERM_FREQ_PER_CHUNK = 16;

    /** 查询侧常见虚词/疑问词（仅用于过滤 tsquery 噪声，全部命中时自动回退）。 */
    private static final Set<String> QUERY_STOPWORDS = Set.of(
            "请问", "一下", "如何", "怎么", "怎样", "什么", "哪些", "哪个", "是否", "能否",
            "可以", "应该", "需要", "这个", "那个", "这些", "那些", "帮我", "关于", "以及",
            "或者", "如果", "因为", "所以", "的", "了", "吗", "呢", "啊", "呀", "吧",
            "是", "在", "有", "和", "与", "对", "从", "到", "把", "被", "让",
            "what", "how", "why", "when", "where", "which", "who", "whom", "whose",
            "is", "are", "was", "were", "be", "been", "being", "do", "does", "did",
            "the", "a", "an", "of", "in", "on", "at", "to", "for", "and", "or",
            "with", "from", "by", "about", "can", "could", "would", "should",
            "will", "may", "might", "please", "help", "tell", "explain"
    );

    private KeywordTokenizer() {
    }

    /**
     * 分词（去重且不限量）：英文/数字词整词保留并小写化，中文片段切 2-gram，
     * 去重后保持首次出现顺序。
     */
    public static List<String> tokenize(String text) {
        if (!StringUtils.hasText(text)) {
            return List.of();
        }
        Set<String> tokens = new LinkedHashSet<>();
        forEachToken(text, tokens::add);
        return new ArrayList<>(tokens);
    }

    /**
     * 入库分词（保留词频、不设总 token 数上限）：供 {@link #toTokenString(String)} 写入
     * {@code document_chunk.chunk_tokens}，让 {@code ts_rank_cd} 感知词频与邻近度。
     * 单个 token 在同一切片内最多保留 {@value #MAX_TERM_FREQ_PER_CHUNK} 次。
     */
    public static List<String> tokenizeForIndex(String text) {
        if (!StringUtils.hasText(text)) {
            return List.of();
        }
        List<String> tokens = new ArrayList<>();
        Map<String, Integer> counts = new HashMap<>();
        forEachToken(text, token -> {
            int count = counts.getOrDefault(token, 0);
            if (count < MAX_TERM_FREQ_PER_CHUNK) {
                counts.put(token, count + 1);
                tokens.add(token);
            }
        });
        return tokens;
    }

    /**
     * 分词结果转成空格分隔的 token 串（写入 document_chunk.chunk_tokens）。
     * 该串经 to_tsvector('simple', ...) 按空格切词与记录词位进索引，保留词频、全量不限量。
     */
    public static String toTokenString(String text) {
        return String.join(" ", tokenizeForIndex(text));
    }

    /**
     * 分词结果转成 tsquery 字面量（查询侧）：每个 token 加单引号防保留字，
     * 以 OR 连接——命中任一 token 即召回，评分交给 ts_rank_cd。
     * 先去重并过滤常见查询虚词，再截断到 {@value #MAX_QUERY_TOKENS}（若全为虚词则回退原集合）。
     * token 来自本类的白名单正则，不含引号，拼接是注入安全的。
     */
    public static String toTsQueryOr(String text) {
        List<String> tokens = tokenize(text);
        if (tokens.isEmpty()) {
            return null;
        }
        List<String> filtered = tokens.stream()
                .filter(token -> !QUERY_STOPWORDS.contains(token))
                .toList();
        List<String> effective = filtered.isEmpty() ? tokens : filtered;
        if (effective.size() > MAX_QUERY_TOKENS) {
            effective = effective.subList(0, MAX_QUERY_TOKENS);
        }
        StringBuilder tsQuery = new StringBuilder();
        for (String token : effective) {
            if (tsQuery.length() > 0) {
                tsQuery.append(" | ");
            }
            tsQuery.append('\'').append(token).append('\'');
        }
        return tsQuery.toString();
    }

    private static void forEachToken(String text, Consumer<String> consumer) {
        Matcher matcher = TOKEN_PATTERN.matcher(text);
        while (matcher.find()) {
            String part = matcher.group().toLowerCase(Locale.ROOT);
            boolean isChinese = part.codePoints().allMatch(cp -> cp >= 0x4E00 && cp <= 0x9FFF);
            if (isChinese && part.length() > 1) {
                for (int i = 0; i + 2 <= part.length(); i++) {
                    consumer.accept(part.substring(i, i + 2));
                }
            } else {
                consumer.accept(part);
            }
        }
    }
}
