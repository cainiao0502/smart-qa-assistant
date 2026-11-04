package com.nailinai.ragent.apikey;

import com.nailinai.ragent.entity.ApiKey;

import java.time.LocalDateTime;
import java.util.List;

public interface ApiKeyService {

    ApiKeyCreated create(Long userId, String name, LocalDateTime expiresAt);

    List<ApiKey> list(Long userId);

    /** @return true 表示本次调用撤销了一条有效 key；false 表示不存在、非本人或已撤销 */
    boolean revoke(Long userId, Long keyId);

    /** 校验原始 key；无效/过期/撤销返回 null。 */
    ApiKeyPrincipal authenticate(String rawKey);
}