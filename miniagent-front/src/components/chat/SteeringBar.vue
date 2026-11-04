<template>
  <div v-if="visible" class="steering-bar">
    <span class="steering-bar-label">运行中插话</span>
    <input
      :value="modelValue"
      class="steering-bar-input"
      type="text"
      maxlength="500"
      placeholder="补充约束或纠正方向，例如：只查 2026 年的数据"
      :disabled="sending"
      @input="$emit('update:modelValue', $event.target.value)"
      @keyup.enter="$emit('send')"
    />
    <button
      type="button"
      class="steering-bar-btn"
      :disabled="sending || !modelValue.trim()"
      @click="$emit('send')"
    >
      {{ sending ? '发送中…' : '插话' }}
    </button>
  </div>
</template>

<script setup>
defineProps({
  visible: { type: Boolean, default: false },
  modelValue: { type: String, default: '' },
  sending: { type: Boolean, default: false }
})

defineEmits(['update:modelValue', 'send'])
</script>