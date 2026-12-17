<template>
  <div class="retrieval-field" :class="{ 'is-inherited': inherit }">
    <div class="retrieval-field__copy">
      <div class="retrieval-field__label-line">
        <span class="retrieval-field__label">{{ field.label }}</span>
        <code v-if="!field.label.includes(field.key)" class="retrieval-field__key">{{ field.key }}</code>
      </div>
      <p class="retrieval-field__desc">{{ field.description }}</p>
    </div>

    <div class="retrieval-field__side">
      <div class="retrieval-field__control">
        <Switch
          v-if="field.type === 'boolean'"
          :model-value="Boolean(modelValue)"
          :disabled="inherit"
          :label="field.label"
          @update:model-value="$emit('update:modelValue', $event)"
        />
        <template v-else-if="field.control === 'slider'">
          <Slider
            :model-value="Number(modelValue)"
            :min="field.min"
            :max="field.max"
            :step="field.step"
            :disabled="inherit"
            :aria-label="field.label"
            @update:model-value="emitNumber"
          />
          <span class="retrieval-field__readout">{{ displayNumber(modelValue) }}</span>
        </template>
        <NumberField
          v-else
          :model-value="Number(modelValue)"
          :min="field.min"
          :max="field.max"
          :step-size="field.step"
          :disabled="inherit"
          :aria-label="field.label"
          @update:model-value="emitNumber"
        />
      </div>

      <label class="retrieval-field__inherit">
        <span>继承全局</span>
        <Switch
          :model-value="inherit"
          :label="`${field.label}：继承全局`"
          @update:model-value="$emit('update:inherit', $event)"
        />
      </label>

      <div class="retrieval-field__meta">
        <span>全局 {{ formatConfigValue(globalValue) }}</span>
        <span>生效 {{ formatConfigValue(effectiveValue) }}</span>
      </div>
    </div>
  </div>
</template>

<script setup>
import { formatConfigValue } from '@/utils/retrievalConfig'
import Switch from '@/ui/Switch.vue'
import Slider from '@/ui/Slider.vue'
import NumberField from '@/ui/NumberField.vue'

const props = defineProps({
  field: { type: Object, required: true },
  modelValue: { type: [Number, Boolean], default: null },
  inherit: Boolean,
  globalValue: { type: [Number, Boolean], default: null },
  effectiveValue: { type: [Number, Boolean], default: null }
})

const emit = defineEmits(['update:modelValue', 'update:inherit'])

function emitNumber(value) {
  if (!Number.isFinite(Number(value))) return
  const precision = props.field.precision ?? 0
  const factor = 10 ** precision
  emit('update:modelValue', Math.round(Number(value) * factor) / factor)
}

function displayNumber(value) {
  if (value === null || value === undefined) return '—'
  const precision = props.field.precision ?? 0
  return Number(value).toFixed(precision)
}
</script>

<style scoped>
.retrieval-field {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;
  padding: 16px 2px;
  border-bottom: 1px solid var(--stroke-subtle);
}

.retrieval-field:last-child {
  border-bottom: 0;
}

.retrieval-field__copy {
  display: flex;
  flex-direction: column;
  gap: 2px;
  flex: 1;
  min-width: 0;
}

.retrieval-field__label-line {
  display: flex;
  align-items: baseline;
  gap: 8px;
  flex-wrap: wrap;
}

.retrieval-field__label {
  color: var(--content-primary);
  font-size: var(--text-base);
  font-weight: var(--weight-medium);
}

.retrieval-field__key {
  color: var(--content-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.retrieval-field__desc {
  color: var(--content-muted);
  font-size: var(--text-xs);
  line-height: 1.55;
}

.retrieval-field__side {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: center;
  gap: 6px 24px;
  flex: none;
  width: 340px;
}

.retrieval-field__control {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
  min-height: 34px;
}

.retrieval-field__control :deep(.ui-slider) {
  width: 140px;
}

.retrieval-field__readout {
  min-width: 34px;
  color: var(--content-primary);
  font-family: var(--font-mono);
  font-size: var(--text-sm);
  font-variant-numeric: tabular-nums;
  text-align: right;
}

.retrieval-field__inherit {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--content-muted);
  font-size: var(--text-xs);
  cursor: pointer;
}

.retrieval-field__meta {
  grid-column: 1 / -1;
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  color: var(--content-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.retrieval-field.is-inherited .retrieval-field__label {
  color: var(--content-secondary);
}

@media (max-width: 720px) {
  .retrieval-field {
    flex-direction: column;
    align-items: stretch;
    gap: 8px;
  }

  .retrieval-field__side {
    column-gap: 16px;
    width: 100%;
  }

  .retrieval-field__control {
    justify-content: flex-start;
  }

  .retrieval-field__control :deep(.ui-slider) {
    flex: 1;
    width: auto;
  }

  .retrieval-field__inherit,
  .retrieval-field__meta {
    justify-content: flex-start;
    flex-wrap: wrap;
  }
}
</style>
