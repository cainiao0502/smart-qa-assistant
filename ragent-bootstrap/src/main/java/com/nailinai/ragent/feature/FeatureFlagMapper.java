package com.nailinai.ragent.feature;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface FeatureFlagMapper {

    @Select("""
            SELECT agent_enabled AS agentEnabled,
                   skills_enabled AS skillsEnabled,
                   mcp_enabled AS mcpEnabled
            FROM platform_feature_flags
            WHERE id = 1
            """)
    FeatureFlagState select();

    @Insert("""
            INSERT INTO platform_feature_flags (id, agent_enabled, skills_enabled, mcp_enabled, updated_by, updated_at)
            VALUES (1, #{agentEnabled}, #{skillsEnabled}, #{mcpEnabled}, #{updatedBy}, CURRENT_TIMESTAMP)
            ON CONFLICT (id) DO UPDATE SET
                agent_enabled = EXCLUDED.agent_enabled,
                skills_enabled = EXCLUDED.skills_enabled,
                mcp_enabled = EXCLUDED.mcp_enabled,
                updated_by = EXCLUDED.updated_by,
                updated_at = CURRENT_TIMESTAMP
            """)
    int update(@Param("agentEnabled") boolean agentEnabled,
               @Param("skillsEnabled") boolean skillsEnabled,
               @Param("mcpEnabled") boolean mcpEnabled,
               @Param("updatedBy") Long updatedBy);
}
