package com.nailinai.ragent.mapper;

import com.nailinai.ragent.entity.KbRetrievalConfig;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface KbRetrievalConfigMapper {

    @Select("""
            SELECT kb_id AS kbId,
                   top_k AS topK,
                   score_threshold AS scoreThreshold,
                   query_rewrite_enabled AS queryRewriteEnabled,
                   vector_enabled AS vectorEnabled,
                   keyword_enabled AS keywordEnabled,
                   keyword_min_score AS keywordMinScore,
                   diversity_max_per_doc AS diversityMaxPerDoc,
                   rerank_enabled AS rerankEnabled,
                   candidate_multiplier AS candidateMultiplier,
                   cross_encoder_enabled AS crossEncoderEnabled,
                   cross_encoder_min_fused_score AS crossEncoderMinFusedScore,
                   context_expansion_enabled AS contextExpansionEnabled,
                   context_expansion_window AS contextExpansionWindow,
                   updated_by AS updatedBy,
                   created_at AS createdAt,
                   updated_at AS updatedAt
            FROM kb_retrieval_config
            WHERE kb_id = #{kbId}
            """)
    KbRetrievalConfig selectByKbId(@Param("kbId") Long kbId);

    @Insert("""
            INSERT INTO kb_retrieval_config (
                kb_id, top_k, score_threshold, query_rewrite_enabled, vector_enabled,
                keyword_enabled, keyword_min_score, diversity_max_per_doc, rerank_enabled,
                candidate_multiplier, cross_encoder_enabled, cross_encoder_min_fused_score,
                context_expansion_enabled, context_expansion_window, updated_by
            ) VALUES (
                #{kbId}, #{topK}, #{scoreThreshold}, #{queryRewriteEnabled}, #{vectorEnabled},
                #{keywordEnabled}, #{keywordMinScore}, #{diversityMaxPerDoc}, #{rerankEnabled},
                #{candidateMultiplier}, #{crossEncoderEnabled}, #{crossEncoderMinFusedScore},
                #{contextExpansionEnabled}, #{contextExpansionWindow}, #{updatedBy}
            )
            ON CONFLICT (kb_id) DO UPDATE SET
                top_k = EXCLUDED.top_k,
                score_threshold = EXCLUDED.score_threshold,
                query_rewrite_enabled = EXCLUDED.query_rewrite_enabled,
                vector_enabled = EXCLUDED.vector_enabled,
                keyword_enabled = EXCLUDED.keyword_enabled,
                keyword_min_score = EXCLUDED.keyword_min_score,
                diversity_max_per_doc = EXCLUDED.diversity_max_per_doc,
                rerank_enabled = EXCLUDED.rerank_enabled,
                candidate_multiplier = EXCLUDED.candidate_multiplier,
                cross_encoder_enabled = EXCLUDED.cross_encoder_enabled,
                cross_encoder_min_fused_score = EXCLUDED.cross_encoder_min_fused_score,
                context_expansion_enabled = EXCLUDED.context_expansion_enabled,
                context_expansion_window = EXCLUDED.context_expansion_window,
                updated_by = EXCLUDED.updated_by,
                updated_at = CURRENT_TIMESTAMP
            """)
    int upsert(KbRetrievalConfig config);

    @Delete("DELETE FROM kb_retrieval_config WHERE kb_id = #{kbId}")
    int deleteByKbId(@Param("kbId") Long kbId);
}