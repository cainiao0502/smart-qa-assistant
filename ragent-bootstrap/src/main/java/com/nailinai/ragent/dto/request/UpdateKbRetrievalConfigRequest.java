package com.nailinai.ragent.dto.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;

/**
 * 每 KB 检索配置覆盖；字段为 null 表示继承全局默认。
 */
@Data
public class UpdateKbRetrievalConfigRequest {

    @Min(value = 1, message = "topK must be between 1 and 20")
    @Max(value = 20, message = "topK must be between 1 and 20")
    private Integer topK;

    @DecimalMin(value = "0.0", message = "scoreThreshold must be between 0 and 1")
    @DecimalMax(value = "1.0", message = "scoreThreshold must be between 0 and 1")
    private Double scoreThreshold;

    private Boolean queryRewriteEnabled;
    private Boolean vectorEnabled;
    private Boolean keywordEnabled;

    @DecimalMin(value = "0.0", message = "keywordMinScore must be >= 0")
    private Double keywordMinScore;

    @Min(value = 0, message = "diversityMaxPerDoc must be >= 0")
    private Integer diversityMaxPerDoc;

    private Boolean rerankEnabled;

    @Min(value = 1, message = "candidateMultiplier must be between 1 and 10")
    @Max(value = 10, message = "candidateMultiplier must be between 1 and 10")
    private Integer candidateMultiplier;

    private Boolean crossEncoderEnabled;

    @DecimalMin(value = "0.0", message = "crossEncoderMinFusedScore must be >= 0")
    private Double crossEncoderMinFusedScore;

    private Boolean contextExpansionEnabled;

    @Min(value = 0, message = "contextExpansionWindow must be between 0 and 5")
    @Max(value = 5, message = "contextExpansionWindow must be between 0 and 5")
    private Integer contextExpansionWindow;
}