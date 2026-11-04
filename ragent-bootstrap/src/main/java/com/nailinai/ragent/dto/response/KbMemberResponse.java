package com.nailinai.ragent.dto.response;

import lombok.Builder;
import lombok.Data;

/** 知识库成员（owner 也会出现在列表里，role=OWNER）。 */
@Data
@Builder
public class KbMemberResponse {

    private Long userId;
    private String username;
    private String role;
    private boolean owner;
}