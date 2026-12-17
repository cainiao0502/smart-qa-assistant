<template>
  <Drawer
    :model-value="modelValue"
    :title="kb ? `成员权限 · ${kb.name}` : '成员权限'"
    width="520px"
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <p class="drawer-note">成员可以查看文档和提问。上传、删除文档和重建索引需要管理员账号。</p>
    <div class="share-add">
      <TextField
        v-model="form.username"
        placeholder="对方用户名"
        maxlength="64"
        aria-label="对方用户名"
        @enter="handleShare"
      />
      <SelectMenu
        v-model="form.role"
        :options="roleOptions"
        label="成员角色"
        class="role-select"
      />
      <Button variant="primary" :loading="sharing" @click="handleShare">添加</Button>
    </div>

    <div v-if="memberLoading" class="share-loading">
      <Skeleton :rows="4" />
    </div>

    <div v-else-if="memberError" class="ui-error-banner" role="alert">
      <span class="ui-error-banner__text">{{ memberError }}</span>
      <Button variant="secondary" size="sm" @click="loadMembers">重试</Button>
    </div>

    <ul v-else-if="members.length" class="share-list">
      <li v-for="member in members" :key="member.userId" class="share-item">
        <Avatar :name="member.username" :size="30" />
        <div class="share-copy">
          <strong>{{ member.username }}</strong>
          <StatusBadge :label="roleLabel(member.role)" :tone="roleTone(member.role)" :dot="false" />
        </div>
        <IconButton
          v-if="!member.owner"
          label="移除成员"
          size="sm"
          variant="danger"
          @click="handleRemoveMember(member)"
        >
          <Icon name="trash" :size="14" />
        </IconButton>
      </li>
    </ul>

    <EmptyState
      v-else
      title="还没有共享成员"
      description="输入对方用户名并选择角色，即可把知识库共享给团队成员。"
    />
  </Drawer>
</template>

<script setup>
import Icon from '@/ui/Icon.vue'

import { reactive, ref, watch } from 'vue'
import { kbApi } from '@/api'
import { confirm } from '@/composables/useConfirm'
import { useToast } from '@/composables/useToast'
import { roleLabel, roleTone } from '@/utils/knowledge'
import Drawer from '@/ui/Drawer.vue'
import Button from '@/ui/Button.vue'
import IconButton from '@/ui/IconButton.vue'
import TextField from '@/ui/TextField.vue'
import SelectMenu from '@/ui/SelectMenu.vue'
import Avatar from '@/ui/Avatar.vue'
import StatusBadge from '@/ui/StatusBadge.vue'
import Skeleton from '@/ui/Skeleton.vue'
import EmptyState from '@/ui/EmptyState.vue'

const props = defineProps({
  modelValue: Boolean,
  kb: { type: Object, default: null }
})

const emit = defineEmits(['update:modelValue', 'changed'])

const toast = useToast()
const members = ref([])
const memberLoading = ref(false)
const memberError = ref('')
const sharing = ref(false)
const form = reactive({ username: '', role: 'VIEWER' })

const roleOptions = [
  { value: 'VIEWER', label: '只读' },
  { value: 'EDITOR', label: '可编辑' }
]

let loadEpoch = 0

async function loadMembers() {
  if (!props.kb) return
  const current = ++loadEpoch
  memberLoading.value = true
  memberError.value = ''
  try {
    const response = await kbApi.listMembers(props.kb.id)
    if (current !== loadEpoch) return
    members.value = response.data || []
  } catch (error) {
    if (current === loadEpoch) {
      memberError.value = error.message || '加载成员失败'
    }
  } finally {
    if (current === loadEpoch) {
      memberLoading.value = false
    }
  }
}

watch(
  () => [props.modelValue, props.kb?.id],
  ([open]) => {
    if (!open) {
      loadEpoch += 1
      return
    }
    form.username = ''
    form.role = 'VIEWER'
    members.value = []
    loadMembers()
  }
)

async function handleShare() {
  if (!props.kb || sharing.value) return
  if (!form.username.trim()) {
    toast.warning('请输入对方用户名')
    return
  }

  sharing.value = true
  try {
    await kbApi.addMember(props.kb.id, {
      username: form.username.trim(),
      role: form.role
    })
    toast.success('成员权限已更新')
    form.username = ''
    await loadMembers()
    emit('changed')
  } catch (error) {
    toast.error(error.message || '添加成员失败')
  } finally {
    sharing.value = false
  }
}

async function handleRemoveMember(member) {
  if (!props.kb) return
  const ok = await confirm({
    title: '移除成员',
    message: props.kb.userRetrievable
      ? `移除“${member.username}”的成员权限？该知识库允许普通用户检索，对方仍能查看文档和提问。`
      : `移除“${member.username}”的成员权限？`,
    confirmText: '移除',
    tone: 'danger'
  })
  if (!ok) return

  try {
    await kbApi.removeMember(props.kb.id, member.userId)
    toast.success('成员已移除')
    await loadMembers()
    emit('changed')
  } catch (error) {
    toast.error(error.message || '移除成员失败')
  }
}
</script>

<style scoped>
.drawer-note {
  margin-bottom: 18px;
  font-size: var(--text-sm);
  color: var(--content-muted);
}

.share-add {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 16px;
}

.share-add :deep(.ui-field) {
  flex: 1;
}

.role-select {
  flex: none;
  width: 104px;
}

.share-loading {
  padding: 8px 0;
}

.share-list {
  display: flex;
  flex-direction: column;
  border-top: 1px solid var(--stroke-subtle);
  margin: 0;
  padding: 0;
  list-style: none;
}

.share-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 14px 0;
  border-bottom: 1px solid var(--stroke-subtle);
}

.share-copy {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: 1;
  min-width: 0;
}

.share-copy strong {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--content-primary);
  font-size: var(--text-base);
  font-weight: var(--weight-medium);
}

@media (max-width: 560px) {
  .share-add {
    flex-wrap: wrap;
  }

  .share-add :deep(.ui-field) {
    flex-basis: 100%;
  }

  .role-select {
    flex: 1;
  }
}
</style>
