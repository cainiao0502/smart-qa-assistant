package com.nailinai.ragent.mapper;

import com.nailinai.ragent.entity.AuditLog;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface AuditLogMapper {

    @Insert("""
            INSERT INTO audit_log (actor_user_id, action, resource_type, resource_id,
                                   args_hash, result_status, trace_id, detail)
            VALUES (#{actorUserId}, #{action}, #{resourceType}, #{resourceId},
                    #{argsHash}, #{resultStatus}, #{traceId}, CAST(#{detailJson} AS jsonb))
            """)
    int insert(AuditLog log);

    @Select("""
            SELECT id, actor_user_id AS actorUserId, action,
                   resource_type AS resourceType, resource_id AS resourceId,
                   args_hash AS argsHash, result_status AS resultStatus,
                   trace_id AS traceId, detail::text AS detailJson,
                   created_at AS createdAt
            FROM audit_log
            ORDER BY id DESC
            LIMIT #{limit} OFFSET #{offset}
            """)
    List<AuditLog> selectRecent(@Param("limit") int limit, @Param("offset") int offset);
}