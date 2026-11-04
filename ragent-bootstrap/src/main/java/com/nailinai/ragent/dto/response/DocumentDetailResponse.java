package com.nailinai.ragent.dto.response;

import com.nailinai.ragent.enums.DocumentStatus;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
public class DocumentDetailResponse {

    private Long id;
    private Long kbId;
    private String name;
    private String fileType;
    private DocumentStatus status;
    private Long chunkCount;
    private LocalDateTime createdAt;
    private String content;
    private List<ChunkItem> chunks;

    @Data
    @Builder
    public static class ChunkItem {
        private Integer chunkIndex;
        private String chunkText;
        private Integer tokenEstimate;
        private Integer paragraphIndex;
        /** 页码（PDF 等分页格式）；非分页格式为 1 / null */
        private Integer page;
        /** 章节标题（Markdown/中文章节启发式） */
        private String section;
        /** text / table */
        private String type;
    }
}
