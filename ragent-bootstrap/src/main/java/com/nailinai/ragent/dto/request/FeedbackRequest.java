package com.nailinai.ragent.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Data
public class FeedbackRequest {

    /** 1 = 有帮助，-1 = 没帮助 */
    @NotNull
    @Min(-1)
    @Max(1)
    private Integer rating;

    /** 原因标签：答非所问 / 引用错误 / 信息过时 / 太慢 / 其他 */
    private List<String> reasonCodes;

    private String comment;
}