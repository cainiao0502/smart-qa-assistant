package com.nailinai.ragent.chat.retrieve;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 一次检索请求。
 *
 * <p><b>归属过滤契约（fail-closed）：</b>{@code ownerUserId} 必填，{@code null} 在
 * {@link #of} / {@link #ofMulti} 处直接抛异常——归属条件在 SQL 层恒生效，绝不因「内部调用」而放开。</p>
 */
public record SearchRequest(
        Long kbId,
        List<Long> kbIds,
        String effectiveQuery,
        String embeddingLiteral,
        int topK,
        List<Long> documentIds,
        List<String> fileTypes,
        String documentNameKeyword,
        Long ownerUserId,
        RetrievalOptions options
) {
    public static SearchRequest of(Long kbId,
                                   String effectiveQuery,
                                   String embeddingLiteral,
                                   int topK,
                                   List<Long> documentIds,
                                   List<String> fileTypes,
                                   String documentNameKeyword,
                                   Long ownerUserId) {
        return of(kbId, effectiveQuery, embeddingLiteral, topK,
                documentIds, fileTypes, documentNameKeyword, ownerUserId, null);
    }

    public static SearchRequest of(Long kbId,
                                   String effectiveQuery,
                                   String embeddingLiteral,
                                   int topK,
                                   List<Long> documentIds,
                                   List<String> fileTypes,
                                   String documentNameKeyword,
                                   Long ownerUserId,
                                   RetrievalOptions options) {
        List<Long> normalizedKbIds = kbId == null ? List.of() : List.of(kbId);
        return ofMulti(normalizedKbIds, effectiveQuery, embeddingLiteral, topK,
                documentIds, fileTypes, documentNameKeyword, ownerUserId, options);
    }

    public static SearchRequest ofMulti(List<Long> kbIds,
                                        String effectiveQuery,
                                        String embeddingLiteral,
                                        int topK,
                                        List<Long> documentIds,
                                        List<String> fileTypes,
                                        String documentNameKeyword,
                                        Long ownerUserId,
                                        RetrievalOptions options) {
        if (ownerUserId == null) {
            // fail-fast：放行 null 等于把「身份传播断链」静默降级为跨租户读取。
            // 评估/调试路径须先解析库 owner 并 UserIdHolder.set 绑定，见类注释。
            throw new IllegalArgumentException(
                    "ownerUserId is required for retrieval (fail-closed)。"
                            + "chat 路径检查 UserIdHolder 传播（capture/set/clear 三步约定）；"
                            + "评估/调试等离线路径须按 kbId 解析 knowledge_base.owner_user_id 并显式绑定。");
        }
        Set<Long> resolved = new LinkedHashSet<>();
        if (kbIds != null) {
            for (Long id : kbIds) {
                if (id != null) {
                    resolved.add(id);
                }
            }
        }
        List<Long> immutableKbIds = resolved.isEmpty() ? List.of() : List.copyOf(resolved);
        Long primaryKbId = immutableKbIds.isEmpty() ? null : immutableKbIds.get(0);
        return new SearchRequest(primaryKbId, immutableKbIds, effectiveQuery, embeddingLiteral, topK,
                documentIds, fileTypes, documentNameKeyword, ownerUserId, options);
    }

    public List<Long> resolvedKbIds() {
        if (kbIds != null && !kbIds.isEmpty()) {
            return kbIds;
        }
        return kbId == null ? List.of() : List.of(kbId);
    }
}
