package com.nailinai.ragent.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReferenceChunkResponse {

    private Long docId;
    private String documentName;
    private String fileType;
    private Integer chunkIndex;
    private Integer paragraphIndex;
    /** 页码（PDF 等分页格式）；用于前端引用跳转 */
    private Integer page;
    /** 章节标题 */
    private String section;
    private String chunkText;
    private Double score;
    private Double distance;
    private Double rerankScore;
    private String hitReason;
}
