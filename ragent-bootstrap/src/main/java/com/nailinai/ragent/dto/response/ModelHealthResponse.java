package com.nailinai.ragent.dto.response;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class ModelHealthResponse {

    /** db / env */
    private String source;
    private List<Item> items;

    @Data
    @Builder
    public static class Item {
        private Long id;
        private String role;
        private String provider;
        private String model;
        private String protocol;
        private String capability;
        private Integer dimension;
        private Boolean enabled;
        private String circuitState;
    }
}