package com.nailinai.ragent.chat.service;

import java.io.File;

public interface DocumentParser {

    String parse(File file);

    /**
     * 结构化解析：默认退化为单页全文（txt/md/docx 等非分页格式）。
     * PDF 等分页格式应覆盖本方法返回 {@link ParsedPage} 列表。
     */
    default ParsedDocument parseStructured(File file) {
        return ParsedDocument.of(parse(file));
    }
}
