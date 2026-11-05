<template>
  <section class="retrieval-page">
    <AdminPageHeader
      title="检索配置"
      description="按知识库覆盖全局检索参数，未覆盖字段继承全局"
    >
      <template #actions>
        <SelectMenu
          :model-value="selectedKbId"
          :options="kbOptions"
          searchable
          placeholder="选择知识库"
          label="选择知识库"
          class="retrieval-kb-select"
          :disabled="!kbs.length"
          @update:model-value="selectKb"
        />
        <IconButton
          label="刷新检索配置"
          :disabled="!selectedKbId || loading"
          @click="loadConfig"
        >
          <svg width="14" height="14" viewBox="0 0 16 16" fill="none" aria-hidden="true">
            <path d="M13.2 6.4A5.4 5.4 0 1 0 13 9.6" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" />
            <path d="M13.4 3v3.6H9.8" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
        </IconButton>
      </template>
    </AdminPageHeader>

    <div class="retrieval-body">
      <div class="retrieval-inner">
        <div v-if="loadingKbs || loading" class="retrieval-loading">
          <Skeleton :rows="8" />
        </div>

        <div v-else-if="listError" class="ui-error-banner" role="alert">
          <span class="ui-error-banner__text">{{ listError }}</span>
          <div class="ui-error-banner__actions">
            <Button variant="secondary" size="sm" @click="loadKbs">重试</Button>
          </div>
        </div>

        <EmptyState
          v-else-if="!kbs.length"
          title="没有可管理的知识库"
          description="当前账号还没有可管理的知识库。"
        />

        <EmptyState
          v-else-if="!selectedKbId"
          title="请选择一个知识库"
          description="选择知识库后，可以覆盖其检索参数。"
        />

        <div v-else-if="loadError" class="ui-error-banner" role="alert">
          <span class="ui-error-banner__text">{{ loadError }}</span>
          <div class="ui-error-banner__actions">
            <Button variant="secondary" size="sm" @click="loadConfig">重试</Button>
          </div>
        </div>

        <template v-else-if="config">
          <div class="retrieval-status">
            <div class="retrieval-status__main">
              <StatusBadge
                :tone="overrideCount ? 'accent' : 'neutral'"
                :label="overrideCount ? `已覆盖 ${overrideCount} 项` : '全部继承全局'"
              />
              <span class="retrieval-status__text">
                共 {{ fields.length }} 项 · 未覆盖字段继承全局（app.rag.*）；请求显式 topK / scoreThreshold 仍会优先。
              </span>
              <Chip v-if="dirty" tone="warning">有未保存修改</Chip>
            </div>
            <span v-if="config.overrides?.updatedAt" class="retrieval-status__time">
              上次更新 {{ formatDate(config.overrides.updatedAt, { withTime: true }) }}
            </span>
          </div>

          <Accordion v-model="openGroups" :items="groupItems" class="retrieval-accordion">
            <template #badge-recall>
              <Chip :tone="groupCounts.recall ? 'accent' : 'neutral'">
                {{ groupCounts.recall ? `${groupCounts.recall} 项覆盖` : '全部继承' }}
              </Chip>
            </template>
            <template #badge-channels>
              <Chip :tone="groupCounts.channels ? 'accent' : 'neutral'">
                {{ groupCounts.channels ? `${groupCounts.channels} 项覆盖` : '全部继承' }}
              </Chip>
            </template>
            <template #badge-rerank>
              <Chip :tone="groupCounts.rerank ? 'accent' : 'neutral'">
                {{ groupCounts.rerank ? `${groupCounts.rerank} 项覆盖` : '全部继承' }}
              </Chip>
            </template>
            <template #badge-expansion>
              <Chip :tone="groupCounts.expansion ? 'accent' : 'neutral'">
                {{ groupCounts.expansion ? `${groupCounts.expansion} 项覆盖` : '全部继承' }}
              </Chip>
            </template>

            <template #body-recall>
              <RetrievalFieldRow
                v-for="field in groupFields.recall"
                :key="field.key"
                :field="field"
                v-model="form[field.key]"
                v-model:inherit="inherit[field.key]"
                :global-value="config.global?.[field.key]"
                :effective-value="effectiveValue(field)"
              />
            </template>

            <template #body-channels>
              <RetrievalFieldRow
                v-for="field in groupFields.channels"
                :key="field.key"
                :field="field"
                v-model="form[field.key]"
                v-model:inherit="inherit[field.key]"
                :global-value="config.global?.[field.key]"
                :effective-value="effectiveValue(field)"
              />
            </template>

            <template #body-rerank>
              <RetrievalFieldRow
                v-for="field in groupFields.rerank"
                :key="field.key"
                :field="field"
                v-model="form[field.key]"
                v-model:inherit="inherit[field.key]"
                :global-value="config.global?.[field.key]"
                :effective-value="effectiveValue(field)"
              />
            </template>

            <template #body-expansion>
              <RetrievalFieldRow
                v-for="field in groupFields.expansion"
                :key="field.key"
                :field="field"
                v-model="form[field.key]"
                v-model:inherit="inherit[field.key]"
                :global-value="config.global?.[field.key]"
                :effective-value="effectiveValue(field)"
              />
            </template>
          </Accordion>
        </template>
      </div>
    </div>

    <footer v-if="config && !loading && selectedKbId" class="retrieval-save">
      <div class="retrieval-save__inner">
        <div class="retrieval-save__state">
          <StatusBadge
            :tone="dirty ? 'warning' : 'neutral'"
            :dot="dirty"
            :label="dirty ? '有未保存修改' : '所有修改已保存'"
          />
        </div>
        <div class="retrieval-save__actions">
          <Button
            variant="ghost"
            size="sm"
            :disabled="!config?.overrides || saving"
            @click="reset"
          >
            重置为继承
          </Button>
          <Button
            variant="primary"
            size="sm"
            :loading="saving"
            :disabled="!dirty || loading"
            @click="save"
          >
            保存
          </Button>
        </div>
      </div>
    </footer>
  </section>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { kbApi, kbRetrievalApi } from '@/api'
import { confirm } from '@/composables/useConfirm'
import { useToast } from '@/composables/useToast'
import {
  buildFormState,
  buildInheritState,
  buildRetrievalPayload
} from '@/utils/retrievalConfig'
import { formatDate } from '@/utils/format'
import AdminPageHeader from '@/components/admin/AdminPageHeader.vue'
import RetrievalFieldRow from '@/components/admin/retrieval/RetrievalFieldRow.vue'
import Button from '@/ui/Button.vue'
import IconButton from '@/ui/IconButton.vue'
import Chip from '@/ui/Chip.vue'
import StatusBadge from '@/ui/StatusBadge.vue'
import SelectMenu from '@/ui/SelectMenu.vue'
import Accordion from '@/ui/Accordion.vue'
import Skeleton from '@/ui/Skeleton.vue'
import EmptyState from '@/ui/EmptyState.vue'

const toast = useToast()

const fields = [
  {
    key: 'topK',
    group: 'recall',
    label: '召回条数 topK',
    description: '送入上下文的最大切片数',
    type: 'number',
    min: 1,
    max: 20,
    step: 1
  },
  {
    key: 'scoreThreshold',
    group: 'recall',
    label: '融合分下限 scoreThreshold',
    description: '融合得分低于此值的切片会被丢弃',
    type: 'number',
    control: 'slider',
    min: 0,
    max: 1,
    step: 0.05,
    precision: 2
  },
  {
    key: 'queryRewriteEnabled',
    group: 'recall',
    label: '查询改写',
    description: '用 utility 模型改写问题以提升召回',
    type: 'boolean'
  },
  {
    key: 'vectorEnabled',
    group: 'channels',
    label: '向量通道',
    description: '启用向量语义通道',
    type: 'boolean'
  },
  {
    key: 'keywordEnabled',
    group: 'channels',
    label: '关键词通道',
    description: '启用关键词通道',
    type: 'boolean'
  },
  {
    key: 'keywordMinScore',
    group: 'channels',
    label: '关键词最低分',
    description: '关键词通道最低相关性分数',
    type: 'number',
    control: 'slider',
    min: 0,
    max: 1,
    step: 0.01,
    precision: 2
  },
  {
    key: 'diversityMaxPerDoc',
    group: 'channels',
    label: '每文档席位上限',
    description: '单篇文档最多占用的切片席位，0 表示不限',
    type: 'number',
    min: 0,
    max: 10,
    step: 1
  },
  {
    key: 'rerankEnabled',
    group: 'rerank',
    label: '重排',
    description: '对候选切片执行重排',
    type: 'boolean'
  },
  {
    key: 'candidateMultiplier',
    group: 'rerank',
    label: '候选倍数',
    description: '候选召回量相对 topK 的倍数',
    type: 'number',
    min: 1,
    max: 10,
    step: 1
  },
  {
    key: 'crossEncoderEnabled',
    group: 'rerank',
    label: 'Cross-Encoder',
    description: '使用 Cross-Encoder 精排',
    type: 'boolean'
  },
  {
    key: 'crossEncoderMinFusedScore',
    group: 'rerank',
    label: 'CE 融合分阈值',
    description: 'CE 精排后的融合分阈值',
    type: 'number',
    control: 'slider',
    min: 0,
    max: 1,
    step: 0.01,
    precision: 2
  },
  {
    key: 'contextExpansionEnabled',
    group: 'expansion',
    label: '上下文扩展',
    description: '命中切片时扩展相邻上下文',
    type: 'boolean'
  },
  {
    key: 'contextExpansionWindow',
    group: 'expansion',
    label: '扩展窗口',
    description: '向前后扩展的切片窗口',
    type: 'number',
    min: 0,
    max: 5,
    step: 1
  }
]

const groupItems = [
  { key: 'recall', title: '召回', hint: 'topK · 阈值 · 查询改写' },
  { key: 'channels', title: '通道', hint: '向量 / 关键词 / 多样性' },
  { key: 'rerank', title: '重排', hint: '重排 / 候选倍数 / CE' },
  { key: 'expansion', title: '扩展', hint: '相邻上下文窗口' }
]

const kbs = ref([])
const selectedKbId = ref(null)
const config = ref(null)
const form = reactive({})
const inherit = reactive({})
const loadingKbs = ref(false)
const loading = ref(false)
const saving = ref(false)
const loadError = ref('')
const listError = ref('')
const savedSignature = ref('')
const openGroups = ref(['recall', 'channels', 'rerank', 'expansion'])
let kbRequestId = 0
let configRequestId = 0

const kbOptions = computed(() => {
  return kbs.value.map((kb) => ({
    value: kb.id,
    label: kb.name,
    hint: kb.description || ''
  }))
})

const groupFields = computed(() => {
  const groups = { recall: [], channels: [], rerank: [], expansion: [] }
  fields.forEach((field) => groups[field.group].push(field))
  return groups
})

const overrideCount = computed(() => {
  return fields.filter((field) => !inherit[field.key]).length
})

const groupCounts = computed(() => {
  const counts = { recall: 0, channels: 0, rerank: 0, expansion: 0 }
  fields.forEach((field) => {
    if (!inherit[field.key]) counts[field.group] += 1
  })
  return counts
})

const payloadSignature = computed(() => {
  return JSON.stringify(buildRetrievalPayload(fields, form, inherit))
})

const dirty = computed(() => Boolean(config.value) && payloadSignature.value !== savedSignature.value)

function effectiveValue(field) {
  if (config.value?.effective && field.key in config.value.effective) {
    return config.value.effective[field.key]
  }
  return inherit[field.key] ? config.value?.global?.[field.key] : form[field.key]
}

onMounted(loadKbs)

async function loadKbs() {
  const requestId = ++kbRequestId
  loadingKbs.value = true
  listError.value = ''
  try {
    const response = await kbApi.list()
    if (requestId !== kbRequestId) return
    kbs.value = response.data || []
    if (kbs.value.length) {
      selectedKbId.value = kbs.value[0].id
      await loadConfig()
    }
  } catch (error) {
    if (requestId !== kbRequestId) return
    listError.value = error.message || '加载知识库失败'
  } finally {
    if (requestId === kbRequestId) {
      loadingKbs.value = false
    }
  }
}

async function loadConfig() {
  if (!selectedKbId.value) return
  const kbId = selectedKbId.value
  const requestId = ++configRequestId
  loading.value = true
  loadError.value = ''
  try {
    const response = await kbRetrievalApi.get(kbId)
    // 切换知识库后，旧请求不能覆盖新库的配置。
    if (requestId !== configRequestId || kbId !== selectedKbId.value) return
    config.value = response.data
    Object.assign(inherit, buildInheritState(fields, response.data?.overrides || {}))
    Object.assign(form, buildFormState(fields, response.data?.overrides || {}, response.data?.global || {}))
    savedSignature.value = JSON.stringify(buildRetrievalPayload(fields, form, inherit))
  } catch (error) {
    if (requestId !== configRequestId || kbId !== selectedKbId.value) return
    config.value = null
    savedSignature.value = ''
    loadError.value = error.message || '加载检索配置失败'
  } finally {
    if (requestId === configRequestId) {
      loading.value = false
    }
  }
}

function selectKb(kbId) {
  if (kbId === selectedKbId.value) return
  selectedKbId.value = kbId
  config.value = null
  loadError.value = ''
  savedSignature.value = ''
  loadConfig()
}

async function save() {
  if (!config.value || !selectedKbId.value) return
  const kbId = selectedKbId.value
  saving.value = true
  try {
    await kbRetrievalApi.update(kbId, buildRetrievalPayload(fields, form, inherit))
    toast.success('检索配置已保存')
    if (kbId === selectedKbId.value) {
      await loadConfig()
    }
  } catch (error) {
    toast.error(error.message || '保存检索配置失败')
  } finally {
    saving.value = false
  }
}

async function reset() {
  const kbId = selectedKbId.value
  if (!kbId) return
  const ok = await confirm({
    title: '恢复继承',
    message: '确定删除该知识库的全部检索覆盖？所有字段将继承全局。',
    confirmText: '恢复继承',
    tone: 'danger'
  })
  if (!ok) return

  try {
    await kbRetrievalApi.reset(kbId)
    toast.success('已恢复全部继承')
    if (kbId === selectedKbId.value) {
      await loadConfig()
    }
  } catch (error) {
    toast.error(error.message || '重置检索配置失败')
  }
}
</script>

<style scoped>
.retrieval-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  background: var(--surface-2);
}

.retrieval-kb-select {
  width: 240px;
}

.retrieval-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
}

.retrieval-inner {
  width: 100%;
  max-width: 880px;
  margin: 0 auto;
  padding: 16px 20px 24px;
}

.retrieval-loading {
  padding: 8px 0;
}

.retrieval-status {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding-bottom: 10px;
  border-bottom: 1px solid var(--stroke-subtle);
}

.retrieval-status__main {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  min-width: 0;
}

.retrieval-status__text {
  color: var(--content-muted);
  font-size: var(--text-xs);
  line-height: 1.55;
}

.retrieval-status__time {
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.retrieval-accordion {
  margin-top: 6px;
}

.retrieval-save {
  flex: none;
  border-top: 1px solid var(--stroke-subtle);
  background: var(--surface-2);
}

.retrieval-save__inner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
  max-width: 880px;
  margin: 0 auto;
  padding: 10px 20px;
}

.retrieval-save__state {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.retrieval-save__count {
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.retrieval-save__actions {
  display: flex;
  align-items: center;
  gap: 6px;
}

@media (max-width: 720px) {
  .retrieval-kb-select {
    width: 100%;
  }

  .retrieval-inner {
    padding: 12px;
  }

  .retrieval-status {
    align-items: flex-start;
  }

  .retrieval-save__inner {
    flex-wrap: wrap;
    padding: 10px 12px;
  }

  .retrieval-save__actions {
    margin-left: auto;
  }
}
</style>