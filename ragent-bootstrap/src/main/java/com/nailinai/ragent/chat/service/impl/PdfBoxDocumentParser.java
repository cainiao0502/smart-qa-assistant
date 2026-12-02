package com.nailinai.ragent.chat.service.impl;

import com.nailinai.ragent.chat.service.DocumentParser;
import com.nailinai.ragent.chat.service.ParsedDocument;
import com.nailinai.ragent.chat.service.ParsedPage;
import com.nailinai.ragent.infra.vision.VisionClient;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 基于 PDFBox 的按页解析器。
 *
 * <p>与 Tika 的整篇纯文本相比，按页解析保留了页码，切片可映射回原文位置，
 * 为「引用跳转到 PDF 对应页」提供基础。对纯扫描件或图片页（抽取有效字符不足阈值且画面非全白），
 * 当配置了 {@link VisionClient} 时自动渲染页面截图交由视觉模型识别兜底。</p>
 */
@Service
public class PdfBoxDocumentParser implements DocumentParser {

    private static final Logger log = LoggerFactory.getLogger(PdfBoxDocumentParser.class);

    private static final String PDF_PAGE_VISION_PROMPT = """
            这是 PDF 文档的一页（扫描件或包含重要图表/截图），请准确识别并提取页面中的全部可见信息供检索使用：
            1. 逐字抄录页面中的标题、正文、编号与关键数据，不要改写专有名词或数值。
            2. 若包含表格，请以清晰的 Markdown 表格形式输出表头与各行数据。
            3. 若包含流程图、架构图或数据图表，请总结其结构、指标与核心结论。
            直接输出识别结果文本，不要寒暄或推测图中不存在的内容。
            """;

    private final int maxParseChars;
    private VisionClient visionClient = VisionClient.unavailable();
    private int minPageChars = 40;
    private float renderDpi = 150f;

    public PdfBoxDocumentParser(@Value("${app.document.max-parse-chars:200000}") int maxParseChars) {
        this.maxParseChars = Math.max(1_000, maxParseChars);
    }

    @Autowired(required = false)
    public void setVisionClient(VisionClient visionClient) {
        this.visionClient = visionClient != null ? visionClient : VisionClient.unavailable();
    }

    @Autowired(required = false)
    public void setScannedPageOptions(
            @Value("${app.document.pdf-vision-min-chars:40}") int minPageChars,
            @Value("${app.document.pdf-render-dpi:150}") float renderDpi) {
        this.minPageChars = Math.max(1, minPageChars);
        this.renderDpi = Math.max(72f, renderDpi);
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
            PDFRenderer renderer = null;
            int pageCount = document.getNumberOfPages();
            for (int pageNumber = 1; pageNumber <= pageCount && remaining > 0; pageNumber++) {
                stripper.setStartPage(pageNumber);
                stripper.setEndPage(pageNumber);
                String text = stripper.getText(document);
                if (text == null) {
                    text = "";
                }
                Map<String, Object> pageMetadata = Map.of();
                if (countMeaningfulChars(text) < minPageChars && visionClient != null && visionClient.available()) {
                    if (renderer == null) {
                        renderer = new PDFRenderer(document);
                    }
                    String visionText = tryDescribeScannedPage(file.getName(), renderer, pageNumber);
                    if (StringUtils.hasText(visionText)) {
                        String trimmedExtracted = text.trim();
                        String labeledVision = "[PDF页面视觉识别]\n" + visionText.trim();
                        text = trimmedExtracted.isEmpty()
                                ? labeledVision
                                : trimmedExtracted + "\n" + labeledVision;
                        pageMetadata = Map.of("visionOcr", true);
                    }
                }
                if (text.length() > remaining) {
                    text = text.substring(0, remaining);
                    log.warn("PDF {} exceeded the {}-char parse limit; truncating at page {}",
                            file.getName(), maxParseChars, pageNumber);
                }
                remaining -= text.length();
                pages.add(new ParsedPage(pageNumber, text, pageMetadata));
            }
            return new ParsedDocument(null, pages, Map.of("pageCount", pageCount));
        } catch (Exception ex) {
            throw new IllegalStateException("failed to parse PDF document: " + ex.getMessage(), ex);
        }
    }

    private String tryDescribeScannedPage(String fileName, PDFRenderer renderer, int pageNumber) {
        try {
            BufferedImage image = renderer.renderImageWithDPI(pageNumber - 1, renderDpi, ImageType.RGB);
            if (isBlankPageImage(image)) {
                return null;
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(image, "png", baos);
            String description = visionClient.describe(baos.toByteArray(), "image/png", PDF_PAGE_VISION_PROMPT);
            if (!StringUtils.hasText(description)) {
                log.debug("Vision model returned empty text for PDF {} page {}", fileName, pageNumber);
                return null;
            }
            return description;
        } catch (Exception ex) {
            log.warn("PDF vision fallback failed for {} page {}, keeping extracted text", fileName, pageNumber, ex);
            return null;
        }
    }

    private int countMeaningfulChars(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isWhitespace(text.charAt(i))) {
                count++;
            }
        }
        return count;
    }

    /** 抽样检测渲染后的页面是否为纯白空白页，避免对空白页白白调用视觉模型。 */
    private boolean isBlankPageImage(BufferedImage image) {
        if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
            return true;
        }
        int stepX = Math.max(1, image.getWidth() / 64);
        int stepY = Math.max(1, image.getHeight() / 64);
        for (int y = 0; y < image.getHeight(); y += stepY) {
            for (int x = 0; x < image.getWidth(); x += stepX) {
                int rgb = image.getRGB(x, y);
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                if (r < 245 || g < 245 || b < 245) {
                    return false;
                }
            }
        }
        return true;
    }
}