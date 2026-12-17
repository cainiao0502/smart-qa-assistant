package com.nailinai.ragent.mapper;

import com.nailinai.ragent.entity.ApiKey;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface ApiKeyMapper {

    @Insert("""
            INSERT INTO api_key (user_id, name, key_prefix, key_hash, scopes, expires_at, created_at)
            VALUES (#{userId}, #{name}, #{keyPrefix}, #{keyHash}, #{scopes}, #{expiresAt}, #{createdAt})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(ApiKey apiKey);

    @Select("""
            SELECT k.id,
                   k.user_id AS userId,
                   k.name,
                   k.key_prefix AS keyPrefix,
                   k.key_hash AS keyHash,
                   k.scopes,
                   k.last_used_at AS lastUsedAt,
                   k.expires_at AS expiresAt,
                   k.revoked_at AS revokedAt,
                   k.created_at AS createdAt
            FROM api_key k
            JOIN t_user u ON u.id = k.user_id
            WHERE k.key_hash = #{keyHash}
              AND COALESCE(u.enabled, TRUE) = TRUE
            """)
    ApiKey selectByHash(@Param("keyHash") String keyHash);

    @Select("""
            SELECT id,
                   user_id AS userId,
                   name,
                   key_prefix AS keyPrefix,
                   key_hash AS keyHash,
                   scopes,
                   last_used_at AS lastUsedAt,
                   expires_at AS expiresAt,
                   revoked_at AS revokedAt,
                   created_at AS createdAt
            FROM api_key
            WHERE user_id = #{userId}
            ORDER BY created_at DESC, id DESC
            """)
    List<ApiKey> selectByUser(@Param("userId") Long userId);

    @Update("""
            UPDATE api_key
            SET revoked_at = CURRENT_TIMESTAMP
            WHERE id = #{id} AND user_id = #{userId} AND revoked_at IS NULL
            """)
    int revoke(@Param("id") Long id, @Param("userId") Long userId);

    /** 停用账号时吊销该用户名下全部未撤销的 Key，避免停用后仍可程序化接入。 */
    @Update("""
            UPDATE api_key
            SET revoked_at = CURRENT_TIMESTAMP
            WHERE user_id = #{userId} AND revoked_at IS NULL
            """)
    int revokeAllByUser(@Param("userId") Long userId);

    @Update("""
            UPDATE api_key
            SET last_used_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int touchLastUsed(@Param("id") Long id);
}
