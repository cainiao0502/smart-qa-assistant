package com.nailinai.ragent.mapper;

import com.nailinai.ragent.entity.ModelCandidate;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface ModelCandidateMapper {

    String COLUMNS = """
            id,
            role,
            provider,
            base_url AS baseUrl,
            api_key_cipher AS apiKeyCipher,
            api_key_mask AS apiKeyMask,
            model,
            protocol,
            capability,
            dimension,
            priority,
            enabled,
            created_by AS createdBy,
            created_at AS createdAt,
            updated_at AS updatedAt
            """;

    @Select("SELECT " + COLUMNS + " FROM model_candidate ORDER BY role, priority, id")
    List<ModelCandidate> selectAll();

    @Select("SELECT " + COLUMNS + " FROM model_candidate WHERE enabled = TRUE ORDER BY role, priority, id")
    List<ModelCandidate> selectEnabled();

    @Select("SELECT " + COLUMNS + " FROM model_candidate WHERE id = #{id}")
    ModelCandidate selectById(@Param("id") Long id);

    @Insert("""
            INSERT INTO model_candidate
                (role, provider, base_url, api_key_mask, model, protocol, capability, dimension, priority, enabled, created_by)
            VALUES
                (#{role}, #{provider}, #{baseUrl}, #{apiKeyMask}, #{model}, #{protocol}, #{capability}, #{dimension}, #{priority}, #{enabled}, #{createdBy})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(ModelCandidate candidate);

    @Update("""
            UPDATE model_candidate
            SET role = #{role},
                provider = #{provider},
                base_url = #{baseUrl},
                model = #{model},
                protocol = #{protocol},
                capability = #{capability},
                dimension = #{dimension},
                priority = #{priority},
                enabled = #{enabled},
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int update(ModelCandidate candidate);

    @Update("""
            UPDATE model_candidate
            SET api_key_cipher = #{apiKeyCipher},
                api_key_mask = #{apiKeyMask},
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int updateApiKey(@Param("id") Long id,
                     @Param("apiKeyCipher") String apiKeyCipher,
                     @Param("apiKeyMask") String apiKeyMask);

    @Delete("DELETE FROM model_candidate WHERE id = #{id}")
    int deleteById(@Param("id") Long id);
}