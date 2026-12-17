package com.nailinai.ragent.mapper;

import com.nailinai.ragent.entity.DocumentChunk;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface DocumentChunkMapper {

    @Insert("""
            <script>
            INSERT INTO document_chunk (kb_id, doc_id, chunk_index, chunk_text, chunk_tokens,
                                         context_header, metadata, token_estimate, paragraph_index, embedding)
            VALUES
            <foreach collection="chunks" item="chunk" separator=",">
                (#{chunk.kbId}, #{chunk.docId}, #{chunk.chunkIndex}, #{chunk.chunkText}, #{chunk.chunkTokens},
                 #{chunk.contextHeader}, CAST(#{chunk.metadataJson} AS jsonb),
                 #{chunk.tokenEstimate}, #{chunk.paragraphIndex}, CAST(#{chunk.embeddingLiteral} AS vector))
            </foreach>
            </script>
            """)
    int batchInsert(@Param("chunks") List<DocumentChunk> chunks);

    @Delete("DELETE FROM document_chunk WHERE doc_id = #{docId}")
    int deleteByDocId(@Param("docId") Long docId);

    @Select("""
            SELECT id, kb_id AS kbId, doc_id AS docId, chunk_index AS chunkIndex,
                   chunk_text AS chunkText, context_header AS contextHeader, metadata::text AS metadataJson,
                   token_estimate AS tokenEstimate,
                   paragraph_index AS paragraphIndex, created_at AS createdAt
            FROM document_chunk
            WHERE doc_id = #{docId}
            ORDER BY chunk_index ASC
            """)
    List<DocumentChunk> selectByDocId(@Param("docId") Long docId);

    @Select("""
            <script>
            SELECT id, kb_id AS kbId, doc_id AS docId, chunk_index AS chunkIndex,
                   chunk_text AS chunkText, context_header AS contextHeader, metadata::text AS metadataJson,
                   token_estimate AS tokenEstimate,
                   paragraph_index AS paragraphIndex, created_at AS createdAt
            FROM document_chunk
            WHERE kb_id = #{kbId}
              AND doc_id = #{docId}
              AND chunk_index IN
              <foreach collection="chunkIndexes" item="index" open="(" separator="," close=")">#{index}</foreach>
            </script>
            """)
    List<DocumentChunk> selectByDocIdAndChunkIndexes(@Param("kbId") Long kbId,
                                                     @Param("docId") Long docId,
                                                     @Param("chunkIndexes") List<Integer> chunkIndexes);

    /**
     * 父子/同章节上下文检索：按 section 取最邻近 anchorIndex 的同章节子切片。
     */
    @Select("""
            SELECT id, kb_id AS kbId, doc_id AS docId, chunk_index AS chunkIndex,
                   chunk_text AS chunkText, context_header AS contextHeader, metadata::text AS metadataJson,
                   token_estimate AS tokenEstimate,
                   paragraph_index AS paragraphIndex, created_at AS createdAt
            FROM document_chunk
            WHERE kb_id = #{kbId}
              AND doc_id = #{docId}
              AND metadata->>'section' = #{section}
            ORDER BY ABS(chunk_index - #{anchorIndex}) ASC, chunk_index ASC
            LIMIT #{limit}
            """)
    List<DocumentChunk> selectByDocIdAndSection(@Param("kbId") Long kbId,
                                                @Param("docId") Long docId,
                                                @Param("section") String section,
                                                @Param("anchorIndex") int anchorIndex,
                                                @Param("limit") int limit);

    @Select("""
            <script>
            SELECT
                dc.id,
                dc.kb_id AS kbId,
                dc.doc_id AS docId,
                d.name AS documentName,
                d.file_type AS fileType,
                dc.chunk_index AS chunkIndex,
                dc.chunk_text AS chunkText,
                dc.context_header AS contextHeader,
                dc.metadata::text AS metadataJson,
                dc.token_estimate AS tokenEstimate,
                dc.paragraph_index AS paragraphIndex,
                1 - (dc.embedding &lt;=&gt; CAST(#{embeddingLiteral} AS vector)) AS score,
                dc.embedding &lt;=&gt; CAST(#{embeddingLiteral} AS vector) AS distance,
                dc.created_at AS createdAt
            FROM document_chunk dc
            INNER JOIN document d ON d.id = dc.doc_id
            WHERE dc.kb_id = #{kbId}
              AND dc.embedding IS NOT NULL
            <!-- 访问过滤恒生效（fail-closed）：ownerUserId 由 SearchRequest.of 保证非空。
                 普通用户仅在管理员打开 user_retrievable 后可检索，否则仅 owner/member 可检索。 -->
            AND EXISTS (
                SELECT 1 FROM knowledge_base kb
                WHERE kb.id = dc.kb_id
                  AND (
                      kb.owner_user_id = #{ownerUserId}
                      OR kb.user_retrievable = TRUE
                      OR EXISTS (
                          SELECT 1 FROM kb_member m
                          WHERE m.kb_id = kb.id AND m.user_id = #{ownerUserId}
                      )
                      OR EXISTS (
                          SELECT 1 FROM t_user u
                          WHERE u.id = #{ownerUserId}
                            AND LOWER(BTRIM(u.role)) = 'admin'
                            AND COALESCE(u.enabled, TRUE) = TRUE
                      )
                  )
            )
            <if test="documentIds != null and documentIds.size() > 0">
                AND dc.doc_id IN
                <foreach collection="documentIds" item="docId" open="(" separator="," close=")">
                    #{docId}
                </foreach>
            </if>
            <if test="fileTypes != null and fileTypes.size() > 0">
                AND LOWER(d.file_type) IN
                <foreach collection="fileTypes" item="fileType" open="(" separator="," close=")">
                    LOWER(#{fileType})
                </foreach>
            </if>
            <if test="documentNameKeyword != null and documentNameKeyword != ''">
                AND LOWER(d.name) LIKE CONCAT('%', LOWER(#{documentNameKeyword}), '%')
            </if>
            ORDER BY dc.embedding &lt;=&gt; CAST(#{embeddingLiteral} AS vector)
            LIMIT #{topK}
            </script>
            """)
    List<DocumentChunk> selectTopKByKbId(@Param("kbId") Long kbId,
                                         @Param("embeddingLiteral") String embeddingLiteral,
                                         @Param("documentIds") List<Long> documentIds,
                                         @Param("fileTypes") List<String> fileTypes,
                                         @Param("documentNameKeyword") String documentNameKeyword,
                                         @Param("topK") Integer topK,
                                         @Param("ownerUserId") Long ownerUserId);

    @Select("""
            <script>
            SELECT
                dc.id,
                dc.kb_id AS kbId,
                dc.doc_id AS docId,
                d.name AS documentName,
                d.file_type AS fileType,
                dc.chunk_index AS chunkIndex,
                dc.chunk_text AS chunkText,
                dc.context_header AS contextHeader,
                dc.metadata::text AS metadataJson,
                dc.token_estimate AS tokenEstimate,
                dc.paragraph_index AS paragraphIndex,
                ts_rank_cd(dc.tsv, to_tsquery('simple', #{tsQuery})) AS score,
                dc.created_at AS createdAt
            FROM document_chunk dc
            INNER JOIN document d ON d.id = dc.doc_id
            WHERE dc.kb_id = #{kbId}
              AND dc.tsv @@ to_tsquery('simple', #{tsQuery})
            <!-- 访问过滤恒生效，同 selectTopKByKbId -->
            AND EXISTS (
                SELECT 1 FROM knowledge_base kb
                WHERE kb.id = dc.kb_id
                  AND (
                      kb.owner_user_id = #{ownerUserId}
                      OR kb.user_retrievable = TRUE
                      OR EXISTS (
                          SELECT 1 FROM kb_member m
                          WHERE m.kb_id = kb.id AND m.user_id = #{ownerUserId}
                      )
                      OR EXISTS (
                          SELECT 1 FROM t_user u
                          WHERE u.id = #{ownerUserId}
                            AND LOWER(BTRIM(u.role)) = 'admin'
                            AND COALESCE(u.enabled, TRUE) = TRUE
                      )
                  )
            )
            <if test="documentIds != null and documentIds.size() &gt; 0">
                AND dc.doc_id IN
                <foreach collection="documentIds" item="docId" open="(" separator="," close=")">
                    #{docId}
                </foreach>
            </if>
            <if test="fileTypes != null and fileTypes.size() &gt; 0">
                AND LOWER(d.file_type) IN
                <foreach collection="fileTypes" item="fileType" open="(" separator="," close=")">
                    LOWER(#{fileType})
                </foreach>
            </if>
            <if test="documentNameKeyword != null and documentNameKeyword != ''">
                AND LOWER(d.name) LIKE CONCAT('%', LOWER(#{documentNameKeyword}), '%')
            </if>
            ORDER BY score DESC
            LIMIT #{topK}
            </script>
            """)
    List<DocumentChunk> selectTopKByKeyword(@Param("kbId") Long kbId,
                                            @Param("tsQuery") String tsQuery,
                                            @Param("documentIds") List<Long> documentIds,
                                            @Param("fileTypes") List<String> fileTypes,
                                            @Param("documentNameKeyword") String documentNameKeyword,
                                            @Param("topK") Integer topK,
                                            @Param("ownerUserId") Long ownerUserId);

    /** 多知识库联合向量检索（IN 条件 + 与单库一致的 fail-closed 权限校验）。 */
    @Select("""
            <script>
            SELECT
                dc.id,
                dc.kb_id AS kbId,
                dc.doc_id AS docId,
                d.name AS documentName,
                d.file_type AS fileType,
                dc.chunk_index AS chunkIndex,
                dc.chunk_text AS chunkText,
                dc.context_header AS contextHeader,
                dc.metadata::text AS metadataJson,
                dc.token_estimate AS tokenEstimate,
                dc.paragraph_index AS paragraphIndex,
                1 - (dc.embedding &lt;=&gt; CAST(#{embeddingLiteral} AS vector)) AS score,
                dc.embedding &lt;=&gt; CAST(#{embeddingLiteral} AS vector) AS distance,
                dc.created_at AS createdAt
            FROM document_chunk dc
            INNER JOIN document d ON d.id = dc.doc_id
            WHERE dc.kb_id IN
            <foreach collection="kbIds" item="kbId" open="(" separator="," close=")">
                #{kbId}
            </foreach>
            AND dc.embedding IS NOT NULL
            AND EXISTS (
                SELECT 1 FROM knowledge_base kb
                WHERE kb.id = dc.kb_id
                  AND (
                      kb.owner_user_id = #{ownerUserId}
                      OR kb.user_retrievable = TRUE
                      OR EXISTS (
                          SELECT 1 FROM kb_member m
                          WHERE m.kb_id = kb.id AND m.user_id = #{ownerUserId}
                      )
                      OR EXISTS (
                          SELECT 1 FROM t_user u
                          WHERE u.id = #{ownerUserId}
                            AND LOWER(BTRIM(u.role)) = 'admin'
                            AND COALESCE(u.enabled, TRUE) = TRUE
                      )
                  )
            )
            <if test="documentIds != null and documentIds.size() > 0">
                AND dc.doc_id IN
                <foreach collection="documentIds" item="docId" open="(" separator="," close=")">
                    #{docId}
                </foreach>
            </if>
            <if test="fileTypes != null and fileTypes.size() > 0">
                AND LOWER(d.file_type) IN
                <foreach collection="fileTypes" item="fileType" open="(" separator="," close=")">
                    LOWER(#{fileType})
                </foreach>
            </if>
            <if test="documentNameKeyword != null and documentNameKeyword != ''">
                AND LOWER(d.name) LIKE CONCAT('%', LOWER(#{documentNameKeyword}), '%')
            </if>
            ORDER BY dc.embedding &lt;=&gt; CAST(#{embeddingLiteral} AS vector)
            LIMIT #{topK}
            </script>
            """)
    List<DocumentChunk> selectTopKByKbIds(@Param("kbIds") List<Long> kbIds,
                                          @Param("embeddingLiteral") String embeddingLiteral,
                                          @Param("documentIds") List<Long> documentIds,
                                          @Param("fileTypes") List<String> fileTypes,
                                          @Param("documentNameKeyword") String documentNameKeyword,
                                          @Param("topK") Integer topK,
                                          @Param("ownerUserId") Long ownerUserId);

    /** 多知识库联合关键词检索（IN 条件 + 与单库一致的 fail-closed 权限校验）。 */
    @Select("""
            <script>
            SELECT
                dc.id,
                dc.kb_id AS kbId,
                dc.doc_id AS docId,
                d.name AS documentName,
                d.file_type AS fileType,
                dc.chunk_index AS chunkIndex,
                dc.chunk_text AS chunkText,
                dc.context_header AS contextHeader,
                dc.metadata::text AS metadataJson,
                dc.token_estimate AS tokenEstimate,
                dc.paragraph_index AS paragraphIndex,
                ts_rank_cd(dc.tsv, to_tsquery('simple', #{tsQuery})) AS score,
                dc.created_at AS createdAt
            FROM document_chunk dc
            INNER JOIN document d ON d.id = dc.doc_id
            WHERE dc.kb_id IN
            <foreach collection="kbIds" item="kbId" open="(" separator="," close=")">
                #{kbId}
            </foreach>
              AND dc.tsv @@ to_tsquery('simple', #{tsQuery})
            AND EXISTS (
                SELECT 1 FROM knowledge_base kb
                WHERE kb.id = dc.kb_id
                  AND (
                      kb.owner_user_id = #{ownerUserId}
                      OR kb.user_retrievable = TRUE
                      OR EXISTS (
                          SELECT 1 FROM kb_member m
                          WHERE m.kb_id = kb.id AND m.user_id = #{ownerUserId}
                      )
                      OR EXISTS (
                          SELECT 1 FROM t_user u
                          WHERE u.id = #{ownerUserId}
                            AND LOWER(BTRIM(u.role)) = 'admin'
                            AND COALESCE(u.enabled, TRUE) = TRUE
                      )
                  )
            )
            <if test="documentIds != null and documentIds.size() &gt; 0">
                AND dc.doc_id IN
                <foreach collection="documentIds" item="docId" open="(" separator="," close=")">
                    #{docId}
                </foreach>
            </if>
            <if test="fileTypes != null and fileTypes.size() &gt; 0">
                AND LOWER(d.file_type) IN
                <foreach collection="fileTypes" item="fileType" open="(" separator="," close=")">
                    LOWER(#{fileType})
                </foreach>
            </if>
            <if test="documentNameKeyword != null and documentNameKeyword != ''">
                AND LOWER(d.name) LIKE CONCAT('%', LOWER(#{documentNameKeyword}), '%')
            </if>
            ORDER BY score DESC
            LIMIT #{topK}
            </script>
            """)
    List<DocumentChunk> selectTopKByKeywordInKbs(@Param("kbIds") List<Long> kbIds,
                                                 @Param("tsQuery") String tsQuery,
                                                 @Param("documentIds") List<Long> documentIds,
                                                 @Param("fileTypes") List<String> fileTypes,
                                                 @Param("documentNameKeyword") String documentNameKeyword,
                                                 @Param("topK") Integer topK,
                                                 @Param("ownerUserId") Long ownerUserId);
}
