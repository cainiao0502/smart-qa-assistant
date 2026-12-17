<template>
  <div class="ui-split" :class="{ 'is-expanded': expanded }">
    <aside class="ui-split__list" :style="{ '--list-width': listWidth }">
      <button
        v-if="selectedLabel"
        ref="toggle"
        class="ui-split__toggle"
        type="button"
        :aria-expanded="expanded"
        :aria-controls="listId"
        @click="expanded = !expanded"
      >
        <Icon name="list" :size="18" />
        <span>{{ selectedLabel }}</span>
        {{ expanded ? '收起列表' : '切换' }}
        <Icon :name="expanded ? 'chevron-up' : 'chevron-down'" :size="16" />
      </button>
      <div :id="listId" class="ui-split__items">
        <slot name="list" :collapse="collapse" />
      </div>
    </aside>
    <section class="ui-split__detail">
      <slot />
    </section>
  </div>
</template>

<script setup>
import { ref, useId } from 'vue'
import Icon from '@/ui/Icon.vue'

defineProps({
  listWidth: { type: String, default: '280px' },
  selectedLabel: { type: String, default: '' }
})

const listId = useId()
const expanded = ref(false)
const toggle = ref(null)

function collapse() {
  if (!expanded.value) return
  expanded.value = false
  toggle.value?.focus({ preventScroll: true })
}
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
  width: var(--list-width);
  min-height: 0;
  border-right: 1px solid var(--stroke-subtle);
  background: color-mix(in srgb, var(--surface-2) 40%, var(--surface-1));
}

.ui-split__items {
  display: flex;
  flex-direction: column;
  min-height: 0;
  flex: 1;
}

.ui-split__toggle {
  display: none;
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
    width: 100%;
    border-right: 0;
    border-bottom: 1px solid var(--stroke-subtle);
  }

  .ui-split__toggle {
    display: flex;
    align-items: center;
    gap: 8px;
    width: 100%;
    padding: 12px var(--admin-gutter);
    border: 0;
    background: var(--surface-2);
    color: var(--accent);
    cursor: pointer;
  }

  .ui-split__toggle span {
    flex: 1;
    min-width: 0;
    color: var(--content-primary);
    text-align: left;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .ui-split__items {
    flex: none;
    height: clamp(168px, 31dvh, 320px);
  }

  .ui-split:not(.is-expanded) .ui-split__toggle + .ui-split__items {
    display: none;
  }
}
</style>
