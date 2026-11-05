package com.nailinai.ragent.user.config;

import com.nailinai.ragent.mapper.AgentRunMapper;
import com.nailinai.ragent.mapper.ChatMessageMapper;
import com.nailinai.ragent.mapper.KnowledgeBaseMapper;
import com.nailinai.ragent.user.mapper.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LegacyOwnerBackfillTest {

    @Mock
    private UserMapper userMapper;
    @Mock
    private KnowledgeBaseMapper knowledgeBaseMapper;
    @Mock
    private ChatMessageMapper chatMessageMapper;
    @Mock
    private AgentRunMapper agentRunMapper;

    private LegacyOwnerBackfill backfill;

    @BeforeEach
    void setUp() {
        backfill = new LegacyOwnerBackfill(userMapper, knowledgeBaseMapper, chatMessageMapper, agentRunMapper);
    }

    @Test
    @DisplayName("只有一个用户：把无主的知识库/消息/运行都归给他")
    void soleUser_shouldClaimOwnerlessRows() {
        when(userMapper.count()).thenReturn(1L);
        when(userMapper.selectSoleUserId()).thenReturn(7L);

        backfill.run(null);

        verify(knowledgeBaseMapper).claimOwnerless(7L);
        verify(chatMessageMapper).claimOwnerless(7L);
        verify(agentRunMapper).claimOwnerless(7L);
    }

    @Test
    @DisplayName("多用户：归属不明确，保持 NULL 不猜")
    void multipleUsers_shouldSkip() {
        when(userMapper.count()).thenReturn(3L);

        backfill.run(null);

        verifyNoInteractions(knowledgeBaseMapper, chatMessageMapper, agentRunMapper);
    }

    @Test
    @DisplayName("空库：无用户可归属")
    void noUsers_shouldSkip() {
        when(userMapper.count()).thenReturn(0L);

        backfill.run(null);

        verifyNoInteractions(knowledgeBaseMapper, chatMessageMapper, agentRunMapper);
    }

    @Test
    @DisplayName("count=1 但查不到 id（并发删除）：不执行更新")
    void missingSoleUserId_shouldSkip() {
        when(userMapper.count()).thenReturn(1L);
        when(userMapper.selectSoleUserId()).thenReturn(null);

        backfill.run(null);

        verify(knowledgeBaseMapper, never()).claimOwnerless(org.mockito.ArgumentMatchers.any());
    }
}
