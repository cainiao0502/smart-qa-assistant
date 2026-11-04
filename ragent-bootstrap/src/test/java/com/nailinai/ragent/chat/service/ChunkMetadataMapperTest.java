package com.nailinai.ragent.chat.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ChunkMetadataMapperTest {

    private final ChunkMetadataMapper mapper = new ChunkMetadataMapper();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("跨页切片：页码与章节按偏移映射")
    void map_shouldResolvePageAndSection() throws Exception {
        ParsedDocument document = ParsedDocument.ofPages(List.of(
                new ParsedPage(1, "# Chapter A\ncontent one", java.util.Map.of()),
                new ParsedPage(2, "# Chapter B\ncontent two", java.util.Map.of())));

        List<String> metadata = mapper.map(document, List.of("content one", "content two"));

        JsonNode first = objectMapper.readTree(metadata.get(0));
        JsonNode second = objectMapper.readTree(metadata.get(1));
        assertThat(first.path("page").asInt()).isEqualTo(1);
        assertThat(first.path("section").asText()).contains("Chapter A");
        assertThat(second.path("page").asInt()).isEqualTo(2);
        assertThat(second.path("section").asText()).contains("Chapter B");
    }

    @Test
    @DisplayName("找不到切片时退化为当前游标，不抛异常")
    void map_missingChunk_shouldNotThrow() throws Exception {
        ParsedDocument document = ParsedDocument.ofPages(List.of(
                new ParsedPage(1, "hello world", java.util.Map.of())));

        List<String> metadata = mapper.map(document, List.of("not-present"));

        assertThat(objectMapper.readTree(metadata.get(0)).path("page").asInt()).isEqualTo(1);
    }
}