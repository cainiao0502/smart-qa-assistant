package com.nailinai.ragent.chat.service.impl;

import com.nailinai.ragent.chat.service.DocumentParser;
import com.nailinai.ragent.chat.service.ParsedDocument;
import com.nailinai.ragent.chat.service.ParsedPage;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 基于 PDFBox 的按页解析器。
 *
 * <p>与 Tika 的整篇纯文本相比，按页解析保留了页码，切片可映射回原文位置，
 * 为「引用跳转到 PDF 对应页」提供基础。总文本上限仍复用 {@code app.document.max-parse-chars}。</p>
 */
@Service
public class PdfBoxDocumentParser implements DocumentParser {

    private static final Logger log = LoggerFactory.getLogger(PdfBoxDocumentParser.class);

    private final int maxParseChars;

    public PdfBoxDocumentParser(@Value("${app.document.max-parse-chars:200000}") int maxParseChars) {
        this.maxParseChars = Math.max(1_000, maxParseChars);
    }

    @Override
    public String parse(File file) {
        return parseStructured(file).text();
    }

    @Override
    public ParsedDocument parseStructured(File file) {
        List<ParsedPage> pages = new ArrayList<>();
        int remaining = maxParseChars;
        try (PDDocument document = Loader.loadPDF(file)) {
            PDFTextStripper stripper = new PDFTextStripper();
            int pageCount = document.getNumberOfPages();
            for (int pageNumber = 1; pageNumber <= pageCount && remaining > 0; pageNumber++) {
                stripper.setStartPage(pageNumber);
                stripper.setEndPage(pageNumber);
                String text = stripper.getText(document);
                if (text == null) {
                    text = "";
                }
                if (text.length() > remaining) {
                    text = text.substring(0, remaining);
                    log.warn("PDF {} exceeded the {}-char parse limit; truncating at page {}",
                            file.getName(), maxParseChars, pageNumber);
                }
                remaining -= text.length();
                pages.add(new ParsedPage(pageNumber, text, Map.of()));
            }
            return new ParsedDocument(null, pages, Map.of("pageCount", pageCount));
        } catch (Exception ex) {
            throw new IllegalStateException("failed to parse PDF document: " + ex.getMessage(), ex);
        }
    }
}