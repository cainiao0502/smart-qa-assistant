<template>
  <Drawer
    :model-value="modelValue"
    title="运行检查器"
    width="520px"
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <template #eyebrow>
      <span class="run-eyebrow">运行轨迹、工具调用与断点恢复</span>
    </template>

    <div v-if="loading" class="run-loading">
      <Skeleton :rows="9" />
    </div>

    <div v-else-if="detail" class="run-body">
      <div class="run-headline">
        <div class="run-status-row">
          <StatusDot :status="dotStatus" :pulse="isRunning" />
          <span class="run-status-text">{{ statusText }}</span>
          <code class="run-id" :title="detail.runId">{{ shortRunId(detail.runId) }}</code>
          <IconButton label="复制运行 ID" size="sm" @click="copyRunId">
            <svg width="13" height="13" viewBox="0 0 16 16" fill="none" aria-hidden="true">
              <rect x="5.2" y="2.6" width="8" height="9.4" rx="1.4" stroke="currentColor" stroke-width="1.3" />
              <path d="M10.6 2.6V1.8c0-.5-.4-.8-.8-.8H3.4c-.5 0-.8.4-.8.8v9.4c0 .5.4.8.8.8h1.8" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" />
            </svg>
          </IconButton>
        </div>
        <span v-if="usageText" class="run-usage">{{ usageText }}</span>
      </div>

      <div v-if="isInterrupted" class="resume-banner">
        <p>
          该运行在进程中断时停在半途，可从最近的 checkpoint 继续；已完成的步骤不会重跑，
          中断时正在执行的工具也不会自动重放。
        </p>
        <Button variant="primary" size="sm" :loading="resuming" @click="$emit('resume', detail.runId)">
          继续运行
        </Button>
      </div>

      <Segmented v-model="activeTab" :options="tabs" label="运行详情视图" />

      <section v-if="activeTab === 'overview'" class="run-section">
        <div v-if="hasExecutionData" class="progress-card">
          <div class="progress-copy">
            <strong>{{ progress.headline }}</strong>
            <span>{{ progress.subline }}</span>
          </div>
          <div class="progress-bar" role="progressbar" :aria-valuenow="progress.ratio" aria-valuemin="0" aria-valuemax="100">
            <span class="progress-fill" :style="{ width: `${progress.ratio}%` }"></span>
          </div>
          <span class="progress-ratio">{{ progress.summary }}</span>
        </div>

        <div v-if="hasExecutionData && currentTask" class="current-task">
          <span class="current-label">当前步骤</span>
          <strong>{{ currentTask.title }}</strong>
          <span v-if="currentTask.subtitle" class="current-sub">{{ currentTask.subtitle }}</span>
        </div>

        <dl class="meta-grid">
          <div class="meta-row">
            <dt>用户目标</dt>
            <dd>{{ detail.userGoal || '未记录' }}</dd>
          </div>
          <div class="meta-row">
            <dt>会话</dt>
            <dd class="mono">{{ detail.sessionId || '-' }}</dd>
          </div>
          <div class="meta-row">
            <dt>知识库</dt>
            <dd>{{ detail.kbId || '通用助手' }}</dd>
          </div>
          <div v-if="detail.parentRunId" class="meta-row">
            <dt>父运行</dt>
            <dd class="mono">{{ detail.parentRunId }}</dd>
          </div>
        </dl>

        <div class="answer-section">
          <h3 class="run-section-title">最终回答</h3>
          <MarkdownContent
            v-if="detail.finalAnswer"
            :content="detail.finalAnswer"
            :render-markdown="renderMarkdown"
            :render-stream-markdown="renderStreamMarkdown"
          />
          <p v-else class="run-empty-text">暂无最终回答。</p>
        </div>
      </section>

      <section v-else-if="activeTab === 'plan'" class="run-section">
        <div v-if="planTasks.length" class="task-list">
          <article v-for="task in planTasks" :key="task.key" class="task-item">
            <span class="task-index">{{ task.order }}</span>
            <div class="task-main">
              <div class="task-top">
                <strong class="task-title">{{ task.title }}</strong>
                <Chip :tone="statusTone(task.status)">{{ formatToolStatus(task.status) }}</Chip>
                <span v-if="task.durationMs !== null && task.durationMs !== undefined" class="task-duration">
                  {{ task.durationMs }}ms
                </span>
              </div>
              <span v-if="task.subtitle" class="task-sub">{{ task.subtitle }}</span>
              <span v-if="task.detail" class="task-detail">{{ task.detail }}</span>
              <span v-if="task.toolCalls?.length" class="task-tool-count">
                {{ task.toolCalls.length }} 次工具调用
              </span>
            </div>
          </article>
        </div>
        <EmptyState v-else title="没有任务计划" description="这次运行没有产生可展示的计划步骤。" />
      </section>

      <section v-else-if="activeTab === 'tools'" class="run-section">
        <div v-if="allTools.length" class="tool-list">
          <article v-for="(toolCall, index) in allTools" :key="index" class="tool-item">
            <div class="tool-top">
              <strong class="tool-title">{{ formatToolHeadline(toolCall) }}</strong>
              <Chip :tone="statusTone(toolCall.status)">{{ formatToolStatus(toolCall.status) }}</Chip>
              <span v-if="toolCall.durationMs" class="tool-duration">{{ toolCall.durationMs }}ms</span>
            </div>
            <span class="tool-sub">{{ formatToolSubtitle(toolCall) }}</span>
            <p v-if="toolCall.summary" class="tool-summary">{{ toolCall.summary }}</p>
            <details v-if="hasKeys(toolCall.arguments)" class="arg-details">
              <summary>调用参数</summary>
              <pre>{{ formatToolArguments(toolCall.arguments) }}</pre>
            </details>
          </article>
        </div>
        <EmptyState v-else title="没有工具调用" description="这次运行没有调用外部工具。" />
      </section>

      <section v-else-if="activeTab === 'sources'" class="run-section">
        <div v-if="effectiveRetrievalConfig" class="retrieval-summary">
          <Chip v-if="effectiveRetrievalConfig.queryRewritten" tone="accent">Query Rewrite</Chip>
          <Chip v-if="effectiveRetrievalConfig.reranked" tone="accent">Rerank</Chip>
          <Chip
            v-for="channel in effectiveRetrievalConfig.degradedChannels || []"
            :key="channel"
            tone="warning"
            :title="`检索通道 ${channel} 因异常退出本轮检索，结果来自其余通道，召回可能不完整`"
          >
            {{ channel }} 降级
          </Chip>
          <span class="retrieval-query">
            {{ effectiveRetrievalConfig.effectiveQuery || effectiveRetrievalConfig.originalQuery }}
          </span>
        </div>

        <ReferencePanel v-if="effectiveReferences.length" :message="sourceMessage" />
        <EmptyState
          v-else
          title="没有参考来源"
          description="这次运行没有返回检索片段，或来源记录已被清理。"
        />
      </section>

      <section v-else class="run-section">
        <div v-if="(detail.steps || []).length" class="step-list">
          <article
            v-for="(step, index) in detail.steps"
            :key="`${step.stepIndex || index}-${step.stepType || 'step'}`"
            class="step-item"
          >
            <div class="step-top">
              <strong>步骤 {{ step.stepIndex || (index + 1) }}</strong>
              <Chip :tone="statusTone(step.status)">{{ formatToolStatus(step.status) }}</Chip>
              <span v-if="step.durationMs !== null && step.durationMs !== undefined" class="step-duration">
                {{ step.durationMs }}ms
              </span>
            </div>
            <span class="step-label">{{ formatAgentStepLabel(step) }}</span>
            <span v-if="step.reason" class="step-reason">{{ step.reason }}</span>
            <span v-if="step.observationSummary" class="step-observation">{{ step.observationSummary }}</span>
            <details v-if="hasKeys(step.arguments)" class="arg-details">
              <summary>步骤参数</summary>
              <pre>{{ formatToolArguments(step.arguments) }}</pre>
            </details>
          </article>
        </div>
        <EmptyState v-else title="没有原始步骤" description="这次运行没有落库可展示的原始事件。" />
      </section>
    </div>

    <EmptyState
      v-else
      title="没有可展示的运行"
      description="这条消息可能没有关联 Agent 运行，或运行记录已被清理。"
    />
  </Drawer>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useExecutionTasks } from '@/composables/useExecutionTasks'
import { useMarkdownRenderer } from '@/composables/useMarkdownRenderer'
import { useToast } from '@/composables/useToast'
import Drawer from '@/ui/Drawer.vue'
import Button from '@/ui/Button.vue'
import Chip from '@/ui/Chip.vue'
import IconButton from '@/ui/IconButton.vue'
import Segmented from '@/ui/Segmented.vue'
import Skeleton from '@/ui/Skeleton.vue'
import StatusDot from '@/ui/StatusDot.vue'
import EmptyState from '@/ui/EmptyState.vue'
import MarkdownContent from './MarkdownContent.vue'
import ReferencePanel from '@/components/ReferencePanel.vue'

const props = defineProps({
  modelValue: Boolean,
  loading: Boolean,
  resuming: Boolean,
  detail: { type: Object, default: null },
  references: { type: Array, default: () => [] },
  retrievalConfig: { type: Object, default: null },
  initialTab: { type: String, default: 'overview' }
})

defineEmits(['update:modelValue', 'resume'])

const toast = useToast()
const activeTab = ref('overview')

const {
  buildExecutionTasks,
  getExecutionProgressMeta,
  getCurrentExecutionTask,
  getToolStatusClass,
  formatToolStatus,
  formatToolArguments,
  formatToolHeadline,
  formatToolSubtitle,
  formatAgentStepLabel,
  formatRunUsage,
  shortRunId
} = useExecutionTasks()

const { initializeMarkdownRenderer, renderMarkdown, renderStreamMarkdown } = useMarkdownRenderer()

const effectiveReferences = computed(() => {
  if (props.references.length) return props.references
  return Array.isArray(props.detail?.references) ? props.detail.references : []
})

const effectiveRetrievalConfig = computed(() => {
  return props.retrievalConfig || props.detail?.retrievalConfig || null
})

const tabs = computed(() => [
  { value: 'overview', label: '概览' },
  { value: 'plan', label: '计划' },
  { value: 'tools', label: '工具' },
  { value: 'sources', label: effectiveReferences.value.length ? `来源 (${effectiveReferences.value.length})` : '来源' },
  { value: 'raw', label: '原始' }
])

const sourceMessage = computed(() => ({
  role: 'assistant',
  references: effectiveReferences.value
}))

const tasks = computed(() => (props.detail ? buildExecutionTasks(props.detail) : []))
const progress = computed(() => getExecutionProgressMeta(props.detail || {}))
const currentTask = computed(() => getCurrentExecutionTask(props.detail || {}))
const usageText = computed(() => formatRunUsage(props.detail?.usage))

const hasExecutionData = computed(() => {
  if (!props.detail) return false
  return Boolean(
    (props.detail.steps || []).length
    || (props.detail.toolCalls || []).length
    || (props.detail.agentPlan || []).length
  )
})

const planTasks = computed(() => (hasExecutionData.value ? tasks.value : []))

function resetInspectorState() {
  activeTab.value = props.initialTab || 'overview'
}

watch(() => props.modelValue, (open) => {
  if (open) resetInspectorState()
})

watch(() => props.detail?.runId, (runId) => {
  if (runId) resetInspectorState()
})

onMounted(() => {
  initializeMarkdownRenderer().catch(() => {
    /* ChatView 已做用户提示；这里只保证共享渲染器初始化 */
  })
})

const statusKey = computed(() => String(props.detail?.status || '').toUpperCase())
const isRunning = computed(() => statusKey.value === 'RUNNING')
const isInterrupted = computed(() => statusKey.value === 'INTERRUPTED')

const dotStatus = computed(() => {
  if (isRunning.value) return 'running'
  if (statusKey.value === 'FAILED') return 'failed'
  if (statusKey.value === 'INTERRUPTED' || statusKey.value === 'PARTIAL' || statusKey.value === 'CANCELLED') return 'warning'
  return 'success'
})

const statusText = computed(() => ({
  SUCCESS: '已完成',
  PARTIAL: '部分完成',
  FAILED: '失败',
  INTERRUPTED: '已中断',
  CANCELLED: '已取消',
  RUNNING: '执行中'
}[statusKey.value] || statusKey.value || '未知状态'))

const allTools = computed(() => {
  if (!props.detail) return []
  const taskTools = tasks.value.flatMap((task) => task.toolCalls || [])
  const orphanTools = tasks.value[0]?.orphanTools || []
  const combined = [...taskTools, ...orphanTools]
  if (combined.length) return combined
  return Array.isArray(props.detail.toolCalls) ? props.detail.toolCalls : []
})

function statusTone(status) {
  const tone = getToolStatusClass(status)
  return ['success', 'warning', 'danger', 'info'].includes(tone) ? tone : 'neutral'
}

function hasKeys(value) {
  return Boolean(value) && typeof value === 'object' && Object.keys(value).length > 0
}

async function copyRunId() {
  if (!props.detail?.runId) return
  try {
    await navigator.clipboard.writeText(props.detail.runId)
    toast.success('Run ID 已复制')
  } catch {
    toast.error('复制失败')
  }
}

</script>

<style scoped>
.run-eyebrow {
  font-size: var(--text-xs);
  color: var(--content-muted);
}

.run-loading {
  padding: 10px 0;
}

.run-body {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.run-headline {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.run-status-row {
  display: flex;
  align-items: center;
  gap: 7px;
  min-width: 0;
}

.run-status-text {
  font-size: var(--text-base);
  font-weight: var(--weight-medium);
  color: var(--content-primary);
}

.run-id {
  max-width: 180px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  padding: 2px 7px;
  border-radius: var(--radius-xs);
  background: var(--surface-sunken);
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.run-usage {
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.resume-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 12px;
  border: 1px solid color-mix(in srgb, var(--status-warning) 34%, transparent);
  border-radius: var(--radius-md);
  background: var(--status-warning-soft);
}

.resume-banner p {
  font-size: var(--text-sm);
  line-height: 1.6;
  color: var(--content-secondary);
}

.run-section {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.progress-card {
  display: flex;
  flex-direction: column;
  gap: 7px;
  padding: 12px 14px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-md);
  background: var(--surface-1);
}

.progress-copy {
  display: flex;
  flex-direction: column;
  gap: 1px;
}

.progress-copy strong {
  font-size: var(--text-base);
  color: var(--content-primary);
}

.progress-copy span {
  font-size: var(--text-sm);
  color: var(--content-muted);
}

.progress-bar {
  height: 5px;
  border-radius: var(--radius-pill);
  background: var(--surface-sunken);
  overflow: hidden;
}

.progress-fill {
  display: block;
  height: 100%;
  border-radius: var(--radius-pill);
  background: var(--accent);
  transition: width var(--dur-pop) var(--ease-standard);
}

.progress-ratio {
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.current-task {
  display: flex;
  flex-direction: column;
  gap: 1px;
  padding: 10px 12px;
  border-left: 3px solid var(--accent);
  border-radius: 0 var(--radius-sm) var(--radius-sm) 0;
  background: var(--accent-soft);
}

.current-label {
  font-size: var(--text-xs);
  color: var(--accent);
  font-weight: var(--weight-semibold);
  letter-spacing: 0.06em;
}

.current-task strong {
  font-size: var(--text-base);
  color: var(--content-primary);
}

.current-sub {
  font-size: var(--text-sm);
  color: var(--content-muted);
}

.meta-grid {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin: 0;
  padding: 12px 14px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-md);
  background: var(--surface-1);
}

.meta-row {
  display: grid;
  grid-template-columns: 74px minmax(0, 1fr);
  gap: 10px;
}

.meta-row dt {
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.meta-row dd {
  margin: 0;
  color: var(--content-primary);
  font-size: var(--text-sm);
  line-height: 1.55;
  word-break: break-word;
}

.run-section-title {
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
  color: var(--content-secondary);
}


.retrieval-summary {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 5px;
  padding: 10px 12px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-sm);
  background: var(--surface-1);
}

.retrieval-query {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.answer-section {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding-top: 4px;
}

.run-empty-text {
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.task-list,
.tool-list,
.step-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.task-item {
  display: flex;
  gap: 10px;
  padding: 10px 12px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-sm);
  background: var(--surface-1);
}

.task-index {
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
  width: 22px;
  height: 22px;
  border-radius: 50%;
  background: var(--surface-sunken);
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.task-main {
  display: flex;
  flex-direction: column;
  gap: 3px;
  flex: 1;
  min-width: 0;
}

.task-top,
.tool-top,
.step-top {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 7px;
}

.task-title,
.tool-title,
.step-top strong {
  font-size: var(--text-base);
  font-weight: var(--weight-medium);
  color: var(--content-primary);
}

.task-duration,
.tool-duration,
.step-duration,
.task-tool-count {
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.task-sub,
.task-detail,
.tool-sub,
.step-label,
.step-reason,
.step-observation,
.tool-summary {
  font-size: var(--text-sm);
  line-height: 1.55;
  color: var(--content-muted);
}

.task-detail,
.step-observation {
  color: var(--content-secondary);
}

.tool-item,
.step-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 12px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-sm);
  background: var(--surface-1);
}

.arg-details {
  margin-top: 4px;
}

.arg-details summary {
  color: var(--content-muted);
  font-size: var(--text-sm);
  cursor: pointer;
}

.arg-details pre {
  max-height: 180px;
  margin: 6px 0 0;
  padding: 8px 10px;
  border-radius: var(--radius-xs);
  background: var(--surface-sunken);
  color: var(--content-secondary);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  line-height: 1.55;
  overflow: auto;
}

@media (max-width: 720px) {
  .meta-row {
    grid-template-columns: 64px minmax(0, 1fr);
  }

  .resume-banner {
    flex-direction: column;
    align-items: stretch;
  }
}
</style>