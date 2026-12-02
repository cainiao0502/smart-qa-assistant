package com.nailinai.ragent.chat.service.impl;

import com.nailinai.ragent.chat.service.ParsedDocument;
import com.nailinai.ragent.infra.vision.VisionClient;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PdfBoxDocumentParserTest {

    @Test
    @DisplayName("两页 PDF：按页返回，页码与文本正确")
    void parseStructured_shouldReturnPages() throws Exception {
        File pdf = File.createTempFile("ragent-two-pages", ".pdf");
        try (PDDocument document = new PDDocument()) {
            for (int pageNumber = 1; pageNumber <= 2; pageNumber++) {
                PDPage page = new PDPage();
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    content.beginText();
                    content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    content.newLineAtOffset(50, 700);
                    content.showText("Page " + pageNumber + " content");
                    content.endText();
                }
            }
            document.save(pdf);
        }

        PdfBoxDocumentParser parser = new PdfBoxDocumentParser(100_000);
        ParsedDocument parsed = parser.parseStructured(pdf);

        assertThat(parsed.pages()).hasSize(2);
        assertThat(parsed.pages().get(0).pageNumber()).isEqualTo(1);
        assertThat(parsed.pages().get(0).text()).contains("Page 1 content");
        assertThat(parsed.pages().get(1).pageNumber()).isEqualTo(2);
        assertThat(parsed.pages().get(1).text()).contains("Page 2 content");
        assertThat(parsed.text()).contains("Page 1 content").contains("Page 2 content");
        assertThat(parser.parse(pdf)).isEqualTo(parsed.text());

        pdf.delete();
    }

    @Test
    @DisplayName("纯图像扫描页：无文本但画面非空白且视觉模型可用时，渲染页面并走 Vision OCR 兜底")
    void scannedPageWithImage_shouldUseVisionFallback() throws Exception {
        File pdf = File.createTempFile("ragent-scanned-page", ".pdf");
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            BufferedImage img = new BufferedImage(200, 100, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, 200, 100);
            g.setColor(Color.BLACK);
            g.fillRect(20, 20, 120, 40);
            g.dispose();
            PDImageXObject pdImage = LosslessFactory.createFromImage(document, img);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.drawImage(pdImage, 50, 600);
            }
            document.save(pdf);
        }

        VisionClient visionClient = mock(VisionClient.class);
        when(visionClient.available()).thenReturn(true);
        when(visionClient.describe(any(byte[].class), eq("image/png"), anyString()))
                .thenReturn("表格数据：2026年营收 1200 万");

        PdfBoxDocumentParser parser = new PdfBoxDocumentParser(100_000);
        parser.setVisionClient(visionClient);
        ParsedDocument parsed = parser.parseStructured(pdf);

        assertThat(parsed.pages()).hasSize(1);
        assertThat(parsed.pages().get(0).text())
                .contains("[PDF页面视觉识别]")
                .contains("表格数据：2026年营收 1200 万");
        assertThat(parsed.pages().get(0).metadata()).containsEntry("visionOcr", true);
        verify(visionClient).describe(any(byte[].class), eq("image/png"), anyString());

        pdf.delete();
    }

    @Test
    @DisplayName("纯白空白页：即便视觉模型可用也应跳过，避免无效费用")
    void blankPage_shouldSkipVisionCall() throws Exception {
        File pdf = File.createTempFile("ragent-blank-page", ".pdf");
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            document.save(pdf);
        }

        VisionClient visionClient = mock(VisionClient.class);
        when(visionClient.available()).thenReturn(true);

        PdfBoxDocumentParser parser = new PdfBoxDocumentParser(100_000);
        parser.setVisionClient(visionClient);
        ParsedDocument parsed = parser.parseStructured(pdf);

        assertThat(parsed.pages()).hasSize(1);
        assertThat(parsed.pages().get(0).text()).isBlank();
        verify(visionClient, never()).describe(any(), any(), any());

        pdf.delete();
    }
}