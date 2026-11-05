package com.nailinai.ragent.mapper;

import com.nailinai.ragent.entity.KnowledgeBase;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Delete;

import java.util.List;

@Mapper
public interface KnowledgeBaseMapper {

    @Insert("""
            INSERT INTO knowledge_base (name, description, owner_user_id)
            VALUES (#{name}, #{description}, #{ownerUserId})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(KnowledgeBase knowledgeBase);

    @Select("""
            SELECT id, name, description, owner_user_id AS ownerUserId,
                   created_at AS createdAt, updated_at AS updatedAt
            FROM knowledge_base
            WHERE owner_user_id = #{ownerUserId}
            ORDER BY id DESC
            """)
    List<KnowledgeBase> selectByOwner(Long ownerUserId);

    @Select("""
            SELECT id, name, description, owner_user_id AS ownerUserId,
                   created_at AS createdAt, updated_at AS updatedAt
            FROM knowledge_base
            WHERE id = #{id}
            """)
    KnowledgeBase selectById(Long id);

    @Select("""
            SELECT id, name, description, owner_user_id AS ownerUserId,
                   created_at AS createdAt, updated_at AS updatedAt
            FROM knowledge_base
            WHERE id = #{id} AND owner_user_id = #{ownerUserId}
            """)
    KnowledgeBase selectByIdAndOwner(Long id, Long ownerUserId);

    /** 可读列表：自己拥有的 + 被分享的（VIEWER/EDITOR 都可见）。 */
    @Select("""
            SELECT kb.id, kb.name, kb.description, kb.owner_user_id AS ownerUserId,
                   kb.created_at AS createdAt, kb.updated_at AS updatedAt
            FROM knowledge_base kb
            WHERE kb.owner_user_id = #{userId}
               OR EXISTS (
                   SELECT 1 FROM kb_member m
                   WHERE m.kb_id = kb.id AND m.user_id = #{userId}
               )
            ORDER BY kb.id DESC
            """)
    List<KnowledgeBase> selectAccessible(@Param("userId") Long userId);

    /** 单个可读知识库：owner 或被分享者；非成员返回 null（调用方按不存在处理）。 */
    @Select("""
            SELECT kb.id, kb.name, kb.description, kb.owner_user_id AS ownerUserId,
                   kb.created_at AS createdAt, kb.updated_at AS updatedAt
            FROM knowledge_base kb
            WHERE kb.id = #{id}
              AND (
                  kb.owner_user_id = #{userId}
                  OR EXISTS (
                      SELECT 1 FROM kb_member m
                      WHERE m.kb_id = kb.id AND m.user_id = #{userId}
                  )
              )
            """)
    KnowledgeBase selectByIdAndAccess(@Param("id") Long id, @Param("userId") Long userId);

    @Delete("""
            DELETE FROM knowledge_base
            WHERE id = #{id}
            """)
    int deleteById(Long id);

    /** 历史数据补领：把无主知识库归给指定用户。只影响 owner 为 NULL 的行。 */
    @org.apache.ibatis.annotations.Update("""
            UPDATE knowledge_base
            SET owner_user_id = #{userId}, updated_at = CURRENT_TIMESTAMP
            WHERE owner_user_id IS NULL
            """)
    int claimOwnerless(@Param("userId") Long userId);
}
