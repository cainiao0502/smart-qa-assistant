<template>
  <section class="features-page">
    <AdminPageHeader
      title="功能开关"
      description="按需开放 Agent、Skill 和 MCP。关闭后，服务端也会拒绝对应能力。"
    />

    <div v-if="loading" class="features-state">正在读取功能配置…</div>
    <div v-else class="features-list">
      <article class="feature-row">
        <div class="feature-copy">
          <h2>Agent 模式</h2>
          <p>允许对话使用多步规划和工具调用。关闭时，知识库问题走标准检索问答。</p>
        </div>
        <Switch :model-value="flags.agentEnabled" label="启用 Agent 模式" :disabled="saving" @update:model-value="saveFlag('agentEnabled', $event)" />
      </article>

      <article class="feature-row">
        <div class="feature-copy">
          <h2>Skill</h2>
          <p>允许 Agent 在聊天中选择已配置的 Skill。管理端仍可维护 Skill 定义。</p>
        </div>
        <Switch :model-value="flags.skillsEnabled" label="启用 Skill" :disabled="saving || !flags.agentEnabled" @update:model-value="saveFlag('skillsEnabled', $event)" />
      </article>

      <article class="feature-row">
        <div class="feature-copy">
          <h2>MCP 外部工具</h2>
          <p v-if="flags.mcpConfigured">允许 Agent 调用已配置的外部 MCP 服务。</p>
          <p v-else>MCP 外部工具受部署配置关闭。管理员需先设置 APP_MCP_ENABLED=true 并重启服务。</p>
        </div>
        <Switch :model-value="flags.mcpEnabled" label="启用 MCP 外部工具" :disabled="saving || !flags.agentEnabled || !flags.mcpConfigured" @update:model-value="saveFlag('mcpEnabled', $event)" />
      </article>

      <p class="features-note">设置保存后立即应用。已打开聊天页面的用户刷新后会看到更新后的入口。</p>
    </div>
  </section>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { featureAdminApi } from '@/api'
import { useToast } from '@/composables/useToast'
import AdminPageHeader from '@/components/admin/AdminPageHeader.vue'
import Switch from '@/ui/Switch.vue'

const toast = useToast()
const loading = ref(true)
const saving = ref(false)
const flags = reactive({ agentEnabled: false, skillsEnabled: false, mcpEnabled: false, mcpConfigured: false })

onMounted(async () => {
  try {
    const response = await featureAdminApi.get()
    Object.assign(flags, response.data || {})
  } catch (error) {
    toast.error(error.message || '读取功能配置失败')
  } finally {
    loading.value = false
  }
})

async function saveFlag(key, value) {
  const previous = { ...flags }
  flags[key] = value
  if (key === 'agentEnabled' && !value) {
    flags.skillsEnabled = false
    flags.mcpEnabled = false
  }

  saving.value = true
  try {
    const response = await featureAdminApi.update({
      agentEnabled: flags.agentEnabled,
      skillsEnabled: flags.skillsEnabled,
      mcpEnabled: flags.mcpEnabled
    })
    Object.assign(flags, response.data || {})
    toast.success('功能配置已保存')
  } catch (error) {
    Object.assign(flags, previous)
    toast.error(error.message || '保存功能配置失败')
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.features-page {
  display: flex;
  flex-direction: column;
  gap: 22px;
}

.features-list {
  display: flex;
  flex-direction: column;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-md);
  background: var(--surface-1);
}

.feature-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;
  padding: 20px 22px;
  border-bottom: 1px solid var(--stroke-subtle);
}

.feature-row:last-of-type {
  border-bottom: 0;
}

.feature-copy h2 {
  color: var(--content-primary);
  font-size: var(--text-base);
  font-weight: var(--weight-semibold);
}

.feature-copy p,
.features-note,
.features-state {
  margin-top: 5px;
  color: var(--content-muted);
  font-size: var(--text-sm);
  line-height: 1.55;
}

.features-note {
  margin: 0;
  padding: 0 22px 18px;
}

.features-state {
  padding: 24px;
  border: 1px dashed var(--stroke-default);
  border-radius: var(--radius-md);
}

@media (max-width: 600px) {
  .feature-row {
    align-items: flex-start;
    padding: 17px;
  }
}
</style>
