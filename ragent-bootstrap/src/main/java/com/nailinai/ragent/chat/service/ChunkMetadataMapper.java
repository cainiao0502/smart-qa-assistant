package com.nailinai.ragent.chat.service;

import com.nailinai.ragent.framework.util.JsonUtils;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 把切片映射回解析页码与章节，输出 document_chunk.metadata JSON。
 *
 * <p>切片文本是全文的连续子串，按「上一次匹配位置」顺序查找即可稳定映射；
 * 找不到时退化为当前游标（不会把整篇文档都标成同一页）。章节取该位置之前
 * 最近一行 Markdown/中文章节标题。</p>
 */
@Component
public class ChunkMetadataMapper {

    private static final Pattern HEADING = Pattern.compile(
            "(?m)^(#{1,6}\\s+.+|第[一二三四五六七八九十0-9]+[章节].*)$");

    public List<String> map(ParsedDocument document, List<String> chunks) {
        List<String> result = new ArrayList<>(chunks == null ? 0 : chunks.size());
        if (chunks == null || chunks.isEmpty()) {
            return result;
        }
        String fullText = document == null ? "" : document.text();
        List<int[]> pageRanges = pageRanges(document);
        int searchFrom = 0;
        for (String chunk : chunks) {
            int start = fullText.indexOf(chunk, Math.min(searchFrom, fullText.length()));
            if (start < 0) {
                start = Math.min(searchFrom, fullText.length());
            }
            int end = Math.min(fullText.length(), start + chunk.length());
            searchFrom = end;

            Map<String, Object> metadata = new LinkedHashMap<>();
            int pageNumber = resolvePage(pageRanges, start);
            if (pageNumber > 0) {
                metadata.put("page", pageNumber);
            }
            String section = resolveSection(fullText, start);
            if (!section.isBlank()) {
                metadata.put("section", section);
            }
            metadata.put("type", "text");
            result.add(JsonUtils.toJson(metadata));
        }
        return result;
    }

    private List<int[]> pageRanges(ParsedDocument document) {
        List<int[]> ranges = new ArrayList<>();
        if (document == null || document.pages().isEmpty()) {
            return ranges;
        }
        int cursor = 0;
        String fullText = document.text();
        for (ParsedPage page : document.pages()) {
            int start = cursor;
            int end = Math.min(fullText.length(), start + page.text().length());
            ranges.add(new int[]{start, end, page.pageNumber()});
            cursor = end + 1; // ParsedDocument.text() 用 "\n" 连接页文本
        }
        return ranges;
    }

    private int resolvePage(List<int[]> ranges, int offset) {
        for (int[] range : ranges) {
            if (offset >= range[0] && offset <= range[1]) {
                return range[2];
            }
        }
        return ranges.isEmpty() ? 0 : ranges.get(ranges.size() - 1)[2];
    }

    private String resolveSection(String fullText, int offset) {
        if (fullText == null || fullText.isEmpty()) {
            return "";
        }
        int end = Math.max(0, Math.min(offset, fullText.length()));
        Matcher matcher = HEADING.matcher(fullText.substring(0, end));
        String section = "";
        while (matcher.find()) {
            section = matcher.group(1).trim();
        }
        return section;
    }
}