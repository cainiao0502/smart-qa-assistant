package com.nailinai.ragent.openai;

import com.nailinai.ragent.controller.OpenAiChatController;
import com.nailinai.ragent.controller.OpenAiModelsController;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.infra.chat.LlmRequestTooLongException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * `/v1/**` 专属错误映射：始终返回 OpenAI envelope，不污染 `/api/**` 的 Result 协议。
 */
@RestControllerAdvice(assignableTypes = {OpenAiChatController.class, OpenAiModelsController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
public class OpenAiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(OpenAiExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Map<String, Object>> handleBusiness(BusinessException ex) {
        HttpStatus status = switch (ex.getErrorCode()) {
            case BAD_REQUEST -> HttpStatus.BAD_REQUEST;
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            default -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
        String type = status == HttpStatus.BAD_REQUEST ? "invalid_request_error" : "api_error";
        return ResponseEntity.status(status)
                .body(OpenAiErrors.body(ex.getMessage(), type, codeOf(ex.getErrorCode())));
    }

    @ExceptionHandler(LlmRequestTooLongException.class)
    public ResponseEntity<Map<String, Object>> handleTooLong(LlmRequestTooLongException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(OpenAiErrors.body(ex.getMessage(), "invalid_request_error", "context_length_exceeded"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleUnexpected(Exception ex) {
        log.error("OpenAI endpoint failed", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(OpenAiErrors.body("Internal server error", "server_error", "internal_error"));
    }

    private static String codeOf(ErrorCode code) {
        return switch (code) {
            case BAD_REQUEST -> "invalid_request";
            case UNAUTHORIZED -> "unauthorized";
            case FORBIDDEN -> "forbidden";
            case NOT_FOUND -> "not_found";
            case CONFLICT -> "conflict";
            default -> "internal_error";
        };
    }
}