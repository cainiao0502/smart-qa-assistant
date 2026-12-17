<template>
  <Drawer
    :model-value="modelValue"
    title="新建知识库"
    width="460px"
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <form class="kb-form" @submit.prevent="submit">
      <div class="kb-field">
        <TextField
          ref="nameField"
          v-model="form.name"
          label="知识库名称"
          placeholder="如产品手册、研发规范"
          maxlength="128"
          aria-label="知识库名称"
          :disabled="creating"
        />
        <span class="kb-counter">{{ form.name.length }} / 128</span>
      </div>

      <label class="kb-field">
        <span class="kb-label">描述（选填）</span>
        <TextArea
          v-model="form.description"
          placeholder="这个知识库包含哪些内容？适合谁使用？"
          maxlength="5000"
          :rows="6"
          :max-rows="12"
          :disabled="creating"
          aria-label="知识库描述"
        />
        <span class="kb-counter">{{ form.description.length }} / 5000</span>
      </label>
    </form>

    <template #footer>
      <Button variant="ghost" @click="$emit('update:modelValue', false)">取消</Button>
      <Button variant="primary" :loading="creating" @click="submit">
        创建知识库
      </Button>
    </template>
  </Drawer>
</template>

<script setup>
import { nextTick, reactive, ref, watch } from 'vue'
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
const nameField = ref(null)
const form = reactive({ name: '', description: '' })

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      form.name = ''
      form.description = ''
      nextTick(() => nameField.value?.focus())
    }
  },
  { flush: 'post' }
)

async function submit() {
  if (creating.value) return
  if (!form.name.trim()) {
    toast.warning('请输入知识库名称')
    nameField.value?.focus()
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
.kb-form {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.kb-field {
  position: relative;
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
  position: absolute;
  right: 0;
  top: 0;
  color: var(--content-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}
</style>
