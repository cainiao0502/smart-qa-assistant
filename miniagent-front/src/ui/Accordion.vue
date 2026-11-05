<template>
  <div class="ui-accordion">
    <section v-for="(item, index) in items" :key="item.key" class="ui-accordion__section">
      <button
        :id="headerId(index)"
        type="button"
        class="ui-accordion__header"
        :aria-expanded="isOpen(item.key)"
        :aria-controls="bodyId(index)"
        @click="toggle(item.key)"
      >
        <span class="ui-accordion__heading">
          <strong>{{ item.title }}</strong>
          <small v-if="item.hint">{{ item.hint }}</small>
        </span>
        <span class="ui-accordion__meta">
          <slot :name="`badge-${item.key}`" />
          <svg
            width="12"
            height="12"
            viewBox="0 0 12 12"
            fill="none"
            aria-hidden="true"
            class="ui-accordion__chevron"
            :class="{ 'is-open': isOpen(item.key) }"
          >
            <path d="M2.5 4.5 6 8l3.5-3.5" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
        </span>
      </button>

      <div
        v-show="isOpen(item.key)"
        :id="bodyId(index)"
        class="ui-accordion__body"
        role="region"
        :aria-labelledby="headerId(index)"
      >
        <slot :name="`body-${item.key}`" />
      </div>
    </section>
  </div>
</template>

<script setup>
import { useId } from 'vue'

const props = defineProps({
  items: { type: Array, default: () => [] },
  modelValue: { type: Array, default: () => [] },
  multiple: { type: Boolean, default: true }
})

const emit = defineEmits(['update:modelValue'])
const baseId = useId()

function headerId(index) {
  return `${baseId}-header-${index}`
}

function bodyId(index) {
  return `${baseId}-body-${index}`
}

function isOpen(key) {
  return props.modelValue.includes(key)
}

function toggle(key) {
  if (isOpen(key)) {
    emit('update:modelValue', props.modelValue.filter((item) => item !== key))
    return
  }
  emit('update:modelValue', props.multiple ? [...props.modelValue, key] : [key])
}
</script>

<style scoped>
.ui-accordion {
  display: flex;
  flex-direction: column;
}

.ui-accordion__section {
  border-bottom: 1px solid var(--stroke-subtle);
}

.ui-accordion__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
  min-height: 44px;
  padding: 8px 4px;
  border: 0;
  background: transparent;
  color: inherit;
  text-align: left;
  cursor: pointer;
}

.ui-accordion__heading {
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}

.ui-accordion__heading strong {
  color: var(--content-primary);
  font-size: var(--text-base);
  font-weight: var(--weight-medium);
}

.ui-accordion__heading small {
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.ui-accordion__meta {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: none;
}

.ui-accordion__chevron {
  color: var(--content-muted);
  transition: transform var(--dur-hover) var(--ease-standard);
}

.ui-accordion__chevron.is-open {
  transform: rotate(180deg);
}

.ui-accordion__body {
  padding: 4px 4px 16px;
}

@media (prefers-reduced-motion: reduce) {
  .ui-accordion__chevron {
    transition: none;
  }
}
</style>