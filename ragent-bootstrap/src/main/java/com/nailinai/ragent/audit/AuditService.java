package com.nailinai.ragent.audit;

import com.nailinai.ragent.entity.AuditLog;
import com.nailinai.ragent.framework.util.JsonUtils;
import com.nailinai.ragent.infra.observability.GenAiTelemetry;
import com.nailinai.ragent.mapper.AuditLogMapper;
import com.nailinai.ragent.user.context.UserIdHolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;

/**
 * 审计日志服务：记录工具调用、审批、管理动作。
 *
 * <p>只落参数摘要 hash 与脱敏 detail，不落完整参数/密钥/全文；审计写失败只告警，
 * 不影响主链路（审计是旁路，不是业务前置条件）。</p>
 */
@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    private final AuditLogMapper auditLogMapper;
    private final ObjectProvider<GenAiTelemetry> telemetryProvider;

    public AuditService(AuditLogMapper auditLogMapper,
                        ObjectProvider<GenAiTelemetry> telemetryProvider) {
        this.auditLogMapper = auditLogMapper;
        this.telemetryProvider = telemetryProvider;
    }

    public void record(String action,
                       String resourceType,
                       String resourceId,
                       String resultStatus,
                       Map<String, Object> detail) {
        try {
            String detailJson = detail == null ? "{}" : JsonUtils.toJson(detail);
            AuditLog entry = new AuditLog();
            entry.setActorUserId(UserIdHolder.get());
            entry.setAction(action);
            entry.setResourceType(resourceType);
            entry.setResourceId(resourceId);
            entry.setArgsHash(sha256(detailJson));
            entry.setResultStatus(resultStatus);
            entry.setTraceId(currentTraceId());
            entry.setDetailJson(detailJson);
            auditLogMapper.insert(entry);
        } catch (Exception ex) {
            log.warn("Audit record failed for action={}, resource={}: {}", action, resourceId, ex.getMessage());
        }
    }

    public List<AuditLog> recent(int limit, int offset) {
        return auditLogMapper.selectRecent(
                Math.max(1, Math.min(limit, 200)),
                Math.max(0, offset));
    }

    private String currentTraceId() {
        GenAiTelemetry telemetry = telemetryProvider.getIfAvailable();
        return telemetry == null ? null : telemetry.currentTraceId();
    }

    private String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                builder.append(String.format("%02x", b));
            }
            return builder.toString();
        } catch (Exception ex) {
            return null;
        }
    }
}