<template>
  <div class="ui-toolbar" :class="{ 'is-dense': dense }">
    <div v-if="$slots.start" class="ui-toolbar__start">
      <slot name="start" />
    </div>
    <div class="ui-toolbar__main">
      <slot />
    </div>
    <div v-if="$slots.end" class="ui-toolbar__end">
      <slot name="end" />
    </div>
  </div>
</template>

<script setup>
defineProps({
  dense: Boolean
})
</script>

<style scoped>
.ui-toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 46px;
  padding: 8px 28px;
  border-bottom: 1px solid var(--stroke-subtle);
  flex-wrap: wrap;
}

.ui-toolbar.is-dense {
  min-height: 38px;
  padding: 5px 14px;
}

.ui-toolbar__start,
.ui-toolbar__end {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: none;
}

.ui-toolbar__main {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: 1;
  min-width: 0;
  flex-wrap: wrap;
}

@media (max-width: 900px) {
  .ui-toolbar {
    padding: 8px 16px;
  }

  .ui-toolbar__main {
    width: 100%;
    flex-basis: 100%;
  }

  .ui-toolbar__end {
    margin-left: auto;
  }
}
</style>