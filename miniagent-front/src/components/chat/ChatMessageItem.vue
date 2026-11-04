<template>
            <article
              class="message-row"
              :class="[message.role, { 'msg-enter': message._isNew }]"
            >
              <div v-if="message.role === 'assistant'" class="message-side">
                <div class="message-avatar assistant-avatar">
                  <svg width="18" height="18" viewBox="0 0 24 24" fill="none" xmlns="http://www.w3.org/2000/svg">
                    <path d="M12 2L2 7L12 12L22 7L12 2Z" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>
                    <path d="M2 17L12 22L22 17" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>
                    <path d="M2 12L12 17L22 12" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>
                  </svg>
                </div>
              </div>

              <div class="message-stack" :class="message.role">
                <div class="message-meta">
                  <span>{{ message.role === 'user' ? '你' : 'Ragent' }}</span>
                  <span v-if="message.createdAt">{{ formatDateTime(message.createdAt) }}</span>
                </div>

                <div
                  v-if="isStreaming && thinkingContent && !message.content"
                  class="thinking-indicator"
                  :class="{ 'fade-out': thinkingTransition.isTransitioning.value }"
                >
                  <div class="thinking-icon">
                    <svg width="16" height="16" viewBox="0 0 24 24" fill="none"><circle cx="12" cy="12" r="10" stroke="currentColor" stroke-width="2" stroke-dasharray="4 3"/><path d="M12 6v6l4 2" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>
                  </div>
                  <span>深度思考中<span v-if="thinkingTransition.showEllipsis.value" class="thinking-ellipsis"></span></span>
                </div>

                <div v-if="message.content" class="message-bubble" :class="{ 'is-streaming': isStreaming, 'fade-in': thinkingTransition.phase.value === 'answering' && isStreaming, 'is-clarify': message.answerMode === 'clarify' }">
                  <div
                    v-if="isStreaming"
                    class="message-stream-md"
                    v-html="renderStreamMarkdown(message.content)"
                  ></div>
                  <div
                    v-else
                    v-html="renderMarkdown(message.content)"
                  ></div>
                </div>

                <div
                  v-if="message.role === 'assistant' && message.retrievalConfig"
                  class="retrieval-summary"
                >
                  <span v-if="message.retrievalConfig.queryRewritten" class="retrieval-summary-chip">
                    Query Rewrite
                  </span>
                  <span v-if="message.retrievalConfig.reranked" class="retrieval-summary-chip">
                    Rerank
                  </span>
                  <span
                    v-for="channel in message.retrievalConfig.degradedChannels || []"
                    :key="channel"
                    class="retrieval-summary-chip retrieval-summary-degraded"
                    :title="'检索通道 ' + channel + ' 因异常退出本轮检索，结果来自其余通道，召回可能不完整'"
                  >
                    ⚠ {{ channel }} 降级
                  </span>
                  <span class="retrieval-summary-text">
                    {{ message.retrievalConfig.effectiveQuery || message.retrievalConfig.originalQuery }}
                  </span>
                </div>

                <div
                  v-if="message.role === 'assistant' && (hasAgentSteps(message) || (message.agentPlan && message.agentPlan.length))"
                  class="assistant-aux-bubble execution-bubble-shell"
                >
                  <div class="execution-bubble-meta">
                    <div class="execution-bubble-meta-left">
                      <span class="execution-bubble-kicker">执行编排</span>
                      <code v-if="message.runId" class="run-inline-code">{{ shortRunId(message.runId) }}</code>
                    </div>
                    <div class="execution-bubble-meta-right">
                      <small>{{ getExecutionProgressMeta(message).summary }}</small>
                      <button
                        type="button"
                        class="execution-collapse-btn"
                        @click="toggleExecutionPanel(message)"
                      >
                        {{ isExecutionPanelExpanded(message) ? '收起' : '展开' }}
                      </button>
                    </div>
                  </div>
                  <div
                    v-if="message.approval"
                    class="approval-card"
                    :class="`approval-${String(message.approval.status || '').toLowerCase()}`"
                  >
                    <div class="approval-card-head">
                      <span class="approval-badge">需要授权</span>
                      <strong>{{ message.approval.displayName }}</strong>
                      <small v-if="message.approval.source">{{ message.approval.source }}</small>
                    </div>
                    <p v-if="message.approval.riskSummary" class="approval-risk">
                      {{ message.approval.riskSummary }}
                    </p>
                    <div v-if="hasApprovalArgs(message.approval.arguments)" class="approval-args">
                      <span class="approval-args-label">调用参数</span>
                      <pre>{{ formatApprovalArgs(message.approval.arguments) }}</pre>
                    </div>
                    <div class="approval-card-foot">
                      <template v-if="message.approval.status === 'PENDING' || message.approval.status === 'FAILED'">
                        <small class="approval-hint">
                          <template v-if="message.approval.status === 'FAILED'">
                            {{ message.approval.errorMessage || '提交失败，可重新点击' }}
                          </template>
                          <template v-else-if="message.approval.timeoutSeconds">
                            超过 {{ message.approval.timeoutSeconds }} 秒未确认，将按未授权处理
                          </template>
                        </small>
                        <div class="approval-actions">
                          <button
                            type="button"
                            class="approval-btn approval-btn-reject"
                            :disabled="message.approval.status === 'SUBMITTING'"
                            @click="$emit('approval', message, false)"
                          >拒绝执行</button>
                          <button
                            type="button"
                            class="approval-btn approval-btn-approve"
                            :disabled="message.approval.status === 'SUBMITTING'"
                            @click="$emit('approval', message, true)"
                          >允许执行</button>
                        </div>
                      </template>
                      <small v-else class="approval-result">{{ approvalStatusText(message.approval.status) }}</small>
                    </div>
                  </div>
                  <div v-if="isExecutionPanelExpanded(message)" class="agent-step-panel">
                    <div class="agent-step-header">
                      <div class="agent-step-header-left">
                        <span>任务流水</span>
                      </div>
                      <small>{{ getExecutionProgressMeta(message).summary }}</small>
                    </div>
                    <div class="execution-progress-strip">
                      <div class="execution-progress-copy">
                        <strong>{{ getExecutionProgressMeta(message).headline }}</strong>
                        <small>{{ getExecutionProgressMeta(message).subline }}</small>
                      </div>
                      <div class="execution-progress-bar">
                        <span class="execution-progress-bar-fill" :style="{ width: `${getExecutionProgressMeta(message).ratio}%` }"></span>
                      </div>
                    </div>
                    <div v-if="formatRunUsage(message.usage)" class="execution-usage-line">
                      <small>{{ formatRunUsage(message.usage) }}</small>
                    </div>
                    <div class="execution-current-task" v-if="getCurrentExecutionTask(message)">
                      <span class="execution-current-label">当前步骤</span>
                      <strong>{{ getCurrentExecutionTask(message).title }}</strong>
                      <small>{{ getCurrentExecutionTask(message).subtitle }}</small>
                    </div>
                    <div class="execution-task-list">
                      <div
                      v-for="task in buildExecutionTasks(message)"
                      :key="task.key"
                      class="execution-task-item"
                      :class="[
                        `status-${String(task.status || '').toLowerCase()}`,
                        { current: isCurrentExecutionTask(message, task) }
                      ]"
                      >
                        <div class="execution-task-index">{{ task.order }}</div>
                        <div class="execution-task-main">
                          <div class="execution-task-top">
                            <div class="execution-task-copy">
                              <div class="execution-task-title-row">
                                <strong>{{ task.title }}</strong>
                                <span v-if="task.planOrigin === 'appended'" class="task-origin-badge">执行中补充</span>
                              </div>
                              <span v-if="task.subtitle" class="execution-task-subtitle">{{ task.subtitle }}</span>
                            </div>
                            <div class="agent-step-badges">
                              <span class="tool-badge" :class="getToolStatusClass(task.status)">
                                {{ formatToolStatus(task.status) }}
                              </span>
                              <span v-if="task.durationMs !== undefined && task.durationMs !== null" class="tool-badge">
                                {{ task.durationMs }}ms
                              </span>
                            </div>
                          </div>
                        <span v-if="task.detail" class="agent-step-summary">{{ task.detail }}</span>
                        <pre
                          v-if="task.arguments && Object.keys(task.arguments).length"
                          class="tool-arguments run-detail-arguments"
                        >{{ formatToolArguments(task.arguments) }}</pre>
                        <div v-if="task.toolCalls && task.toolCalls.length" class="task-tool-tree">
                          <div class="task-tool-tree-header">
                            <span>关联工具</span>
                            <small>{{ task.toolCalls.length }} 次调用</small>
                          </div>
                          <div class="task-tool-tree-list">
                            <div v-for="(toolCall, toolIndex) in task.toolCalls" :key="`${task.key}-tool-${toolIndex}`" class="task-tool-tree-item">
                              <div class="tool-top">
                                <div class="tool-title-block">
                                  <strong>{{ formatToolHeadline(toolCall) }}</strong>
                                  <span class="tool-subtitle">{{ formatToolSubtitle(toolCall) }}</span>
                                </div>
                                <div class="tool-badges">
                                  <span class="tool-badge" :class="getToolStatusClass(toolCall.status)">
                                    {{ formatToolStatus(toolCall.status) }}
                                  </span>
                                  <span v-if="toolCall.durationMs" class="tool-badge">{{ toolCall.durationMs }}ms</span>
                                </div>
                              </div>
                              <span v-if="toolCall.summary" class="tool-summary">{{ toolCall.summary }}</span>
                              <pre v-if="toolCall.arguments && Object.keys(toolCall.arguments).length" class="tool-arguments">{{ formatToolArguments(toolCall.arguments) }}</pre>
                            </div>
                          </div>
                        </div>
                        <div v-if="task.rawSteps && task.rawSteps.length" class="task-raw-step-block">
                          <button
                            type="button"
                            class="task-raw-step-toggle"
                            @click="toggleTaskRawSteps(message, task.key)"
                          >
                            <span>{{ isTaskRawStepsExpanded(message, task.key) ? '收起原始步骤' : '查看原始步骤' }}</span>
                            <small>{{ task.rawSteps.length }} 条</small>
                          </button>
                          <div v-if="isTaskRawStepsExpanded(message, task.key)" class="task-raw-step-list">
                            <div
                              v-for="(step, stepIndex) in task.rawSteps"
                              :key="`${task.key}-raw-${step.stepIndex || stepIndex}`"
                              class="agent-step-item task-raw-step-item"
                            >
                              <div class="agent-step-top">
                                <div class="agent-step-title-block">
                                  <strong>步骤 {{ step.stepIndex || (stepIndex + 1) }}</strong>
                                  <span class="agent-step-subtitle">{{ formatAgentStepLabel(step) }}</span>
                                </div>
                                <div class="agent-step-badges">
                                  <span class="tool-badge" :class="getToolStatusClass(step.status)">
                                    {{ formatToolStatus(step.status) }}
                                  </span>
                                  <span v-if="step.durationMs !== undefined && step.durationMs !== null" class="tool-badge">
                                    {{ step.durationMs }}ms
                                  </span>
                                </div>
                              </div>
                              <span v-if="step.reason" class="agent-step-reason">{{ step.reason }}</span>
                              <span v-if="step.observationSummary" class="agent-step-summary">{{ step.observationSummary }}</span>
                            </div>
                          </div>
                        </div>
                      </div>
                    </div>
                  </div>
                    <div
                      v-if="getExecutionOrphanTools(message).length"
                      class="task-tool-tree orphan-tool-tree"
                    >
                      <div class="task-tool-tree-header">
                        <span>未归类工具调用</span>
                        <small>{{ getExecutionOrphanTools(message).length }} 次</small>
                      </div>
                      <div class="task-tool-tree-list">
                        <div
                          v-for="(toolCall, toolIndex) in getExecutionOrphanTools(message)"
                          :key="`orphan-tool-${toolIndex}`"
                          class="task-tool-tree-item"
                        >
                          <div class="tool-top">
                            <div class="tool-title-block">
                              <strong>{{ formatToolHeadline(toolCall) }}</strong>
                              <span class="tool-subtitle">{{ formatToolSubtitle(toolCall) }}</span>
                            </div>
                            <div class="tool-badges">
                              <span class="tool-badge" :class="getToolStatusClass(toolCall.status)">
                                {{ formatToolStatus(toolCall.status) }}
                              </span>
                              <span v-if="toolCall.durationMs" class="tool-badge">{{ toolCall.durationMs }}ms</span>
                            </div>
                          </div>
                          <span v-if="toolCall.summary" class="tool-summary">{{ toolCall.summary }}</span>
                        </div>
                      </div>
                    </div>
                  </div>
                </div>

                <div
                  v-if="message.role === 'assistant' && hasToolCalls(message) && !(hasAgentSteps(message) || (message.agentPlan && message.agentPlan.length))"
                  class="tool-panel"
                >
                  <div class="tool-header">
                    <span>工具调用</span>
                    <small>{{ message.toolCalls.length }} 次执行</small>
                  </div>
                  <div class="tool-list">
                    <div v-for="(toolCall, toolIndex) in message.toolCalls" :key="toolIndex" class="tool-item">
                      <div class="tool-top">
                        <div class="tool-title-block">
                          <strong>{{ formatToolHeadline(toolCall) }}</strong>
                          <span class="tool-subtitle">{{ formatToolSubtitle(toolCall) }}</span>
                        </div>
                        <div class="tool-badges">
                          <span class="tool-badge" :class="getToolStatusClass(toolCall.status)">
                            {{ formatToolStatus(toolCall.status) }}
                          </span>
                          <span v-if="toolCall.durationMs" class="tool-badge">{{ toolCall.durationMs }}ms</span>
                        </div>
                      </div>
                      <span v-if="toolCall.summary" class="tool-summary">{{ toolCall.summary }}</span>
                      <pre v-if="toolCall.arguments && Object.keys(toolCall.arguments).length" class="tool-arguments">{{ formatToolArguments(toolCall.arguments) }}</pre>
                    </div>
                  </div>
                </div>

                <ReferencePanel :message="message" />

                <div v-if="message.role === 'assistant' && message.content" class="message-actions">
                  <button
                    v-if="message.runId"
                    type="button"
                    class="action-btn"
                    @click="$emit('open-run', message)"
                  >
                    <el-icon><Operation /></el-icon>
                    运行详情
                  </button>
                  <button type="button" class="action-btn" @click="$emit('copy', message.content)">
                    <el-icon><CopyDocument /></el-icon>
                    复制
                  </button>
                  <button
                    v-if="message.runId"
                    type="button"
                    class="action-btn"
                    :class="{ active: feedbackRating(message) === 1 }"
                    @click="$emit('feedback', message, 1)"
                  >
                    有帮助
                  </button>
                  <button
                    v-if="message.runId"
                    type="button"
                    class="action-btn"
                    :class="{ active: feedbackRating(message) === -1 }"
                    @click="$emit('feedback', message, -1)"
                  >
                    没帮助
                  </button>
                </div>
              </div>

              <div v-if="message.role === 'user'" class="message-side">
                <div class="message-avatar user-avatar">
                  <el-icon><User /></el-icon>
                </div>
              </div>
            </article>
</template>

<script setup>
import ReferencePanel from '@/components/ReferencePanel.vue'
import { useExecutionTasks } from '@/composables/useExecutionTasks'
import {
  approvalStatusText,
  formatApprovalArgs,
  hasAgentSteps,
  hasApprovalArgs,
  hasReferenceSource,
  hasToolCalls
} from '@/utils/chatMessage'
import { CopyDocument, Operation, User } from '@element-plus/icons-vue'

defineProps({
  message: { type: Object, required: true },
  isStreaming: { type: Boolean, default: false },
  thinkingContent: { type: String, default: '' },
  thinkingTransition: { type: Object, required: true },
  formatDateTime: { type: Function, required: true },
  renderMarkdown: { type: Function, required: true },
  renderStreamMarkdown: { type: Function, required: true },
  feedbackRating: { type: Function, required: true }
})

defineEmits(['open-run', 'copy', 'feedback', 'approval'])

const {
  buildExecutionTasks,
  getExecutionProgressMeta,
  formatRunUsage,
  getCurrentExecutionTask,
  isCurrentExecutionTask,
  getExecutionOrphanTools,
  isExecutionPanelExpanded,
  toggleExecutionPanel,
  isTaskRawStepsExpanded,
  toggleTaskRawSteps,
  getToolStatusClass,
  formatToolStatus,
  formatToolArguments,
  formatToolHeadline,
  formatToolSubtitle,
  formatAgentStepLabel,
  shortRunId
} = useExecutionTasks()
</script>
