<template>
  <article class="message-row assistant" :class="{ 'msg-enter': message._isNew }">
    <div class="message-side">
      <div class="message-avatar assistant-avatar" aria-hidden="true">问</div>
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
        :render-markdown="renderMarkdown"
        :render-stream-markdown="renderStreamMarkdown"
      />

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

defineEmits(['open-run', 'open-sources', 'copy', 'feedback', 'approval'])
</script>

<style scoped>
.message-row.assistant {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  padding: 6px 0 16px;
}

.message-row.assistant.msg-enter {
  animation: msg-enter 240ms var(--ease-standard) both;
}

.message-side {
  flex: none;
  padding-top: 20px;
}

.message-avatar.assistant-avatar {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  border-radius: var(--radius-sm);
  background: var(--accent);
  color: var(--accent-contrast);
  font-family: var(--font-serif);
  font-size: var(--text-base);
  font-weight: var(--weight-semibold);
}

.message-stack.assistant {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  flex: 1;
  min-width: 0;
  max-width: 760px;
}

.message-meta {
  display: flex;
  align-items: center;
  gap: 7px;
  min-height: 20px;
  font-size: var(--text-sm);
  color: var(--content-muted);
}

@media (max-width: 600px) {
  .message-row.assistant {
    gap: 8px;
  }

  .message-side {
    padding-top: 18px;
  }

  .message-avatar.assistant-avatar {
    width: 24px;
    height: 24px;
    font-size: var(--text-xs);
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