package com.nailinai.ragent.mapper;

import com.nailinai.ragent.entity.KnowledgeBase;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface KnowledgeBaseMapper {

    String COLUMNS = """
            id, name, description, owner_user_id AS ownerUserId,
            user_retrievable AS userRetrievable,
            created_at AS createdAt, updated_at AS updatedAt
            """;

    @Insert("""
            INSERT INTO knowledge_base (name, description, owner_user_id, user_retrievable)
            VALUES (#{name}, #{description}, #{ownerUserId}, COALESCE(#{userRetrievable}, FALSE))
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(KnowledgeBase knowledgeBase);

    @Select("SELECT " + COLUMNS + " FROM knowledge_base WHERE owner_user_id = #{ownerUserId} ORDER BY id DESC")
    List<KnowledgeBase> selectByOwner(Long ownerUserId);

    @Select("SELECT " + COLUMNS + " FROM knowledge_base WHERE id = #{id}")
    KnowledgeBase selectById(Long id);

    @Select("SELECT " + COLUMNS + " FROM knowledge_base WHERE id = #{id} AND owner_user_id = #{ownerUserId}")
    KnowledgeBase selectByIdAndOwner(Long id, Long ownerUserId);

    /** 管理员视角：全部知识库（可见性开关的配置入口）。 */
    @Select("SELECT kb.id, kb.name, kb.description, kb.owner_user_id AS ownerUserId,\n" +
            "       kb.user_retrievable AS userRetrievable,\n" +
            "       kb.created_at AS createdAt, kb.updated_at AS updatedAt\n" +
            "FROM knowledge_base kb\n" +
            "ORDER BY kb.id DESC")
    List<KnowledgeBase> selectAll();

    /**
     * 普通用户可读列表：自己拥有的 + 被分享的 + 管理员标记为「普通用户可检索」的。
     * 管理员应走 {@link #selectAll()}，不经过本查询。
     */
    @Select("""
            SELECT kb.id, kb.name, kb.description, kb.owner_user_id AS ownerUserId,
                   kb.user_retrievable AS userRetrievable,
                   kb.created_at AS createdAt, kb.updated_at AS updatedAt
            FROM knowledge_base kb
            WHERE kb.owner_user_id = #{userId}
               OR kb.user_retrievable = TRUE
               OR EXISTS (
                   SELECT 1 FROM kb_member m
                   WHERE m.kb_id = kb.id AND m.user_id = #{userId}
               )
            ORDER BY kb.id DESC
            """)
    List<KnowledgeBase> selectAccessible(@Param("userId") Long userId);

    /** 单个普通用户可读知识库：owner / 成员 / 公开可检索；否则返回 null。 */
    @Select("""
            SELECT kb.id, kb.name, kb.description, kb.owner_user_id AS ownerUserId,
                   kb.user_retrievable AS userRetrievable,
                   kb.created_at AS createdAt, kb.updated_at AS updatedAt
            FROM knowledge_base kb
            WHERE kb.id = #{id}
              AND (
                  kb.owner_user_id = #{userId}
                  OR kb.user_retrievable = TRUE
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

    /** 管理员开关：普通用户是否可检索。 */
    @Update("""
            UPDATE knowledge_base
            SET user_retrievable = #{userRetrievable},
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int updateUserRetrievable(@Param("id") Long id, @Param("userRetrievable") boolean userRetrievable);

    /** 历史数据补领：把无主知识库归给指定用户。只影响 owner 为 NULL 的行。 */
    @Update("""
            UPDATE knowledge_base
            SET owner_user_id = #{userId}, updated_at = CURRENT_TIMESTAMP
            WHERE owner_user_id IS NULL
            """)
    int claimOwnerless(@Param("userId") Long userId);
}
