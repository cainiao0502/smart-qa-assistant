package com.nailinai.ragent.chat.service;

import java.util.Map;

/**
 * 单页解析结果。
 *
 * @param pageNumber 页码（从 1 开始；非分页格式固定为 1）
 * @param text       该页纯文本
 * @param metadata   页级元数据（如 bbox、表格标记）
 */
public record ParsedPage(int pageNumber, String text, Map<String, Object> metadata) {

    public ParsedPage {
        text = text == null ? "" : text;
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }
}