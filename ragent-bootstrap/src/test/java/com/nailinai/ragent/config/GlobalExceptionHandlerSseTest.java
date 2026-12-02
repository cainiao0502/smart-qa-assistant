package com.nailinai.ragent.config;

import com.nailinai.ragent.framework.web.GlobalExceptionHandler;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GlobalExceptionHandlerSseTest {

    @RestController
    static class StubSseController {

        @GetMapping("/stub/sse-disconnect")
        public void disconnect(HttpServletResponse response) throws IOException {
            response.setContentType(MediaType.TEXT_EVENT_STREAM_VALUE);
            throw new AsyncRequestNotUsableException(
                    "Servlet container error notification for disconnected client",
                    new IOException("broken pipe"));
        }

        @GetMapping("/stub/unexpected")
        public void unexpected() {
            throw new IllegalStateException("boom");
        }
    }

    @Test
    @DisplayName("SSE 客户端断连（AsyncRequestNotUsableException）：静默吸收，不试图把 Result 写进 text/event-stream")
    void asyncRequestNotUsable_shouldBeHandledWithoutMessageConverterFailure() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new StubSseController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        var result = mockMvc.perform(get("/stub/sse-disconnect"))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResolvedException()).isInstanceOf(AsyncRequestNotUsableException.class);
        assertThat(result.getResponse().getContentAsString()).isEmpty();
    }

    @Test
    @DisplayName("普通未捕获异常仍走兜底 JSON 包装")
    void unexpectedException_shouldStillReturnInternalErrorResult() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new StubSseController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        var result = mockMvc.perform(get("/stub/unexpected"))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).contains("INTERNAL_ERROR");
    }
}
