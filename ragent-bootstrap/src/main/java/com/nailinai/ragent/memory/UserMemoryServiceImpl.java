package com.nailinai.ragent.memory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nailinai.ragent.entity.UserMemory;
import com.nailinai.ragent.infra.chat.ChatClient;
import com.nailinai.ragent.infra.router.RoleChatClients;
import com.nailinai.ragent.mapper.UserMemoryMapper;
import com.nailinai.ragent.prompt.PromptDefaults;
import com.nailinai.ragent.prompt.PromptTemplateKeys;
import com.nailinai.ragent.prompt.PromptTemplateService;
import com.nailinai.ragent.user.context.UserIdHolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 长期记忆：从完成对话中抽取偏好/事实，注入 Planner 系统提示。
 *
 * <p><b>默认关闭抽取</b>（{@code app.memory.extraction-enabled=false}），避免每轮多付一次 LLM；
 * 开启后走 utility 角色模型，异步执行，失败静默。注入侧有字符上限，防止记忆把系统提示撑大。</p>
 */
@Service
public class UserMemoryServiceImpl implements UserMemoryService {

    private static final Logger log = LoggerFactory.getLogger(UserMemoryServiceImpl.class);

    private final UserMemoryMapper userMemoryMapper;
    private final ChatClient chatClient;
    private final ObjectMapper objectMapper;
    private final boolean promptEnabled;
    private final boolean extractionEnabled;
    private final int maxPromptChars;
    private final int maxMemories;
    private RoleChatClients roleChatClients;
    /** Prompt 配置中心；单测直接 new 时为 null，回落到 PromptDefaults */
    private PromptTemplateService promptTemplateService;

    public UserMemoryServiceImpl(UserMemoryMapper userMemoryMapper,
                                 ChatClient chatClient,
                                 ObjectMapper objectMapper,
                                 @Value("${app.memory.prompt-enabled:true}") boolean promptEnabled,
                                 @Value("${app.memory.extraction-enabled:false}") boolean extractionEnabled,
                                 @Value("${app.memory.max-prompt-chars:1200}") int maxPromptChars,
                                 @Value("${app.memory.max-memories:10}") int maxMemories) {
        this.userMemoryMapper = userMemoryMapper;
        this.chatClient = chatClient;
        this.objectMapper = objectMapper;
        this.promptEnabled = promptEnabled;
        this.extractionEnabled = extractionEnabled;
        this.maxPromptChars = Math.max(200, maxPromptChars);
        this.maxMemories = Math.max(1, maxMemories);
    }

    @Autowired(required = false)
    public void setRoleChatClients(RoleChatClients roleChatClients) {
        this.roleChatClients = roleChatClients;
    }

    @Autowired(required = false)
    public void setPromptTemplateService(PromptTemplateService promptTemplateService) {
        this.promptTemplateService = promptTemplateService;
    }

    @Override
    public String promptMemories() {
        if (!promptEnabled) {
            return "";
        }
        Long userId = UserIdHolder.get();
        if (userId == null) {
            return "";
        }
        List<UserMemory> memories;
        try {
            memories = userMemoryMapper.selectRecent(userId, maxMemories);
        } catch (RuntimeException ex) {
            log.warn("Failed to load user memory: {}", ex.getMessage());
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (UserMemory memory : memories) {
            String line = "- [" + memory.getMemoryType() + "] " + memory.getContent() + "\n";
            if (builder.length() + line.length() > maxPromptChars) {
                break;
            }
            builder.append(line);
        }
        return builder.toString().trim();
    }

    @Async("documentTaskExecutor")
    @Override
    public void extract(Long userId, String question, String answer, String runId) {
        if (!extractionEnabled || userId == null
                || !StringUtils.hasText(question) || !StringUtils.hasText(answer)) {
            return;
        }
        try {
            String prompt = prompt(PromptTemplateKeys.MEMORY_EXTRACT)
                    .replace("{{question}}", question)
                    .replace("{{answer}}", answer);
            String response = utilityClient().chat(prompt);
            List<String> existing = userMemoryMapper.selectRecent(userId, 50).stream()
                    .map(UserMemory::getContent)
                    .toList();
            for (JsonNode node : parse(response)) {
                String content = node.path("content").asText("").trim();
                String type = node.path("type").asText("fact").trim();
                if (content.isEmpty() || content.length() > 200 || existing.contains(content)) {
                    continue;
                }
                UserMemory memory = new UserMemory();
                memory.setUserId(userId);
                memory.setMemoryType("preference".equals(type) ? "preference" : "fact");
                memory.setContent(content);
                memory.setConfidence(BigDecimal.valueOf(0.8));
                memory.setSourceRunId(runId);
                userMemoryMapper.insert(memory);
            }
        } catch (Exception ex) {
            log.warn("User memory extraction failed for user={}: {}", userId, ex.getMessage());
        }
    }

    @Override
    public List<UserMemory> list(Long userId) {
        return userMemoryMapper.selectRecent(userId, 50);
    }

    @Override
    public boolean delete(Long userId, Long memoryId) {
        return userMemoryMapper.delete(memoryId, userId) > 0;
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

    private List<JsonNode> parse(String response) {
        if (!StringUtils.hasText(response)) {
            return List.of();
        }
        try {
            String trimmed = response.trim();
            int start = trimmed.indexOf('[');
            int end = trimmed.lastIndexOf(']');
            if (start < 0 || end <= start) {
                return List.of();
            }
            JsonNode root = objectMapper.readTree(trimmed.substring(start, end + 1));
            if (!root.isArray()) {
                return List.of();
            }
            List<JsonNode> nodes = new ArrayList<>();
            root.forEach(nodes::add);
            return nodes;
        } catch (Exception ex) {
            log.warn("Failed to parse memory extraction response: {}", ex.getMessage());
            return List.of();
        }
    }
}