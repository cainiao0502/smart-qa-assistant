package com.nailinai.ragent.mapper;

import com.nailinai.ragent.entity.KbMember;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface KbMemberMapper {

    /** 同一用户重复分享按 upsert 处理（改角色而非报错）。 */
    @Insert("""
            INSERT INTO kb_member (kb_id, user_id, role)
            VALUES (#{kbId}, #{userId}, #{role})
            ON CONFLICT (kb_id, user_id)
            DO UPDATE SET role = EXCLUDED.role, updated_at = CURRENT_TIMESTAMP
            """)
    int upsert(KbMember member);

    @Delete("""
            DELETE FROM kb_member
            WHERE kb_id = #{kbId} AND user_id = #{userId}
            """)
    int delete(@Param("kbId") Long kbId, @Param("userId") Long userId);

    @Select("""
            SELECT kb_id AS kbId, user_id AS userId, role,
                   created_at AS createdAt, updated_at AS updatedAt
            FROM kb_member
            WHERE kb_id = #{kbId}
            ORDER BY created_at ASC
            """)
    List<KbMember> selectByKbId(@Param("kbId") Long kbId);

    @Delete("""
            DELETE FROM kb_member
            WHERE kb_id = #{kbId}
            """)
    int deleteByKbId(@Param("kbId") Long kbId);

    @Select("""
            SELECT role
            FROM kb_member
            WHERE kb_id = #{kbId} AND user_id = #{userId}
            """)
    String selectRole(@Param("kbId") Long kbId, @Param("userId") Long userId);

    @Update("""
            UPDATE kb_member
            SET role = #{role}, updated_at = CURRENT_TIMESTAMP
            WHERE kb_id = #{kbId} AND user_id = #{userId}
            """)
    int updateRole(@Param("kbId") Long kbId,
                   @Param("userId") Long userId,
                   @Param("role") String role);
}