package com.nailinai.ragent.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nailinai.ragent.config.ConfigSecretCipher;
import com.nailinai.ragent.config.ConfigSecretMissingException;
import com.nailinai.ragent.dto.request.CreateModelCandidateRequest;
import com.nailinai.ragent.dto.request.UpdateModelCandidateRequest;
import com.nailinai.ragent.dto.response.ModelCandidateResponse;
import com.nailinai.ragent.dto.response.ModelHealthResponse;
import com.nailinai.ragent.dto.response.ModelReloadResponse;
import com.nailinai.ragent.entity.ModelCandidate;
import com.nailinai.ragent.infra.chat.ChatClient;
import com.nailinai.ragent.infra.config.AiProperties;
import com.nailinai.ragent.infra.observability.GenAiTelemetry;
import com.nailinai.ragent.infra.router.EmbeddingRouter;
import com.nailinai.ragent.infra.router.ModelHealthStore;
import com.nailinai.ragent.infra.router.ModelRouter;
import com.nailinai.ragent.infra.router.RoleChatClients;
import com.nailinai.ragent.mapper.ModelCandidateMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ModelCandidateServiceTest {

    private static final String SECRET = Base64.getEncoder()
            .encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));

    @Mock
    private ModelCandidateMapper mapper;
    @Mock
    private ModelRouter modelRouter;
    @Mock
    private RoleChatClients roleChatClients;
    @Mock
    private EmbeddingRouter embeddingRouter;
    @Mock
    private ObjectProvider<GenAiTelemetry> telemetryProvider;

    private AiProperties properties;
    private ConfigSecretCipher cipher;
    private ModelHealthStore healthStore;
    private ModelCandidateService service;

    @BeforeEach
    void setUp() {
        properties = new AiProperties();
        properties.getChat().getCandidates().add(envCandidate("env-provider", "sk-env", "env-model"));
        cipher = new ConfigSecretCipher(SECRET);
        healthStore = new ModelHealthStore();
        service = serviceWith(cipher);
        lenient().when(telemetryProvider.getIfAvailable()).thenReturn(null);
    }

    @Test
    @DisplayName("缺少 APP_CONFIG_SECRET 时拒绝写入密钥")
    void createRequiresSecret() {
        ModelCandidateService noSecret = serviceWith(new ConfigSecretCipher(""));
        CreateModelCandidateRequest request = createRequest();

        assertThatThrownBy(() -> noSecret.create(request))
                .isInstanceOf(ConfigSecretMissingException.class);
        verify(mapper, never()).insert(any());
    }

    @Test
    @DisplayName("创建：先插入拿 id，再加密写回，响应只含掩码")
    void createEncryptsKeyAndReturnsMask() {
        CreateModelCandidateRequest request = createRequest();
        doAnswer(invocation -> {
            ModelCandidate candidate = invocation.getArgument(0);
            candidate.setId(10L);
            return 1;
        }).when(mapper).insert(any());
        ModelCandidate saved = row(10L, ModelCandidate.ROLE_PRIMARY, "db-provider", "db-model", null);
        saved.setApiKeyMask("sk-r****7890");
        when(mapper.selectById(10L)).thenReturn(saved);

        ModelCandidateResponse response = service.create(request);

        assertThat(response.getId()).isEqualTo(10L);
        assertThat(response.getApiKeyMask()).isEqualTo("sk-r****7890");
        ArgumentCaptor<String> encrypted = ArgumentCaptor.forClass(String.class);
        verify(mapper).updateApiKey(eq(10L), encrypted.capture(), eq("sk-r****7890"));
        assertThat(encrypted.getValue()).startsWith("v1:");
        assertThat(encrypted.getValue()).doesNotContain("sk-rag-1234567890");
    }

    @Test
    @DisplayName("更新：clearApiKey 清空密文与掩码")
    void updateCanClearApiKey() {
        ModelCandidate existing = row(1L, ModelCandidate.ROLE_PRIMARY, "p", "m", "v1:cipher");
        existing.setApiKeyMask("sk-r****7890");
        ModelCandidate saved = row(1L, ModelCandidate.ROLE_PRIMARY, "p", "m", null);
        saved.setApiKeyMask(null);
        when(mapper.selectById(1L)).thenReturn(existing, saved);

        UpdateModelCandidateRequest request = updateRequest();
        request.setClearApiKey(true);

        ModelCandidateResponse response = service.update(1L, request);

        assertThat(response.getApiKeyMask()).isNull();
        verify(mapper).updateApiKey(1L, null, null);
    }

    @Test
    @DisplayName("reload：DB 行按 role 覆盖 env，返回计数")
    void reloadUsesDbCandidatesAndRoles() {
        ModelCandidate primary = row(1L, ModelCandidate.ROLE_PRIMARY, "db-primary", "db-model",
                cipher.encrypt("sk-db-primary", 1L));
        ModelCandidate utility = row(2L, ModelCandidate.ROLE_UTILITY, "db-utility", "util-model",
                cipher.encrypt("sk-db-utility", 2L));
        when(mapper.selectEnabled()).thenReturn(List.of(primary, utility));

        ModelReloadResponse response = service.reload();

        assertThat(response.getSource()).isEqualTo("db");
        assertThat(response.getPrimaryCount()).isEqualTo(1);
        assertThat(response.getRoleCounts()).containsEntry(ModelCandidate.ROLE_UTILITY, 1);
        verify(modelRouter).reloadChatCandidates(anyList());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, ChatClient>> roleCaptor =
                ArgumentCaptor.forClass((Class) Map.class);
        verify(roleChatClients).reload(roleCaptor.capture());
        assertThat(roleCaptor.getValue()).containsKey(ModelCandidate.ROLE_UTILITY);
    }

    @Test
    @DisplayName("reload：DB 无启用行时回到 env")
    void reloadFallsBackToEnv() {
        when(mapper.selectEnabled()).thenReturn(List.of());

        ModelReloadResponse response = service.reload();

        assertThat(response.getSource()).isEqualTo("env");
        assertThat(response.getPrimaryCount()).isEqualTo(1);
        verify(modelRouter).reloadChatCandidates(anyList());
        verify(roleChatClients).reload(anyMap());
    }

    @Test
    @DisplayName("reload：有 DB 密文但 secret 缺失时 fail-closed")
    void reloadRequiresSecretWhenCipherPresent() {
        ModelCandidate primary = row(1L, ModelCandidate.ROLE_PRIMARY, "db-primary", "db-model",
                cipher.encrypt("sk-db-primary", 1L));
        when(mapper.selectEnabled()).thenReturn(List.of(primary));
        ModelCandidateService noSecret = serviceWith(new ConfigSecretCipher(""));

        assertThatThrownBy(noSecret::reload)
                .isInstanceOf(ConfigSecretMissingException.class);
        verifyNoInteractions(modelRouter, roleChatClients);
    }

    @Test
    @DisplayName("启动加载：DB 不可达只告警，保留 env")
    void startupDatabaseFailureKeepsEnv() {
        when(mapper.selectEnabled()).thenThrow(new RuntimeException("db down"));

        assertThatCode(service::reloadAtStartup).doesNotThrowAnyException();
        verifyNoInteractions(modelRouter, roleChatClients);
    }

    @Test
    @DisplayName("启动加载：DB 有行则 reload；缺 secret 抛出导致启动失败")
    void startupWithRowsReloadsOrFailsClosed() {
        ModelCandidate primary = row(1L, ModelCandidate.ROLE_PRIMARY, "db-primary", "db-model",
                cipher.encrypt("sk-db-primary", 1L));
        when(mapper.selectEnabled()).thenReturn(List.of(primary));

        service.reloadAtStartup();
        verify(modelRouter).reloadChatCandidates(anyList());

        ModelCandidateService noSecret = serviceWith(new ConfigSecretCipher(""));
        assertThatThrownBy(noSecret::reloadAtStartup)
                .isInstanceOf(ConfigSecretMissingException.class);
    }

    @Test
    @DisplayName("健康状态：DB 行展示熔断状态；无行时展示 env")
    void healthShowsDbAndEnv() {
        ModelCandidate row = row(1L, ModelCandidate.ROLE_PRIMARY, "p", "m", null);
        when(mapper.selectAll()).thenReturn(List.of(row));

        ModelHealthResponse dbHealth = service.health();
        assertThat(dbHealth.getSource()).isEqualTo("db");
        assertThat(dbHealth.getItems()).hasSize(1);
        assertThat(dbHealth.getItems().get(0).getCircuitState()).isEqualTo("CLOSED");

        when(mapper.selectAll()).thenReturn(List.of());
        ModelHealthResponse envHealth = service.health();
        assertThat(envHealth.getSource()).isEqualTo("env");
        assertThat(envHealth.getItems())
                .extracting(ModelHealthResponse.Item::getProvider)
                .contains("env-provider");
    }

    @Test
    @DisplayName("reload：DB 向量行覆盖 env 并重建 Embedding 路由")
    void reloadUsesDbEmbeddingCandidate() {
        ModelCandidate embedding = new ModelCandidate();
        embedding.setId(3L);
        embedding.setRole(ModelCandidate.ROLE_EMBEDDING);
        embedding.setProvider("db-embedding");
        embedding.setBaseUrl("https://db.example.com/v1");
        embedding.setModel("embed-model");
        embedding.setApiKeyCipher(cipher.encrypt("sk-embed", 3L));
        embedding.setApiKeyMask("sk-e****mbed");
        embedding.setCapability(ModelCandidate.CAPABILITY_EMBEDDING);
        embedding.setProtocol(ModelCandidate.PROTOCOL_OPENAI);
        embedding.setDimension(1024);
        embedding.setPriority(100);
        embedding.setEnabled(true);
        when(mapper.selectEnabled()).thenReturn(List.of(embedding));

        ModelReloadResponse response = service.reload();

        assertThat(response.getEmbeddingCount()).isEqualTo(1);
        verify(embeddingRouter).reloadCandidates(anyList());
    }

    @Test
    @DisplayName("向量候选维度与 pgvector 列不一致时拒绝保存")
    void embeddingDimensionMustMatchColumn() {
        CreateModelCandidateRequest request = new CreateModelCandidateRequest();
        request.setRole(ModelCandidate.ROLE_EMBEDDING);
        request.setProvider("embedding-provider");
        request.setBaseUrl("https://example.com/v1");
        request.setApiKey("sk-embedding");
        request.setModel("embed-model");
        request.setCapability(ModelCandidate.CAPABILITY_EMBEDDING);
        request.setProtocol(ModelCandidate.PROTOCOL_OPENAI);
        request.setDimension(1536);

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(com.nailinai.ragent.framework.common.BusinessException.class)
                .hasMessageContaining("embedding dimension must be 1024");
        verify(mapper, never()).insert(any());
    }

    @Test
    @DisplayName("向量候选不允许 Anthropic 协议")
    void embeddingRejectsAnthropic() {
        CreateModelCandidateRequest request = new CreateModelCandidateRequest();
        request.setRole(ModelCandidate.ROLE_EMBEDDING);
        request.setProvider("embedding-provider");
        request.setBaseUrl("https://example.com/v1");
        request.setApiKey("sk-embedding");
        request.setModel("embed-model");
        request.setCapability(ModelCandidate.CAPABILITY_EMBEDDING);
        request.setProtocol(ModelCandidate.PROTOCOL_ANTHROPIC);
        request.setDimension(1024);

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(com.nailinai.ragent.framework.common.BusinessException.class)
                .hasMessageContaining("OPENAI protocol");
        verify(mapper, never()).insert(any());
    }

    private ModelCandidateService serviceWith(ConfigSecretCipher secretCipher) {
        return new ModelCandidateService(mapper, secretCipher, properties, new ObjectMapper(),
                modelRouter, roleChatClients, embeddingRouter, healthStore, telemetryProvider, 1024);
    }

    private CreateModelCandidateRequest createRequest() {
        CreateModelCandidateRequest request = new CreateModelCandidateRequest();
        request.setRole(ModelCandidate.ROLE_PRIMARY);
        request.setProvider("db-provider");
        request.setBaseUrl("https://example.com/v1");
        request.setApiKey("sk-rag-1234567890");
        request.setModel("db-model");
        return request;
    }

    private UpdateModelCandidateRequest updateRequest() {
        UpdateModelCandidateRequest request = new UpdateModelCandidateRequest();
        request.setRole(ModelCandidate.ROLE_PRIMARY);
        request.setProvider("p");
        request.setBaseUrl("https://example.com/v1");
        request.setModel("m");
        return request;
    }

    private AiProperties.Candidate envCandidate(String provider, String apiKey, String model) {
        AiProperties.Candidate candidate = new AiProperties.Candidate();
        candidate.setProvider(provider);
        candidate.setBaseUrl("https://env.example.com/v1");
        candidate.setApiKey(apiKey);
        candidate.setModel(model);
        return candidate;
    }

    private ModelCandidate row(long id, String role, String provider, String model, String cipherText) {
        ModelCandidate row = new ModelCandidate();
        row.setId(id);
        row.setRole(role);
        row.setProvider(provider);
        row.setBaseUrl("https://db.example.com/v1");
        row.setModel(model);
        row.setApiKeyCipher(cipherText);
        row.setApiKeyMask("sk-r****7890");
        row.setPriority(100);
        row.setEnabled(true);
        return row;
    }
}