<template>
  <kbd class="ui-kbd"><slot /></kbd>
</template>

<style scoped>
.ui-kbd {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border: 1px solid var(--stroke-default);
  border-bottom-width: 2px;
  border-radius: var(--radius-xs);
  background: var(--surface-3);
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  line-height: 1;
}
</style>