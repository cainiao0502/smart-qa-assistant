<template>
  <Drawer
    :model-value="modelValue"
    :title="isEdit ? '编辑自定义 MCP' : '添加自定义 MCP'"
    width="540px"
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <template #eyebrow>
      <span class="drawer-note">
        {{ isEdit ? '修改连接配置后需要重新启动服务才会生效' : '支持 Streamable HTTP / SSE / Stdio 三种接入方式' }}
      </span>
    </template>

    <div class="mcp-form">
      <section class="form-section">
        <h3 class="form-section__title">基础信息</h3>
        <TextField
          v-model="form.serverId"
          label="服务 ID"
          placeholder="例如：websearch-custom"
          :disabled="isEdit"
          clearable
        />
        <div class="form-line">
          <span class="form-line__label">启用</span>
          <div class="form-line__control">
            <Switch v-model="form.enabled" label="启用 MCP 服务" />
            <span>{{ form.enabled ? '已启用' : '已禁用' }}</span>
          </div>
        </div>
        <label class="form-field">
          <span class="form-label">传输类型</span>
          <SelectMenu v-model="form.type" :options="typeOptions" label="传输类型" />
        </label>
      </section>

      <section v-if="form.type !== 'stdio'" class="form-section">
        <h3 class="form-section__title">连接配置</h3>
        <TextField
          v-model="form.baseUrl"
          label="服务地址"
          placeholder="http://localhost:3000/mcp"
        />
        <TextField
          v-model="form.apiKey"
          label="API Key（可选）"
          type="password"
          autocomplete="new-password"
          placeholder="留空则不发送鉴权头"
          clearable
        />
      </section>

      <section v-else class="form-section">
        <h3 class="form-section__title">本地进程</h3>
        <TextField
          v-model="form.command"
          label="启动命令"
          placeholder="例如：npx"
        />
        <label class="form-field">
          <span class="form-label">Args（每行一个）</span>
          <TextArea
            v-model="form.argsText"
            class="mono-area"
            :rows="4"
            :max-rows="10"
            placeholder="-y&#10;@modelcontextprotocol/server-web-search"
            aria-label="启动参数"
          />
        </label>
        <TextField
          v-model="form.workingDirectory"
          label="工作目录（可选）"
          placeholder="例如：D:/tools/mcp"
        />
      </section>

      <section class="form-section">
        <h3 class="form-section__title">工具范围</h3>
        <TextField
          v-model="form.toolNamePrefix"
          label="工具名前缀（可选）"
          placeholder="例如：web"
        />
        <label class="form-field">
          <span class="form-label">允许工具（每行一个，留空表示不限制）</span>
          <TextArea
            v-model="form.allowedToolsText"
            class="mono-area"
            :rows="4"
            :max-rows="10"
            placeholder="search_web&#10;fetch_page"
            aria-label="允许的工具"
          />
        </label>
      </section>

      <section class="form-section">
        <h3 class="form-section__title">高级 JSON</h3>
        <p class="form-hint">
          已保存的请求头/环境变量以 ****** 回显（服务端不回传明文）。保持 ****** 不变即可沿用原值，
          填入新值则覆盖。
        </p>
        <label class="form-field">
          <span class="form-label">请求头 headers</span>
          <TextArea
            v-model="form.headersText"
            class="mono-area"
            :rows="4"
            :max-rows="10"
            placeholder='{ "X-API-Key": "..." }'
            aria-label="请求头 JSON"
          />
          <span v-if="headersError" class="form-error">{{ headersError }}</span>
        </label>
        <label class="form-field">
          <span class="form-label">环境变量 environment</span>
          <TextArea
            v-model="form.environmentText"
            class="mono-area"
            :rows="4"
            :max-rows="10"
            placeholder='{ "NODE_ENV": "production" }'
            aria-label="环境变量 JSON"
          />
          <span v-if="environmentError" class="form-error">{{ environmentError }}</span>
        </label>
      </section>
    </div>

    <template #footer>
      <Button variant="ghost" size="sm" @click="$emit('update:modelValue', false)">取消</Button>
      <Button variant="primary" size="sm" :loading="saving" @click="submit">
        {{ isEdit ? '保存修改' : '保存 MCP' }}
      </Button>
    </template>
  </Drawer>
</template>

<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { mcpApi } from '@/api'
import { useToast } from '@/composables/useToast'
import Drawer from '@/ui/Drawer.vue'
import Button from '@/ui/Button.vue'
import TextField from '@/ui/TextField.vue'
import TextArea from '@/ui/TextArea.vue'
import SelectMenu from '@/ui/SelectMenu.vue'
import Switch from '@/ui/Switch.vue'

const props = defineProps({
  modelValue: Boolean,
  server: { type: Object, default: null }
})

const emit = defineEmits(['update:modelValue', 'saved'])

const toast = useToast()
const saving = ref(false)
const headersError = ref('')
const environmentError = ref('')

const typeOptions = [
  { value: 'streamable-http', label: 'Streamable HTTP' },
  { value: 'sse', label: 'SSE' },
  { value: 'stdio', label: 'Stdio' }
]

const form = reactive({
  serverId: '',
  enabled: true,
  type: 'streamable-http',
  baseUrl: 'http://localhost:3000/mcp',
  apiKey: '',
  command: '',
  argsText: '',
  workingDirectory: '',
  toolNamePrefix: '',
  allowedToolsText: '',
  headersText: '',
  environmentText: ''
})

const isEdit = computed(() => Boolean(props.server?.serverId))

watch(
  () => [props.modelValue, props.server],
  ([open]) => {
    if (!open) return
    headersError.value = ''
    environmentError.value = ''
    if (props.server) {
      form.serverId = props.server.serverId || ''
      form.enabled = props.server.enabled !== false
      form.type = props.server.transportType || 'streamable-http'
      form.baseUrl = props.server.baseUrl || ''
      form.apiKey = ''
      form.command = props.server.command || ''
      form.argsText = (props.server.args || []).join('\n')
      form.workingDirectory = props.server.workingDirectory || props.server.processStatus?.workingDirectory || ''
      form.toolNamePrefix = props.server.toolNamePrefix || ''
      form.allowedToolsText = (props.server.allowedTools || []).join('\n')
      form.headersText = props.server.headers && Object.keys(props.server.headers).length
        ? JSON.stringify(props.server.headers, null, 2)
        : ''
      form.environmentText = props.server.environment && Object.keys(props.server.environment).length
        ? JSON.stringify(props.server.environment, null, 2)
        : ''
    } else {
      form.serverId = ''
      form.enabled = true
      form.type = 'streamable-http'
      form.baseUrl = 'http://localhost:3000/mcp'
      form.apiKey = ''
      form.command = ''
      form.argsText = ''
      form.workingDirectory = ''
      form.toolNamePrefix = ''
      form.allowedToolsText = ''
      form.headersText = ''
      form.environmentText = ''
    }
  },
  { immediate: true }
)

function optional(value) {
  const trimmed = String(value || '').trim()
  return trimmed || undefined
}

function lines(value) {
  const list = String(value || '')
    .split('\n')
    .map((item) => item.trim())
    .filter(Boolean)
  return list.length ? list : undefined
}

function parseJsonObject(text, label, errorRef) {
  const trimmed = String(text || '').trim()
  if (!trimmed) {
    errorRef.value = ''
    return undefined
  }
  try {
    const parsed = JSON.parse(trimmed)
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      throw new Error('not an object')
    }
    errorRef.value = ''
    return parsed
  } catch {
    errorRef.value = `${label} JSON 格式不正确`
    return null
  }
}

async function submit() {
  if (saving.value) return
  const serverId = form.serverId.trim()
  if (!serverId) {
    toast.warning('请先填写服务 ID')
    return
  }

  const headers = parseJsonObject(form.headersText, '请求头', headersError)
  if (headers === null) {
    toast.error('请求头 JSON 格式不正确')
    return
  }
  const environment = parseJsonObject(form.environmentText, '环境变量', environmentError)
  if (environment === null) {
    toast.error('环境变量 JSON 格式不正确')
    return
  }

  const payload = {
    serverId,
    enabled: form.enabled,
    type: form.type,
    baseUrl: optional(form.baseUrl),
    apiKey: optional(form.apiKey),
    toolNamePrefix: optional(form.toolNamePrefix),
    allowedTools: lines(form.allowedToolsText),
    command: optional(form.command),
    args: lines(form.argsText),
    workingDirectory: optional(form.workingDirectory),
    headers,
    environment
  }

  saving.value = true
  try {
    if (isEdit.value) {
      await mcpApi.update(serverId, payload)
      toast.success('已更新自定义 MCP')
      emit('saved', { serverId, mode: 'edit' })
    } else {
      await mcpApi.create(payload)
      toast.success('已添加自定义 MCP')
      emit('saved', { serverId, mode: 'create' })
    }
    emit('update:modelValue', false)
  } catch (error) {
    toast.error(error.message || (isEdit.value ? '更新 MCP 失败' : '添加 MCP 失败'))
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.drawer-note {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.mcp-form {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.form-section {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding-bottom: 16px;
  border-bottom: 1px solid var(--stroke-subtle);
}

.form-section:last-child {
  border-bottom: 0;
  padding-bottom: 0;
}

.form-section__title {
  color: var(--content-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  letter-spacing: 0.06em;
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

.form-hint {
  margin: 0 0 var(--space-2);
  color: var(--content-muted);
  font-size: var(--text-xs);
  line-height: 1.5;
}

.form-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  min-height: 36px;
}

.form-line__label {
  color: var(--content-secondary);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
}

.form-line__control {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--content-muted);
  font-size: var(--text-sm);
}

.mono-area {
  font-family: var(--font-mono);
  font-size: var(--text-base);
}

.form-error {
  color: var(--status-danger);
  font-size: var(--text-xs);
}
</style>