package com.nailinai.ragent.controller;

import com.nailinai.ragent.entity.UserMemory;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.framework.common.Result;
import com.nailinai.ragent.memory.UserMemoryService;
import com.nailinai.ragent.user.context.UserContext;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 用户长期记忆查看/删除（只操作当前登录用户自己的记录）。 */
@RestController
@RequestMapping("/api/memory")
public class MemoryController {

    private final UserMemoryService userMemoryService;

    public MemoryController(UserMemoryService userMemoryService) {
        this.userMemoryService = userMemoryService;
    }

    @GetMapping
    public Result<List<UserMemory>> list() {
        return Result.success(userMemoryService.list(UserContext.currentUserId()));
    }

    @DeleteMapping("/{memoryId}")
    public Result<Void> delete(@PathVariable Long memoryId) {
        boolean deleted = userMemoryService.delete(UserContext.currentUserId(), memoryId);
        return deleted
                ? Result.success(null)
                : Result.failure(ErrorCode.NOT_FOUND, "memory not found");
    }
}