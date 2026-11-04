package com.nailinai.ragent.memory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nailinai.ragent.entity.UserMemory;
import com.nailinai.ragent.infra.chat.ChatClient;
import com.nailinai.ragent.mapper.UserMemoryMapper;
import com.nailinai.ragent.user.context.UserIdHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserMemoryServiceImplTest {

    @AfterEach
    void tearDown() {
        UserIdHolder.clear();
    }

    @Test
    @DisplayName("注入：按用户读取记忆并限制字符数")
    void promptMemories_shouldLoadAndCap() {
        UserMemoryMapper mapper = mock(UserMemoryMapper.class);
        UserMemory memory = new UserMemory();
        memory.setMemoryType("preference");
        memory.setContent("喜欢 Java 21");
        when(mapper.selectRecent(1L, 10)).thenReturn(List.of(memory));
        UserIdHolder.set(1L);
        UserMemoryServiceImpl service = service(mapper, mock(ChatClient.class), true, false, 1200);

        assertThat(service.promptMemories()).contains("喜欢 Java 21");
    }

    @Test
    @DisplayName("抽取默认关闭：不调用 LLM")
    void extractDisabled_shouldNotCallLlm() {
        ChatClient chatClient = mock(ChatClient.class);
        UserMemoryServiceImpl service = service(mock(UserMemoryMapper.class), chatClient, true, false, 1200);

        service.extract(1L, "问题", "回答", "run_1");

        verify(chatClient, never()).chat(anyString());
    }

    @Test
    @DisplayName("抽取开启：解析 JSON 并落库，重复内容跳过")
    void extractEnabled_shouldPersistNewMemories() {
        UserMemoryMapper mapper = mock(UserMemoryMapper.class);
        ChatClient chatClient = mock(ChatClient.class);
        when(mapper.selectRecent(1L, 50)).thenReturn(List.of());
        when(chatClient.chat(anyString())).thenReturn(
                "[{\"type\":\"preference\",\"content\":\"喜欢 Java 21\"},"
                        + "{\"type\":\"fact\",\"content\":\"项目叫 ragent\"}]");
        UserMemoryServiceImpl service = service(mapper, chatClient, true, true, 1200);

        service.extract(1L, "问题", "回答", "run_1");

        ArgumentCaptor<UserMemory> captor = ArgumentCaptor.forClass(UserMemory.class);
        verify(mapper, org.mockito.Mockito.times(2)).insert(captor.capture());
        assertThat(captor.getAllValues()).extracting(UserMemory::getContent)
                .containsExactly("喜欢 Java 21", "项目叫 ragent");
        assertThat(captor.getAllValues().get(0).getMemoryType()).isEqualTo("preference");
    }

    @Test
    @DisplayName("删除：只删除当前用户自己的记忆")
    void delete_shouldScopeByUser() {
        UserMemoryMapper mapper = mock(UserMemoryMapper.class);
        when(mapper.delete(9L, 1L)).thenReturn(1);
        UserMemoryServiceImpl service = service(mapper, mock(ChatClient.class), true, false, 1200);

        assertThat(service.delete(1L, 9L)).isTrue();
        verify(mapper).delete(9L, 1L);
    }

    private UserMemoryServiceImpl service(UserMemoryMapper mapper,
                                          ChatClient chatClient,
                                          boolean promptEnabled,
                                          boolean extractionEnabled,
                                          int maxPromptChars) {
        return new UserMemoryServiceImpl(mapper, chatClient, new ObjectMapper(),
                promptEnabled, extractionEnabled, maxPromptChars, 10);
    }
}