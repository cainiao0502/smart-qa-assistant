package com.nailinai.ragent.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 每知识库检索配置覆盖。
 *
 * <p>所有业务字段可为 {@code null}：null = 继承全局 {@code app.rag.*}。
 * 请求显式 topK/scoreThreshold 仍优先于本表。</p>
 */
@Data
public class KbRetrievalConfig {

    private Long kbId;
    private Integer topK;
    private Double scoreThreshold;
    private Boolean queryRewriteEnabled;
    private Boolean vectorEnabled;
    private Boolean keywordEnabled;
    private Double keywordMinScore;
    private Integer diversityMaxPerDoc;
    private Boolean rerankEnabled;
    private Integer candidateMultiplier;
    private Boolean crossEncoderEnabled;
    private Double crossEncoderMinFusedScore;
    private Boolean contextExpansionEnabled;
    private Integer contextExpansionWindow;
    private Long updatedBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}