package com.nailinai.ragent.chat.retrieve;

import com.nailinai.ragent.entity.DocumentChunk;
import com.nailinai.ragent.mapper.DocumentChunkMapper;
import com.nailinai.ragent.util.ChunkMetadataUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 相邻与父子章节上下文扩展（small-to-big 检索）。
 *
 * <p>检索以小切片匹配（精确），但孤立切片可能缺上下文（片段开头引用前文、结尾话没说完）。
 * 本类支持两级上下文扩展：</p>
 * <ol>
 *   <li><b>Section-aware Parent-Child 扩展</b>（优先）：当命中切片带有非空 {@code section} 元数据时，
 *       拉取同章节（Parent）下邻近的有序子切片并按字符上限合并，同时对同章节二次命中的兄弟切片去重不重复扩写；</li>
 *   <li><b>章节边界守卫的滑动邻居扩展</b>（回落）：无章节元数据或未命中章节扩展时，按
 *       {@code (doc_id, chunk_index ± window)} 扩展相邻切片，并过滤跨章节的不相关邻居。</li>
 * </ol>
 */
@Component
public class NeighborContextExpander {

    private static final Logger log = LoggerFactory.getLogger(NeighborContextExpander.class);

    /** 重叠文本的最长扫描长度：需覆盖 chunkOverlap（默认 80）及其句界裁剪带来的偏移 */
    private static final int MAX_OVERLAP_SCAN = 256;

    private final DocumentChunkMapper documentChunkMapper;
    private final boolean enabled;
    private final int window;
    private boolean parentSectionEnabled = true;
    private int maxParentChunks = 6;
    private int maxParentChars = 3200;

    public NeighborContextExpander(DocumentChunkMapper documentChunkMapper,
                                   @Value("${app.rag.context-expansion.enabled:true}") boolean enabled,
                                   @Value("${app.rag.context-expansion.window:1}") int window) {
        this.documentChunkMapper = documentChunkMapper;
        this.enabled = enabled;
        this.window = Math.max(0, window);
    }

    @Autowired(required = false)
    public void setParentSectionOptions(
            @Value("${app.rag.context-expansion.parent-section-enabled:true}") boolean parentSectionEnabled,
            @Value("${app.rag.context-expansion.max-parent-chunks:6}") int maxParentChunks,
            @Value("${app.rag.context-expansion.max-parent-chars:3200}") int maxParentChars) {
        this.parentSectionEnabled = parentSectionEnabled;
        this.maxParentChunks = Math.max(1, maxParentChunks);
        this.maxParentChars = Math.max(500, maxParentChars);
    }

    /** 评估等场景使用：显式关闭扩展，mapper 允许为 null（关闭时不会触达） */
    public static NeighborContextExpander disabled() {
        return new NeighborContextExpander(null, false, 0);
    }

    /**
     * 对命中切片做相邻上下文扩展。
     *
     * @param kbId   知识库 ID（null 时不扩展）
     * @param chunks 阈值过滤后的命中切片（按检索排名排序）
     * @return 扩展后的切片列表（同一批对象，chunkText 原地增强；关闭或无邻居时原样返回）
     */
    public List<DocumentChunk> expand(Long kbId, List<DocumentChunk> chunks) {
        return expand(kbId, chunks, null);
    }

    /** 带每 KB 有效配置的重载；config 为 null 时沿用本类注入的全局配置。 */
    public List<DocumentChunk> expand(Long kbId, List<DocumentChunk> chunks, EffectiveRetrievalConfig config) {
        boolean effectiveEnabled = config == null ? enabled : config.contextExpansionEnabled();
        int effectiveWindow = config == null ? window : config.contextExpansionWindow();
        if (!effectiveEnabled || documentChunkMapper == null || effectiveWindow <= 0
                || chunks == null || chunks.isEmpty()) {
            return chunks;
        }

        // 1. 优先尝试 Section-aware Parent-Child 扩展；成功处理的切片不再走普通 ±window
        Set<DocumentChunk> handledByParent = expandParentSections(kbId, chunks);

        // 2. 其余切片按 docId 分组收集需要的切片号：命中号 ± window（兼容跨库联合检索时每片自带 kbId）
        Map<Long, Set<Integer>> wantedByDoc = new LinkedHashMap<>();
        Map<Long, Long> kbIdByDoc = new LinkedHashMap<>();
        for (DocumentChunk chunk : chunks) {
            Long effectiveKbId = chunk.getKbId() != null ? chunk.getKbId() : kbId;
            if (effectiveKbId == null || handledByParent.contains(chunk)
                    || chunk.getDocId() == null || chunk.getChunkIndex() == null) {
                continue;
            }
            kbIdByDoc.putIfAbsent(chunk.getDocId(), effectiveKbId);
            Set<Integer> wanted = wantedByDoc.computeIfAbsent(chunk.getDocId(), k -> new LinkedHashSet<>());
            for (int offset = -effectiveWindow; offset <= effectiveWindow; offset++) {
                int index = chunk.getChunkIndex() + offset;
                if (index >= 0) {
                    wanted.add(index);
                }
            }
        }
        if (wantedByDoc.isEmpty()) {
            return chunks;
        }

        Map<Long, Map<Integer, DocumentChunk>> neighborsByDoc = new LinkedHashMap<>();
        for (Map.Entry<Long, Set<Integer>> entry : wantedByDoc.entrySet()) {
            try {
                // 同文档切片量有限且 doc_id 有索引，按文档逐个查询成本可接受
                Long docKbId = kbIdByDoc.getOrDefault(entry.getKey(), kbId);
                List<DocumentChunk> fetched = documentChunkMapper.selectByDocIdAndChunkIndexes(
                        docKbId, entry.getKey(), List.copyOf(entry.getValue()));
                Map<Integer, DocumentChunk> byIndex = new TreeMap<>();
                for (DocumentChunk neighbor : fetched) {
                    if (neighbor.getChunkIndex() != null) {
                        byIndex.put(neighbor.getChunkIndex(), neighbor);
                    }
                }
                neighborsByDoc.put(entry.getKey(), byIndex);
            } catch (RuntimeException ex) {
                // 扩展是增强而非依赖：查询失败时命中切片保持原文，检索主链路不受影响
                log.warn("neighbor context expansion failed for docId={}: {}", entry.getKey(), ex.getMessage());
                neighborsByDoc.put(entry.getKey(), Map.of());
            }
        }

        for (DocumentChunk chunk : chunks) {
            if (handledByParent.contains(chunk)) {
                continue;
            }
            Map<Integer, DocumentChunk> byIndex = neighborsByDoc.get(chunk.getDocId());
            if (byIndex == null || byIndex.isEmpty() || chunk.getChunkIndex() == null) {
                continue;
            }
            chunk.setChunkText(mergeWithNeighbors(byIndex, chunk, effectiveWindow));
        }
        return chunks;
    }

    private Set<DocumentChunk> expandParentSections(Long kbId, List<DocumentChunk> chunks) {
        Set<DocumentChunk> handled = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        if (!parentSectionEnabled) {
            return handled;
        }
        Map<SectionKey, TreeMap<Integer, DocumentChunk>> sectionCache = new LinkedHashMap<>();
        Map<Long, Set<Integer>> coveredIndexesByDoc = new LinkedHashMap<>();

        for (DocumentChunk chunk : chunks) {
            if (chunk == null || chunk.getDocId() == null || chunk.getChunkIndex() == null) {
                continue;
            }
            Long effectiveKbId = chunk.getKbId() != null ? chunk.getKbId() : kbId;
            if (effectiveKbId == null) {
                continue;
            }
            String section = ChunkMetadataUtils.section(chunk.getMetadataJson());
            if (!StringUtils.hasText(section)) {
                continue;
            }
            SectionKey key = new SectionKey(chunk.getDocId(), section);
            TreeMap<Integer, DocumentChunk> sectionChunks = sectionCache.get(key);
            if (sectionChunks == null || !sectionChunks.containsKey(chunk.getChunkIndex())) {
                try {
                    List<DocumentChunk> fetched = documentChunkMapper.selectByDocIdAndSection(
                            effectiveKbId, chunk.getDocId(), section, chunk.getChunkIndex(), maxParentChunks);
                    if (fetched != null && !fetched.isEmpty()) {
                        sectionChunks = new TreeMap<>();
                        for (DocumentChunk item : fetched) {
                            if (item != null && item.getChunkIndex() != null) {
                                sectionChunks.put(item.getChunkIndex(), item);
                            }
                        }
                        sectionCache.put(key, sectionChunks);
                    }
                } catch (RuntimeException ex) {
                    log.warn("parent section lookup failed for docId={}, section={}: {}",
                            chunk.getDocId(), section, ex.getMessage());
                    continue;
                }
            }
            if (sectionChunks == null || sectionChunks.isEmpty()) {
                continue;
            }

            Set<Integer> covered = coveredIndexesByDoc.computeIfAbsent(chunk.getDocId(), k -> new LinkedHashSet<>());
            if (covered.contains(chunk.getChunkIndex())) {
                // 同父章节的更高排名切片已完整注入本段父上下文；次级命中保持自身原切片供引用溯源，避免重复灌入全文
                handled.add(chunk);
                continue;
            }

            TreeMap<Integer, DocumentChunk> working = new TreeMap<>(sectionChunks);
            working.putIfAbsent(chunk.getChunkIndex(), chunk);
            List<DocumentChunk> selected = selectBoundedParentWindow(working, chunk);
            for (DocumentChunk picked : selected) {
                if (picked.getChunkIndex() != null) {
                    covered.add(picked.getChunkIndex());
                }
            }
            chunk.setChunkText(mergeOrderedChunks(selected, chunk));
            handled.add(chunk);
        }
        return handled;
    }

    /** 从命中片向左右交替纳同章节子切片，受 maxParentChunks 与 maxParentChars 双重约束。 */
    private List<DocumentChunk> selectBoundedParentWindow(TreeMap<Integer, DocumentChunk> sectionChunks,
                                                            DocumentChunk hit) {
        List<DocumentChunk> ordered = new ArrayList<>(sectionChunks.values());
        int hitPos = -1;
        for (int i = 0; i < ordered.size(); i++) {
            if (hit.getChunkIndex().equals(ordered.get(i).getChunkIndex())) {
                hitPos = i;
                break;
            }
        }
        if (hitPos < 0) {
            return List.of(hit);
        }
        TreeMap<Integer, DocumentChunk> picked = new TreeMap<>();
        picked.put(hit.getChunkIndex(), hit);
        int usedChars = hit.getChunkText() == null ? 0 : hit.getChunkText().length();
        int left = hitPos - 1;
        int right = hitPos + 1;
        while (picked.size() < maxParentChunks && (left >= 0 || right < ordered.size())) {
            boolean progressed = false;
            if (left >= 0 && picked.size() < maxParentChunks) {
                DocumentChunk candidate = ordered.get(left--);
                int len = candidate.getChunkText() == null ? 0 : candidate.getChunkText().length();
                if (usedChars + len <= maxParentChars) {
                    picked.put(candidate.getChunkIndex(), candidate);
                    usedChars += len;
                    progressed = true;
                }
            }
            if (right < ordered.size() && picked.size() < maxParentChunks) {
                DocumentChunk candidate = ordered.get(right++);
                int len = candidate.getChunkText() == null ? 0 : candidate.getChunkText().length();
                if (usedChars + len <= maxParentChars) {
                    picked.put(candidate.getChunkIndex(), candidate);
                    usedChars += len;
                    progressed = true;
                }
            }
            if (!progressed) {
                break;
            }
        }
        return new ArrayList<>(picked.values());
    }

    private String mergeOrderedChunks(List<DocumentChunk> ordered, DocumentChunk hit) {
        if (ordered.isEmpty()) {
            return hit.getChunkText() == null ? "" : hit.getChunkText();
        }
        StringBuilder merged = new StringBuilder();
        String prevText = null;
        int hitIndex = hit.getChunkIndex();
        for (DocumentChunk item : ordered) {
            String text = item.getChunkText();
            if (!StringUtils.hasText(text)) {
                continue;
            }
            String segment;
            if (hitIndex == item.getChunkIndex()) {
                segment = text;
            } else if (item.getChunkIndex() < hitIndex) {
                DocumentChunk next = nextInList(ordered, item.getChunkIndex());
                String anchor = next != null && StringUtils.hasText(next.getChunkText()) ? next.getChunkText() : "";
                segment = anchor.isEmpty() ? text : trimOverlapTail(text, anchor);
            } else {
                segment = prevText == null ? text : trimOverlapHead(text, prevText);
            }
            if (merged.length() > 0 && StringUtils.hasText(segment)) {
                merged.append('\n');
            }
            if (StringUtils.hasText(segment)) {
                merged.append(segment);
                prevText = text;
            }
        }
        return merged.toString();
    }

    private DocumentChunk nextInList(List<DocumentChunk> ordered, int chunkIndex) {
        for (int i = 0; i < ordered.size() - 1; i++) {
            if (chunkIndex == ordered.get(i).getChunkIndex()) {
                return ordered.get(i + 1);
            }
        }
        return null;
    }

    /**
     * 把命中片与前后邻居合并为一段连续文本（跳过跨章节的非相关邻居）。
     */
    private String mergeWithNeighbors(Map<Integer, DocumentChunk> byIndex, DocumentChunk hit, int effectiveWindow) {
        int hitIndex = hit.getChunkIndex();
        String hitText = hit.getChunkText() == null ? "" : hit.getChunkText();
        String hitSection = ChunkMetadataUtils.section(hit.getMetadataJson());

        StringBuilder merged = new StringBuilder();
        for (int offset = -effectiveWindow; offset <= effectiveWindow; offset++) {
            String segment;
            if (offset == 0) {
                segment = hitText;
            } else {
                DocumentChunk neighbor = byIndex.get(hitIndex + offset);
                if (neighbor == null || neighbor.getChunkText() == null || neighbor.getChunkText().isBlank()) {
                    continue;
                }
                String neighborSection = ChunkMetadataUtils.section(neighbor.getMetadataJson());
                if (StringUtils.hasText(hitSection) && StringUtils.hasText(neighborSection)
                        && !hitSection.equals(neighborSection)) {
                    continue;
                }
                String neighborText = neighbor.getChunkText();
                segment = offset < 0
                        // 前邻居：其尾部可能与命中片头部重复（chunkOverlap），裁掉邻居的重复尾部
                        ? trimOverlapTail(neighborText, hitText)
                        // 后邻居：其头部可能与命中片尾部重复，裁掉邻居的重复头部
                        : trimOverlapHead(neighborText, hitText);
            }
            // 分隔符只在段与段之间追加，缺失的邻居不产生空行
            if (merged.length() > 0) {
                merged.append('\n');
            }
            merged.append(segment);
        }
        return merged.toString();
    }

    private record SectionKey(Long docId, String section) {
    }

    /** 裁掉 {@code tail} 文本的尾部：其与 {@code keepWhole} 的头部重复的重叠区 */
    private String trimOverlapTail(String tail, String keepWhole) {
        int overlap = suffixPrefixOverlap(tail, keepWhole);
        return overlap > 0 ? tail.substring(0, tail.length() - overlap) : tail;
    }

    /** 裁掉 {@code head} 文本的头部：其与 {@code keepWhole} 的尾部重复的重叠区 */
    private String trimOverlapHead(String head, String keepWhole) {
        int overlap = suffixPrefixOverlap(keepWhole, head);
        return overlap > 0 ? head.substring(overlap) : head;
    }

    /**
     * 返回 {@code suffixTail} 的尾部与 {@code prefixHead} 的头部相同字符串的长度（0 表示无重叠）。
     * 有界扫描（最长 {@value #MAX_OVERLAP_SCAN} 字符），只用于重叠去重的尽力优化。
     */
    private int suffixPrefixOverlap(String suffixTail, String prefixHead) {
        int max = Math.min(MAX_OVERLAP_SCAN, Math.min(suffixTail.length(), prefixHead.length()));
        for (int length = max; length > 0; length--) {
            if (suffixTail.regionMatches(suffixTail.length() - length, prefixHead, 0, length)) {
                return length;
            }
        }
        return 0;
    }
}
