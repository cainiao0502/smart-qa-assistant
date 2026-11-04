package com.nailinai.ragent.apikey;

import com.nailinai.ragent.entity.ApiKey;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.mapper.ApiKeyMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * API Key 生成与校验。
 *
 * <p>原始 key 形如 {@code sk-rag-<43 字符 base64url>}，只在创建响应返回一次；
 * 服务端只保存 SHA-256(raw)（key 本身有 256 位随机熵，不需要慢哈希/pepper）。
 * {@code last_used_at} 写库按 key 节流，避免每次请求都产生一次 UPDATE。</p>
 */
@Service
public class ApiKeyServiceImpl implements ApiKeyService {

    static final String KEY_PREFIX = "sk-rag-";
    private static final int KEY_BYTES = 32;
    private static final int PREFIX_LENGTH = 16;
    private static final Duration TOUCH_INTERVAL = Duration.ofMinutes(5);

    private final ApiKeyMapper apiKeyMapper;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();
    private final Map<Long, Long> lastTouchMillis = new ConcurrentHashMap<>();

    @Autowired
    public ApiKeyServiceImpl(ApiKeyMapper apiKeyMapper) {
        this(apiKeyMapper, Clock.systemUTC());
    }

    ApiKeyServiceImpl(ApiKeyMapper apiKeyMapper, Clock clock) {
        this.apiKeyMapper = apiKeyMapper;
        this.clock = clock;
    }

    @Override
    public ApiKeyCreated create(Long userId, String name, LocalDateTime expiresAt) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "login required");
        }
        String normalizedName = name == null ? "" : name.trim();
        if (normalizedName.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "name is required");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (expiresAt != null && !expiresAt.isAfter(now)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "expiresAt must be in the future");
        }

        byte[] randomBytes = new byte[KEY_BYTES];
        secureRandom.nextBytes(randomBytes);
        String rawKey = KEY_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);

        ApiKey apiKey = new ApiKey();
        apiKey.setUserId(userId);
        apiKey.setName(normalizedName);
        apiKey.setKeyPrefix(rawKey.substring(0, Math.min(rawKey.length(), PREFIX_LENGTH)));
        apiKey.setKeyHash(hashKey(rawKey));
        apiKey.setScopes("chat:write");
        apiKey.setExpiresAt(expiresAt);
        apiKey.setCreatedAt(now);
        apiKeyMapper.insert(apiKey);
        return new ApiKeyCreated(apiKey, rawKey);
    }

    @Override
    public List<ApiKey> list(Long userId) {
        if (userId == null) {
            return List.of();
        }
        return apiKeyMapper.selectByUser(userId);
    }

    @Override
    public boolean revoke(Long userId, Long keyId) {
        if (userId == null || keyId == null) {
            return false;
        }
        return apiKeyMapper.revoke(keyId, userId) > 0;
    }

    @Override
    public ApiKeyPrincipal authenticate(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return null;
        }
        ApiKey apiKey = apiKeyMapper.selectByHash(hashKey(rawKey.trim()));
        if (apiKey == null || apiKey.getRevokedAt() != null) {
            return null;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (apiKey.getExpiresAt() != null && !apiKey.getExpiresAt().isAfter(now)) {
            return null;
        }
        touchLastUsed(apiKey.getId());
        return new ApiKeyPrincipal(apiKey.getId(), apiKey.getUserId(), apiKey.getScopes());
    }

    private void touchLastUsed(Long keyId) {
        long now = clock.millis();
        Long previous = lastTouchMillis.get(keyId);
        if (previous != null && now - previous < TOUCH_INTERVAL.toMillis()) {
            return;
        }
        lastTouchMillis.put(keyId, now);
        try {
            apiKeyMapper.touchLastUsed(keyId);
        } catch (RuntimeException ex) {
            // 使用时间只是运维信息，写失败不能影响认证
            lastTouchMillis.remove(keyId, now);
        }
    }

    /** SHA-256 hex（小写），测试直接断言存储值与原始 key 的对应关系。 */
    public static String hashKey(String rawKey) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(rawKey.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(hash.length * 2);
            for (byte value : hash) {
                builder.append(String.format("%02x", value & 0xff));
            }
            return builder.toString();
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}