import { beforeEach, describe, expect, it, vi } from 'vitest'
import { tokenStore } from '@/utils/auth'
import {
  clearRecentSessions,
  listRecentSessions,
  removeRecentSession,
  subscribeRecentSessions,
  upsertRecentSession
} from '@/utils/chatSessions'

describe('chatSessions', () => {
  beforeEach(() => {
    localStorage.clear()
    tokenStore.setUser({ id: 1, username: 'alice' })
  })

  it('按 updatedAt 倒序返回，并去重更新同一 session', () => {
    upsertRecentSession({ id: 's1', title: '旧', updatedAt: '2026-11-01T00:00:00.000Z' })
    upsertRecentSession({ id: 's2', title: '新', updatedAt: '2026-11-02T00:00:00.000Z' })
    upsertRecentSession({ id: 's1', title: '更新', updatedAt: '2026-11-03T00:00:00.000Z' })

    const sessions = listRecentSessions()
    expect(sessions.map((item) => item.id)).toEqual(['s1', 's2'])
    expect(sessions[0].title).toBe('更新')
  })

  it('删除 / 清空 / 订阅变更', () => {
    const listener = vi.fn()
    const unsubscribe = subscribeRecentSessions(listener)
    upsertRecentSession({ id: 's1', title: '会话' })
    expect(listener).toHaveBeenCalled()
    expect(listRecentSessions()).toHaveLength(1)

    removeRecentSession('s1')
    expect(listRecentSessions()).toHaveLength(0)

    upsertRecentSession({ id: 's2', title: '会话2' })
    clearRecentSessions()
    expect(listRecentSessions()).toHaveLength(0)
    unsubscribe()
  })

  it('按用户隔离存储：换账号看不到旧会话（兼容 userId 字段）', () => {
    tokenStore.setUser({ userId: 1, username: 'alice' })
    upsertRecentSession({ id: 'alice-session', title: 'Alice' })
    expect(listRecentSessions()).toHaveLength(1)

    tokenStore.setUser({ userId: 2, username: 'bob' })
    expect(listRecentSessions()).toHaveLength(0)
    expect(localStorage.getItem('miniagent-chat-sessions:1')).toContain('alice-session')
  })
})