package com.nailinai.ragent.kb;

/**
 * 知识库访问角色。
 *
 * <p>OWNER 不在 kb_member 表里重复存储——它由 knowledge_base.owner_user_id 唯一决定。
 * 这样转移所有权时不需要同步两张表，也不会出现「成员表说 OWNER、owner 列说别人」的矛盾。</p>
 */
public enum KbRole {

    OWNER,
    EDITOR,
    VIEWER;

    /** 可以上传/删除文档、触发重建索引 */
    public boolean canWrite() {
        return this == OWNER || this == EDITOR;
    }

    /** 可以管理成员（仅 owner） */
    public boolean canManageMembers() {
        return this == OWNER;
    }

    public static KbRole fromMemberRole(String role) {
        return "EDITOR".equalsIgnoreCase(role) ? EDITOR : VIEWER;
    }
}