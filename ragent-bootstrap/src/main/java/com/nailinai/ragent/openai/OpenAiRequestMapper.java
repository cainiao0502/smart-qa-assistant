package com.nailinai.ragent.openai;

import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.entity.KnowledgeBase;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.kb.KnowledgeBaseAccessService;
import com.nailinai.ragent.openai.dto.OpenAiChatRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * OpenAI 请求 → 内部 {@link ChatRequest}。
 *
 * <p>会话语义：只取最后一条 user 消息作为本轮问题；多轮上下文通过
 * {@code ragent.session_id} 复用服务端历史。未传 session 时生成
 * {@code openai-<userId>-<uuid>}，并在响应里回传，客户端下次带上即可续聊。</p>
 */
@Component
public class OpenAiRequestMapper {

    private final KnowledgeBaseAccessService accessService;
    private final Long defaultKbId;

    public OpenAiRequestMapper(KnowledgeBaseAccessService accessService,
                               @Value("${app.openai.default-kb-id:}") String defaultKbIdText) {
        this.accessService = accessService;
        this.defaultKbId = parseLong(defaultKbIdText);
    }

    public MappedRequest map(OpenAiChatRequest request, Long userId) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "api key user missing");
        }
        if (request == null || request.getMessages() == null || request.getMessages().isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "messages is required");
        }
        String question = lastUserMessage(request.getMessages());
        if (!StringUtils.hasText(question)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "last user message is empty");
        }

        OpenAiChatRequest.RagentOptions options = request.getRagent();
        String requestedModel = StringUtils.hasText(request.getModel()) ? request.getModel().trim() : "ragent";
        Long kbId = resolveKbId(options, requestedModel, userId);
        accessService.requireReadable(kbId, userId);

        String sessionId = options != null && StringUtils.hasText(options.getSessionId())
                ? options.getSessionId().trim()
                : "openai-" + userId + "-" + UUID.randomUUID();

        ChatRequest chatRequest = new ChatRequest();
        chatRequest.setKbId(kbId);
        chatRequest.setSessionId(sessionId);
        chatRequest.setQuestion(question);
        if (options != null) {
            chatRequest.setTopK(options.getTopK());
            chatRequest.setScoreThreshold(options.getScoreThreshold());
            chatRequest.setDocumentIds(options.getDocumentIds());
            chatRequest.setFileTypes(options.getFileTypes());
            chatRequest.setAgentEnabled(options.getAgentEnabled());
        }

        boolean includeUsage = request.getStreamOptions() != null
                && Boolean.TRUE.equals(request.getStreamOptions().getIncludeUsage());
        return new MappedRequest(chatRequest, requestedModel, "kb:" + kbId, sessionId, includeUsage);
    }

    private Long resolveKbId(OpenAiChatRequest.RagentOptions options, String model, Long userId) {
        if (options != null && options.getKbId() != null) {
            return options.getKbId();
        }
        if (model.startsWith("kb:")) {
            Long parsed = parseLong(model.substring(3));
            if (parsed == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "invalid model: " + model);
            }
            return parsed;
        }
        if (defaultKbId != null) {
            return defaultKbId;
        }
        List<KnowledgeBase> accessible = accessService.listAccessible(userId);
        if (accessible.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "no readable knowledge base; create one or pass ragent.kb_id");
        }
        // 未知 model 别名（如 gpt-4o-mini）按默认 KB 处理，优先保证 OpenAI 客户端开箱可用
        return accessible.get(0).getId();
    }

    private static String lastUserMessage(List<OpenAiChatRequest.Message> messages) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            OpenAiChatRequest.Message message = messages.get(i);
            if (message != null && "user".equalsIgnoreCase(message.getRole())) {
                return contentToText(message.getContent());
            }
        }
        return null;
    }

    private static String contentToText(Object content) {
        if (content == null) {
            return "";
        }
        if (content instanceof String text) {
            return text;
        }
        if (content instanceof List<?> parts) {
            StringBuilder builder = new StringBuilder();
            for (Object part : parts) {
                if (part instanceof Map<?, ?> map
                        && "text".equals(String.valueOf(map.get("type")))
                        && map.get("text") != null) {
                    if (!builder.isEmpty()) {
                        builder.append('\n');
                    }
                    builder.append(map.get("text"));
                }
            }
            return builder.toString();
        }
        return String.valueOf(content);
    }

    private static Long parseLong(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /**
     * @param requestedModel 客户端请求的 model（响应原样回显）
     * @param resolvedModel  实际使用的 KB 别名（x_ragent.resolved_model）
     */
    public record MappedRequest(ChatRequest chatRequest,
                                String requestedModel,
                                String resolvedModel,
                                String sessionId,
                                boolean includeUsage) {
    }
}