package com.nailinai.ragent.chat.service;

import java.util.List;
import java.util.Map;

/**
 * 结构化文档解析结果。
 *
 * <p>非分页格式（txt/md/docx）只有一页；PDF 按页返回，供切片映射页码与章节。
 * {@link #text()} 是页文本按 {@code "\n"} 拼接的全文，长度与切片偏移计算保持一致。</p>
 */
public record ParsedDocument(String text, List<ParsedPage> pages, Map<String, Object> metadata) {

    public ParsedDocument {
        pages = pages == null ? List.of() : List.copyOf(pages);
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
        if (text == null) {
            text = pages.stream().map(ParsedPage::text)
                    .reduce((left, right) -> left + "\n" + right)
                    .orElse("");
        }
    }

    public static ParsedDocument of(String text) {
        return new ParsedDocument(text, List.of(new ParsedPage(1, text, Map.of())), Map.of());
    }

    public static ParsedDocument ofPages(List<ParsedPage> pages) {
        return new ParsedDocument(null, pages, Map.of());
    }
}