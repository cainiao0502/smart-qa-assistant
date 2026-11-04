package com.nailinai.ragent.infra.embedding;

import java.util.List;

public interface EmbeddingClient {

    String name();

    /** 实际 embedding 模型名（可观测性埋点用）。 */
    default String model() {
        return "";
    }

    List<Float> embed(String text);

    List<List<Float>> embedBatch(List<String> texts);
}