package com.nailinai.ragent.config;

import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.framework.common.Result;
import com.nailinai.ragent.infra.chat.LlmRequestTooLongException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 业务侧补充异常映射（比 framework 的兜底 advice 优先级更高）。
 *
 * <p>{@link LlmRequestTooLongException} 是「请求本身超长」，属于客户端可修正的错误，
 * 应返回 400 + 可操作文案，而不是兜底 advice 的 500「服务器内部错误」。</p>
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(LlmRequestTooLongException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleRequestTooLong(LlmRequestTooLongException ex) {
        log.warn("LLM request too long: provider={}, status={}, detail={}",
                ex.provider(), ex.statusCode(), ex.detail());
        return Result.failure(ErrorCode.BAD_REQUEST, ex.getMessage());
    }
}