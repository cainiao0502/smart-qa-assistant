<template>
  <UserMessage
    v-if="message.role === 'user'"
    :message="message"
    :format-date-time="formatDateTime"
    @copy="$emit('copy', $event)"
    @edit="$emit('edit', $event)"
  />
  <AssistantMessage
    v-else
    :message="message"
    :is-streaming="isStreaming"
    :thinking-content="thinkingContent"
    :thinking-transition="thinkingTransition"
    :format-date-time="formatDateTime"
    :render-markdown="renderMarkdown"
    :render-stream-markdown="renderStreamMarkdown"
    :feedback-rating="feedbackRating"
    @open-run="$emit('open-run', $event)"
    @open-sources="$emit('open-sources', $event)"
    @open-reference="$emit('open-reference', $event)"
    @copy="$emit('copy', $event)"
    @feedback="(msg, rating) => $emit('feedback', msg, rating)"
    @approval="(msg, approved) => $emit('approval', msg, approved)"
  />
</template>

<script setup>
import UserMessage from './UserMessage.vue'
import AssistantMessage from './AssistantMessage.vue'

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

defineEmits(['open-run', 'open-sources', 'open-reference', 'copy', 'edit', 'feedback', 'approval'])
</script>
