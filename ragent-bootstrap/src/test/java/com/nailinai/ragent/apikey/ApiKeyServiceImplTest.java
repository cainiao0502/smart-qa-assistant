package com.nailinai.ragent.apikey;

import com.nailinai.ragent.entity.ApiKey;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.mapper.ApiKeyMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ApiKeyServiceImplTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-04T00:00:00Z"), ZoneOffset.UTC);

    private final ApiKeyMapper mapper = mock(ApiKeyMapper.class);
    private final ApiKeyServiceImpl service = new ApiKeyServiceImpl(mapper, CLOCK);

    @Test
    @DisplayName("创建：只存 hash，原始 key 仅返回一次")
    void create_shouldStoreOnlyHash() {
        when(mapper.insert(any(ApiKey.class))).thenAnswer(invocation -> {
            invocation.<ApiKey>getArgument(0).setId(1L);
            return 1;
        });

        ApiKeyCreated created = service.create(7L, "demo", null);

        assertThat(created.rawKey()).startsWith("sk-rag-");
        assertThat(created.rawKey()).hasSizeGreaterThan(40);
        assertThat(created.apiKey().getKeyPrefix()).isEqualTo(created.rawKey().substring(0, 16));
        assertThat(created.apiKey().getKeyHash()).isEqualTo(ApiKeyServiceImpl.hashKey(created.rawKey()));
        assertThat(created.apiKey().getUserId()).isEqualTo(7L);
        assertThat(created.apiKey().getScopes()).isEqualTo("chat:write");
        assertThat(created.apiKey().getCreatedAt()).isEqualTo(LocalDateTime.now(CLOCK));
    }

    @Test
    @DisplayName("创建：过去的 expiresAt 直接拒绝")
    void create_shouldRejectPastExpiry() {
        assertThatThrownBy(() -> service.create(7L, "demo",
                LocalDateTime.now(CLOCK).minusMinutes(1)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("expiresAt");
    }

    @Test
    @DisplayName("认证：有效 key 通过，last_used_at 5 分钟内只写一次")
    void authenticate_shouldThrottleLastUsedUpdate() {
        String raw = "sk-rag-valid";
        ApiKey key = activeKey(raw);
        when(mapper.selectByHash(ApiKeyServiceImpl.hashKey(raw))).thenReturn(key);

        ApiKeyPrincipal first = service.authenticate(raw);
        ApiKeyPrincipal second = service.authenticate(raw);

        assertThat(first).isNotNull();
        assertThat(first.userId()).isEqualTo(7L);
        assertThat(first.hasScope("chat:write")).isTrue();
        assertThat(second).isNotNull();
        verify(mapper, times(1)).touchLastUsed(1L);
    }

    @Test
    @DisplayName("认证：撤销/过期/未知 key 均返回 null")
    void authenticate_shouldRejectRevokedExpiredAndUnknown() {
        String raw = "sk-rag-revoked";
        ApiKey revoked = activeKey(raw);
        revoked.setRevokedAt(LocalDateTime.now(CLOCK).minusMinutes(1));
        when(mapper.selectByHash(ApiKeyServiceImpl.hashKey(raw))).thenReturn(revoked);
        assertThat(service.authenticate(raw)).isNull();

        String expiredRaw = "sk-rag-expired";
        ApiKey expired = activeKey(expiredRaw);
        expired.setExpiresAt(LocalDateTime.now(CLOCK).minusMinutes(1));
        when(mapper.selectByHash(ApiKeyServiceImpl.hashKey(expiredRaw))).thenReturn(expired);
        assertThat(service.authenticate(expiredRaw)).isNull();

        when(mapper.selectByHash(ApiKeyServiceImpl.hashKey("sk-rag-unknown"))).thenReturn(null);
        assertThat(service.authenticate("sk-rag-unknown")).isNull();
        assertThat(service.authenticate(" ")).isNull();
    }

    @Test
    @DisplayName("撤销：仅本人有效 key 返回 true")
    void revoke_shouldRequireOwner() {
        when(mapper.revoke(1L, 7L)).thenReturn(1);

        assertThat(service.revoke(7L, 1L)).isTrue();
        assertThat(service.revoke(7L, 2L)).isFalse();
        assertThat(service.revoke(null, 1L)).isFalse();
    }

    @Test
    @DisplayName("hashKey：确定性且不同输入不同输出")
    void hashKey_shouldBeDeterministic() {
        assertThat(ApiKeyServiceImpl.hashKey("a")).hasSize(64)
                .isEqualTo(ApiKeyServiceImpl.hashKey("a"))
                .isNotEqualTo(ApiKeyServiceImpl.hashKey("b"));
    }

    private static ApiKey activeKey(String raw) {
        ApiKey key = new ApiKey();
        key.setId(1L);
        key.setUserId(7L);
        key.setKeyPrefix(raw.substring(0, Math.min(raw.length(), 16)));
        key.setKeyHash(ApiKeyServiceImpl.hashKey(raw));
        key.setScopes("chat:write");
        key.setCreatedAt(LocalDateTime.now(CLOCK));
        return key;
    }
}