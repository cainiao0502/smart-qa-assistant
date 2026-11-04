package com.nailinai.ragent.apikey;

import com.nailinai.ragent.entity.ApiKey;

/**
 * 创建结果：{@code rawKey} 只在创建响应返回一次，服务端后续只保留 hash。
 */
public record ApiKeyCreated(ApiKey apiKey, String rawKey) {
}