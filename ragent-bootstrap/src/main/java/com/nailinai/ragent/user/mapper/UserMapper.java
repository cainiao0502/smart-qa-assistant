package com.nailinai.ragent.user.mapper;

import com.nailinai.ragent.user.entity.User;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface UserMapper {

    @org.apache.ibatis.annotations.Insert("""
            INSERT INTO t_user (username, password_hash, role)
            VALUES (#{username}, #{passwordHash}, #{role})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(User user);

    @Select("""
            SELECT id, username, password_hash AS passwordHash, role, enabled,
                   failed_login_attempts AS failedLoginAttempts, locked_until AS lockedUntil,
                   created_at AS createdAt, updated_at AS updatedAt
            FROM t_user
            WHERE username = #{username}
            """)
    User selectByUsername(String username);

    @Select("""
            SELECT id, username, password_hash AS passwordHash, role, enabled,
                   failed_login_attempts AS failedLoginAttempts, locked_until AS lockedUntil,
                   created_at AS createdAt, updated_at AS updatedAt
            FROM t_user
            WHERE id = #{id}
            """)
    User selectById(Long id);

    /** 管理端用户列表：按用户名模糊搜索，按 id 升序分页。query 为空表示不过滤。 */
    @Select("""
            <script>
            SELECT id, username, password_hash AS passwordHash, role, enabled,
                   failed_login_attempts AS failedLoginAttempts, locked_until AS lockedUntil,
                   created_at AS createdAt, updated_at AS updatedAt
            FROM t_user
            <where>
                <if test="query != null and query != ''">
                    LOWER(username) LIKE CONCAT('%', LOWER(#{query}), '%')
                </if>
            </where>
            ORDER BY id ASC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<User> selectPage(@Param("query") String query,
                          @Param("limit") int limit,
                          @Param("offset") int offset);

    @Select("""
            <script>
            SELECT COUNT(*) FROM t_user
            <where>
                <if test="query != null and query != ''">
                    LOWER(username) LIKE CONCAT('%', LOWER(#{query}), '%')
                </if>
            </where>
            </script>
            """)
    long countByQuery(@Param("query") String query);

    @org.apache.ibatis.annotations.Update("""
            UPDATE t_user
            SET role = #{role}, updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int updateRole(@Param("id") Long id, @Param("role") String role);

    @org.apache.ibatis.annotations.Update("""
            UPDATE t_user
            SET enabled = #{enabled}, updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int updateEnabled(@Param("id") Long id, @Param("enabled") boolean enabled);

    /** 解除登录失败锁定并清零计数。 */
    @org.apache.ibatis.annotations.Update("""
            UPDATE t_user
            SET failed_login_attempts = 0, locked_until = NULL, updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int unlock(@Param("id") Long id);

    /** 启用的管理员数量：用于阻止降级/停用最后一个管理员。 */
    @Select("""
            SELECT COUNT(*) FROM t_user
            WHERE LOWER(BTRIM(role)) = 'admin' AND enabled = TRUE
            """)
    long countEnabledAdmins();

    /** 在事务中按固定顺序锁定启用管理员，避免并发降级或停用导致管理员数量归零。 */
    @Select("""
            SELECT id FROM t_user
            WHERE LOWER(BTRIM(role)) = 'admin' AND COALESCE(enabled, TRUE) = TRUE
            ORDER BY id ASC
            FOR UPDATE
            """)
    List<Long> lockEnabledAdminIds();

    /**
     * 记录一次失败登录；达到阈值时在同一条 UPDATE 里写入锁定截止时间。
     * 原子更新避免并发爆破时计数丢失。
     */
    @org.apache.ibatis.annotations.Update("""
            UPDATE t_user
            SET failed_login_attempts = CASE
                    WHEN locked_until IS NOT NULL AND locked_until < CURRENT_TIMESTAMP THEN 1
                    ELSE COALESCE(failed_login_attempts, 0) + 1
                END,
                locked_until = CASE
                    WHEN locked_until IS NOT NULL AND locked_until < CURRENT_TIMESTAMP THEN NULL
                    WHEN locked_until IS NOT NULL THEN locked_until
                    WHEN COALESCE(failed_login_attempts, 0) + 1 >= #{maxAttempts} THEN #{lockedUntil}
                    ELSE locked_until
                END,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int recordLoginFailure(@org.apache.ibatis.annotations.Param("id") Long id,
                           @org.apache.ibatis.annotations.Param("maxAttempts") int maxAttempts,
                           @org.apache.ibatis.annotations.Param("lockedUntil") java.time.LocalDateTime lockedUntil);

    /** 登录成功后清零失败计数与锁定。 */
    @org.apache.ibatis.annotations.Update("""
            UPDATE t_user
            SET failed_login_attempts = 0, locked_until = NULL, updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int resetLoginFailures(@org.apache.ibatis.annotations.Param("id") Long id);

    @Select("""
            SELECT COUNT(*) FROM t_user
            """)
    long count();

    /** 全库只有一个用户时返回其 id；0 个或多个返回 null（调用方据此判断归属是否明确）。 */
    @Select("""
            SELECT CASE WHEN COUNT(*) = 1 THEN MAX(id) ELSE NULL END FROM t_user
            """)
    Long selectSoleUserId();

    /**
     * 事务级 advisory lock：多实例同时启动时串行化「检查空表 → 插入初始管理员」。
     * 锁随事务提交/回滚自动释放，不需要显式解锁。
     */
    @Select("""
            SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtext('ragent:bootstrap-admin'))) AS bootstrap_lock
            """)
    Integer acquireBootstrapLock();
}
