package com.nailinai.ragent.mcp;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nailinai.ragent.config.ConfigSecretCipher;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.config.McpProperties;
import com.nailinai.ragent.dto.request.McpServerUpsertRequest;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

@Component
public class McpServerRegistry {

    private static final Logger log = LoggerFactory.getLogger(McpServerRegistry.class);

    private static final TypeReference<LinkedHashMap<String, McpProperties.ServerProperties>> STORE_TYPE = new TypeReference<>() {
    };
    private static final Pattern SERVER_ID_PATTERN = Pattern.compile("^[a-zA-Z0-9._-]+$");
    private static final String CIPHER_PREFIX = "v1:";

    private final McpProperties properties;
    private final ObjectMapper objectMapper;
    private final Path customConfigPath;
    private final ConfigSecretCipher secretCipher;
    private final Map<String, McpProperties.ServerProperties> customServers = new ConcurrentHashMap<>();

    @Autowired
    public McpServerRegistry(McpProperties properties,
                             ObjectMapper objectMapper,
                             @Value("${app.mcp.custom-config-path:data/mcp/custom-servers.json}") String customConfigPath,
                             ConfigSecretCipher secretCipher) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.customConfigPath = Path.of(customConfigPath).toAbsolutePath().normalize();
        this.secretCipher = secretCipher;
    }

    /** 非 Spring 场景（单测）：不做落盘加密。 */
    McpServerRegistry(McpProperties properties,
                      ObjectMapper objectMapper,
                      String customConfigPath) {
        this(properties, objectMapper, customConfigPath, null);
    }

    @PostConstruct
    public void load() {
        synchronized (customServers) {
            customServers.clear();
            Map<String, McpProperties.ServerProperties> loaded = readStore();
            warnIfPlaintextSecrets(loaded);
            customServers.putAll(loaded);
        }
    }

    /** 已配置主密钥但文件仍是明文时提示：下次保存才会加密，不会静默一直明文。 */
    private void warnIfPlaintextSecrets(Map<String, McpProperties.ServerProperties> loaded) {
        if (secretCipher == null || !secretCipher.isConfigured()) {
            return;
        }
        boolean plaintext = loaded.values().stream().anyMatch(server ->
                isPlaintextSecret(server.getApiKey())
                        || mapHasPlaintextSecret(server.getHeaders())
                        || mapHasPlaintextSecret(server.getEnvironment()));
        if (plaintext) {
            log.warn("MCP config contains plaintext credentials while APP_CONFIG_SECRET is configured; "
                    + "they will be encrypted on the next save");
        }
    }

    private boolean mapHasPlaintextSecret(Map<String, String> values) {
        return values != null && values.values().stream().anyMatch(this::isPlaintextSecret);
    }

    private boolean isPlaintextSecret(String value) {
        return StringUtils.hasText(value) && !value.startsWith(CIPHER_PREFIX);
    }

    public Map<String, McpProperties.ServerProperties> getAllServers() {
        LinkedHashMap<String, McpProperties.ServerProperties> merged = new LinkedHashMap<>();
        if (properties.getServers() != null) {
            merged.putAll(properties.getServers());
        }
        synchronized (customServers) {
            merged.putAll(customServers);
        }
        return merged;
    }

    public McpProperties.ServerProperties getServer(String serverId) {
        return getAllServers().get(serverId);
    }

    public boolean isCustomServer(String serverId) {
        synchronized (customServers) {
            return customServers.containsKey(serverId);
        }
    }

    public Set<String> getCustomServerIds() {
        synchronized (customServers) {
            return Set.copyOf(customServers.keySet());
        }
    }

    public void createCustomServer(McpServerUpsertRequest request) {
        String serverId = normalizeServerId(request.getServerId());
        synchronized (customServers) {
            if (properties.getServers() != null && properties.getServers().containsKey(serverId)) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "MCP server already exists in built-in config: " + serverId);
            }
            if (customServers.containsKey(serverId)) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "Custom MCP server already exists: " + serverId);
            }
            customServers.put(serverId, toServerProperties(request));
            persist();
        }
    }

    public void updateCustomServer(String serverId, McpServerUpsertRequest request) {
        String normalized = normalizeServerId(serverId);
        synchronized (customServers) {
            if (!customServers.containsKey(normalized)) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Custom MCP server not found: " + normalized);
            }
            McpProperties.ServerProperties updated = toServerProperties(request);
            // 管理端拿到的是脱敏值：命中掩码的字段沿用旧值，避免一次「保存」把凭据清空
            mergeMaskedSecrets(customServers.get(normalized), updated);
            customServers.put(normalized, updated);
            persist();
        }
    }

    public void deleteCustomServer(String serverId) {
        String normalized = normalizeServerId(serverId);
        synchronized (customServers) {
            if (customServers.remove(normalized) == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Custom MCP server not found: " + normalized);
            }
            persist();
        }
    }

    private McpProperties.ServerProperties toServerProperties(McpServerUpsertRequest request) {
        McpProperties.ServerProperties server = new McpProperties.ServerProperties();
        server.setEnabled(request.getEnabled() == null || request.getEnabled());
        server.setType(StringUtils.hasText(request.getType()) ? request.getType().trim() : "streamable-http");
        server.setBaseUrl(trimToNull(request.getBaseUrl()));
        server.setApiKey(trimToNull(request.getApiKey()));
        server.setToolNamePrefix(trimToNull(request.getToolNamePrefix()));
        server.setAllowedTools(copyList(request.getAllowedTools()));
        server.setCommand(trimToNull(request.getCommand()));
        server.setArgs(copyList(request.getArgs()));
        server.setWorkingDirectory(trimToNull(request.getWorkingDirectory()));
        server.setHeaders(copyMap(request.getHeaders()));
        server.setEnvironment(copyMap(request.getEnvironment()));
        return server;
    }

    /**
     * 管理端读取配置时只拿到掩码；保存时把仍是掩码的字段还原成旧值。
     *
     * <p>规则：apiKey 为空或等于掩码且旧配置有值 → 沿用旧值；
     * headers / environment 中值等于掩码的键沿用旧值，旧配置没有该键则丢弃（不写入掩码）。</p>
     */
    private void mergeMaskedSecrets(McpProperties.ServerProperties previous, McpProperties.ServerProperties updated) {
        if (previous == null) {
            return;
        }
        if (!StringUtils.hasText(updated.getApiKey()) || McpSecretRedactor.MASK.equals(updated.getApiKey())) {
            updated.setApiKey(previous.getApiKey());
        }
        updated.setHeaders(mergeMaskedMap(previous.getHeaders(), updated.getHeaders()));
        updated.setEnvironment(mergeMaskedMap(previous.getEnvironment(), updated.getEnvironment()));
    }

    private Map<String, String> mergeMaskedMap(Map<String, String> previous, Map<String, String> updated) {
        if (updated == null || updated.isEmpty()) {
            return updated;
        }
        Map<String, String> merged = new LinkedHashMap<>();
        updated.forEach((key, value) -> {
            if (McpSecretRedactor.MASK.equals(value)) {
                String old = previous == null ? null : previous.get(key);
                if (old != null) {
                    merged.put(key, old);
                }
                return;
            }
            merged.put(key, value);
        });
        return merged;
    }

    private LinkedHashMap<String, McpProperties.ServerProperties> readStore() {
        if (!Files.exists(customConfigPath)) {
            return new LinkedHashMap<>();
        }
        try {
            LinkedHashMap<String, McpProperties.ServerProperties> store =
                    objectMapper.readValue(customConfigPath.toFile(), STORE_TYPE);
            store.replaceAll(this::decryptFromStorage);
            return store;
        } catch (IOException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Failed to read custom MCP config: " + ex.getMessage());
        }
    }

    private void persist() {
        Path directory = customConfigPath.getParent();
        Path tempFile = null;
        try {
            Files.createDirectories(directory);
            LinkedHashMap<String, McpProperties.ServerProperties> ordered = new LinkedHashMap<>();
            customServers.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .forEach(entry -> ordered.put(entry.getKey(), encryptForStorage(entry.getKey(), entry.getValue())));
            // 先写 600 权限的临时文件再原子替换：避免半截 JSON 和「先写后 chmod」的窗口
            tempFile = Files.createTempFile(directory, "custom-servers-", ".tmp");
            restrictPermissions(tempFile);
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(tempFile.toFile(), ordered);
            try {
                Files.move(tempFile, customConfigPath,
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tempFile, customConfigPath, StandardCopyOption.REPLACE_EXISTING);
            }
            tempFile = null;
        } catch (IOException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Failed to persist custom MCP config: " + ex.getMessage());
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                    // 清理失败不影响主结果
                }
            }
        }
    }

    /**
     * 落盘前把敏感字段加密：内存中始终保留明文（启动 MCP 进程需要），
     * 只有写文件的那份副本被加密。未配置主密钥时保持明文并告警（同时收紧文件权限）。
     */
    private McpProperties.ServerProperties encryptForStorage(String serverId, McpProperties.ServerProperties server) {
        McpProperties.ServerProperties copy =
                objectMapper.convertValue(server, McpProperties.ServerProperties.class);
        if (secretCipher == null || !secretCipher.isConfigured()) {
            log.warn("APP_CONFIG_SECRET is not configured: MCP credentials for server {} are stored in plaintext",
                    serverId);
            return copy;
        }
        copy.setApiKey(encryptValue(serverId, "apiKey", copy.getApiKey()));
        copy.setHeaders(encryptMap(serverId, "header", copy.getHeaders()));
        copy.setEnvironment(encryptMap(serverId, "env", copy.getEnvironment()));
        return copy;
    }

    private McpProperties.ServerProperties decryptFromStorage(String serverId, McpProperties.ServerProperties server) {
        if (secretCipher == null || !secretCipher.isConfigured()) {
            return server;
        }
        server.setApiKey(decryptValue(serverId, "apiKey", server.getApiKey()));
        server.setHeaders(decryptMap(serverId, "header", server.getHeaders()));
        server.setEnvironment(decryptMap(serverId, "env", server.getEnvironment()));
        return server;
    }

    private Map<String, String> encryptMap(String serverId, String field, Map<String, String> values) {
        if (values == null || values.isEmpty()) {
            return values;
        }
        LinkedHashMap<String, String> encrypted = new LinkedHashMap<>();
        values.forEach((key, value) -> encrypted.put(key, encryptValue(serverId, field + ":" + key, value)));
        return encrypted;
    }

    private Map<String, String> decryptMap(String serverId, String field, Map<String, String> values) {
        if (values == null || values.isEmpty()) {
            return values;
        }
        LinkedHashMap<String, String> decrypted = new LinkedHashMap<>();
        values.forEach((key, value) -> decrypted.put(key, decryptValue(serverId, field + ":" + key, value)));
        return decrypted;
    }

    private String encryptValue(String serverId, String field, String value) {
        if (!StringUtils.hasText(value) || value.startsWith(CIPHER_PREFIX)) {
            return value;
        }
        return secretCipher.encrypt(value, aad(serverId, field));
    }

    private String decryptValue(String serverId, String field, String value) {
        if (!StringUtils.hasText(value) || !value.startsWith(CIPHER_PREFIX)) {
            // 兼容升级前的明文配置：下次 persist 时会被加密
            return value;
        }
        try {
            return secretCipher.decrypt(value, aad(serverId, field));
        } catch (RuntimeException ex) {
            // 密钥缺失/变更时不静默丢弃凭据：保留密文并明确报错，由管理员修复配置
            log.error("Failed to decrypt MCP secret for server={}, field={}: {}",
                    serverId, field, ex.getMessage());
            return value;
        }
    }

    private String aad(String serverId, String field) {
        return "mcp:" + serverId + ":" + field;
    }

    /** 尽力收紧配置文件权限：POSIX 直接设 600；Windows 用 ACL 只授权当前用户。 */
    private void restrictPermissions(Path path) {
        try {
            if (Files.getFileStore(path).supportsFileAttributeView(
                    java.nio.file.attribute.PosixFileAttributeView.class)) {
                Files.setPosixFilePermissions(path,
                        java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
                return;
            }
        } catch (Exception ex) {
            log.debug("Failed to set POSIX permissions on {}: {}", path, ex.getMessage());
        }
        try {
            java.nio.file.attribute.AclFileAttributeView aclView = Files.getFileAttributeView(
                    path, java.nio.file.attribute.AclFileAttributeView.class);
            if (aclView != null) {
                java.nio.file.attribute.UserPrincipal owner = Files.getOwner(path);
                java.nio.file.attribute.AclEntry ownerOnly = java.nio.file.attribute.AclEntry.newBuilder()
                        .setType(java.nio.file.attribute.AclEntryType.ALLOW)
                        .setPrincipal(owner)
                        .setPermissions(java.nio.file.attribute.AclEntryPermission.values())
                        .build();
                aclView.setAcl(List.of(ownerOnly));
            }
        } catch (Exception ex) {
            log.debug("Failed to tighten ACL on {}: {}", path, ex.getMessage());
        }
    }

    private String normalizeServerId(String serverId) {
        String normalized = trimToNull(serverId);
        if (!StringUtils.hasText(normalized)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "serverId is required");
        }
        if (!SERVER_ID_PATTERN.matcher(normalized).matches()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "serverId may only contain letters, numbers, dot, dash, and underscore");
        }
        return normalized;
    }

    private String trimToNull(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        return value.trim();
    }

    private List<String> copyList(List<String> values) {
        return values == null ? List.of() : List.copyOf(values);
    }

    private Map<String, String> copyMap(Map<String, String> values) {
        return values == null ? new LinkedHashMap<>() : new LinkedHashMap<>(values);
    }
}
