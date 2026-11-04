package com.nailinai.ragent.util;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 切片 metadata JSON 的轻量读取器（page / section / type）。
 * 解析失败一律返回 null/空串，不影响主链路。
 */
public final class ChunkMetadataUtils {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ChunkMetadataUtils() {
    }

    public static Integer page(String metadataJson) {
        JsonNode node = read(metadataJson);
        return node != null && node.path("page").canConvertToInt() ? node.path("page").asInt() : null;
    }

    public static String section(String metadataJson) {
        JsonNode node = read(metadataJson);
        return node == null ? "" : node.path("section").asText("");
    }

    public static String type(String metadataJson) {
        JsonNode node = read(metadataJson);
        return node == null ? "text" : node.path("type").asText("text");
    }

    private static JsonNode read(String metadataJson) {
        if (metadataJson == null || metadataJson.isBlank()) {
            return null;
        }
        try {
            return MAPPER.readTree(metadataJson);
        } catch (Exception ex) {
            return null;
        }
    }
}