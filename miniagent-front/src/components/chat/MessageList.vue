<template>
  <div class="chat-main-wrap">
    <div ref="containerRef" class="chat-main" role="region" aria-label="对话消息">
      <div class="chat-main-inner">
        <section class="message-list" role="log" aria-live="off">
          <button
            v-if="hiddenMessageCount > 0"
            type="button"
            class="load-earlier-btn"
            @click="loadEarlier"
          >
            加载更早的 {{ Math.min(hiddenMessageCount, PAGE_SIZE) }} 条消息
          </button>

          <template v-for="entry in visibleEntries" :key="entry.key">
            <ChatMessageItem
              v-if="shouldRenderMessage(entry.message, streamingMessage) || (isStreamingMessage(entry.message, streamingMessage) && Boolean(thinkingContent))"
              :message="entry.message"
              :is-streaming="isStreamingMessage(entry.message, streamingMessage)"
              :thinking-content="isStreamingMessage(entry.message, streamingMessage) ? thinkingContent : ''"
              :thinking-transition="thinkingTransition"
              :format-date-time="formatDateTime"
              :render-markdown="renderMarkdown"
              :render-stream-markdown="renderStreamMarkdown"
              :feedback-rating="feedbackRating"
              @open-run="$emit('open-run', $event)"
              @open-sources="$emit('open-sources', $event)"
              @open-reference="$emit('open-reference', $event)"
              @copy="$emit('copy', $event)"
              @edit="$emit('edit', $event)"
              @feedback="(msg, rating) => $emit('feedback', msg, rating)"
              @approval="(msg, approved) => $emit('approval', msg, approved)"
            />
          </template>

          <ChatLoadingMessage v-if="isLoading && !streamingHasContent && !thinkingContent" />
          <div ref="endRef" class="messages-end-anchor" aria-hidden="true"></div>
        </section>
      </div>

      <p class="visually-hidden" aria-live="polite" aria-atomic="true">{{ liveStatus }}</p>
    </div>

    <button
      v-if="showScrollToBottom"
      type="button"
      class="scroll-to-latest-btn"
      @click="scrollToBottom(true)"
    >
      <Icon name="arrow-down" :size="17" />
      {{ isLoading ? '查看新内容' : '回到底部' }}
    </button>
  </div>
</template>

<script setup>
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import ChatLoadingMessage from './ChatLoadingMessage.vue'
import ChatMessageItem from './ChatMessageItem.vue'
import Icon from '@/ui/Icon.vue'
import { useScrollAnchor } from '@/composables/useScrollAnchor'
import { groupMessagesForRender, isStreamingMessage, shouldRenderMessage } from '@/utils/chatMessage'

const props = defineProps({
  messages: { type: Array, default: () => [] },
  streamingMessage: { type: Object, default: null },
  streamingHasContent: Boolean,
  isLoading: Boolean,
  thinkingContent: { type: String, default: '' },
  thinkingTransition: { type: Object, required: true },
  formatDateTime: { type: Function, required: true },
  renderMarkdown: { type: Function, required: true },
  renderStreamMarkdown: { type: Function, required: true },
  feedbackRating: { type: Function, required: true }
})

defineEmits(['open-run', 'open-sources', 'open-reference', 'copy', 'edit', 'feedback', 'approval'])

const PAGE_SIZE = 150

const containerRef = ref(null)
const endRef = ref(null)
const visibleCount = ref(PAGE_SIZE)
const { showScrollToBottom, bindContainer, onContentUpdated, scrollToBottom: anchorScroll } = useScrollAnchor()

const visibleStart = computed(() => Math.max(props.messages.length - visibleCount.value, 0))

const visibleEntries = computed(() => {
  const start = visibleStart.value
  return groupMessagesForRender(props.messages.slice(start), props.streamingMessage).map((entry) => ({
    ...entry,
    key: `${entry.message?.role || 'unknown'}-${start + entry.indices[0]}-${entry.message?.createdAt || ''}`
  }))
})

const hiddenMessageCount = computed(() => visibleStart.value)

function loadEarlier() {
  const container = containerRef.value
  const distanceFromBottom = container
    ? container.scrollHeight - container.scrollTop
    : 0
  visibleCount.value += PAGE_SIZE
  nextTick(() => {
    if (!container) return
    // 追加更早的消息后保持视口内容不跳动
    container.scrollTop = container.scrollHeight - distanceFromBottom
  })
}

const liveStatus = computed(() => {
  if (props.isLoading) return '正在生成回答'
  if (props.messages.length) return '回答已生成'
  return ''
})

function scrollToBottom(smooth = true) {
  anchorScroll(smooth)
}

defineExpose({ scrollToBottom })

watch(
  () => [props.messages.length, props.isLoading, props.streamingMessage?.content, props.thinkingContent],
  () => nextTick(onContentUpdated),
  { flush: 'post' }
)

watch(
  () => props.messages.length,
  (length, previous) => {
    if (length < previous) {
      visibleCount.value = PAGE_SIZE
    }
  }
)

onMounted(() => {
  bindContainer(containerRef.value)
})
</script>

<style scoped>
.chat-main-wrap {
  position: relative;
  display: flex;
  flex: 1;
  min-height: 0;
  background: var(--surface-1);
}

.chat-main {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  overflow-x: hidden;
  scrollbar-gutter: stable both-edges;
}

.chat-main-inner {
  width: min(calc(var(--content-max) + 48px), 100%);
  min-height: 100%;
  margin: 0 auto;
  padding: 20px 24px 8px;
  display: flex;
  flex-direction: column;
}

.message-list {
  flex: 1;
  display: flex;
  flex-direction: column;
}

.messages-end-anchor {
  height: 1px;
}

.load-earlier-btn {
  align-self: center;
  height: 28px;
  margin-bottom: 10px;
  padding: 0 14px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-pill);
  background: var(--surface-2);
  color: var(--content-muted);
  font-size: var(--text-sm);
  cursor: pointer;
}

.load-earlier-btn:hover {
  background: var(--surface-3);
  color: var(--content-primary);
}

.scroll-to-latest-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  position: absolute;
  bottom: 12px;
  left: 50%;
  transform: translateX(-50%);
  z-index: var(--z-sticky);
  height: 34px;
  padding: 0 14px;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-pill);
  background: var(--surface-3);
  box-shadow: var(--elevation-2);
  color: var(--content-secondary);
  font-size: var(--text-sm);
  cursor: pointer;
  transition:
    background var(--dur-hover) var(--ease-standard),
    transform var(--dur-press) var(--ease-standard);
}

.scroll-to-latest-btn:hover {
  color: var(--accent-strong);
  border-color: var(--accent);
}

.scroll-to-latest-btn:active {
  transform: translateX(-50%) scale(0.97);
}

@media (max-width: 720px) {
  .chat-main {
    scrollbar-gutter: auto;
  }

  .chat-main-inner {
    padding: 18px 14px 16px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .scroll-to-latest-btn:active {
    transform: translateX(-50%);
  }
}
</style>
