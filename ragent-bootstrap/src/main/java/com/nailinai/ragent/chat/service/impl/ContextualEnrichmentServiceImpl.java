package com.nailinai.ragent.chat.service.impl;

import com.nailinai.ragent.chat.service.ContextualEnrichmentService;
import com.nailinai.ragent.infra.chat.ChatClient;
import com.nailinai.ragent.infra.router.RoleChatClients;
import com.nailinai.ragent.prompt.PromptDefaults;
import com.nailinai.ragent.prompt.PromptTemplateKeys;
import com.nailinai.ragent.prompt.PromptTemplateService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Contextual Retrieval 实现。
 *
 * <p>成本控制：只把文档截断到 {@code max-doc-chars} 后随 chunk 一起发送；结果按
 * 「文档名 + chunk 内容」缓存，重复/重试不会重复付费。失败降级为空上下文。</p>
 */
@Service
public class ContextualEnrichmentServiceImpl implements ContextualEnrichmentService {

    private static final Logger log = LoggerFactory.getLogger(ContextualEnrichmentServiceImpl.class);

    private final ChatClient chatClient;
    private final boolean enabled;
    private final int maxDocChars;
    private final int maxContextChars;
    /** 文档名+切片内容 → 上下文；LRU 上限由 cache-size 控制 */
    private final Map<String, String> cache;

    private RoleChatClients roleChatClients;
    /** Prompt 配置中心；单测直接 new 时为 null，回落到 PromptDefaults */
    private PromptTemplateService promptTemplateService;

    public ContextualEnrichmentServiceImpl(
            ChatClient chatClient,
            @Value("${app.rag.contextual.enabled:false}") boolean enabled,
            @Value("${app.rag.contextual.max-doc-chars:100000}") int maxDocChars,
            @Value("${app.rag.contextual.max-context-chars:600}") int maxContextChars,
            @Value("${app.rag.contextual.cache-size:5000}") int cacheSize) {
        this.chatClient = chatClient;
        this.enabled = enabled;
        this.maxDocChars = Math.max(1000, maxDocChars);
        this.maxContextChars = Math.max(100, maxContextChars);
        int boundedCacheSize = Math.max(0, cacheSize);
        this.cache = Collections.synchronizedMap(new LinkedHashMap<>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                return size() > boundedCacheSize;
            }
        });
    }

    @Autowired(required = false)
    public void setRoleChatClients(RoleChatClients roleChatClients) {
        this.roleChatClients = roleChatClients;
    }

    @Autowired(required = false)
    public void setPromptTemplateService(PromptTemplateService promptTemplateService) {
        this.promptTemplateService = promptTemplateService;
    }

    private ChatClient utilityClient() {
        return roleChatClients != null
                ? roleChatClients.forRole(RoleChatClients.ROLE_UTILITY)
                : chatClient;
    }

    private String prompt(String key) {
        return promptTemplateService != null
                ? promptTemplateService.get(key)
                : PromptDefaults.get(key);
    }

    @Override
    public String buildContext(String documentName, String documentText, String chunkText) {
        if (!enabled || !StringUtils.hasText(chunkText)) {
            return "";
        }
        String key = cacheKey(documentName, chunkText);
        if (key != null) {
            String cached = cache.get(key);
            if (cached != null) {
                return cached;
            }
        }
        try {
            String truncatedDoc = truncate(documentText, maxDocChars);
            String prompt = prompt(PromptTemplateKeys.INGEST_CONTEXTUAL_ENRICHMENT)
                    .replace("{{document_name}}", documentName == null ? "" : documentName)
                    .replace("{{document}}", truncatedDoc)
                    .replace("{{chunk}}", chunkText.trim());
            String context = utilityClient().chat(prompt);
            String normalized = normalize(context);
            if (normalized.isEmpty()) {
                log.warn("Contextual enrichment returned empty context for document={}", documentName);
                return "";
            }
            if (key != null) {
                cache.put(key, normalized);
            }
            return normalized;
        } catch (RuntimeException ex) {
            // 上下文补全不是主链路：失败就用原文切片，绝不阻断入库
            log.warn("Contextual enrichment failed for document={}: {}", documentName, ex.getMessage());
            return "";
        }
    }

    private String normalize(String context) {
        if (!StringUtils.hasText(context)) {
            return "";
        }
        String normalized = context.replaceAll("\\s+", " ").trim();
        if (normalized.length() > maxContextChars) {
            normalized = normalized.substring(0, maxContextChars);
        }
        return normalized;
    }

    private String truncate(String text, int maxChars) {
        if (text == null) {
            return "";
        }
        return text.length() <= maxChars ? text : text.substring(0, maxChars);
    }

    private String cacheKey(String documentName, String chunkText) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update((documentName == null ? "" : documentName).getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(chunkText.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(64);
            for (byte b : digest.digest()) {
                builder.append(String.format("%02x", b));
            }
            return builder.toString();
        } catch (Exception ex) {
            return null;
        }
    }
}