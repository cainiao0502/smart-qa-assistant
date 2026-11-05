<template>
  <Drawer
    :model-value="modelValue"
    title="新建知识库"
    width="460px"
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <template #eyebrow>
      <span class="drawer-note">按主题组织文档，后续可共享给其他成员</span>
    </template>

    <form class="kb-form" @submit.prevent="submit">
      <label class="kb-field">
        <span class="kb-label">名称</span>
        <TextField
          v-model="form.name"
          placeholder="例如：项目文档、产品 FAQ、研发规范"
          maxlength="128"
          aria-label="知识库名称"
          autofocus
        />
        <span class="kb-counter">{{ form.name.length }} / 128</span>
      </label>

      <label class="kb-field">
        <span class="kb-label">描述</span>
        <TextArea
          v-model="form.description"
          placeholder="说明这个知识库覆盖的主题、适用对象与使用边界。"
          maxlength="5000"
          :rows="6"
          :max-rows="12"
          aria-label="知识库描述"
        />
        <span class="kb-counter">{{ form.description.length }} / 5000</span>
      </label>
    </form>

    <template #footer>
      <Button variant="ghost" size="sm" @click="$emit('update:modelValue', false)">取消</Button>
      <Button variant="primary" size="sm" :loading="creating" @click="submit">
        创建知识库
      </Button>
    </template>
  </Drawer>
</template>

<script setup>
import { reactive, ref, watch } from 'vue'
import { kbApi } from '@/api'
import { useToast } from '@/composables/useToast'
import Drawer from '@/ui/Drawer.vue'
import Button from '@/ui/Button.vue'
import TextField from '@/ui/TextField.vue'
import TextArea from '@/ui/TextArea.vue'

const props = defineProps({
  modelValue: Boolean
})

const emit = defineEmits(['update:modelValue', 'created'])

const toast = useToast()
const creating = ref(false)
const form = reactive({ name: '', description: '' })

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      form.name = ''
      form.description = ''
    }
  }
)

async function submit() {
  if (creating.value) return
  if (!form.name.trim()) {
    toast.warning('请输入知识库名称')
    return
  }

  creating.value = true
  try {
    const response = await kbApi.create({
      name: form.name.trim(),
      description: form.description.trim()
    })
    toast.success('知识库创建成功')
    emit('created', response.data)
    emit('update:modelValue', false)
  } catch (error) {
    toast.error(error.message || '创建知识库失败')
  } finally {
    creating.value = false
  }
}
</script>

<style scoped>
.drawer-note {
  font-size: var(--text-xs);
  color: var(--content-muted);
}

.kb-form {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.kb-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.kb-label {
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
  color: var(--content-secondary);
}

.kb-counter {
  color: var(--content-muted);
  font-size: var(--text-xs);
  text-align: right;
}
</style>