<template>
  <section class="not-found">
    <EmptyState
      :illustration="mapArt"
      title="页面不存在"
      description="链接可能已更新，或这个页面已经被移动。"
    >
      <template #action>
        <Button variant="primary" @click="$router.push('/')">
          <template #icon><Icon name="message" :size="17" /></template>
          回到对话
        </Button>
      </template>
    </EmptyState>
  </section>
</template>

<script setup>
import Icon from '@/ui/Icon.vue'
import mapArt from '@/assets/paper-map.webp'
import EmptyState from '@/ui/EmptyState.vue'
import Button from '@/ui/Button.vue'
</script>

<style scoped>
.not-found {
  --empty-art-width: 300px;
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100%;
  padding: 12px;
}

.not-found :deep(.ui-empty__title) {
  font-size: var(--text-xl);
}

.is-auth .not-found {
  min-height: 100dvh;
}
</style>
