package com.nailinai.ragent.openai;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * OpenAI 兼容错误 envelope：`{"error":{"message","type","param","code"}}`。
 *
 * <p>只用于 `/v1/**`；`/api/**` 继续使用项目统一的 `Result` envelope。</p>
 */
public final class OpenAiErrors {

    private OpenAiErrors() {
    }

    public static Map<String, Object> body(String message, String type, String code) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("message", message);
        error.put("type", type);
        error.put("param", null);
        error.put("code", code);
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("error", error);
        return root;
    }

    public static void write(HttpServletResponse response, int status, ObjectMapper mapper,
                             String message, String type, String code) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        mapper.writeValue(response.getWriter(), body(message, type, code));
        response.getWriter().flush();
    }
}