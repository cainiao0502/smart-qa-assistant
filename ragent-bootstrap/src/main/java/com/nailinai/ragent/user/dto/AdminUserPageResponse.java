package com.nailinai.ragent.user.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AdminUserPageResponse {

    private List<AdminUserResponse> items;
    private long total;
    private int limit;
    private int offset;
}
