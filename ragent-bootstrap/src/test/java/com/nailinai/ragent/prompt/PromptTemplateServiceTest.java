package com.nailinai.ragent.prompt;

import com.nailinai.ragent.entity.PromptTemplate;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.mapper.PromptTemplateMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PromptTemplateServiceTest {

    private static final String KEY = PromptTemplateKeys.CHAT_QUERY_REWRITE;

    @Mock
    private PromptTemplateMapper mapper;

    private MutableClock clock;
    private PromptTemplateService service;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        service = new PromptTemplateService(mapper, 60, 5, clock);
    }

    @Test
    @DisplayName("无 ACTIVE 行时使用默认模板，并在 TTL 内不重复查库")
    void noActiveRowFallsBackToDefaultAndCaches() {
        when(mapper.selectActiveByKey(KEY)).thenReturn(null);

        assertThat(service.get(KEY)).isEqualTo(PromptDefaults.get(KEY));
        assertThat(service.get(KEY)).isEqualTo(PromptDefaults.get(KEY));

        verify(mapper, times(1)).selectActiveByKey(KEY);
    }

    @Test
    @DisplayName("ACTIVE 行优先生效")
    void activeRowWins() {
        when(mapper.selectActiveByKey(KEY)).thenReturn(template("custom {{question}}", 3));

        assertThat(service.get(KEY)).isEqualTo("custom {{question}}");
    }

    @Test
    @DisplayName("缓存过期后重新回源")
    void expiredCacheReloads() {
        when(mapper.selectActiveByKey(KEY)).thenReturn(template("v1 {{question}}", 1));
        service.get(KEY);

        clock.advance(Duration.ofSeconds(61));
        when(mapper.selectActiveByKey(KEY)).thenReturn(template("v2 {{question}}", 2));

        assertThat(service.get(KEY)).isEqualTo("v2 {{question}}");
        verify(mapper, times(2)).selectActiveByKey(KEY);
    }

    @Test
    @DisplayName("DB 异常时使用 lastGood，并写短 TTL 负缓存")
    void databaseFailureUsesLastGood() {
        when(mapper.selectActiveByKey(KEY)).thenReturn(template("good {{question}}", 2));
        service.get(KEY);
        clock.advance(Duration.ofSeconds(61));
        when(mapper.selectActiveByKey(KEY)).thenThrow(new RuntimeException("db down"));

        assertThat(service.get(KEY)).isEqualTo("good {{question}}");
        clock.advance(Duration.ofSeconds(1));
        assertThat(service.get(KEY)).isEqualTo("good {{question}}");

        verify(mapper, times(2)).selectActiveByKey(KEY);
    }

    @Test
    @DisplayName("DB 异常且无缓存时使用默认模板，并写短 TTL 负缓存")
    void databaseFailureWithoutCacheUsesDefault() {
        when(mapper.selectActiveByKey(KEY)).thenThrow(new RuntimeException("db down"));

        assertThat(service.get(KEY)).isEqualTo(PromptDefaults.get(KEY));
        clock.advance(Duration.ofSeconds(1));
        assertThat(service.get(KEY)).isEqualTo(PromptDefaults.get(KEY));

        verify(mapper, times(1)).selectActiveByKey(KEY);
    }

    @Test
    @DisplayName("DB 里的非法模板不会进入聊天路径")
    void invalidDbContentFallsBack() {
        when(mapper.selectActiveByKey(KEY)).thenReturn(template("no placeholder", 9));

        assertThat(service.get(KEY)).isEqualTo(PromptDefaults.get(KEY));
    }

    @Test
    @DisplayName("发布校验：缺少必需占位符、未知占位符、空内容均拒绝")
    void publishValidation() {
        assertThatThrownBy(() -> service.publish(KEY, "no placeholder", null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("缺少必需占位符");

        assertThatThrownBy(() -> service.publish(KEY, "{{question}} {{unknown}}", null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不允许的占位符");

        assertThatThrownBy(() -> service.publish(KEY, "  ", null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不能为空");
    }

    @Test
    @DisplayName("发布：归档旧 ACTIVE、插入新版本、checksum 入库、本实例缓存立即生效")
    void publishArchivesAndActivates() {
        String content = "rewrite {{question}}";
        when(mapper.nextVersion(KEY)).thenReturn(4);
        when(mapper.selectByKeyAndVersion(KEY, 4)).thenReturn(template(content, 4));

        PromptTemplate published = service.publish(KEY, content, "  note  ");

        assertThat(published.getVersion()).isEqualTo(4);
        verify(mapper).archiveActive(KEY);
        ArgumentCaptor<PromptTemplate> captor = ArgumentCaptor.forClass(PromptTemplate.class);
        verify(mapper).insert(captor.capture());
        PromptTemplate inserted = captor.getValue();
        assertThat(inserted.getTemplateKey()).isEqualTo(KEY);
        assertThat(inserted.getVersion()).isEqualTo(4);
        assertThat(inserted.getStatus()).isEqualTo("ACTIVE");
        assertThat(inserted.getNote()).isEqualTo("note");
        assertThat(inserted.getChecksum()).hasSize(64);

        assertThat(service.get(KEY)).isEqualTo(content);
        verify(mapper, never()).selectActiveByKey(anyString());
    }

    @Test
    @DisplayName("激活历史版本：归档当前 ACTIVE 并刷新缓存")
    void activateSwitchesVersionAndCaches() {
        PromptTemplate target = template("old {{question}}", 1);
        target.setId(11L);
        PromptTemplate current = template("new {{question}}", 2);
        PromptTemplate saved = template("old {{question}}", 1);
        when(mapper.selectByKeyAndVersion(KEY, 1)).thenReturn(target, saved);
        when(mapper.selectActiveByKey(KEY)).thenReturn(current);

        assertThat(service.activate(KEY, 1).getVersion()).isEqualTo(1);
        verify(mapper).archiveActive(KEY);
        verify(mapper).activate(11L);
        assertThat(service.get(KEY)).isEqualTo("old {{question}}");
    }

    @Test
    @DisplayName("重置：归档 ACTIVE 并回落到默认模板")
    void resetFallsBackToDefault() {
        when(mapper.selectActiveByKey(KEY))
                .thenReturn(template("custom {{question}}", 2))
                .thenReturn(null);
        assertThat(service.get(KEY)).isEqualTo("custom {{question}}");

        service.reset(KEY);

        verify(mapper).archiveActive(KEY);
        assertThat(service.get(KEY)).isEqualTo(PromptDefaults.get(KEY));
        verify(mapper, times(2)).selectActiveByKey(KEY);
    }

    @Test
    @DisplayName("预览：渲染变量并报告缺失变量，不写库")
    void previewRendersAndReportsMissingVariables() {
        PromptTemplateService.PreviewResult result = service.preview(
                KEY, "Q={{question}}", Map.of());

        assertThat(result.rendered()).isEqualTo("Q=");
        assertThat(result.missingVariables()).containsExactly("question");

        PromptTemplateService.PreviewResult rendered = service.preview(
                KEY, "Q={{question}}", Map.of("question", "hello"));
        assertThat(rendered.rendered()).isEqualTo("Q=hello");
        assertThat(rendered.missingVariables()).isEmpty();
        verify(mapper, never()).selectActiveByKey(anyString());
        verify(mapper, never()).insert(any());
    }

    @Test
    @DisplayName("未知 key 返回 404 语义")
    void unknownKeyIsNotFound() {
        assertThatThrownBy(() -> service.get("nope"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Unknown prompt template key");
    }

    @Test
    @DisplayName("提取占位符保留出现顺序并去重")
    void extractsPlaceholders() {
        assertThat(PromptTemplateService.extractPlaceholders("{{b}} {{a}} {{b}}"))
                .containsExactly("b", "a");
    }

    private PromptTemplate template(String content, int version) {
        PromptTemplate template = new PromptTemplate();
        template.setTemplateKey(KEY);
        template.setVersion(version);
        template.setContent(content);
        template.setStatus("ACTIVE");
        return template;
    }

    /** 可推进的测试时钟，避免 sleep 拖慢测试 */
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