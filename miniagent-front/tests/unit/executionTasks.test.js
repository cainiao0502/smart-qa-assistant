import { describe, expect, it } from 'vitest'
import { useExecutionTasks } from '@/composables/useExecutionTasks'

describe('useExecutionTasks', () => {
  it('finish 同时声明完成与跳过时按完成计，不显示 0/1', () => {
    const message = {
      runStatus: 'SUCCESS',
      content: '最终回答',
      agentSteps: [
        {
          stepIndex: 0,
          stepType: 'plan',
          status: 'SUCCESS',
          arguments: {
            tasks: [{ key: 'task_1', title: '回答用户问题', description: '直接回答' }],
            currentActionKey: 'task_1'
          }
        },
        {
          stepIndex: 1,
          stepType: 'finish',
          status: 'SUCCESS',
          arguments: {
            taskKey: 'task_1',
            completedTaskKeys: ['task_1'],
            skippedTaskKeys: [{ key: 'task_1', reason: '由 finish 直接完成' }],
            unresolvedTaskKeys: []
          }
        }
      ]
    }

    const { buildExecutionTasks, getExecutionProgressMeta } = useExecutionTasks()
    const tasks = buildExecutionTasks(message)
    const progress = getExecutionProgressMeta(message)

    expect(tasks).toHaveLength(1)
    expect(tasks[0].status).toBe('SUCCESS')
    expect(progress.summary).toBe('1 / 1 已完成')
    expect(progress.headline).toBe('全部完成 · 1 / 1')
  })

  it('真正跳过的任务仍标记 SKIPPED 并排除出分母', () => {
    const message = {
      runStatus: 'SUCCESS',
      agentPlan: [
        { key: 'task_1', title: '任务一' },
        { key: 'task_2', title: '任务二' }
      ],
      completedTaskKeys: ['task_1'],
      skippedTaskKeys: [{ key: 'task_2', reason: '无需单独执行' }]
    }

    const { buildExecutionTasks, getExecutionProgressMeta } = useExecutionTasks()
    const tasks = buildExecutionTasks(message)
    const progress = getExecutionProgressMeta(message)

    expect(tasks.map((task) => task.status)).toEqual(['SUCCESS', 'SKIPPED'])
    expect(progress.summary).toBe('1 / 1 已完成')
  })
})