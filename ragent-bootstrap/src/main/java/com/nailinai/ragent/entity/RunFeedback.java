package com.nailinai.ragent.entity;

import com.nailinai.ragent.framework.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
public class RunFeedback extends BaseEntity {

    private String runId;
    private Long userId;
    /** 1 = 有帮助，-1 = 没帮助 */
    private Integer rating;
    /** JSON 数组字符串（原因标签），避免 MyBatis 数组类型处理器的额外依赖 */
    private String reasonCodesJson;
    private String comment;
    private LocalDateTime updatedAt;
}