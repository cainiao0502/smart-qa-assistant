package com.nailinai.ragent.dto.request;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 管理员开关：该知识库是否允许普通用户检索。 */
@Data
public class UpdateKnowledgeBaseVisibilityRequest {

    @NotNull(message = "userRetrievable is required")
    private Boolean userRetrievable;
}
