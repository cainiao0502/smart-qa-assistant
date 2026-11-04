package com.nailinai.ragent.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class DocumentChunk {

    private Long id;
    private Long kbId;
    private Long docId;
    private String documentName;
    private String fileType;
    private Integer chunkIndex;
    private String chunkText;
    /** 分词结果（KeywordTokenizer，空格分隔）：tsv 生成列的输入，入库与查询两侧的分词契约 */
    private String chunkTokens;
    /** Contextual Retrieval 生成的文档级上下文；为空表示未启用或生成失败 */
    private String contextHeader;
    /** 切片元数据 JSON：page / section / type / tableId 等（Phase 2.2 使用） */
    private String metadataJson;
    private Integer tokenEstimate;
    private String embeddingLiteral;
    private Integer paragraphIndex;
    private Double score;
    private Double distance;
    private Double rerankScore;
    private String hitReason;
    private LocalDateTime createdAt;
}
