package com.nailinai.ragent.dto.request;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 把知识库分享给另一个用户（仅 owner 可操作）。userId / username 二选一。 */
@Data
public class ShareKnowledgeBaseRequest {

    private Long userId;

    @Size(max = 64, message = "username must be at most 64 characters")
    private String username;

    /** VIEWER（默认，只读）/ EDITOR（可上传、删除文档、重建索引） */
    @Pattern(regexp = "(?i)VIEWER|EDITOR", message = "role must be VIEWER or EDITOR")
    private String role = "VIEWER";
}