package com.nailinai.ragent.chat.retrieve;

import com.nailinai.ragent.dto.request.UpdateKbRetrievalConfigRequest;
import com.nailinai.ragent.entity.KbRetrievalConfig;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.mapper.KbRetrievalConfigMapper;
import com.nailinai.ragent.mapper.KnowledgeBaseMapper;
import com.nailinai.ragent.user.context.UserIdHolder;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 每知识库检索配置。
 *
 * <p><b>普通聊天优先级</b>：KB 行 &gt; 全局 {@code app.rag.*}。普通聊天会清除请求里的
 * {@code topK/scoreThreshold} 兼容字段。内部调试/评估仍可调用 {@link #resolve} 显式覆盖。</p>
 *
 * <p><b>热路径</b>：{@link #resolve} 只读内存缓存，默认 TTL 60s；DB 异常时使用
 * 上次缓存 → 全局默认，并用短 TTL 负缓存避免数据库故障期间每个请求都撞连接超时。</p>
 */
@Service
public class KbRetrievalConfigService {

    private static final Logger log = LoggerFactory.getLogger(KbRetrievalConfigService.class);

    private final KbRetrievalConfigMapper mapper;
    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final RetrievalGlobalSettings global;
    private final long cacheTtlMillis;
    private final long degradedTtlMillis;
    private final Clock clock;
    private final Map<Long, CachedConfig> cache = new ConcurrentHashMap<>();
    private MeterRegistry meterRegistry;

    @Autowired(required = false)
    public void setMeterRegistry(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    @Autowired
    public KbRetrievalConfigService(KbRetrievalConfigMapper mapper,
                                    KnowledgeBaseMapper knowledgeBaseMapper,
                                    RetrievalGlobalSettings global,
                                    @Value("${app.config.retrieval.cache-ttl-seconds:60}") long cacheTtlSeconds,
                                    @Value("${app.config.retrieval.degraded-ttl-seconds:5}") long degradedTtlSeconds) {
        this(mapper, knowledgeBaseMapper, global, cacheTtlSeconds, degradedTtlSeconds, Clock.systemUTC());
    }

    /** 测试用：可注入可控时钟。 */
    KbRetrievalConfigService(KbRetrievalConfigMapper mapper,
                             KnowledgeBaseMapper knowledgeBaseMapper,
                             RetrievalGlobalSettings global,
                             long cacheTtlSeconds,
                             long degradedTtlSeconds,
                             Clock clock) {
        this.mapper = mapper;
        this.knowledgeBaseMapper = knowledgeBaseMapper;
        this.global = global;
        this.cacheTtlMillis = Math.max(0, cacheTtlSeconds) * 1000L;
        this.degradedTtlMillis = Math.max(1, degradedTtlSeconds) * 1000L;
        this.clock = clock;
    }

    /**
     * 解析一次检索实际使用的配置。请求显式值优先，其次 KB 行，最后全局/调用方默认。
     */
    public EffectiveRetrievalConfig resolve(Long kbId,
                                            Integer requestedTopK,
                                            Double requestedScoreThreshold,
                                            int defaultTopK,
                                            double defaultScoreThreshold) {
        KbRetrievalConfig override = kbId == null ? null : load(kbId);
        Integer kbTopK = override == null ? null : override.getTopK();
        Double kbThreshold = override == null ? null : override.getScoreThreshold();
        int topK = clampTopK(firstNonNull(requestedTopK, kbTopK, defaultTopK));
        double scoreThreshold = clampScore(firstNonNull(requestedScoreThreshold, kbThreshold, defaultScoreThreshold));
        return build(override, topK, scoreThreshold);
    }

    /** 管理端 effective 预览：不含请求级覆盖。 */
    public EffectiveRetrievalConfig effective(Long kbId) {
        return resolve(kbId, null, null, global.getTopK(), global.getScoreThreshold());
    }

    /** 当前 KB 行（可能为 null）；用于管理端展示 overrides。 */
    public KbRetrievalConfig overrides(Long kbId) {
        if (kbId == null) {
            return null;
        }
        return load(kbId);
    }

    public RetrievalGlobalSettings globalSettings() {
        return global;
    }

    @Transactional
    public KbRetrievalConfig update(Long kbId, UpdateKbRetrievalConfigRequest request) {
        requireKb(kbId);
        KbRetrievalConfig config = new KbRetrievalConfig();
        config.setKbId(kbId);
        config.setTopK(request.getTopK());
        config.setScoreThreshold(request.getScoreThreshold());
        config.setQueryRewriteEnabled(request.getQueryRewriteEnabled());
        config.setVectorEnabled(request.getVectorEnabled());
        config.setKeywordEnabled(request.getKeywordEnabled());
        config.setKeywordMinScore(request.getKeywordMinScore());
        config.setDiversityMaxPerDoc(request.getDiversityMaxPerDoc());
        config.setRerankEnabled(request.getRerankEnabled());
        config.setCandidateMultiplier(request.getCandidateMultiplier());
        config.setCrossEncoderEnabled(request.getCrossEncoderEnabled());
        config.setCrossEncoderMinFusedScore(request.getCrossEncoderMinFusedScore());
        config.setContextExpansionEnabled(request.getContextExpansionEnabled());
        config.setContextExpansionWindow(request.getContextExpansionWindow());
        config.setUpdatedBy(UserIdHolder.get());
        mapper.upsert(config);
        KbRetrievalConfig saved = mapper.selectByKbId(kbId);
        cache.put(kbId, new CachedConfig(saved, clock.millis() + cacheTtlMillis));
        return saved;
    }

    @Transactional
    public void reset(Long kbId) {
        requireKb(kbId);
        mapper.deleteByKbId(kbId);
        cache.remove(kbId);
    }

    public void requireKb(Long kbId) {
        if (kbId == null || knowledgeBaseMapper.selectById(kbId) == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "knowledge base not found");
        }
    }

    private KbRetrievalConfig load(Long kbId) {
        long now = clock.millis();
        CachedConfig cached = cache.get(kbId);
        if (cached != null && cached.expiresAtMillis() > now) {
            countCache("hit");
            return cached.config();
        }
        try {
            KbRetrievalConfig config = mapper.selectByKbId(kbId);
            countCache(config == null ? "default" : "db");
            cache.put(kbId, new CachedConfig(config, now + cacheTtlMillis));
            return config;
        } catch (RuntimeException ex) {
            log.warn("Failed to load retrieval config for kbId={}, using cached/global: {}", kbId, ex.getMessage());
            countCache("degraded");
            KbRetrievalConfig last = cached == null ? null : cached.config();
            cache.put(kbId, new CachedConfig(last, now + degradedTtlMillis));
            return last;
        }
    }

    private void countCache(String result) {
        if (meterRegistry != null) {
            meterRegistry.counter("ragent.config.retrieval.cache", "result", result).increment();
        }
    }

    private EffectiveRetrievalConfig build(KbRetrievalConfig override, int topK, double scoreThreshold) {
        return new EffectiveRetrievalConfig(
                topK,
                scoreThreshold,
                bool(override == null ? null : override.getQueryRewriteEnabled(), global.isQueryRewriteEnabled()),
                bool(override == null ? null : override.getVectorEnabled(), global.isVectorEnabled()),
                bool(override == null ? null : override.getKeywordEnabled(), global.isKeywordEnabled()),
                doubleValue(override == null ? null : override.getKeywordMinScore(), global.getKeywordMinScore()),
                intValue(override == null ? null : override.getDiversityMaxPerDoc(), global.getDiversityMaxPerDoc()),
                bool(override == null ? null : override.getRerankEnabled(), global.isRerankEnabled()),
                intValue(override == null ? null : override.getCandidateMultiplier(), global.getCandidateMultiplier()),
                bool(override == null ? null : override.getCrossEncoderEnabled(), global.isCrossEncoderEnabled()),
                doubleValue(override == null ? null : override.getCrossEncoderMinFusedScore(),
                        global.getCrossEncoderMinFusedScore()),
                bool(override == null ? null : override.getContextExpansionEnabled(),
                        global.isContextExpansionEnabled()),
                intValue(override == null ? null : override.getContextExpansionWindow(),
                        global.getContextExpansionWindow())
        );
    }

    private static <T> T firstNonNull(T first, T second, T third) {
        if (first != null) {
            return first;
        }
        return second != null ? second : third;
    }

    private static boolean bool(Boolean value, boolean fallback) {
        return value == null ? fallback : value;
    }

    private static int intValue(Integer value, int fallback) {
        return value == null ? fallback : value;
    }

    private static double doubleValue(Double value, double fallback) {
        return value == null ? fallback : value;
    }

    private static int clampTopK(int value) {
        return Math.max(1, Math.min(20, value));
    }

    private static double clampScore(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    private record CachedConfig(KbRetrievalConfig config, long expiresAtMillis) {
    }
}
