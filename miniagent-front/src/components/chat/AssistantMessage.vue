<template>
  <article class="message-row assistant" :class="{ 'msg-enter': message._isNew }">
    <div class="message-side" aria-hidden="true">
      <div class="assistant-avatar">
        <BrandMark :size="28" />
      </div>
    </div>

    <div class="message-stack assistant">
      <div class="message-meta">
        <span>Ragent</span>
        <span v-if="message.createdAt">{{ formatDateTime(message.createdAt) }}</span>
      </div>

      <ThinkingBlock
        :active="Boolean(isStreaming && thinkingContent && !message.content)"
        :content="thinkingContent || ''"
        :show-ellipsis="Boolean(thinkingTransition?.showEllipsis?.value)"
        :transitioning="Boolean(thinkingTransition?.isTransitioning?.value)"
      />

      <MarkdownContent
        v-if="message.content"
        :content="message.content"
        :streaming="isStreaming"
        :clarify="message.answerMode === 'clarify'"
        :references="message.references || []"
        :render-markdown="renderMarkdown"
        :render-stream-markdown="renderStreamMarkdown"
        @open-reference="$emit('open-reference', $event)"
      />

      <button
        v-if="(message.retrievalConfig?.degradedChannels || []).includes('vector')"
        type="button"
        class="retrieval-warning"
        @click="$emit('open-sources', message)"
      >
        向量检索暂不可用，本次已使用关键词检索，结果可能不完整。查看检索详情
      </button>

      <ApprovalCard
        v-if="message.approval"
        :message="message"
        @approval="(msg, approved) => $emit('approval', msg, approved)"
      />

      <AssistantActivity :message="message" @open-run="$emit('open-run', $event)" />

      <MessageActions
        v-if="message.content"
        :message="message"
        :feedback-rating="feedbackRating"
        @open-run="$emit('open-run', $event)"
        @open-sources="$emit('open-sources', $event)"
        @copy="$emit('copy', $event)"
        @feedback="(msg, rating) => $emit('feedback', msg, rating)"
      />
    </div>
  </article>
</template>

<script setup>
import MarkdownContent from './MarkdownContent.vue'
import ThinkingBlock from './ThinkingBlock.vue'
import AssistantActivity from './AssistantActivity.vue'
import ApprovalCard from './ApprovalCard.vue'
import MessageActions from './MessageActions.vue'
import BrandMark from '@/components/brand/BrandMark.vue'

defineProps({
  message: { type: Object, required: true },
  isStreaming: Boolean,
  thinkingContent: { type: String, default: '' },
  thinkingTransition: { type: Object, default: null },
  formatDateTime: { type: Function, required: true },
  renderMarkdown: { type: Function, required: true },
  renderStreamMarkdown: { type: Function, required: true },
  feedbackRating: { type: Function, required: true }
})

defineEmits(['open-run', 'open-sources', 'open-reference', 'copy', 'feedback', 'approval'])
</script>

<style scoped>
.message-row.assistant {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  padding: 16px 0 18px;
}

.message-row.assistant.msg-enter {
  animation: msg-enter 240ms var(--ease-standard) both;
}

.message-side {
  flex: none;
}

.assistant-avatar {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
}

.message-stack.assistant {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  flex: 1;
  min-width: 0;
  max-width: 760px;
}

.message-meta {
  display: flex;
  align-items: center;
  align-self: flex-start;
  gap: 7px;
  min-height: 30px;
  margin-bottom: 7px;
  font-size: var(--text-xs);
  color: var(--content-muted);
  font-variant-numeric: tabular-nums;
}

.message-meta span:first-child {
  color: var(--content-primary);
  font-size: var(--text-body);
  font-weight: var(--weight-semibold);
}

.retrieval-warning {
  align-self: flex-start;
  margin: 4px 0 10px;
  padding: 7px 10px;
  border: 1px solid var(--warning-stroke, var(--stroke-default));
  border-radius: var(--radius-sm);
  background: var(--warning-surface, var(--surface-1));
  color: var(--content-secondary);
  font-size: var(--text-xs);
  line-height: 1.5;
  text-align: left;
  cursor: pointer;
}

.retrieval-warning:hover {
  color: var(--content-primary);
}

@media (max-width: 600px) {
  .message-row.assistant {
    position: relative;
    padding: 12px 0 16px;
  }

  .message-side {
    position: absolute;
    top: 12px;
    left: 0;
  }

  .message-meta {
    padding-left: 32px;
  }

  .assistant-avatar {
    width: 24px;
  }

  .message-stack.assistant {
    max-width: 100%;
  }
}

@media (prefers-reduced-motion: reduce) {
  .message-row.assistant.msg-enter {
    animation: none;
  }
}
</style>
