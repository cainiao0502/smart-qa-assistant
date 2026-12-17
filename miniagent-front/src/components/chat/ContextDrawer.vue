<template>
  <Drawer
    :model-value="modelValue"
    title="对话上下文"
    width="440px"
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <template #eyebrow>
      <span class="drawer-eyebrow">设置从下一次提问起生效</span>
    </template>

    <section class="context-section">
      <h3 class="context-section-title"><Icon name="book" :size="19" />知识库范围</h3>
      <SelectMenu
        :model-value="effectiveKbIds"
        :options="kbOptions"
        multiple
        searchable
        label="知识库范围"
        placeholder="选择一个或多个知识库"
        @update:model-value="onKbIdsChange"
      />
      <p class="context-hint">{{ isKnowledgeBaseMode ? `将在 ${effectiveKbIds.length} 个知识库中检索，并采用管理员配置的检索策略。` : '留空时使用通用对话，选择知识库后将按管理员配置检索。' }}</p>
    </section>

    <section class="context-section">
      <h3 class="context-section-title"><Icon name="settings" :size="19" />检索范围</h3>
      <details class="context-advanced" :open="advancedFilterCount > 0 || undefined">
        <summary class="context-advanced-summary">
          高级检索
          <span v-if="advancedFilterCount">已设 {{ advancedFilterCount }} 项</span>
          <Icon name="chevron-down" :size="16" />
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
              :placeholder="effectiveKbIds.length ? '默认检索所选知识库全部文档' : '请先选择知识库'"
              :disabled="!effectiveKbIds.length"
              @update:model-value="updateOption('documentIds', $event)"
            />
          </div>
        </div>
      </details>
    </section>

    <section v-if="showSkills" class="context-section">
      <h3 class="context-section-title"><Icon name="workflow" :size="19" />技能</h3>
      <SelectMenu
        :model-value="selectedSkillNames"
        :options="skillOptions"
        multiple
        searchable
        label="技能"
        :disabled="!skillOptions.length"
        :placeholder="skillOptions.length ? '按需选择技能' : '暂无可用技能'"
        @update:model-value="$emit('update:selectedSkillNames', $event)"
      />
      <p v-if="availableSkills.length" class="context-hint">
        共 {{ availableSkills.length }} 个技能，其中 {{ executableSkillCount }} 个可以直接执行。
      </p>
    </section>

    <template #footer>
      <Button variant="ghost" @click="$emit('reset')">恢复默认</Button>
      <Button variant="primary" @click="$emit('update:modelValue', false)">完成</Button>
    </template>
  </Drawer>
</template>

<script setup>
import { computed } from 'vue'
import Drawer from '@/ui/Drawer.vue'
import Icon from '@/ui/Icon.vue'
import Button from '@/ui/Button.vue'
import TextField from '@/ui/TextField.vue'
import SelectMenu from '@/ui/SelectMenu.vue'

const props = defineProps({
  modelValue: Boolean,
  knowledgeBases: { type: Array, default: () => [] },
  selectedKbId: { default: null },
  selectedKbIds: { type: Array, default: null },
  retrievalOptions: { type: Object, required: true },
  selectedSkillNames: { type: Array, default: () => [] },
  availableSkills: { type: Array, default: () => [] },
  showSkills: Boolean,
  availableDocuments: { type: Array, default: () => [] },
  isKnowledgeBaseMode: Boolean
})

const emit = defineEmits([
  'update:modelValue',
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
  // 单一数据源：只同步数组。再发一个单值事件会被父组件的单值 setter
  // 把多选结果改写成 [第一个库]（多库联合检索因此静默失效）。
  emit('update:selectedKbIds', list)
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
  gap: 12px;
  padding: 24px 0;
  border-top: 1px solid var(--stroke-subtle);
}

.context-section:first-of-type {
  border-top: 0;
  padding-top: 0;
}

.context-section-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: var(--text-body);
  font-weight: var(--weight-semibold);
}

.context-section-title .ui-icon {
  color: var(--accent);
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

.context-hint {
  font-size: var(--text-sm);
  line-height: 1.55;
  color: var(--content-muted);
}

.context-advanced {
  border-radius: var(--radius-md);
  background: var(--surface-0);
  margin-top: 5px;
}

.context-advanced-summary {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 11px 14px;
  color: var(--content-secondary);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
  cursor: pointer;
  list-style: none;
}

.context-advanced-summary::-webkit-details-marker {
  display: none;
}

.context-advanced-summary .ui-icon {
  margin-left: auto;
  color: var(--content-muted);
  transition: transform var(--dur-hover) var(--ease-standard);
}

.context-advanced[open] .context-advanced-summary .ui-icon {
  transform: rotate(180deg);
}

.context-advanced-body {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 4px 14px 16px;
}
</style>
