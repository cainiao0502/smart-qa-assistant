package com.nailinai.ragent.prompt;

import com.nailinai.ragent.entity.PromptTemplate;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.mapper.PromptTemplateMapper;
import com.nailinai.ragent.user.context.UserIdHolder;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Prompt 模板配置服务。
 *
 * <p><b>热路径契约</b>：{@link #get(String)} 只读内存缓存，聊天链路不会因为配置中心而查库；
 * 缓存过期才回源一次。DB 异常时使用 lastGood → 默认值，并写一个短 TTL 的负缓存，
 * 避免数据库故障期间每个请求都去撞连接超时。</p>
 *
 * <p><b>发布契约</b>：发布即生效（归档旧 ACTIVE 后插入新 ACTIVE），版本历史保留用于回滚；
 * 内容在写入前强校验占位符，运行期从 DB 读到非法内容时再次校验并回退。</p>
 */
@Service
public class PromptTemplateService {

    private static final Logger log = LoggerFactory.getLogger(PromptTemplateService.class);

    private static final int MAX_CONTENT_CHARS = 32_768;
    private static final int MAX_NOTE_CHARS = 200;
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([^{}]+)}}");
    private static final Pattern VARIABLE_NAME = Pattern.compile("[A-Za-z0-9_]+");

    private final PromptTemplateMapper mapper;
    private final long cacheTtlMillis;
    private final long degradedTtlMillis;
    private final Clock clock;
    private final Map<String, CachedTemplate> cache = new ConcurrentHashMap<>();
    private MeterRegistry meterRegistry;

    @Autowired(required = false)
    public void setMeterRegistry(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    @Autowired
    public PromptTemplateService(PromptTemplateMapper mapper,
                                 @Value("${app.config.prompt.cache-ttl-seconds:60}") long cacheTtlSeconds,
                                 @Value("${app.config.prompt.degraded-ttl-seconds:5}") long degradedTtlSeconds) {
        this(mapper, cacheTtlSeconds, degradedTtlSeconds, Clock.systemUTC());
    }

    /** 测试用：可注入可控时钟，避免 sleep。 */
    PromptTemplateService(PromptTemplateMapper mapper,
                          long cacheTtlSeconds,
                          long degradedTtlSeconds,
                          Clock clock) {
        this.mapper = mapper;
        this.cacheTtlMillis = Math.max(0, cacheTtlSeconds) * 1000L;
        this.degradedTtlMillis = Math.max(1, degradedTtlSeconds) * 1000L;
        this.clock = clock;
    }

    /**
     * 返回指定 key 当前生效的模板内容；永不把 DB 异常抛给聊天链路。
     */
    public String get(String key) {
        PromptTemplateKeys.Spec spec = spec(key);
        long now = clock.millis();
        CachedTemplate cached = cache.get(key);
        if (cached != null && cached.expiresAtMillis() > now) {
            countCache("hit");
            return cached.content();
        }
        try {
            PromptTemplate active = mapper.selectActiveByKey(key);
            if (active == null) {
                countCache("default");
                return cache(key, PromptDefaults.get(key), 0, "default", now + cacheTtlMillis);
            }
            String invalidReason = validateContent(spec, active.getContent());
            if (invalidReason != null) {
                log.error("Invalid prompt template in DB: key={}, version={}, reason={}; falling back",
                        key, active.getVersion(), invalidReason);
                countCache("degraded");
                return degraded(key, now);
            }
            countCache("db");
            return cache(key, active.getContent(), active.getVersion(), "db", now + cacheTtlMillis);
        } catch (RuntimeException ex) {
            log.warn("Failed to load prompt template {} from DB, using cached/default: {}", key, ex.getMessage());
            countCache("degraded");
            return degraded(key, now);
        }
    }

    /** 管理端列表：ACTIVE 行（可能为空）。 */
    public List<PromptTemplate> activeTemplates() {
        return mapper.selectActiveAll();
    }

    /** 管理端详情：某 key 的全部版本（含 ACTIVE 与 ARCHIVED）。 */
    public List<PromptTemplate> versions(String key) {
        spec(key);
        return mapper.selectVersionsByKey(key);
    }

    public PromptTemplate active(String key) {
        spec(key);
        return mapper.selectActiveByKey(key);
    }

    public String defaultContent(String key) {
        spec(key);
        return PromptDefaults.get(key);
    }

    public PromptTemplateKeys.Spec spec(String key) {
        try {
            return PromptTemplateKeys.require(key);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.NOT_FOUND, ex.getMessage());
        }
    }

    /**
     * 发布并立即激活一个新版本。
     */
    @Transactional
    public PromptTemplate publish(String key, String content, String note) {
        PromptTemplateKeys.Spec spec = spec(key);
        validateOrThrow(spec, content);
        String normalizedNote = normalizeNote(note);
        try {
            int version = mapper.nextVersion(key);
            mapper.archiveActive(key);
            PromptTemplate template = new PromptTemplate();
            template.setTemplateKey(key);
            template.setVersion(version);
            template.setContent(content);
            template.setChecksum(sha256(content));
            template.setStatus("ACTIVE");
            template.setNote(normalizedNote);
            template.setCreatedBy(UserIdHolder.get());
            mapper.insert(template);
            cache.put(key, new CachedTemplate(content, version, "db", clock.millis() + cacheTtlMillis));
            PromptTemplate saved = mapper.selectByKeyAndVersion(key, version);
            return saved == null ? template : saved;
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "模板已被并发修改，请刷新后重试");
        }
    }

    /**
     * 回滚到历史版本。
     */
    @Transactional
    public PromptTemplate activate(String key, int version) {
        PromptTemplateKeys.Spec spec = spec(key);
        PromptTemplate target = mapper.selectByKeyAndVersion(key, version);
        if (target == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Prompt template version not found: " + version);
        }
        validateOrThrow(spec, target.getContent());
        PromptTemplate current = mapper.selectActiveByKey(key);
        if (current != null && current.getVersion() == version) {
            return current;
        }
        mapper.archiveActive(key);
        mapper.activate(target.getId());
        PromptTemplate saved = mapper.selectByKeyAndVersion(key, version);
        if (saved != null) {
            cache.put(key, new CachedTemplate(saved.getContent(), version, "db",
                    clock.millis() + cacheTtlMillis));
        }
        return saved == null ? target : saved;
    }

    /**
     * 删除当前 ACTIVE 行（历史版本保留），回落到默认模板。幂等。
     */
    @Transactional
    public void reset(String key) {
        spec(key);
        mapper.archiveActive(key);
        cache.remove(key);
    }

    /**
     * 预览：用给定变量渲染编辑器中的内容；不写库、不改变当前生效模板。
     */
    public PreviewResult preview(String key, String content, Map<String, String> variables) {
        PromptTemplateKeys.Spec spec = spec(key);
        String template = StringUtils.hasText(content) ? content : get(key);
        validateOrThrow(spec, template);
        Map<String, String> values = variables == null ? Map.of() : variables;
        Set<String> found = extractPlaceholders(template);
        Set<String> missing = new LinkedHashSet<>();
        for (String name : found) {
            if (!values.containsKey(name)) {
                missing.add(name);
            }
        }
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder rendered = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(1).trim();
            matcher.appendReplacement(rendered, Matcher.quoteReplacement(values.getOrDefault(name, "")));
        }
        matcher.appendTail(rendered);
        return new PreviewResult(rendered.toString(), Set.copyOf(missing));
    }

    public record PreviewResult(String rendered, Set<String> missingVariables) {
    }

    private void countCache(String result) {
        if (meterRegistry != null) {
            meterRegistry.counter("ragent.config.prompt.cache", "result", result).increment();
        }
    }

    private String cache(String key, String content, int version, String source, long expiresAtMillis) {
        cache.put(key, new CachedTemplate(content, version, source, expiresAtMillis));
        return content;
    }

    private String degraded(String key, long now) {
        CachedTemplate last = cache.get(key);
        String content = last == null ? PromptDefaults.get(key) : last.content();
        int version = last == null ? 0 : last.version();
        cache.put(key, new CachedTemplate(content, version, "degraded", now + degradedTtlMillis));
        return content;
    }

    private void validateOrThrow(PromptTemplateKeys.Spec spec, String content) {
        String reason = validateContent(spec, content);
        if (reason != null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, reason);
        }
    }

    /**
     * @return null 表示合法；否则返回可展示的失败原因
     */
    private String validateContent(PromptTemplateKeys.Spec spec, String content) {
        if (!StringUtils.hasText(content)) {
            return "模板内容不能为空";
        }
        if (content.length() > MAX_CONTENT_CHARS) {
            return "模板内容不能超过 " + MAX_CONTENT_CHARS + " 字符";
        }
        Matcher matcher = PLACEHOLDER.matcher(content);
        Set<String> found = new LinkedHashSet<>();
        while (matcher.find()) {
            String raw = matcher.group(1);
            if (!raw.equals(raw.trim()) || !VARIABLE_NAME.matcher(raw).matches()) {
                return "非法占位符：{{" + raw + "}}（占位符只允许字母、数字、下划线）";
            }
            found.add(raw);
        }
        Set<String> missing = new LinkedHashSet<>(spec.requiredVariables());
        missing.removeAll(found);
        if (!missing.isEmpty()) {
            return "缺少必需占位符：" + String.join(", ", missing);
        }
        Set<String> unknown = new LinkedHashSet<>(found);
        unknown.removeAll(spec.allowedVariables());
        if (!unknown.isEmpty()) {
            return "不允许的占位符：" + String.join(", ", unknown);
        }
        return null;
    }

    public static Set<String> extractPlaceholders(String content) {
        Set<String> names = new LinkedHashSet<>();
        if (content == null) {
            return names;
        }
        Matcher matcher = PLACEHOLDER.matcher(content);
        while (matcher.find()) {
            names.add(matcher.group(1).trim());
        }
        return names;
    }

    private String normalizeNote(String note) {
        if (!StringUtils.hasText(note)) {
            return null;
        }
        String trimmed = note.trim();
        return trimmed.length() > MAX_NOTE_CHARS ? trimmed.substring(0, MAX_NOTE_CHARS) : trimmed;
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
            throw new IllegalStateException("Failed to compute prompt template checksum", ex);
        }
    }

    private record CachedTemplate(String content, int version, String source, long expiresAtMillis) {
    }
}