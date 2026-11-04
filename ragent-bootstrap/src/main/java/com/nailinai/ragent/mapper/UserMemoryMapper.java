package com.nailinai.ragent.mapper;

import com.nailinai.ragent.entity.UserMemory;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface UserMemoryMapper {

    @Insert("""
            INSERT INTO user_memory (user_id, memory_type, content, confidence, source_run_id)
            VALUES (#{userId}, #{memoryType}, #{content}, #{confidence}, #{sourceRunId})
            """)
    int insert(UserMemory memory);

    @Select("""
            SELECT id, user_id AS userId, memory_type AS memoryType, content,
                   confidence, source_run_id AS sourceRunId,
                   last_used_at AS lastUsedAt, expires_at AS expiresAt,
                   created_at AS createdAt
            FROM user_memory
            WHERE user_id = #{userId}
              AND (expires_at IS NULL OR expires_at > CURRENT_TIMESTAMP)
            ORDER BY created_at DESC
            LIMIT #{limit}
            """)
    List<UserMemory> selectRecent(@Param("userId") Long userId, @Param("limit") int limit);

    @Delete("""
            DELETE FROM user_memory
            WHERE id = #{id} AND user_id = #{userId}
            """)
    int delete(@Param("id") Long id, @Param("userId") Long userId);
}