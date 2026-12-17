<template>
  <div class="ui-table-wrap">
    <table class="ui-table" :class="{ 'is-dense': dense, 'is-clickable': clickable }">
      <colgroup>
        <col
          v-for="column in columns"
          :key="`col-${column.key}`"
          :class="{ 'is-secondary': column.secondary }"
          :style="{ width: column.width ? `${column.width}px` : undefined }"
        />
      </colgroup>
      <thead>
        <tr>
          <th
            v-for="column in columns"
            :key="column.key"
            scope="col"
            class="ui-table__th"
            :class="cellClasses(column)"
          >
            {{ column.label }}
          </th>
        </tr>
      </thead>

      <tbody v-if="loading">
        <tr v-for="index in skeletonRows" :key="`skeleton-${index}`" class="ui-table__row">
          <td v-for="column in columns" :key="`sk-${column.key}`" class="ui-table__td">
            <span class="ui-table__skeleton" :style="{ width: `${45 + ((index + column.key.length) % 4) * 12}%` }"></span>
          </td>
        </tr>
      </tbody>

      <tbody v-else>
        <tr
          v-for="(row, index) in rows"
          :key="rowKeyValue(row, index)"
          class="ui-table__row"
          :tabindex="clickable ? 0 : undefined"
          @click="onRowClick(row, $event)"
          @keydown.enter.prevent="onRowActivate(row, $event)"
          @keydown.space.prevent="onRowActivate(row, $event)"
        >
          <td
            v-for="column in columns"
            :key="`${rowKeyValue(row, index)}-${column.key}`"
            class="ui-table__td"
            :data-column="column.key"
            :data-label="column.label"
            :class="cellClasses(column)"
          >
            <slot
              :name="`cell-${column.key}`"
              :row="row"
              :column="column"
              :value="row[column.key]"
              :index="index"
            >
              {{ displayValue(row[column.key]) }}
            </slot>
          </td>
        </tr>
      </tbody>
    </table>

    <div v-if="!loading && !rows.length" class="ui-table__empty">
      <slot name="empty">
        <EmptyState title="暂无数据" description="这里还没有可展示的内容。" />
      </slot>
    </div>
  </div>
</template>

<script setup>
import EmptyState from './EmptyState.vue'

const props = defineProps({
  columns: { type: Array, default: () => [] },
  rows: { type: Array, default: () => [] },
  rowKey: { type: [String, Function], default: 'id' },
  loading: Boolean,
  clickable: Boolean,
  dense: Boolean,
  skeletonRows: { type: Number, default: 5 }
})

const emit = defineEmits(['row-click'])

function rowKeyValue(row, index) {
  if (typeof props.rowKey === 'function') return props.rowKey(row, index)
  return row?.[props.rowKey] ?? index
}

function cellClasses(column) {
  return {
    'is-right': column.align === 'right',
    'is-center': column.align === 'center',
    'is-mono': column.mono,
    'is-secondary': column.secondary
  }
}

function displayValue(value) {
  if (value === null || value === undefined || value === '') return '—'
  return value
}

function onRowClick(row, event) {
  if (!props.clickable) return
  // 行内按钮/链接/输入控件自己处理交互；否则点开操作菜单的同时还会打开详情
  const target = event?.target
  if (target?.closest?.('button, a, input, select, textarea, [role="button"]')) {
    return
  }
  emit('row-click', row, event)
}

function onRowActivate(row, event) {
  onRowClick(row, event)
}
</script>

<style scoped>
.ui-table-wrap {
  flex: 1;
  min-height: 0;
  padding: 0 12px;
  overflow: auto;
}

.ui-table {
  width: 100%;
  border-collapse: separate;
  border-spacing: 0;
  table-layout: fixed;
}

.ui-table__th {
  position: sticky;
  top: 0;
  z-index: 1;
  height: 34px;
  padding: 0 16px;
  border-bottom: 1px solid var(--stroke-default);
  background: var(--surface-1);
  color: var(--content-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-medium);
  letter-spacing: 0.04em;
  text-align: left;
  white-space: nowrap;
}

.ui-table__td {
  height: 44px;
  padding: 6px 16px;
  border-bottom: 1px solid var(--stroke-subtle);
  color: var(--content-primary);
  font-size: var(--text-base);
  vertical-align: middle;
}

.ui-table.is-dense .ui-table__td {
  height: 38px;
}

.ui-table__row:last-child .ui-table__td {
  border-bottom: 0;
}

.ui-table.is-clickable .ui-table__row {
  cursor: pointer;
}

.ui-table.is-clickable .ui-table__row:hover .ui-table__td {
  background: var(--surface-2);
}

.ui-table.is-clickable .ui-table__row:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: -2px;
}

.ui-table__th.is-right,
.ui-table__td.is-right {
  text-align: right;
}

.ui-table__th.is-center,
.ui-table__td.is-center {
  text-align: center;
}

.ui-table__td.is-mono {
  font-family: var(--font-mono);
  font-variant-numeric: tabular-nums;
}

.ui-table__skeleton {
  display: block;
  height: 10px;
  border-radius: var(--radius-pill);
  background: var(--surface-sunken);
  animation: skeleton-fade 1.4s ease-in-out infinite;
}

.ui-table__empty {
  padding: 24px;
}

@keyframes skeleton-fade {
  0%,
  100% {
    opacity: 0.55;
  }
  50% {
    opacity: 1;
  }
}

@media (max-width: 860px) {
  .ui-table-wrap {
    padding: 0;
  }

  .ui-table .is-secondary,
  .ui-table col.is-secondary {
    display: none;
  }

  .ui-table__td {
    height: 50px;
    padding: 6px 12px;
  }

  .ui-table__th {
    padding: 0 12px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .ui-table__skeleton {
    animation: none;
  }
}
</style>
