package com.nailinai.ragent.dto.request;

import lombok.Data;

import java.util.Map;

@Data
public class PromptPreviewRequest {

    /** 为空时预览当前生效模板。 */
    private String content;

    /** 占位符名称 → 示例值；缺失的变量会在响应中列出。 */
    private Map<String, String> variables;
}