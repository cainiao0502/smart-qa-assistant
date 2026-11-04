package com.nailinai.ragent.mapper;

import com.nailinai.ragent.entity.PromptTemplate;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * Prompt 模板持久层。全部注解 SQL，与仓库既有 Mapper 风格一致。
 */
@Mapper
public interface PromptTemplateMapper {

    String COLUMNS = """
            id,
            template_key AS templateKey,
            version,
            content,
            checksum,
            status,
            note,
            created_by AS createdBy,
            created_at AS createdAt,
            updated_at AS updatedAt,
            activated_at AS activatedAt
            """;

    @Select("SELECT " + COLUMNS + " FROM prompt_template WHERE template_key = #{key} AND status = 'ACTIVE'")
    PromptTemplate selectActiveByKey(@Param("key") String key);

    @Select("SELECT " + COLUMNS + " FROM prompt_template WHERE status = 'ACTIVE' ORDER BY template_key")
    List<PromptTemplate> selectActiveAll();

    @Select("SELECT " + COLUMNS + " FROM prompt_template WHERE template_key = #{key} ORDER BY version DESC")
    List<PromptTemplate> selectVersionsByKey(@Param("key") String key);

    @Select("SELECT " + COLUMNS + " FROM prompt_template WHERE template_key = #{key} AND version = #{version}")
    PromptTemplate selectByKeyAndVersion(@Param("key") String key, @Param("version") int version);

    @Select("SELECT COALESCE(MAX(version), 0) + 1 FROM prompt_template WHERE template_key = #{key}")
    int nextVersion(@Param("key") String key);

    @Update("""
            UPDATE prompt_template
            SET status = 'ARCHIVED', updated_at = CURRENT_TIMESTAMP
            WHERE template_key = #{key} AND status = 'ACTIVE'
            """)
    int archiveActive(@Param("key") String key);

    @Insert("""
            INSERT INTO prompt_template
                (template_key, version, content, checksum, status, note, created_by, activated_at)
            VALUES
                (#{templateKey}, #{version}, #{content}, #{checksum}, 'ACTIVE', #{note}, #{createdBy}, CURRENT_TIMESTAMP)
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(PromptTemplate template);

    @Update("""
            UPDATE prompt_template
            SET status = 'ACTIVE', activated_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int activate(@Param("id") Long id);
}