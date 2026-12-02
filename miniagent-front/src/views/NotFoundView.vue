<template>
  <section class="not-found">
    <EmptyState
      title="页面不存在"
      description="链接可能已更新，或这个页面已经被移动。"
    >
      <template #icon>
        <Icon name="warning" :size="22" />
      </template>
      <template #action>
        <Button variant="primary" @click="$router.push('/')">回到对话</Button>
      </template>
    </EmptyState>
  </section>
</template>

<script setup>
import Icon from '@/ui/Icon.vue'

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