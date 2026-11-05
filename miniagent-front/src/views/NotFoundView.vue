<template>
  <section class="not-found">
    <EmptyState
      title="页面不存在"
      description="链接可能已更新，或这个页面已经被移动。"
    >
      <template #icon>
        <svg width="22" height="22" viewBox="0 0 24 24" fill="none" aria-hidden="true">
          <path d="M12 3 2.8 20h18.4L12 3Z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round" />
          <path d="M12 9v5M12 17.2v.2" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
        </svg>
      </template>
      <template #action>
        <Button variant="primary" @click="$router.push('/')">回到对话</Button>
      </template>
    </EmptyState>
  </section>
</template>

<script setup>
import EmptyState from '@/ui/EmptyState.vue'
import Button from '@/ui/Button.vue'
</script>

<style scoped>
.not-found {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 100%;
  padding: 24px;
}
</style>