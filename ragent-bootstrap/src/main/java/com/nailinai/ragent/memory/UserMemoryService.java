package com.nailinai.ragent.memory;

import com.nailinai.ragent.entity.UserMemory;

import java.util.List;

public interface UserMemoryService {

    /** 注入 Planner 的记忆文本；为空表示无记忆或未启用 */
    String promptMemories();

    /** 异步抽取（默认关闭）；失败静默，不影响主链路 */
    void extract(Long userId, String question, String answer, String runId);

    List<UserMemory> list(Long userId);

    boolean delete(Long userId, Long memoryId);
}