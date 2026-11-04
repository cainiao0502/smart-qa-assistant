package com.nailinai.ragent.chat.service.impl;

import com.nailinai.ragent.chat.service.ParsedDocument;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;

import static org.assertj.core.api.Assertions.assertThat;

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
}