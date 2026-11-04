package com.nailinai.ragent.infra.router;

import com.nailinai.ragent.infra.chat.ChatClient;
import com.nailinai.ragent.infra.chat.ChatResponse;
import com.nailinai.ragent.infra.chat.LlmRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ModelRouterReloadTest {

    @Test
    @DisplayName("reload 后新请求使用新候选，旧请求持有的旧快照不受影响")
    void reloadSwapsChatCandidatesAtomically() {
        ChatClient oldClient = client("old-provider", "old-answer");
        ChatClient newClient = client("new-provider", "new-answer");
        ModelRouter router = new ModelRouter(List.of(oldClient), List.of(), new ModelHealthStore());

        assertThat(router.chat(LlmRequest.of("q")).content()).isEqualTo("old-answer");

        router.reloadChatCandidates(List.of(newClient));

        assertThat(router.chat(LlmRequest.of("q")).content()).isEqualTo("new-answer");
        verify(oldClient).chat(any(LlmRequest.class));
        verify(newClient).chat(any(LlmRequest.class));
    }

    @Test
    @DisplayName("空候选列表拒绝 reload，避免把聊天链路切成无可用模型")
    void reloadRejectsEmptyCandidates() {
        ModelRouter router = new ModelRouter(
                List.of(client("p", "ok")), List.of(), new ModelHealthStore());

        assertThatThrownBy(() -> router.reloadChatCandidates(List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("RoleChatClients reload 替换角色路由，空 map 回落到 primary")
    void roleClientsReload() {
        ChatClient primary = mock(ChatClient.class);
        ChatClient utility = mock(ChatClient.class);
        RoleChatClients clients = new RoleChatClients(primary, Map.of());

        assertThat(clients.forRole("utility")).isSameAs(primary);
        clients.reload(Map.of("utility", utility));
        assertThat(clients.forRole("utility")).isSameAs(utility);
        verify(primary, never()).chat(any(LlmRequest.class));

        clients.reload(Map.of());
        assertThat(clients.forRole("utility")).isSameAs(primary);
    }

    private ChatClient client(String name, String answer) {
        ChatClient client = mock(ChatClient.class);
        when(client.name()).thenReturn(name);
        when(client.model()).thenReturn("model-" + name);
        when(client.chat(any(LlmRequest.class))).thenReturn(new ChatResponse(answer, name));
        return client;
    }
}