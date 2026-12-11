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
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.infra.chat.ChatClient;
import com.nailinai.ragent.infra.chat.ChatClientFactory;
import com.nailinai.ragent.infra.config.AiProperties;
import com.nailinai.ragent.infra.embedding.EmbeddingClient;
import com.nailinai.ragent.infra.embedding.EmbeddingClientFactory;
import com.nailinai.ragent.infra.observability.GenAiTelemetry;
import com.nailinai.ragent.infra.router.EmbeddingRouter;
import com.nailinai.ragent.infra.router.ModelHealthStore;
import com.nailinai.ragent.infra.router.ModelRouter;
import com.nailinai.ragent.infra.router.RoleChatClients;
import com.nailinai.ragent.mapper.ModelCandidateMapper;
import com.nailinai.ragent.user.context.UserIdHolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 模型候选的 DB 管理与运行时重载（Chat + Embedding）。
 *
 * <p><b>来源合并</b>：DB 有启用行时按 role/capability 覆盖 env；某个能力没有 DB 行时继续用 env。
 * 所有 DB 行都被删除/禁用时 reload 回到 env。</p>
 *
 * <p><b>协议</b>：CHAT 能力支持 OPENAI / ANTHROPIC；EMBEDDING 只支持 OpenAI 兼容协议，
 * 且维度必须与 {@code app.rag.embedding-dim}（pgvector 列）一致。</p>
 *
 * <p><b>密钥</b>：只存 AES-GCM 密文与掩码；写入/解密要求 {@code APP_CONFIG_SECRET}，
 * 缺失时抛 {@link ConfigSecretMissingException}（控制器 503、启动期 fail-closed）。</p>
 *
 * <p><b>生效</b>：管理端保存后由控制器调用 {@link #reload()} 自动生效；
 * 启动期有 DB 行则自动 reload；DB 读取异常回落 env，不阻塞启动。</p>
 */
@Service
public class ModelCandidateService {

    private static final Logger log = LoggerFactory.getLogger(ModelCandidateService.class);

    private static final Set<String> CHAT_ROLES = Set.of(
            ModelCandidate.ROLE_PRIMARY, ModelCandidate.ROLE_UTILITY, ModelCandidate.ROLE_JUDGE);
    private static final Set<String> ROLES = Set.of(
            ModelCandidate.ROLE_PRIMARY, ModelCandidate.ROLE_UTILITY,
            ModelCandidate.ROLE_JUDGE, ModelCandidate.ROLE_EMBEDDING);
    /** 需要独立角色路由的角色；primary 是主路由本身，不能放进 RoleChatClients map。 */
    private static final Set<String> ROLE_CLIENTS = Set.of(
            ModelCandidate.ROLE_UTILITY, ModelCandidate.ROLE_JUDGE);
    private static final Set<String> CAPABILITIES = Set.of(
            ModelCandidate.CAPABILITY_CHAT, ModelCandidate.CAPABILITY_EMBEDDING);
    private static final Set<String> PROTOCOLS = Set.of(
            ModelCandidate.PROTOCOL_OPENAI, ModelCandidate.PROTOCOL_ANTHROPIC);

    private final ModelCandidateMapper mapper;
    private final ConfigSecretCipher cipher;
    private final AiProperties properties;
    private final ObjectMapper objectMapper;
    private final ModelRouter modelRouter;
    private final RoleChatClients roleChatClients;
    private final EmbeddingRouter embeddingRouter;
    private final ModelHealthStore healthStore;
    private final ObjectProvider<GenAiTelemetry> telemetryProvider;
    private final int embeddingDim;

    public ModelCandidateService(ModelCandidateMapper mapper,
                                 ConfigSecretCipher cipher,
                                 AiProperties properties,
                                 ObjectMapper objectMapper,
                                 @Qualifier("chatClient") ChatClient chatClient,
                                 RoleChatClients roleChatClients,
                                 EmbeddingClient embeddingClient,
                                 ModelHealthStore healthStore,
                                 ObjectProvider<GenAiTelemetry> telemetryProvider,
                                 @Value("${app.rag.embedding-dim:1024}") int embeddingDim) {
        this.mapper = mapper;
        this.cipher = cipher;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.modelRouter = requireModelRouter(chatClient);
        this.roleChatClients = roleChatClients;
        this.embeddingRouter = requireEmbeddingRouter(embeddingClient);
        this.healthStore = healthStore;
        this.telemetryProvider = telemetryProvider;
        this.embeddingDim = embeddingDim;
    }

    private static ModelRouter requireModelRouter(ChatClient chatClient) {
        if (chatClient instanceof ModelRouter router) {
            return router;
        }
        throw new IllegalStateException("chatClient bean must be a ModelRouter for runtime reload");
    }

    private static EmbeddingRouter requireEmbeddingRouter(EmbeddingClient embeddingClient) {
        if (embeddingClient instanceof EmbeddingRouter router) {
            return router;
        }
        throw new IllegalStateException("embeddingClient bean must be an EmbeddingRouter for runtime reload");
    }

    public List<ModelCandidateResponse> list() {
        return mapper.selectAll().stream().map(this::toResponse).toList();
    }

    @Transactional
    public ModelCandidateResponse create(CreateModelCandidateRequest request) {
        requireText(request.getApiKey(), "apiKey is required");
        cipher.requireConfigured();
        ModelCandidate candidate = new ModelCandidate();
        applyCommon(candidate, request.getRole(), request.getProvider(), request.getBaseUrl(),
                request.getModel(), request.getProtocol(), request.getCapability(), request.getDimension(),
                request.getPriority(), request.getEnabled());
        candidate.setApiKeyMask(ConfigSecretCipher.mask(request.getApiKey()));
        candidate.setCreatedBy(UserIdHolder.get());
        try {
            mapper.insert(candidate);
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessException(ErrorCode.CONFLICT,
                    "model candidate already exists for role/provider/model");
        }
        String encrypted = cipher.encrypt(request.getApiKey().trim(), candidate.getId());
        mapper.updateApiKey(candidate.getId(), encrypted, ConfigSecretCipher.mask(request.getApiKey()));
        return toResponse(mapper.selectById(candidate.getId()));
    }

    @Transactional
    public ModelCandidateResponse update(Long id, UpdateModelCandidateRequest request) {
        ModelCandidate existing = require(id);
        ModelCandidate candidate = new ModelCandidate();
        candidate.setId(id);
        applyCommon(candidate, request.getRole(), request.getProvider(), request.getBaseUrl(),
                request.getModel(), request.getProtocol(), request.getCapability(), request.getDimension(),
                request.getPriority(), request.getEnabled());
        boolean keyChanged = false;
        if (request.isClearApiKey()) {
            candidate.setApiKeyCipher(null);
            candidate.setApiKeyMask(null);
            keyChanged = true;
        } else if (StringUtils.hasText(request.getApiKey())) {
            cipher.requireConfigured();
            candidate.setApiKeyCipher(cipher.encrypt(request.getApiKey().trim(), id));
            candidate.setApiKeyMask(ConfigSecretCipher.mask(request.getApiKey()));
            keyChanged = true;
        } else {
            candidate.setApiKeyCipher(existing.getApiKeyCipher());
            candidate.setApiKeyMask(existing.getApiKeyMask());
        }
        try {
            mapper.update(candidate);
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessException(ErrorCode.CONFLICT,
                    "model candidate already exists for role/provider/model");
        }
        if (keyChanged) {
            mapper.updateApiKey(id, candidate.getApiKeyCipher(), candidate.getApiKeyMask());
        }
        return toResponse(mapper.selectById(id));
    }

    @Transactional
    public void delete(Long id) {
        require(id);
        mapper.deleteById(id);
    }

    /**
     * 显式热重载：DB 有启用行则按 role/capability 覆盖 env；没有则回到 env。
     * DB 读取/解密失败抛业务异常（不静默保留旧路由）。
     *
     * <p>synchronized：两个管理员同时保存时，避免 chat/role/embedding 三处路由
     * 各自原子替换却组合出「新 chat + 旧 embedding」的中间态。</p>
     */
    public synchronized ModelReloadResponse reload() {
        List<ModelCandidate> rows;
        try {
            rows = mapper.selectEnabled();
        } catch (RuntimeException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "failed to load model candidates");
        }
        if (rows.isEmpty()) {
            return applyEnv();
        }
        return applyRows(rows);
    }

    /**
     * 启动期自动加载：DB 不可达时回落 env；读到 DB 行但密钥缺失时抛出，
     * 由 Spring 启动失败（fail-closed），避免静默用错模型。
     */
    public void reloadAtStartup() {
        List<ModelCandidate> rows;
        try {
            rows = mapper.selectEnabled();
        } catch (RuntimeException ex) {
            log.warn("Failed to load model candidates from DB at startup, keeping env config: {}",
                    ex.getMessage());
            return;
        }
        if (rows.isEmpty()) {
            log.info("No enabled model candidates in DB; keeping env config");
            return;
        }
        ModelReloadResponse result = applyRows(rows);
        log.info("Model candidates loaded from DB at startup: source={}, primary={}, embedding={}, roles={}",
                result.getSource(), result.getPrimaryCount(), result.getEmbeddingCount(), result.getRoleCounts());
    }

    public ModelHealthResponse health() {
        List<ModelCandidate> rows;
        try {
            rows = mapper.selectAll();
        } catch (RuntimeException ex) {
            log.warn("Failed to load model candidates for health, showing env: {}", ex.getMessage());
            rows = List.of();
        }
        if (rows.isEmpty()) {
            return ModelHealthResponse.builder()
                    .source("env")
                    .items(envHealthItems())
                    .build();
        }
        List<ModelHealthResponse.Item> items = rows.stream()
                .map(row -> ModelHealthResponse.Item.builder()
                        .id(row.getId())
                        .role(row.getRole())
                        .provider(row.getProvider())
                        .model(row.getModel())
                        .protocol(row.getProtocol())
                        .capability(normalizeCapability(row.getCapability()))
                        .dimension(row.getDimension())
                        .enabled(row.getEnabled())
                        .circuitState(healthStore.getState(healthKeyForRow(row)).name())
                        .build())
                .toList();
        return ModelHealthResponse.builder().source("db").items(items).build();
    }

    private ModelReloadResponse applyEnv() {
        List<ChatClient> primaryClients = buildClients(validCandidates(
                properties.getChat().getCandidates(), "env primary"));
        if (primaryClients.isEmpty()) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "no valid chat candidates available");
        }
        Map<String, List<AiProperties.Candidate>> envRoleSpecs =
                new LinkedHashMap<>(properties.getChat().getRoles());
        envRoleSpecs.keySet().retainAll(ROLE_CLIENTS);
        Map<String, Integer> roleCounts = new LinkedHashMap<>();
        Map<String, ChatClient> roleClients = buildRoleClients(envRoleSpecs, roleCounts);
        modelRouter.reloadChatCandidates(primaryClients);
        roleChatClients.reload(roleClients);

        List<AiProperties.Candidate> envEmbedding =
                validCandidates(properties.getEmbedding().getCandidates(), "env embedding");
        reloadEmbedding(envEmbedding);
        return ModelReloadResponse.builder()
                .source("env")
                .primaryCount(primaryClients.size())
                .embeddingCount(envEmbedding.size())
                .roleCounts(roleCounts)
                .warnings(List.of())
                .build();
    }

    private ModelReloadResponse applyRows(List<ModelCandidate> rows) {
        boolean needsSecret = rows.stream()
                .anyMatch(row -> StringUtils.hasText(row.getApiKeyCipher()));
        if (needsSecret) {
            cipher.requireConfigured();
        }

        Map<String, List<AiProperties.Candidate>> dbByRole = new LinkedHashMap<>();
        List<AiProperties.Candidate> dbEmbedding = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        for (ModelCandidate row : rows) {
            validateRow(row);
            String capability = normalizeCapability(row.getCapability());
            String apiKey = "";
            if (StringUtils.hasText(row.getApiKeyCipher())) {
                try {
                    apiKey = cipher.decrypt(row.getApiKeyCipher(), row.getId());
                } catch (RuntimeException ex) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST,
                            "failed to decrypt api key for model candidate id=" + row.getId());
                }
            }
            if (!StringUtils.hasText(apiKey)) {
                warnings.add("candidate id=" + row.getId() + " has no api key and is skipped");
                continue;
            }
            AiProperties.Candidate spec = new AiProperties.Candidate();
            spec.setProvider(row.getProvider().trim());
            spec.setBaseUrl(row.getBaseUrl().trim());
            spec.setModel(row.getModel().trim());
            spec.setApiKey(apiKey);
            spec.setProtocol(normalizeProtocol(row.getProtocol()));
            spec.setDimension(row.getDimension());
            if (ModelCandidate.CAPABILITY_EMBEDDING.equals(capability)) {
                dbEmbedding.add(spec);
            } else {
                dbByRole.computeIfAbsent(row.getRole(), key -> new ArrayList<>()).add(spec);
            }
        }

        List<AiProperties.Candidate> envPrimary = validCandidates(
                properties.getChat().getCandidates(), "env primary");
        List<AiProperties.Candidate> dbPrimary = validCandidates(
                dbByRole.getOrDefault(ModelCandidate.ROLE_PRIMARY, List.of()), "primary from db");
        List<AiProperties.Candidate> primarySpecs = dbPrimary.isEmpty() ? envPrimary : dbPrimary;
        List<ChatClient> primaryClients = buildClients(primarySpecs);
        if (primaryClients.isEmpty()) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "no valid chat candidates available");
        }

        Map<String, List<AiProperties.Candidate>> roleSpecs = new LinkedHashMap<>(properties.getChat().getRoles());
        Set<String> envRoles = new LinkedHashSet<>(roleSpecs.keySet());
        Set<String> dbRoleUsed = new LinkedHashSet<>();
        dbByRole.forEach((role, specs) -> {
            if (!ROLE_CLIENTS.contains(role)) {
                return;
            }
            List<AiProperties.Candidate> valid = validCandidates(specs, "role " + role);
            if (!valid.isEmpty()) {
                roleSpecs.put(role, valid);
                dbRoleUsed.add(role);
            }
        });
        // 已知但既无 DB 行也无 env 配置的角色不装配，运行时自然回落 primary
        roleSpecs.keySet().retainAll(ROLE_CLIENTS);
        Map<String, Integer> roleCounts = new LinkedHashMap<>();
        Map<String, ChatClient> roleClients = buildRoleClients(roleSpecs, roleCounts);

        modelRouter.reloadChatCandidates(primaryClients);
        roleChatClients.reload(roleClients);

        List<AiProperties.Candidate> validDbEmbedding =
                validCandidates(dbEmbedding, "embedding from db");
        List<AiProperties.Candidate> envEmbedding =
                validCandidates(properties.getEmbedding().getCandidates(), "env embedding");
        List<AiProperties.Candidate> embeddingSpecs =
                validDbEmbedding.isEmpty() ? envEmbedding : validDbEmbedding;
        reloadEmbedding(embeddingSpecs);

        boolean dbPrimaryUsed = !dbPrimary.isEmpty();
        boolean envRoleUsed = envRoles.stream().anyMatch(role -> !dbRoleUsed.contains(role));
        String source = dbPrimaryUsed && !envRoleUsed ? "db" : "mixed";
        return ModelReloadResponse.builder()
                .source(source)
                .primaryCount(primaryClients.size())
                .embeddingCount(embeddingSpecs.size())
                .roleCounts(roleCounts)
                .warnings(List.copyOf(warnings))
                .build();
    }

    private Map<String, ChatClient> buildRoleClients(Map<String, List<AiProperties.Candidate>> roleSpecs,
                                                     Map<String, Integer> counts) {
        Map<String, ChatClient> roleClients = new LinkedHashMap<>();
        roleSpecs.forEach((role, specs) -> {
            List<ChatClient> clients = buildClients(validCandidates(specs, "role " + role));
            if (!clients.isEmpty()) {
                roleClients.put(role, new ModelRouter(
                        clients, healthStore, telemetryProvider.getIfAvailable()));
                counts.put(role, clients.size());
            }
        });
        return roleClients;
    }

    private List<ChatClient> buildClients(List<AiProperties.Candidate> candidates) {
        List<ChatClient> clients = new ArrayList<>(candidates.size());
        for (AiProperties.Candidate candidate : candidates) {
            clients.add(ChatClientFactory.create(candidate, properties, objectMapper));
        }
        return clients;
    }

    private void reloadEmbedding(List<AiProperties.Candidate> specs) {
        List<EmbeddingClient> clients = new ArrayList<>(specs.size());
        for (AiProperties.Candidate spec : specs) {
            clients.add(EmbeddingClientFactory.create(spec, properties, objectMapper));
        }
        if (!clients.isEmpty()) {
            embeddingRouter.reloadCandidates(clients);
        }
    }

    private List<AiProperties.Candidate> validCandidates(List<AiProperties.Candidate> candidates,
                                                        String source) {
        List<AiProperties.Candidate> valid = new ArrayList<>();
        for (AiProperties.Candidate candidate : candidates) {
            if (!StringUtils.hasText(candidate.getProvider())
                    || !StringUtils.hasText(candidate.getBaseUrl())
                    || !StringUtils.hasText(candidate.getApiKey())
                    || !StringUtils.hasText(candidate.getModel())) {
                log.warn("Skip model candidate {} from {} due to missing provider/base-url/api-key/model",
                        candidate.getProvider(), source);
                continue;
            }
            valid.add(candidate);
        }
        return valid;
    }

    private List<ModelHealthResponse.Item> envHealthItems() {
        List<ModelHealthResponse.Item> items = new ArrayList<>();
        for (AiProperties.Candidate candidate : properties.getChat().getCandidates()) {
            items.add(envHealthItem(ModelCandidate.ROLE_PRIMARY, candidate));
        }
        properties.getChat().getRoles().forEach((role, candidates) -> {
            if (!ROLES.contains(role)) {
                return;
            }
            candidates.forEach(candidate -> items.add(envHealthItem(role, candidate)));
        });
        for (AiProperties.Candidate candidate : properties.getEmbedding().getCandidates()) {
            items.add(ModelHealthResponse.Item.builder()
                    .role(ModelCandidate.ROLE_EMBEDDING)
                    .provider(candidate.getProvider())
                    .model(candidate.getModel())
                    .protocol(normalizeProtocol(candidate.getProtocol()))
                    .capability(ModelCandidate.CAPABILITY_EMBEDDING)
                    .dimension(candidate.getDimension() == null ? embeddingDim : candidate.getDimension())
                    .enabled(true)
                    .circuitState(healthStore.getState(
                            ModelHealthStore.embeddingKey(candidate.getProvider(), candidate.getModel())).name())
                    .build());
        }
        return items;
    }

    private ModelHealthResponse.Item envHealthItem(String role, AiProperties.Candidate candidate) {
        return ModelHealthResponse.Item.builder()
                .role(role)
                .provider(candidate.getProvider())
                .model(candidate.getModel())
                .protocol(normalizeProtocol(candidate.getProtocol()))
                .capability(ModelCandidate.CAPABILITY_CHAT)
                .enabled(true)
                .circuitState(healthStore.getState(ModelHealthStore.chatKey(candidate.getProvider(), candidate.getModel())).name())
                .build();
    }

    private void validateRow(ModelCandidate row) {
        if (row == null || !ROLES.contains(row.getRole())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "invalid role on model candidate id=" + (row == null ? "null" : row.getId()));
        }
        if (!StringUtils.hasText(row.getProvider())
                || !StringUtils.hasText(row.getBaseUrl())
                || !StringUtils.hasText(row.getModel())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "model candidate id=" + row.getId() + " is missing provider/base-url/model");
        }
        String capability = normalizeCapability(row.getCapability());
        String protocol = normalizeProtocol(row.getProtocol());
        if (ModelCandidate.CAPABILITY_EMBEDDING.equals(capability)) {
            requireEmbeddingSpec(row.getId(), row.getRole(), protocol, row.getDimension());
        } else if (ModelCandidate.CAPABILITY_CHAT.equals(capability)) {
            if (!CHAT_ROLES.contains(row.getRole())) {
                throw new BusinessException(ErrorCode.BAD_REQUEST,
                        "chat capability requires role primary/utility/judge on model candidate id=" + row.getId());
            }
        } else {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "unsupported capability on model candidate id=" + row.getId() + ": " + capability);
        }
    }

    private void applyCommon(ModelCandidate candidate,
                             String role,
                             String provider,
                             String baseUrl,
                             String model,
                             String protocol,
                             String capability,
                             Integer dimension,
                             Integer priority,
                             Boolean enabled) {
        requireRole(role);
        requireText(provider, "provider is required");
        requireText(baseUrl, "baseUrl is required");
        requireText(model, "model is required");
        String normalizedProtocol = normalizeProtocol(protocol);
        String normalizedCapability = normalizeCapability(capability);
        if (!PROTOCOLS.contains(normalizedProtocol)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "protocol must be OPENAI or ANTHROPIC");
        }
        if (!CAPABILITIES.contains(normalizedCapability)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "capability must be CHAT or EMBEDDING");
        }
        if (ModelCandidate.CAPABILITY_EMBEDDING.equals(normalizedCapability)) {
            requireEmbeddingSpec(null, role, normalizedProtocol, dimension);
        } else {
            if (!CHAT_ROLES.contains(role)) {
                throw new BusinessException(ErrorCode.BAD_REQUEST,
                        "chat capability requires role primary/utility/judge");
            }
            dimension = null;
        }
        candidate.setRole(role);
        candidate.setProvider(provider.trim());
        candidate.setBaseUrl(baseUrl.trim());
        candidate.setModel(model.trim());
        candidate.setProtocol(normalizedProtocol);
        candidate.setCapability(normalizedCapability);
        candidate.setDimension(dimension);
        candidate.setPriority(priority == null ? 100 : Math.max(1, priority));
        candidate.setEnabled(enabled == null || enabled);
    }

    /** EMBEDDING 能力只接受 OpenAI 兼容协议，且维度必须与 pgvector 列一致。 */
    private void requireEmbeddingSpec(Long id, String role, String protocol, Integer dimension) {
        String prefix = id == null ? "" : "model candidate id=" + id + ": ";
        if (!ModelCandidate.ROLE_EMBEDDING.equals(role)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    prefix + "embedding capability requires role=embedding");
        }
        if (!ModelCandidate.PROTOCOL_OPENAI.equals(protocol)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    prefix + "embedding capability only supports the OPENAI protocol");
        }
        if (dimension == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    prefix + "dimension is required for embedding capability");
        }
        if (dimension != embeddingDim) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    prefix + "embedding dimension must be " + embeddingDim
                            + " to match the pgvector column (got " + dimension + ")");
        }
    }

    private void requireRole(String role) {
        if (!ROLES.contains(role)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "role must be primary, utility, judge or embedding");
        }
    }

    private String normalizeCapability(String capability) {
        if (!StringUtils.hasText(capability)) {
            return ModelCandidate.CAPABILITY_CHAT;
        }
        return capability.trim().toUpperCase(java.util.Locale.ROOT);
    }

    private String normalizeProtocol(String protocol) {
        if (!StringUtils.hasText(protocol)) {
            return ModelCandidate.PROTOCOL_OPENAI;
        }
        return protocol.trim().toUpperCase(java.util.Locale.ROOT);
    }

    private String healthKeyForRow(ModelCandidate row) {
        if (ModelCandidate.CAPABILITY_EMBEDDING.equals(normalizeCapability(row.getCapability()))) {
            return ModelHealthStore.embeddingKey(row.getProvider(), row.getModel());
        }
        return ModelHealthStore.chatKey(row.getProvider(), row.getModel());
    }

    private void requireText(String value, String message) {
        if (!StringUtils.hasText(value)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, message);
        }
    }

    private ModelCandidate require(Long id) {
        ModelCandidate candidate = id == null ? null : mapper.selectById(id);
        if (candidate == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "model candidate not found");
        }
        return candidate;
    }

    private ModelCandidateResponse toResponse(ModelCandidate candidate) {
        return ModelCandidateResponse.builder()
                .id(candidate.getId())
                .role(candidate.getRole())
                .provider(candidate.getProvider())
                .baseUrl(candidate.getBaseUrl())
                .model(candidate.getModel())
                .protocol(normalizeProtocol(candidate.getProtocol()))
                .capability(normalizeCapability(candidate.getCapability()))
                .dimension(candidate.getDimension())
                .apiKeyMask(candidate.getApiKeyMask())
                .priority(candidate.getPriority())
                .enabled(candidate.getEnabled())
                .createdBy(candidate.getCreatedBy())
                .createdAt(candidate.getCreatedAt())
                .updatedAt(candidate.getUpdatedAt())
                .build();
    }
}
