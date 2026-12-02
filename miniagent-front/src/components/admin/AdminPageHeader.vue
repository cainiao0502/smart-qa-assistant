<template>
  <PageHeader :title="title" :description="description">
    <template v-if="$slots.actions" #actions>
      <slot name="actions" />
    </template>
  </PageHeader>
</template>

<script setup>
import PageHeader from '@/ui/PageHeader.vue'

defineProps({
  title: { type: String, required: true },
  description: { type: String, default: '' }
})
</script>
