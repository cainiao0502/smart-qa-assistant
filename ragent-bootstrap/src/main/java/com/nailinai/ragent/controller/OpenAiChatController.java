package com.nailinai.ragent.controller;

import com.nailinai.ragent.chat.service.ChatService;
import com.nailinai.ragent.dto.response.ChatResponse;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.openai.OpenAiChatStreamSink;
import com.nailinai.ragent.openai.OpenAiRequestMapper;
import com.nailinai.ragent.openai.OpenAiResponseMapper;
import com.nailinai.ragent.openai.dto.OpenAiChatRequest;
import com.nailinai.ragent.user.context.UserIdHolder;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.micrometer.core.instrument.MeterRegistry;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * OpenAI 兼容的 Chat Completions。
 *
 * <p>薄适配层：请求映射为内部 ChatRequest，复用 ChatService 的护栏、会话锁、
 * KB RBAC、Agent 循环与引用校验；流式输出由 {@link OpenAiChatStreamSink} 转为
 * OpenAI chunk 协议。</p>
 */
@Tag(name = "OpenAI 兼容", description = "OpenAI SDK/客户端可直接接入的 /v1 接口")
@SecurityRequirement(name = "apiKeyAuth")
@RestController
@RequestMapping("/v1")
public class OpenAiChatController {

    private static final Logger log = LoggerFactory.getLogger(OpenAiChatController.class);
    private static final long STREAM_TIMEOUT_MS = 10 * 60 * 1000L;

    private final ChatService chatService;
    private final OpenAiRequestMapper requestMapper;
    private final ExecutorService streamExecutor = Executors.newVirtualThreadPerTaskExecutor();

    /** 可观测性门面（单测直接 new 时为 null） */
    @Autowired(required = false)
    private MeterRegistry meterRegistry;

    public OpenAiChatController(ChatService chatService, OpenAiRequestMapper requestMapper) {
        this.chatService = chatService;
        this.requestMapper = requestMapper;
    }

    @PreDestroy
    public void shutdownStreamExecutor() {
        streamExecutor.shutdownNow();
    }

    @Operation(summary = "Chat Completions",
            description = "支持 stream=true/false；model 可用 ragent 或 kb:<id>；扩展字段 ragent.* 传 KB/检索参数")
    @PostMapping("/chat/completions")
    public ResponseEntity<?> completions(@RequestBody OpenAiChatRequest request) {
        Long userId = UserIdHolder.get();
        if (userId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "api key required");
        }
        OpenAiRequestMapper.MappedRequest mapped = requestMapper.map(request, userId);
        String completionId = OpenAiResponseMapper.newCompletionId();
        if (meterRegistry != null) {
            meterRegistry.counter("openai.requests.total",
                    "model", mapped.resolvedModel(),
                    "stream", String.valueOf(Boolean.TRUE.equals(request.getStream()))).increment();
        }

        if (Boolean.TRUE.equals(request.getStream())) {
            SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT_MS);
            OpenAiChatStreamSink sink = new OpenAiChatStreamSink(
                    emitter, completionId, mapped.requestedModel(), mapped, mapped.includeUsage());
            Long capturedUserId = userId;
            streamExecutor.execute(() -> {
                UserIdHolder.set(capturedUserId);
                try {
                    chatService.streamChat(mapped.chatRequest(), sink);
                } catch (Throwable unexpected) {
                    log.error("OpenAI stream failed, sessionId={}", mapped.sessionId(), unexpected);
                    sink.completeWithError(unexpected);
                } finally {
                    UserIdHolder.clear();
                }
            });
            return ResponseEntity.ok()
                    .header(HttpHeaders.CACHE_CONTROL, "no-cache")
                    .header(HttpHeaders.CONNECTION, "keep-alive")
                    .header("X-Accel-Buffering", "no")
                    .header("X-Ragent-Session-Id", mapped.sessionId())
                    .contentType(MediaType.TEXT_EVENT_STREAM)
                    .body(emitter);
        }

        ChatResponse response = chatService.chat(mapped.chatRequest());
        Map<String, Object> body = OpenAiResponseMapper.completion(
                completionId, mapped.requestedModel(), response, mapped);
        return ResponseEntity.ok()
                .header("X-Ragent-Session-Id", mapped.sessionId())
                .body(body);
    }
}