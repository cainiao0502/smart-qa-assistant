<template>
  <section class="chat-empty">
    <div class="empty-icon-wrap">
      <div class="empty-icon">问</div>
    </div>

    <h2>今天我能帮你完成什么？</h2>
    <div class="quick-prompts">
      <button
        v-for="prompt in prompts"
        :key="prompt.title"
        type="button"
        class="prompt-chip"
        @click="$emit('select', prompt.text)"
      >
        {{ prompt.text }}
      </button>
    </div>
  </section>
</template>

<script setup>
defineProps({
  prompts: {
    type: Array,
    default: () => []
  }
})

defineEmits(['select'])
</script>