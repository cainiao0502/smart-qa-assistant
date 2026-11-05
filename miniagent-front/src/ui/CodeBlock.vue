<template>
  <div class="ui-code">
    <div v-if="language || copyable" class="ui-code__bar">
      <span class="ui-code__language">{{ language }}</span>
      <button v-if="copyable" type="button" class="ui-code__copy" @click="copy">
        复制
      </button>
    </div>
    <pre class="ui-code__pre" :style="{ maxHeight }"><code>{{ code || '（空）' }}</code></pre>
  </div>
</template>

<script setup>
import { useToast } from '@/composables/useToast'

const props = defineProps({
  code: { type: String, default: '' },
  language: { type: String, default: '' },
  maxHeight: { type: String, default: '320px' },
  copyable: { type: Boolean, default: true }
})

const toast = useToast()

async function copy() {
  try {
    await navigator.clipboard.writeText(props.code || '')
    toast.success('已复制')
  } catch {
    toast.error('复制失败')
  }
}
</script>

<style scoped>
.ui-code {
  position: relative;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-sm);
  background: var(--surface-sunken);
  overflow: hidden;
}

.ui-code__bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  min-height: 28px;
  padding: 0 10px;
  border-bottom: 1px solid var(--stroke-subtle);
}

.ui-code__language {
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  text-transform: lowercase;
}

.ui-code__copy {
  padding: 2px 6px;
  border: 0;
  border-radius: var(--radius-xs);
  background: transparent;
  color: var(--content-muted);
  font-size: var(--text-xs);
  cursor: pointer;
}

.ui-code__copy:hover {
  background: var(--surface-2);
  color: var(--content-primary);
}

.ui-code__pre {
  margin: 0;
  padding: 12px;
  overflow: auto;
  color: var(--content-secondary);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  line-height: 1.65;
  white-space: pre-wrap;
  word-break: break-word;
}
</style>