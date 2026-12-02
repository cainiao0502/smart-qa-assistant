<template>
  <Drawer
    :model-value="modelValue"
    title="召回命中测试"
    width="640px"
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <template #eyebrow>
      <span class="debug-eyebrow">{{ kbName }} · 实时检查向量/关键词与重排打分（绕过业务阈值）</span>
    </template>

    <div class="debug-body">
      <form class="debug-form" @submit.prevent="runSearch">
        <TextField
          v-model="question"
          class="debug-question"
          placeholder="输入要测试检索效果的问题…"
          aria-label="调试检索问题"
          clearable
        />
        <div class="debug-controls">
          <label class="debug-topk">
            <span>TopK</span>
            <NumberField v-model="topK" :min="1" :max="20" aria-label="召回条数 topK" />
          </label>
          <Button type="submit" variant="primary" size="sm" :loading="loading" :disabled="!question.trim()">
            测试召回
          </Button>
        </div>
      </form>

      <div v-if="error" class="ui-error-banner" role="alert">
        <span class="ui-error-banner__text">{{ error }}</span>
      </div>

      <Skeleton v-if="loading && !result" :rows="6" />

      <div v-else-if="result" class="debug-result">
        <div class="debug-meta">
          <Chip :tone="result.queryRewritten ? 'accent' : 'neutral'">
            {{ result.queryRewritten ? '已改写查询' : '原样查询' }}
          </Chip>
          <Chip :tone="result.reranked ? 'accent' : 'neutral'">
            {{ result.reranked ? '已重排' : '未重排' }}
          </Chip>
          <span class="debug-count">命中 {{ (result.chunks || []).length }} 个片段</span>
        </div>

        <p v-if="result.queryRewritten && result.effectiveQuery" class="debug-effective">
          <strong>改写后查询：</strong>{{ result.effectiveQuery }}
        </p>

        <div v-if="(result.chunks || []).length" class="debug-chunks">
          <article v-for="(chunk, index) in result.chunks" :key="`${chunk.docId}-${chunk.chunkIndex}-${index}`" class="debug-chunk">
            <header class="debug-chunk__head">
              <span class="debug-chunk__rank mono">#{{ index + 1 }}</span>
              <button
                type="button"
                class="debug-chunk__doc"
                :title="`打开文档：${chunk.documentName || '#' + chunk.docId}`"
                @click="$emit('open-chunk', chunk)"
              >
                {{ chunk.documentName || `文档 #${chunk.docId}` }}
              </button>
              <span class="debug-chunk__idx mono">片段 #{{ chunk.chunkIndex }}</span>
              <Chip v-if="chunk.score !== null && chunk.score !== undefined" tone="success">
                Score {{ formatScore(chunk.score) }}
              </Chip>
              <Chip v-if="chunk.rerankScore !== null && chunk.rerankScore !== undefined" tone="info">
                Rerank {{ formatScore(chunk.rerankScore) }}
              </Chip>
            </header>
            <p v-if="chunk.hitReason" class="debug-chunk__reason">{{ chunk.hitReason }}</p>
            <p class="debug-chunk__preview">{{ chunk.preview || '（无预览文本）' }}</p>
          </article>
        </div>

        <EmptyState
          v-else
          title="没有检索到任何片段"
          description="请检查该知识库是否已完成索引，或尝试换一个关键词/问法。"
        />
      </div>

      <EmptyState
        v-else
        title="输入问题开始调试"
        description="点击「测试召回」会返回通道原始得分、重排分数和命中原因。"
      />
    </div>
  </Drawer>
</template>

<script setup>
import { ref } from 'vue'
import { retrievalDebugApi } from '@/api'
import Drawer from '@/ui/Drawer.vue'
import Button from '@/ui/Button.vue'
import Chip from '@/ui/Chip.vue'
import EmptyState from '@/ui/EmptyState.vue'
import NumberField from '@/ui/NumberField.vue'
import Skeleton from '@/ui/Skeleton.vue'
import TextField from '@/ui/TextField.vue'

const props = defineProps({
  modelValue: Boolean,
  kbId: { type: [String, Number], required: true },
  kbName: { type: String, default: '知识库' }
})

defineEmits(['update:modelValue', 'open-chunk'])

const question = ref('')
const topK = ref(8)
const loading = ref(false)
const error = ref('')
const result = ref(null)

function formatScore(value) {
  return Number(value).toFixed(3)
}

async function runSearch() {
  const q = question.value.trim()
  if (!q || loading.value) return
  loading.value = true
  error.value = ''
  try {
    const response = await retrievalDebugApi.search({
      kbId: Number(props.kbId),
      question: q,
      topK: Number(topK.value) || 8
    })
    result.value = response.data || null
  } catch (searchError) {
    error.value = searchError.message || '召回测试失败'
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.debug-eyebrow {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.debug-body {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.debug-form {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.debug-controls {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.debug-topk {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  color: var(--content-secondary);
  font-size: var(--text-sm);
}

.debug-result {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.debug-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.debug-count {
  margin-left: auto;
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.debug-effective {
  margin: 0;
  padding: 8px 10px;
  border-radius: var(--radius-xs);
  background: var(--surface-sunken);
  color: var(--content-secondary);
  font-size: var(--text-sm);
}

.debug-chunks {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.debug-chunk {
  padding: 12px 14px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-sm);
  background: var(--surface-1);
}

.debug-chunk__head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 6px;
}

.debug-chunk__rank {
  color: var(--accent);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
}

.debug-chunk__doc {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--content-primary);
  font: inherit;
  font-size: var(--text-base);
  font-weight: var(--weight-medium);
  cursor: pointer;
  text-decoration: underline;
  text-underline-offset: 2px;
}

.debug-chunk__idx {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.debug-chunk__reason {
  margin: 0 0 4px;
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.debug-chunk__preview {
  margin: 0;
  color: var(--content-secondary);
  font-size: var(--text-sm);
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
}
</style>
