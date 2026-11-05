package com.nailinai.ragent.user.mapper;

import com.nailinai.ragent.user.entity.User;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface UserMapper {

    @org.apache.ibatis.annotations.Insert("""
            INSERT INTO t_user (username, password_hash, role)
            VALUES (#{username}, #{passwordHash}, #{role})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(User user);

    @Select("""
            SELECT id, username, password_hash AS passwordHash, role,
                   created_at AS createdAt, updated_at AS updatedAt
            FROM t_user
            WHERE username = #{username}
            """)
    User selectByUsername(String username);

    @Select("""
            SELECT id, username, password_hash AS passwordHash, role,
                   created_at AS createdAt, updated_at AS updatedAt
            FROM t_user
            WHERE id = #{id}
            """)
    User selectById(Long id);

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