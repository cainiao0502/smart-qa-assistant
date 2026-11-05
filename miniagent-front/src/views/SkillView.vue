<template>
  <section class="skill-workspace">
    <AdminPageHeader
      title="Skill"
      description="注册、调试与维护提示词型能力"
    >
      <template #actions>
        <Button variant="primary" size="sm" @click="openCreateDialog">
          <template #icon>
            <svg width="12" height="12" viewBox="0 0 12 12" fill="none" aria-hidden="true">
              <path d="M6 1.6v8.8M1.6 6h8.8" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" />
            </svg>
          </template>
          新建 Skill
        </Button>
        <IconButton label="导入 SKILL.md" :disabled="importing" @click="triggerImport">
          <Spinner v-if="importing" :size="14" />
          <svg v-else width="14" height="14" viewBox="0 0 16 16" fill="none" aria-hidden="true">
            <path d="M8 11V2.6m0 0L4.6 6M8 2.6 11.4 6M2.8 11.5V13a1 1 0 0 0 1 1h8.4a1 1 0 0 0 1-1v-1.5" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
        </IconButton>
        <IconButton label="重新加载 Skills" :disabled="reloading" @click="reloadSkills">
          <Spinner v-if="reloading" :size="14" />
          <svg v-else width="14" height="14" viewBox="0 0 16 16" fill="none" aria-hidden="true">
            <path d="M13.2 6.4A5.4 5.4 0 1 0 13 9.6" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" />
            <path d="M13.4 3v3.6H9.8" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
        </IconButton>
      </template>
    </AdminPageHeader>

    <input
      ref="fileInputRef"
      class="hidden-file-input"
      type="file"
      accept=".md,text/markdown"
      @change="onImportFileChange"
    />

    <SplitPane list-width="280px">
      <template #list>
        <div class="skill-list-toolbar">
          <TextField
            v-model="skillSearchKeyword"
            placeholder="搜索 skill"
            clearable
            aria-label="搜索 Skill"
          />
          <span class="skill-list-count">{{ filteredSkills.length }} / {{ skills.length }}</span>
        </div>

        <div class="skill-list-body">
          <div v-if="listError" class="ui-error-banner" role="alert">
            <span class="ui-error-banner__text">{{ listError }}</span>
            <div class="ui-error-banner__actions">
              <Button variant="secondary" size="sm" @click="loadSkills()">重试</Button>
            </div>
          </div>

          <Skeleton v-if="listLoading" :rows="6" />

          <template v-else-if="filteredSkills.length">
            <button
              v-for="skill in filteredSkills"
              :key="skill.name"
              type="button"
              class="skill-item"
              :class="{ 'is-selected': selectedSkillName === skill.name }"
              @click="selectSkill(skill.name)"
            >
              <span class="skill-item__top">
                <StatusDot :status="skill.executable ? 'success' : 'idle'" :pulse="false" />
                <strong :title="skill.title || skill.name">{{ skill.title || skill.name }}</strong>
              </span>
              <span class="skill-item__desc">{{ skill.description || '暂无描述' }}</span>
              <span class="skill-item__meta">
                <code>{{ skill.name }}</code>
                <code v-if="skill.toolName">{{ skill.toolName }}</code>
              </span>
            </button>
          </template>

          <EmptyState
            v-else-if="skills.length"
            title="没有匹配的 Skill"
            description="换个关键词，或清空搜索。"
          />
          <EmptyState
            v-else-if="!listError"
            title="还没有本地 Skill"
            description="可以从右上角新建，或导入 SKILL.md。"
          />
        </div>
      </template>

      <div v-if="detailLoading" class="skill-detail">
        <div class="skill-detail-loading">
          <Skeleton :rows="10" />
        </div>
      </div>

      <div v-else-if="detailError" class="skill-detail">
        <div class="ui-error-banner" role="alert">
          <span class="ui-error-banner__text">{{ detailError }}</span>
          <div class="ui-error-banner__actions">
            <Button variant="secondary" size="sm" @click="selectSkill(selectedSkillName)">重试</Button>
          </div>
        </div>
      </div>

      <div v-else-if="skillDetail" class="skill-detail">
        <header class="skill-detail-head">
          <div class="skill-detail-title">
            <h2>{{ skillDetail.title || skillDetail.name }}</h2>
            <div class="skill-detail-badges">
              <StatusBadge
                :label="skillDetail.executable ? '可执行 Skill' : 'Prompt Skill'"
                :tone="skillDetail.executable ? 'success' : 'neutral'"
              />
              <code class="skill-name">{{ skillDetail.name }}</code>
            </div>
            <p>{{ skillDetail.description || '暂无描述' }}</p>
          </div>

          <div class="skill-detail-actions">
            <Button
              variant="primary"
              size="sm"
              :disabled="!skillDetail.executable"
              @click="openDebugDrawer"
            >
              调试
            </Button>
            <KebabMenu
              :items="detailMenuItems"
              label="Skill 操作"
              @select="handleDetailMenu"
            />
          </div>
        </header>

        <div class="skill-detail-body">
          <DescriptionList :items="detailMetaItems" dense />

          <div class="skill-schema">
            <span class="skill-section-label">参数 Schema</span>
            <span class="skill-schema__summary">{{ schemaSummary }}</span>
          </div>

          <p v-if="!skillDetail.executable" class="skill-hint">
            该 Skill 为 Prompt 型，仅注入提示词，不支持调试执行。
          </p>

          <Accordion v-model="contentOpen" :items="contentItems" class="skill-content-accordion">
            <template #body-content>
              <CodeBlock
                :code="skillDetail.content || ''"
                language="markdown"
                max-height="46vh"
              />
            </template>
          </Accordion>
        </div>
      </div>

      <EmptyState
        v-else
        title="选择一个 Skill"
        description="左侧选择一个 Skill 查看详情、参数与内容。"
      />
    </SplitPane>

    <Drawer v-model="editorDrawerOpen" :title="editorMode === 'create' ? '新建 Skill' : '编辑 Skill'" width="580px">
      <template #eyebrow>
        <span class="drawer-note">Skill 由 SKILL.md 与可选参数 Schema 组成</span>
      </template>

      <div class="editor-form">
        <div class="form-grid">
          <TextField v-model="editorForm.name" label="Skill 名称" placeholder="例如：codeagent 或 api-helper" />
          <TextField v-model="editorForm.title" label="标题" placeholder="例如：Code Agent" />
        </div>

        <TextField
          v-model="editorForm.description"
          label="描述"
          placeholder="一句话说明这个 skill 用来做什么。"
        />

        <div class="form-grid">
          <TextField v-model="editorForm.toolName" label="Tool Name" placeholder="留空表示普通 Prompt Skill" />
          <TextField v-model="editorForm.executorType" label="Executor Type" placeholder="例如：llm_transform" />
        </div>

        <label class="form-field">
          <span class="form-label">参数 Schema JSON</span>
          <TextArea
            v-model="editorForm.debugArgumentsSchemaJson"
            class="mono-area"
            :rows="5"
            :max-rows="10"
            placeholder='{"type":"object","properties":{"language":{"type":"string","title":"语言","enum":["java","python"]}}}'
            aria-label="参数 Schema JSON"
          />
        </label>

        <label class="form-field">
          <span class="form-label">Markdown 内容</span>
          <TextArea
            v-model="editorForm.content"
            class="mono-area"
            :rows="12"
            :max-rows="20"
            placeholder="# Skill Title&#10;&#10;在这里填写 skill 正文。"
            aria-label="Skill Markdown 内容"
          />
        </label>

        <div v-if="editorMode === 'create'" class="form-switch">
          <span>如果同名已存在则覆盖</span>
          <Switch v-model="editorForm.overwrite" label="同名覆盖" />
        </div>
      </div>

      <template #footer>
        <Button variant="ghost" size="sm" @click="editorDrawerOpen = false">取消</Button>
        <Button variant="primary" size="sm" :loading="saving" @click="submitEditor">
          {{ editorMode === 'create' ? '创建 Skill' : '保存修改' }}
        </Button>
      </template>
    </Drawer>

    <Drawer v-model="importDrawerOpen" title="导入 Skill" width="500px">
      <template #eyebrow>
        <span class="drawer-note">从本地 SKILL.md 导入，可指定名称与覆盖策略</span>
      </template>

      <div class="editor-form">
        <TextField :model-value="pendingImport.fileName" label="文件" disabled />
        <TextField v-model="pendingImport.name" label="Skill 名称" placeholder="默认使用文件名" />
        <div class="form-switch">
          <span>如果同名已存在则覆盖</span>
          <Switch v-model="pendingImport.overwrite" label="同名覆盖" />
        </div>
      </div>

      <template #footer>
        <Button variant="ghost" size="sm" @click="clearPendingImport">取消</Button>
        <Button variant="primary" size="sm" :loading="importing" @click="confirmImport">开始导入</Button>
      </template>
    </Drawer>

    <Drawer v-model="debugDrawerOpen" title="调试执行" width="600px">
      <template #eyebrow>
        <span class="drawer-note">{{ skillDetail?.executorType || 'executable' }} · 直接对当前 Skill 发起一次调试调用</span>
      </template>

      <div class="debug-form">
        <label class="form-field">
          <span class="form-label">问题</span>
          <TextArea
            v-model="debugForm.question"
            :rows="3"
            :max-rows="5"
            placeholder="例如：基于这个 skill 的规则，给出一个实现建议。"
            aria-label="调试问题"
          />
        </label>

        <template v-if="hasDebugSchema">
          <div class="debug-grid">
            <div
              v-for="field in debugSchemaFields"
              :key="field.key"
              class="schema-field"
              :class="{ 'debug-span-2': field.type !== 'boolean' && !field.enumValues }"
            >
              <span class="schema-label">
                {{ field.title }}
                <span v-if="field.required" class="schema-required">*</span>
              </span>
              <span v-if="field.description" class="schema-description">{{ field.description }}</span>
              <span v-if="field.tipText" class="schema-tip">{{ field.tipText }}</span>

              <SelectMenu
                v-if="field.enumValues"
                :model-value="debugSchemaValues[field.key]"
                :options="field.enumValues.map((value) => ({ value, label: String(value) }))"
                :label="field.title"
                @update:model-value="(value) => { debugSchemaValues[field.key] = value; clearDebugValidationError(field.key) }"
              />
              <Switch
                v-else-if="field.type === 'boolean'"
                :model-value="Boolean(debugSchemaValues[field.key])"
                :label="field.title"
                @update:model-value="(value) => { debugSchemaValues[field.key] = value; clearDebugValidationError(field.key) }"
              />
              <TextField
                v-else-if="field.type === 'number' || field.type === 'integer'"
                :model-value="String(debugSchemaValues[field.key] ?? '')"
                type="number"
                :aria-label="field.title"
                @update:model-value="(value) => { debugSchemaValues[field.key] = value; clearDebugValidationError(field.key) }"
              />
              <TextField
                v-else
                :model-value="String(debugSchemaValues[field.key] ?? '')"
                :aria-label="field.title"
                @update:model-value="(value) => { debugSchemaValues[field.key] = value; clearDebugValidationError(field.key) }"
              />

              <span v-if="debugValidationErrors[field.key]" class="schema-error">
                {{ debugValidationErrors[field.key] }}
              </span>
            </div>

            <div class="debug-span-2 preview-block">
              <span class="debug-result-label">参数预览</span>
              <CodeBlock :code="generatedArgumentsPreview" language="json" max-height="220px" />
            </div>
          </div>
        </template>

        <label v-else class="form-field">
          <span class="form-label">参数 JSON</span>
          <TextArea
            v-model="debugForm.argumentsText"
            class="mono-area"
            :rows="4"
            :max-rows="8"
            placeholder='例如：{"language":"java","mode":"review"}'
            aria-label="调试参数 JSON"
          />
        </label>

        <div class="debug-actions">
          <Button variant="primary" size="sm" :loading="debugging" @click="runSkillDebug">调试执行</Button>
          <Button variant="secondary" size="sm" :loading="savingDebugSample" @click="saveDebugSample">
            保存为样例
          </Button>
          <Button variant="ghost" size="sm" @click="resetDebugForm">清空</Button>
        </div>

        <div v-if="debugResult" class="debug-result">
          <div class="debug-result-section">
            <span class="debug-result-label">摘要</span>
            <p>{{ debugResult.summary || '-' }}</p>
          </div>
          <div class="debug-result-section">
            <span class="debug-result-label">输出</span>
            <CodeBlock :code="debugResult.output || '-'" language="text" max-height="260px" />
          </div>
          <div class="debug-result-section">
            <span class="debug-result-label">Trace</span>
            <CodeBlock :code="formatDebugTrace(debugResult.trace)" language="json" max-height="260px" />
          </div>
        </div>
      </div>
    </Drawer>
  </section>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { skillApi } from '@/api'
import { confirm } from '@/composables/useConfirm'
import { useToast } from '@/composables/useToast'
import { formatDate } from '@/utils/format'
import AdminPageHeader from '@/components/admin/AdminPageHeader.vue'
import SplitPane from '@/components/admin/SplitPane.vue'
import Button from '@/ui/Button.vue'
import IconButton from '@/ui/IconButton.vue'
import StatusBadge from '@/ui/StatusBadge.vue'
import StatusDot from '@/ui/StatusDot.vue'
import TextField from '@/ui/TextField.vue'
import TextArea from '@/ui/TextArea.vue'
import SelectMenu from '@/ui/SelectMenu.vue'
import Switch from '@/ui/Switch.vue'
import Spinner from '@/ui/Spinner.vue'
import Skeleton from '@/ui/Skeleton.vue'
import EmptyState from '@/ui/EmptyState.vue'
import DescriptionList from '@/ui/DescriptionList.vue'
import Accordion from '@/ui/Accordion.vue'
import CodeBlock from '@/ui/CodeBlock.vue'
import KebabMenu from '@/ui/KebabMenu.vue'
import Drawer from '@/ui/Drawer.vue'

const toast = useToast()

const skills = ref([])
const skillSearchKeyword = ref('')
const selectedSkillName = ref('')
const skillDetail = ref(null)
const detailLoading = ref(false)
const listLoading = ref(false)
const listError = ref('')
const detailError = ref('')
let listRequestId = 0
let detailRequestId = 0
const reloading = ref(false)
const importing = ref(false)
const saving = ref(false)
const debugging = ref(false)
const savingDebugSample = ref(false)

const editorDrawerOpen = ref(false)
const editorMode = ref('create')
const importDrawerOpen = ref(false)
const debugDrawerOpen = ref(false)
const editingOriginalName = ref('')
const fileInputRef = ref(null)
const contentOpen = ref([])

const editorForm = reactive({
  name: '',
  title: '',
  description: '',
  toolName: '',
  executorType: '',
  debugArgumentsSchemaJson: '',
  content: '',
  overwrite: false
})

const pendingImport = reactive({
  file: null,
  fileName: '',
  name: '',
  overwrite: false
})

const debugForm = reactive({
  question: '',
  argumentsText: ''
})

const debugSchemaValues = reactive({})
const debugResult = ref(null)
const debugValidationErrors = ref({})

const detailMenuItems = [
  { key: 'edit', label: '编辑' },
  { key: 'delete', label: '删除', danger: true, separatorBefore: true }
]

const contentItems = computed(() => [
  {
    key: 'content',
    title: 'Skill 内容',
    hint: `${(skillDetail.value?.content || '').length} 字符`
  }
])

const filteredSkills = computed(() => {
  const keyword = skillSearchKeyword.value.trim().toLowerCase()
  if (!keyword) return skills.value
  return skills.value.filter((skill) => {
    return [skill.name, skill.title, skill.description]
      .filter(Boolean)
      .some((value) => String(value).toLowerCase().includes(keyword))
  })
})

const detailMetaItems = computed(() => {
  const detail = skillDetail.value
  if (!detail) return []
  const items = [
    { label: '来源', value: detail.sourcePath || '—' },
    { label: 'Tool Name', value: detail.toolName || '—', mono: true },
    { label: 'Executor', value: detail.executorType || '—', mono: true }
  ]
  if (detail.createdAt) {
    items.push({ label: '创建时间', value: formatDate(detail.createdAt, { withTime: true }) })
  }
  if (detail.updatedAt) {
    items.push({ label: '更新时间', value: formatDate(detail.updatedAt, { withTime: true }) })
  }
  return items
})

const schemaSummary = computed(() => {
  const raw = skillDetail.value?.debugArgumentsSchemaJson
  if (!raw || !String(raw).trim()) return '未定义参数 Schema'
  try {
    const schema = parseSchemaDefinition(raw)
    if (!schema) return 'Schema 不是 object 结构'
    const fields = debugSchemaFields.value.length
    const required = new Set(schema.required || []).size
    return `${fields} 个字段 · ${required} 个必填`
  } catch {
    return 'Schema JSON 格式不正确'
  }
})

function parseSchemaDefinition(schemaText) {
  if (!schemaText || !schemaText.trim()) return null
  const parsed = JSON.parse(schemaText)
  if (!parsed || parsed.type !== 'object' || typeof parsed.properties !== 'object') {
    return null
  }
  return parsed
}

const parsedDebugSchema = computed(() => {
  try {
    return parseSchemaDefinition(skillDetail.value?.debugArgumentsSchemaJson || '')
  } catch {
    return null
  }
})

const debugSchemaFields = computed(() => {
  const properties = parsedDebugSchema.value?.properties || {}
  const requiredSet = new Set(parsedDebugSchema.value?.required || [])
  return Object.entries(properties).map(([key, definition]) => ({
    key,
    title: definition?.title || key,
    description: definition?.description || '',
    type: definition?.type || 'string',
    enumValues: Array.isArray(definition?.enum) ? definition.enum : null,
    defaultValue: definition?.default,
    required: requiredSet.has(key),
    minimum: definition?.minimum,
    maximum: definition?.maximum,
    minLength: definition?.minLength,
    maxLength: definition?.maxLength,
    tipText: buildFieldTipText(definition, requiredSet.has(key))
  }))
})

const hasDebugSchema = computed(() => debugSchemaFields.value.length > 0)

const generatedArgumentsPreview = computed(() => {
  if (!hasDebugSchema.value) {
    return debugForm.argumentsText || '{}'
  }
  const result = {}
  for (const field of debugSchemaFields.value) {
    result[field.key] = coerceSchemaValue(field, debugSchemaValues[field.key])
  }
  return JSON.stringify(result, null, 2)
})

function resetEditorForm() {
  editorForm.name = ''
  editorForm.title = ''
  editorForm.description = ''
  editorForm.toolName = ''
  editorForm.executorType = ''
  editorForm.debugArgumentsSchemaJson = ''
  editorForm.content = ''
  editorForm.overwrite = false
}

function resetDebugForm() {
  debugForm.question = ''
  debugForm.argumentsText = ''
  Object.keys(debugSchemaValues).forEach((key) => {
    delete debugSchemaValues[key]
  })
  debugValidationErrors.value = {}
  debugResult.value = null
}

function syncDebugFormFromDetail() {
  debugForm.question = skillDetail.value?.debugQuestion || ''
  debugForm.argumentsText = skillDetail.value?.debugArgumentsJson || ''
  hydrateDebugSchemaValues()
  debugValidationErrors.value = {}
  debugResult.value = null
}

function coerceSchemaValue(field, value) {
  if (field.type === 'number' || field.type === 'integer') {
    if (value === '' || value === null || value === undefined) return null
    const numericValue = Number(value)
    return Number.isFinite(numericValue) ? numericValue : null
  }
  if (field.type === 'boolean') return Boolean(value)
  return value ?? ''
}

function buildFieldTipText(definition, required) {
  const tips = []
  if (required) tips.push('Required')
  if (Array.isArray(definition?.enum) && definition.enum.length) {
    tips.push(`Options: ${definition.enum.join(' / ')}`)
  }
  if (definition?.type === 'integer' || definition?.type === 'number') {
    if (definition?.minimum !== undefined && definition?.maximum !== undefined) {
      tips.push(`Range: ${definition.minimum} - ${definition.maximum}`)
    } else if (definition?.minimum !== undefined) {
      tips.push(`Min: ${definition.minimum}`)
    } else if (definition?.maximum !== undefined) {
      tips.push(`Max: ${definition.maximum}`)
    }
  }
  if (definition?.type === 'string') {
    if (definition?.minLength !== undefined && definition?.maxLength !== undefined) {
      tips.push(`Length: ${definition.minLength} - ${definition.maxLength}`)
    } else if (definition?.minLength !== undefined) {
      tips.push(`Min length: ${definition.minLength}`)
    } else if (definition?.maxLength !== undefined) {
      tips.push(`Max length: ${definition.maxLength}`)
    }
  }
  return tips.join('  |  ')
}

function clearDebugValidationError(fieldKey) {
  if (!fieldKey || !debugValidationErrors.value[fieldKey]) return
  const nextErrors = { ...debugValidationErrors.value }
  delete nextErrors[fieldKey]
  debugValidationErrors.value = nextErrors
}

function buildDefaultSchemaValue(field) {
  if (field.defaultValue !== undefined && field.defaultValue !== null) return field.defaultValue
  if (field.enumValues?.length) return field.enumValues[0]
  if (field.type === 'boolean') return false
  if (field.type === 'number' || field.type === 'integer') return 0
  return ''
}

function hydrateDebugSchemaValues() {
  Object.keys(debugSchemaValues).forEach((key) => delete debugSchemaValues[key])
  if (!hasDebugSchema.value) return

  let parsedArguments = {}
  if (debugForm.argumentsText.trim()) {
    try {
      parsedArguments = JSON.parse(debugForm.argumentsText)
    } catch {
      parsedArguments = {}
    }
  }

  for (const field of debugSchemaFields.value) {
    const incomingValue = parsedArguments[field.key]
    debugSchemaValues[field.key] = incomingValue !== undefined
      ? incomingValue
      : buildDefaultSchemaValue(field)
  }
}

function normalizeImportedName(fileName) {
  return String(fileName || '').replace(/\.md$/i, '').trim()
}

async function loadSkills(preferredName = '') {
  const requestId = ++listRequestId
  listLoading.value = true
  listError.value = ''
  try {
    const response = await skillApi.list()
    if (requestId !== listRequestId) return
    skills.value = response.data || []
    const nextName = preferredName || selectedSkillName.value || skills.value[0]?.name || ''
    selectedSkillName.value = nextName
    if (nextName) {
      await selectSkill(nextName)
    } else {
      skillDetail.value = null
    }
  } catch (error) {
    if (requestId !== listRequestId) return
    listError.value = error.message || '加载 Skill 列表失败'
  } finally {
    if (requestId === listRequestId) {
      listLoading.value = false
    }
  }
}

async function selectSkill(name) {
  if (!name) return
  const requestId = ++detailRequestId
  selectedSkillName.value = name
  detailLoading.value = true
  detailError.value = ''
  try {
    const response = await skillApi.getDetail(name)
    if (requestId !== detailRequestId || selectedSkillName.value !== name) return
    skillDetail.value = response.data || null
    contentOpen.value = []
    syncDebugFormFromDetail()
  } catch (error) {
    if (requestId !== detailRequestId || selectedSkillName.value !== name) return
    skillDetail.value = null
    detailError.value = error.message || '加载 skill 详情失败'
  } finally {
    if (requestId === detailRequestId) {
      detailLoading.value = false
    }
  }
}

async function reloadSkills() {
  reloading.value = true
  try {
    await skillApi.reload()
    await loadSkills(selectedSkillName.value)
    toast.success('Skills 已重新加载')
  } catch (error) {
    toast.error(error.message || '重新加载 skills 失败')
  } finally {
    reloading.value = false
  }
}

function openCreateDialog() {
  editorMode.value = 'create'
  editingOriginalName.value = ''
  resetEditorForm()
  editorDrawerOpen.value = true
}

function openEditDialog() {
  if (!skillDetail.value) return
  editorMode.value = 'edit'
  editingOriginalName.value = skillDetail.value.name
  editorForm.name = skillDetail.value.name || ''
  editorForm.title = skillDetail.value.title || ''
  editorForm.description = skillDetail.value.description || ''
  editorForm.toolName = skillDetail.value.toolName || ''
  editorForm.executorType = skillDetail.value.executorType || ''
  editorForm.debugArgumentsSchemaJson = skillDetail.value.debugArgumentsSchemaJson || ''
  editorForm.content = skillDetail.value.content || ''
  editorForm.overwrite = false
  editorDrawerOpen.value = true
}

async function submitEditor() {
  if (!editorForm.name.trim()) {
    toast.warning('请先填写 Skill 名称')
    return
  }
  if (editorForm.debugArgumentsSchemaJson.trim()) {
    try {
      parseSchemaDefinition(editorForm.debugArgumentsSchemaJson)
    } catch {
      toast.error('参数 Schema JSON 格式不正确')
      return
    }
  }

  saving.value = true
  try {
    const payload = {
      name: editorForm.name.trim(),
      title: editorForm.title.trim() || null,
      description: editorForm.description.trim() || null,
      toolName: editorForm.toolName.trim() || null,
      executorType: editorForm.executorType.trim() || null,
      debugQuestion: editorMode.value === 'edit' ? (skillDetail.value?.debugQuestion || null) : null,
      debugArgumentsJson: editorMode.value === 'edit' ? (skillDetail.value?.debugArgumentsJson || null) : null,
      debugArgumentsSchemaJson: editorForm.debugArgumentsSchemaJson.trim() || null,
      content: editorForm.content,
      overwrite: editorMode.value === 'create' ? editorForm.overwrite : true
    }
    const response = editorMode.value === 'create'
      ? await skillApi.create(payload)
      : await skillApi.update(editingOriginalName.value, payload)
    editorDrawerOpen.value = false
    await loadSkills(response.data?.name || payload.name)
    toast.success(editorMode.value === 'create' ? 'Skill 已创建' : 'Skill 已更新')
  } catch (error) {
    toast.error(error.message || (editorMode.value === 'create' ? '创建 skill 失败' : '更新 skill 失败'))
  } finally {
    saving.value = false
  }
}

async function deleteCurrentSkill() {
  if (!skillDetail.value?.name) return
  const ok = await confirm({
    title: '删除 Skill',
    message: `确定删除 skill “${skillDetail.value.name}” 吗？这会删除对应目录下的 SKILL.md。`,
    confirmText: '删除',
    tone: 'danger'
  })
  if (!ok) return

  try {
    const deletedName = skillDetail.value.name
    await skillApi.delete(deletedName)
    selectedSkillName.value = ''
    skillDetail.value = null
    await loadSkills('')
    toast.success(`Skill ${deletedName} 已删除`)
  } catch (error) {
    toast.error(error.message || '删除 skill 失败')
  }
}

function triggerImport() {
  fileInputRef.value?.click()
}

function onImportFileChange(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file) return
  pendingImport.file = file
  pendingImport.fileName = file.name
  pendingImport.name = normalizeImportedName(file.name)
  pendingImport.overwrite = false
  importDrawerOpen.value = true
}

function clearPendingImport() {
  importDrawerOpen.value = false
  pendingImport.file = null
  pendingImport.fileName = ''
  pendingImport.name = ''
  pendingImport.overwrite = false
}

async function confirmImport() {
  if (!pendingImport.file) {
    toast.warning('请先选择要导入的文件')
    return
  }
  importing.value = true
  try {
    const response = await skillApi.importFile({
      file: pendingImport.file,
      name: pendingImport.name.trim(),
      overwrite: pendingImport.overwrite
    })
    const created = response.data
    clearPendingImport()
    await loadSkills(created?.name || '')
    toast.success('Skill 已导入')
  } catch (error) {
    toast.error(error.message || '导入 skill 失败')
  } finally {
    importing.value = false
  }
}

function openDebugDrawer() {
  if (!skillDetail.value?.executable) return
  syncDebugFormFromDetail()
  debugDrawerOpen.value = true
}

function parseDebugArguments() {
  if (hasDebugSchema.value) {
    const result = {}
    for (const field of debugSchemaFields.value) {
      const coercedValue = coerceSchemaValue(field, debugSchemaValues[field.key])
      if (coercedValue !== null) {
        result[field.key] = coercedValue
      }
    }
    return result
  }
  const text = debugForm.argumentsText.trim()
  if (!text) return {}
  return JSON.parse(text)
}

function validateSchemaArguments() {
  if (!hasDebugSchema.value) {
    debugValidationErrors.value = {}
    return true
  }

  const nextErrors = {}
  for (const field of debugSchemaFields.value) {
    const normalizedValue = coerceSchemaValue(field, debugSchemaValues[field.key])
    const isEmptyString = field.type === 'string' && String(normalizedValue ?? '').trim() === ''
    const isMissingNumber = (field.type === 'number' || field.type === 'integer') && normalizedValue === null

    if (field.required) {
      if (field.type !== 'boolean' && (isEmptyString || isMissingNumber || normalizedValue === undefined || normalizedValue === null)) {
        nextErrors[field.key] = '请填写该参数'
        continue
      }
    }

    if (field.enumValues?.length && normalizedValue !== null && normalizedValue !== '' && !field.enumValues.includes(normalizedValue)) {
      nextErrors[field.key] = '参数值不在允许范围内'
      continue
    }

    if ((field.type === 'number' || field.type === 'integer') && normalizedValue !== null) {
      if (!Number.isFinite(normalizedValue)) {
        nextErrors[field.key] = '请输入有效数字'
        continue
      }
      if (field.type === 'integer' && !Number.isInteger(normalizedValue)) {
        nextErrors[field.key] = '请输入整数'
        continue
      }
      if (field.minimum !== undefined && normalizedValue < field.minimum) {
        nextErrors[field.key] = `不能小于 ${field.minimum}`
        continue
      }
      if (field.maximum !== undefined && normalizedValue > field.maximum) {
        nextErrors[field.key] = `不能大于 ${field.maximum}`
        continue
      }
    }

    if (field.type === 'string' && !isEmptyString) {
      const textValue = String(normalizedValue)
      if (field.minLength !== undefined && textValue.length < field.minLength) {
        nextErrors[field.key] = `至少输入 ${field.minLength} 个字符`
        continue
      }
      if (field.maxLength !== undefined && textValue.length > field.maxLength) {
        nextErrors[field.key] = `最多输入 ${field.maxLength} 个字符`
      }
    }
  }

  debugValidationErrors.value = nextErrors
  return Object.keys(nextErrors).length === 0
}

function formatDebugTrace(trace) {
  return JSON.stringify(trace || {}, null, 2)
}

async function runSkillDebug() {
  if (!skillDetail.value?.name) return
  if (!debugForm.question.trim()) {
    toast.warning('请先填写调试问题')
    return
  }

  let argumentsPayload = {}
  try {
    if (hasDebugSchema.value && !validateSchemaArguments()) {
      toast.warning('请先修正参数表单中的校验问题')
      return
    }
    argumentsPayload = parseDebugArguments()
  } catch {
    toast.error('参数 JSON 格式不正确')
    return
  }

  debugging.value = true
  try {
    const response = await skillApi.execute(skillDetail.value.name, {
      question: debugForm.question.trim(),
      arguments: argumentsPayload
    })
    debugResult.value = response.data || null
    toast.success('Skill 调试执行完成')
  } catch (error) {
    toast.error(error.message || '调试执行失败')
  } finally {
    debugging.value = false
  }
}

async function saveDebugSample() {
  if (!skillDetail.value?.name) return
  if (!debugForm.question.trim() && !debugForm.argumentsText.trim() && !hasDebugSchema.value) {
    toast.warning('请先填写调试样例')
    return
  }

  let parsedArguments = {}
  try {
    if (hasDebugSchema.value && !validateSchemaArguments()) {
      toast.warning('请先修正参数表单中的校验问题')
      return
    }
    parsedArguments = parseDebugArguments()
  } catch {
    toast.error('参数 JSON 格式不正确')
    return
  }

  savingDebugSample.value = true
  try {
    const response = await skillApi.update(skillDetail.value.name, {
      name: skillDetail.value.name,
      title: skillDetail.value.title || null,
      description: skillDetail.value.description || null,
      toolName: skillDetail.value.toolName || null,
      executorType: skillDetail.value.executorType || null,
      debugQuestion: debugForm.question.trim() || null,
      debugArgumentsJson: JSON.stringify(parsedArguments, null, 2),
      debugArgumentsSchemaJson: skillDetail.value.debugArgumentsSchemaJson || null,
      content: skillDetail.value.content || '',
      overwrite: true
    })
    skillDetail.value = response.data || skillDetail.value
    syncDebugFormFromDetail()
    toast.success('调试样例已保存')
  } catch (error) {
    toast.error(error.message || '保存调试样例失败')
  } finally {
    savingDebugSample.value = false
  }
}

function handleDetailMenu(command) {
  if (command === 'edit') openEditDialog()
  if (command === 'delete') deleteCurrentSkill()
}

onMounted(async () => {
  try {
    await loadSkills()
  } catch (error) {
    toast.error(error.message || '初始化 skill 页面失败')
  }
})
</script>

<style scoped>
.skill-workspace {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  background: var(--surface-2);
}

.hidden-file-input {
  display: none;
}

.skill-list-toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: none;
  padding: 8px 10px;
  border-bottom: 1px solid var(--stroke-subtle);
}

.skill-list-toolbar :deep(.ui-field) {
  flex: 1;
}

.skill-list-count {
  flex: none;
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.skill-list-body {
  display: flex;
  flex-direction: column;
  gap: 2px;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 6px;
}

.skill-item {
  display: flex;
  flex-direction: column;
  gap: 3px;
  width: 100%;
  padding: 8px 9px;
  border: 1px solid transparent;
  border-radius: var(--radius-sm);
  background: transparent;
  color: inherit;
  text-align: left;
  cursor: pointer;
  transition:
    background var(--dur-hover) var(--ease-standard),
    border-color var(--dur-hover) var(--ease-standard);
}

.skill-item:hover {
  background: var(--surface-2);
}

.skill-item.is-selected {
  background: var(--accent-soft);
  border-color: color-mix(in srgb, var(--accent) 18%, transparent);
  box-shadow: var(--elevation-inset-accent);
}

.skill-item__top {
  display: flex;
  align-items: center;
  gap: 7px;
  min-width: 0;
}

.skill-item__top strong {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--content-primary);
  font-size: var(--text-base);
  font-weight: var(--weight-medium);
}

.skill-item__desc {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  padding-left: 14px;
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.skill-item__meta {
  display: flex;
  gap: 6px;
  padding-left: 14px;
  flex-wrap: wrap;
}

.skill-item__meta code {
  padding: 1px 5px;
  border-radius: var(--radius-xs);
  background: var(--surface-sunken);
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-2xs);
}

.skill-detail {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-width: 0;
  min-height: 0;
  overflow: hidden;
}

.skill-detail-loading {
  padding: 16px 20px;
}

.skill-detail-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  flex: none;
  padding: 14px 20px;
  border-bottom: 1px solid var(--stroke-subtle);
}

.skill-detail-title {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.skill-detail-title h2 {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--content-primary);
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
}

.skill-detail-badges {
  display: flex;
  align-items: center;
  gap: 7px;
  flex-wrap: wrap;
}

.skill-name {
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.skill-detail-title p {
  color: var(--content-muted);
  font-size: var(--text-sm);
  line-height: 1.55;
}

.skill-detail-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: none;
}

.skill-detail-body {
  display: flex;
  flex-direction: column;
  gap: 16px;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 16px 20px 24px;
}

.skill-schema {
  display: flex;
  align-items: baseline;
  gap: 8px;
}

.skill-section-label {
  color: var(--content-secondary);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
}

.skill-schema__summary {
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.skill-hint {
  padding: 9px 12px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-sm);
  background: var(--surface-1);
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.skill-content-accordion {
  margin-top: 2px;
}

.drawer-note {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.editor-form,
.debug-form {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.form-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.form-label {
  color: var(--content-secondary);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
}

.form-switch {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  color: var(--content-secondary);
  font-size: var(--text-sm);
}

.mono-area {
  font-family: var(--font-mono);
  font-size: var(--text-base);
}

.debug-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.debug-span-2 {
  grid-column: 1 / -1;
}

.schema-field {
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.schema-label {
  color: var(--content-primary);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
}

.schema-required {
  margin-left: 3px;
  color: var(--status-danger);
}

.schema-description {
  color: var(--content-muted);
  font-size: var(--text-xs);
  line-height: 1.5;
}

.schema-tip {
  color: var(--status-warning);
  font-size: var(--text-xs);
  line-height: 1.5;
}

.schema-error {
  color: var(--status-danger);
  font-size: var(--text-xs);
}

.preview-block {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.debug-result-label {
  color: var(--content-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-medium);
}

.debug-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.debug-result {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding-top: 4px;
  border-top: 1px solid var(--stroke-subtle);
}

.debug-result-section {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.debug-result-section p {
  color: var(--content-primary);
  font-size: var(--text-base);
  line-height: 1.6;
}

@media (max-width: 900px) {
  .skill-detail-head {
    flex-direction: column;
    align-items: flex-start;
    gap: 10px;
    padding: 12px 14px;
  }

  .skill-detail-body {
    padding: 12px 14px 18px;
  }

  .skill-list-toolbar {
    padding: 8px;
  }
}

@media (max-width: 720px) {
  .form-grid,
  .debug-grid {
    grid-template-columns: 1fr;
  }

  .debug-span-2 {
    grid-column: auto;
  }
}
</style>