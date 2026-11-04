package com.nailinai.ragent.chat.service.impl;

import com.nailinai.ragent.chat.service.DocumentParser;
import com.nailinai.ragent.chat.service.ParsedDocument;
import org.apache.tika.Tika;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import java.io.File;

/**
 * 文档解析路由：PDF 走 PDFBox（保留页码），图片走视觉解析，其余走 Tika。
 *
 * <p>为什么需要路由而不是继续让 {@code ImageAwareDocumentParser} 做 @Primary：
 * 图片视觉描述与 PDF 分页解析是两个正交能力，混在一个类里会让「PDF 里内嵌图片」
 * 与「按页文本」互相牵制。路由层把选择逻辑收敛到 MIME 一处。</p>
 */
@Service
@Primary
public class DocumentParserRouter implements DocumentParser {

    private static final Logger log = LoggerFactory.getLogger(DocumentParserRouter.class);

    private final ImageAwareDocumentParser imageAwareParser;
    private final PdfBoxDocumentParser pdfBoxParser;
    private final TikaDocumentParser tikaParser;
    private final Tika detector = new Tika();

    public DocumentParserRouter(ImageAwareDocumentParser imageAwareParser,
                                PdfBoxDocumentParser pdfBoxParser,
                                TikaDocumentParser tikaParser) {
        this.imageAwareParser = imageAwareParser;
        this.pdfBoxParser = pdfBoxParser;
        this.tikaParser = tikaParser;
    }

    @Override
    public String parse(File file) {
        return parseStructured(file).text();
    }

    @Override
    public ParsedDocument parseStructured(File file) {
        String mimeType = detectMimeType(file);
        if ("application/pdf".equalsIgnoreCase(mimeType)) {
            return pdfBoxParser.parseStructured(file);
        }
        if (mimeType != null && mimeType.toLowerCase().startsWith("image/")) {
            return imageAwareParser.parseStructured(file);
        }
        return tikaParser.parseStructured(file);
    }

    private String detectMimeType(File file) {
        try {
            return detector.detect(file);
        } catch (Exception ex) {
            log.warn("Failed to detect mime type for {}, falling back to Tika text parser", file.getName(), ex);
            return "application/octet-stream";
        }
    }
}