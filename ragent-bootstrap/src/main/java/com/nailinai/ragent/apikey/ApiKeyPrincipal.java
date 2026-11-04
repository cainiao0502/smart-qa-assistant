package com.nailinai.ragent.apikey;

/**
 * API Key 认证通过后的主体信息。
 *
 * @param keyId  key 记录 id（用于审计/节流 last_used_at）
 * @param userId key 所属用户
 * @param scopes 空格分隔的 scope
 */
public record ApiKeyPrincipal(Long keyId, Long userId, String scopes) {

    public boolean hasScope(String scope) {
        if (scopes == null || scopes.isBlank()) {
            return false;
        }
        for (String value : scopes.trim().split("\\s+")) {
            if (scope.equals(value)) {
                return true;
            }
        }
        return false;
    }
}