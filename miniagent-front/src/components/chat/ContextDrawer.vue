<template>
  <Drawer
    :model-value="modelValue"
    title="对话上下文"
    width="440px"
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <template #eyebrow>
      <span class="drawer-eyebrow">仅作用于后续提问，不修改知识库数据</span>
    </template>

    <section class="context-section">
      <h3 class="context-section-title">知识库范围</h3>
      <SelectMenu
        :model-value="effectiveKbIds"
        :options="kbOptions"
        multiple
        searchable
        label="知识库范围"
        placeholder="通用助手（留空则不使用知识库）"
        @update:model-value="onKbIdsChange"
      />
      <p class="context-hint">支持多选知识库做联合检索；不选时以通用助手模式直接回答。</p>
    </section>

    <section class="context-section">
      <h3 class="context-section-title">检索参数</h3>
      <div class="context-grid">
        <div class="context-field">
          <span class="context-label">TopK</span>
          <NumberField
            :model-value="retrievalOptions.topK"
            :min="1"
            :max="20"
            :disabled="!isKnowledgeBaseMode"
            aria-label="TopK"
            @update:model-value="updateOption('topK', $event)"
          />
        </div>

        <div class="context-field">
          <span class="context-label">相似度阈值</span>
          <div class="context-inline">
            <Slider
              :model-value="retrievalOptions.scoreThreshold"
              :min="0"
              :max="1"
              :step="0.05"
              :disabled="!isKnowledgeBaseMode"
              aria-label="相似度阈值"
              @update:model-value="updateOption('scoreThreshold', $event)"
            />
            <span class="context-value">{{ Number(retrievalOptions.scoreThreshold).toFixed(2) }}</span>
          </div>
        </div>
      </div>

      <details class="context-advanced" :open="advancedFilterCount > 0 || undefined">
        <summary class="context-advanced-summary">
          高级检索
          <span v-if="advancedFilterCount > 0" class="context-advanced-count">{{ advancedFilterCount }}</span>
        </summary>
        <div class="context-advanced-body">
          <div class="context-field">
            <span class="context-label">文档类型</span>
            <SelectMenu
              :model-value="retrievalOptions.fileTypes"
              :options="fileTypeOptions"
              multiple
              label="文档类型"
              placeholder="不过滤文档类型"
              :disabled="!isKnowledgeBaseMode"
              @update:model-value="updateOption('fileTypes', $event)"
            />
          </div>

          <div class="context-field">
            <span class="context-label">文档名称关键词</span>
            <TextField
              :model-value="retrievalOptions.documentNameKeyword"
              placeholder="例如：guide、部署、FAQ"
              aria-label="文档名称关键词"
              clearable
              :disabled="!isKnowledgeBaseMode"
              @update:model-value="updateOption('documentNameKeyword', $event)"
            />
          </div>

          <div class="context-field">
            <span class="context-label">指定文档范围</span>
            <SelectMenu
              :model-value="retrievalOptions.documentIds"
              :options="documentOptions"
              multiple
              searchable
              label="指定文档范围"
              placeholder="默认检索所选知识库全部文档"
              :disabled="!effectiveKbIds.length"
              @update:model-value="updateOption('documentIds', $event)"
            />
          </div>
        </div>
      </details>
    </section>

    <section class="context-section">
      <h3 class="context-section-title">技能</h3>
      <SelectMenu
        :model-value="selectedSkillNames"
        :options="skillOptions"
        multiple
        searchable
        label="技能"
        placeholder="不启用额外 skill"
        @update:model-value="$emit('update:selectedSkillNames', $event)"
      />
      <p v-if="availableSkills.length" class="context-hint">
        可选 {{ availableSkills.length }} 个 skill，其中 {{ executableSkillCount }} 个可直接作为执行器。
      </p>
    </section>

    <template #footer>
      <Button variant="ghost" size="sm" @click="$emit('reset')">恢复默认</Button>
      <Button variant="primary" size="sm" @click="$emit('update:modelValue', false)">完成</Button>
    </template>
  </Drawer>
</template>

<script setup>
import { computed } from 'vue'
import Drawer from '@/ui/Drawer.vue'
import Button from '@/ui/Button.vue'
import TextField from '@/ui/TextField.vue'
import NumberField from '@/ui/NumberField.vue'
import Slider from '@/ui/Slider.vue'
import SelectMenu from '@/ui/SelectMenu.vue'

const props = defineProps({
  modelValue: Boolean,
  knowledgeBases: { type: Array, default: () => [] },
  selectedKbId: { default: null },
  selectedKbIds: { type: Array, default: null },
  retrievalOptions: { type: Object, required: true },
  selectedSkillNames: { type: Array, default: () => [] },
  availableSkills: { type: Array, default: () => [] },
  availableDocuments: { type: Array, default: () => [] },
  isKnowledgeBaseMode: Boolean
})

const emit = defineEmits([
  'update:modelValue',
  'update:selectedKbId',
  'update:selectedKbIds',
  'update:retrievalOptions',
  'update:selectedSkillNames',
  'reset'
])

const effectiveKbIds = computed(() => {
  if (Array.isArray(props.selectedKbIds)) return props.selectedKbIds
  return props.selectedKbId !== null && props.selectedKbId !== undefined ? [props.selectedKbId] : []
})

const kbOptions = computed(() =>
  props.knowledgeBases.map((kb) => ({
    value: kb.id,
    label: kb.name,
    hint: kb.role || ''
  }))
)

const fileTypeOptions = ['pdf', 'txt', 'md', 'doc', 'docx'].map((type) => ({
  value: type,
  label: type.toUpperCase()
}))

const documentOptions = computed(() => {
  const multi = effectiveKbIds.value.length > 1
  return props.availableDocuments.map((doc) => {
    const typeText = doc.fileType ? String(doc.fileType).toUpperCase() : ''
    const hintParts = []
    if (multi && doc.kbName) hintParts.push(doc.kbName)
    if (typeText) hintParts.push(typeText)
    return {
      value: doc.id,
      label: doc.name,
      hint: hintParts.join(' · ')
    }
  })
})

const skillOptions = computed(() => {
  return props.availableSkills.map((skill) => ({
    value: skill.name,
    label: skill.title || skill.name,
    hint: skill.executable ? '执行器' : 'Prompt'
  }))
})

const executableSkillCount = computed(() => props.availableSkills.filter((skill) => skill.executable).length)

const advancedFilterCount = computed(() => {
  let count = 0
  if (props.retrievalOptions.fileTypes?.length) count += 1
  if (props.retrievalOptions.documentNameKeyword?.trim()) count += 1
  if (props.retrievalOptions.documentIds?.length) count += 1
  return count
})

function onKbIdsChange(values) {
  const list = Array.isArray(values) ? values : []
  emit('update:selectedKbIds', list)
  emit('update:selectedKbId', list.length ? list[0] : null)
}

function updateOption(key, value) {
  emit('update:retrievalOptions', { ...props.retrievalOptions, [key]: value })
}
</script>

<style scoped>
.drawer-eyebrow {
  font-size: var(--text-xs);
  color: var(--content-muted);
}

.context-section {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 16px 0;
  border-top: 1px solid var(--stroke-subtle);
}

.context-section:first-of-type {
  border-top: 0;
  padding-top: 0;
}

.context-section-title {
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
  letter-spacing: 0.06em;
  text-transform: uppercase;
  color: var(--content-muted);
}

.context-grid {
  display: grid;
  grid-template-columns: 108px minmax(0, 1fr);
  gap: 12px;
  align-items: end;
}

.context-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.context-label {
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
  color: var(--content-secondary);
}

.context-inline {
  display: flex;
  align-items: center;
  gap: 10px;
}

.context-inline :deep(.ui-slider) {
  flex: 1;
}

.context-value {
  min-width: 32px;
  color: var(--content-primary);
  font-family: var(--font-mono);
  font-size: var(--text-sm);
  font-variant-numeric: tabular-nums;
  text-align: right;
}

.context-hint {
  font-size: var(--text-sm);
  line-height: 1.55;
  color: var(--content-muted);
}

.context-advanced {
  padding-top: 2px;
  border-top: 1px dashed var(--stroke-subtle);
}

.context-advanced-summary {
  display: flex;
  align-items: center;
  gap: 6px;
  padding-top: 8px;
  color: var(--content-secondary);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
  cursor: pointer;
  list-style: none;
}

.context-advanced-summary::-webkit-details-marker {
  display: none;
}

.context-advanced-summary::before {
  content: "▸";
  color: var(--content-muted);
  transition: transform var(--dur-hover) var(--ease-standard);
}

.context-advanced[open] .context-advanced-summary::before {
  transform: rotate(90deg);
}

.context-advanced-count {
  min-width: 18px;
  padding: 0 6px;
  border-radius: var(--radius-pill);
  background: var(--accent-soft);
  color: var(--accent);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  text-align: center;
}

.context-advanced-body {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-top: 10px;
}
</style>