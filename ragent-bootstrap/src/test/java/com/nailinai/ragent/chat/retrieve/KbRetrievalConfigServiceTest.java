package com.nailinai.ragent.chat.retrieve;

import com.nailinai.ragent.dto.request.UpdateKbRetrievalConfigRequest;
import com.nailinai.ragent.entity.KbRetrievalConfig;
import com.nailinai.ragent.entity.KnowledgeBase;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.mapper.KbRetrievalConfigMapper;
import com.nailinai.ragent.mapper.KnowledgeBaseMapper;
import com.nailinai.ragent.user.context.UserIdHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KbRetrievalConfigServiceTest {

    private static final long KB_ID = 1L;

    @Mock
    private KbRetrievalConfigMapper mapper;
    @Mock
    private KnowledgeBaseMapper knowledgeBaseMapper;

    private MutableClock clock;
    private KbRetrievalConfigService service;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        RetrievalGlobalSettings global = new RetrievalGlobalSettings(
                4, 0.6, false, true, true, 0.0, 0, true, 3, false, 0.0, true, 1);
        service = new KbRetrievalConfigService(mapper, knowledgeBaseMapper, global, 60, 5, clock);
    }

    @AfterEach
    void tearDown() {
        UserIdHolder.clear();
    }

    @Test
    @DisplayName("无 KB 覆盖时使用全局默认，并缓存查询结果")
    void noOverrideUsesGlobalAndCaches() {
        when(mapper.selectByKbId(KB_ID)).thenReturn(null);

        EffectiveRetrievalConfig first = service.resolve(KB_ID, null, null, 4, 0.4);
        EffectiveRetrievalConfig second = service.resolve(KB_ID, null, null, 4, 0.4);

        assertThat(first.topK()).isEqualTo(4);
        assertThat(first.scoreThreshold()).isEqualTo(0.4);
        assertThat(first.vectorEnabled()).isTrue();
        assertThat(first.keywordEnabled()).isTrue();
        assertThat(first.rerankEnabled()).isTrue();
        assertThat(second).isEqualTo(first);
        verify(mapper, times(1)).selectByKbId(KB_ID);
    }

    @Test
    @DisplayName("KB 行覆盖全部可配置字段")
    void kbOverrideWinsOverGlobal() {
        when(mapper.selectByKbId(KB_ID)).thenReturn(fullOverride(8));

        EffectiveRetrievalConfig config = service.resolve(KB_ID, null, null, 4, 0.4);

        assertThat(config.topK()).isEqualTo(8);
        assertThat(config.scoreThreshold()).isEqualTo(0.2);
        assertThat(config.queryRewriteEnabled()).isTrue();
        assertThat(config.vectorEnabled()).isFalse();
        assertThat(config.keywordEnabled()).isFalse();
        assertThat(config.keywordMinScore()).isEqualTo(0.3);
        assertThat(config.diversityMaxPerDoc()).isEqualTo(2);
        assertThat(config.rerankEnabled()).isFalse();
        assertThat(config.candidateMultiplier()).isEqualTo(5);
        assertThat(config.crossEncoderEnabled()).isTrue();
        assertThat(config.crossEncoderMinFusedScore()).isEqualTo(0.25);
        assertThat(config.contextExpansionEnabled()).isFalse();
        assertThat(config.contextExpansionWindow()).isEqualTo(3);
    }

    @Test
    @DisplayName("请求显式 topK/阈值优先于 KB 行")
    void requestOverridesKb() {
        when(mapper.selectByKbId(KB_ID)).thenReturn(fullOverride(8));

        EffectiveRetrievalConfig config = service.resolve(KB_ID, 3, 0.9, 4, 0.4);

        assertThat(config.topK()).isEqualTo(3);
        assertThat(config.scoreThreshold()).isEqualTo(0.9);
        assertThat(config.vectorEnabled()).isFalse();
    }

    @Test
    @DisplayName("缓存过期后重新回源")
    void expiredCacheReloads() {
        when(mapper.selectByKbId(KB_ID)).thenReturn(null);
        service.resolve(KB_ID, null, null, 4, 0.4);

        clock.advance(Duration.ofSeconds(61));
        service.resolve(KB_ID, null, null, 4, 0.4);

        verify(mapper, times(2)).selectByKbId(KB_ID);
    }

    @Test
    @DisplayName("DB 异常时使用上次缓存，并写短 TTL 负缓存")
    void databaseFailureUsesLastConfig() {
        when(mapper.selectByKbId(KB_ID)).thenReturn(fullOverride(8));
        service.resolve(KB_ID, null, null, 4, 0.4);
        clock.advance(Duration.ofSeconds(61));
        when(mapper.selectByKbId(KB_ID)).thenThrow(new RuntimeException("db down"));

        EffectiveRetrievalConfig degraded = service.resolve(KB_ID, null, null, 4, 0.4);
        clock.advance(Duration.ofSeconds(1));
        EffectiveRetrievalConfig cached = service.resolve(KB_ID, null, null, 4, 0.4);

        assertThat(degraded.topK()).isEqualTo(8);
        assertThat(cached.topK()).isEqualTo(8);
        verify(mapper, times(2)).selectByKbId(KB_ID);
    }

    @Test
    @DisplayName("DB 异常且无缓存时回落全局")
    void databaseFailureWithoutCacheUsesGlobal() {
        when(mapper.selectByKbId(KB_ID)).thenThrow(new RuntimeException("db down"));

        EffectiveRetrievalConfig config = service.resolve(KB_ID, null, null, 4, 0.4);

        assertThat(config.topK()).isEqualTo(4);
        assertThat(config.rerankEnabled()).isTrue();
        verify(mapper, times(1)).selectByKbId(KB_ID);
    }

    @Test
    @DisplayName("更新：校验 KB 存在、写库并刷新缓存")
    void updateChecksKbAndRefreshesCache() {
        UserIdHolder.set(7L);
        when(knowledgeBaseMapper.selectById(KB_ID)).thenReturn(new KnowledgeBase());
        when(mapper.upsert(any())).thenReturn(1);
        KbRetrievalConfig saved = fullOverride(6);
        when(mapper.selectByKbId(KB_ID)).thenReturn(saved);

        UpdateKbRetrievalConfigRequest request = new UpdateKbRetrievalConfigRequest();
        request.setTopK(6);
        request.setVectorEnabled(false);
        KbRetrievalConfig result = service.update(KB_ID, request);

        assertThat(result.getTopK()).isEqualTo(6);
        verify(mapper).upsert(any());
        assertThat(service.resolve(KB_ID, null, null, 4, 0.4).topK()).isEqualTo(6);
        verify(mapper, times(1)).selectByKbId(KB_ID);
    }

    @Test
    @DisplayName("重置：删行并让下次解析回到全局")
    void resetDeletesAndInvalidatesCache() {
        when(knowledgeBaseMapper.selectById(KB_ID)).thenReturn(new KnowledgeBase());
        when(mapper.deleteByKbId(KB_ID)).thenReturn(1);
        when(mapper.selectByKbId(KB_ID)).thenReturn(null);

        service.reset(KB_ID);

        verify(mapper).deleteByKbId(KB_ID);
        assertThat(service.resolve(KB_ID, null, null, 4, 0.4).topK()).isEqualTo(4);
        verify(mapper, times(1)).selectByKbId(KB_ID);
    }

    @Test
    @DisplayName("KB 不存在时更新/重置返回 404 语义")
    void missingKbIsNotFound() {
        when(knowledgeBaseMapper.selectById(99L)).thenReturn(null);

        assertThatThrownBy(() -> service.update(99L, new UpdateKbRetrievalConfigRequest()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("knowledge base not found");
        assertThatThrownBy(() -> service.reset(99L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("knowledge base not found");
    }

    private KbRetrievalConfig fullOverride(int topK) {
        KbRetrievalConfig config = new KbRetrievalConfig();
        config.setKbId(KB_ID);
        config.setTopK(topK);
        config.setScoreThreshold(0.2);
        config.setQueryRewriteEnabled(true);
        config.setVectorEnabled(false);
        config.setKeywordEnabled(false);
        config.setKeywordMinScore(0.3);
        config.setDiversityMaxPerDoc(2);
        config.setRerankEnabled(false);
        config.setCandidateMultiplier(5);
        config.setCrossEncoderEnabled(true);
        config.setCrossEncoderMinFusedScore(0.25);
        config.setContextExpansionEnabled(false);
        config.setContextExpansionWindow(3);
        return config;
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}