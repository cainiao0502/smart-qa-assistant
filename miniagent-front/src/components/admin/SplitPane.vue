<template>
  <div class="ui-split">
    <aside class="ui-split__list" :style="{ width: listWidth }">
      <slot name="list" />
    </aside>
    <section class="ui-split__detail">
      <slot />
    </section>
  </div>
</template>

<script setup>
defineProps({
  listWidth: { type: String, default: '280px' }
})
</script>

<style scoped>
.ui-split {
  display: flex;
  flex: 1;
  min-height: 0;
}

.ui-split__list {
  display: flex;
  flex-direction: column;
  flex: none;
  min-height: 0;
  border-right: 1px solid var(--stroke-subtle);
  background: var(--surface-1);
}

.ui-split__detail {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-width: 0;
  min-height: 0;
  overflow: hidden;
}

@media (max-width: 900px) {
  .ui-split {
    flex-direction: column;
  }

  .ui-split__list {
    width: 100% !important;
    height: 190px;
    border-right: 0;
    border-bottom: 1px solid var(--stroke-subtle);
  }
}
</style>