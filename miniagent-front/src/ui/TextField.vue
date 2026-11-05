<template>
  <label class="ui-field" :class="{ 'is-disabled': disabled }">
    <span v-if="label" class="ui-field__label">{{ label }}</span>
    <span class="ui-field__control" :class="{ 'has-suffix': $slots.suffix || clearable }">
      <input
        :id="inputId"
        ref="inputRef"
        v-bind="$attrs"
        class="ui-field__input"
        :value="modelValue"
        :type="type"
        :placeholder="placeholder"
        :disabled="disabled"
        :autocomplete="autocomplete"
        @input="$emit('update:modelValue', $event.target.value)"
        @keydown.enter="$emit('enter')"
      />
      <button
        v-if="clearable && modelValue"
        type="button"
        class="ui-field__clear"
        aria-label="清空"
        @click="$emit('update:modelValue', '')"
      >
        <svg width="12" height="12" viewBox="0 0 10 10" fill="none" aria-hidden="true">
          <path d="M2 2l6 6M8 2l-6 6" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" />
        </svg>
      </button>
      <span v-if="$slots.suffix" class="ui-field__suffix"><slot name="suffix" /></span>
    </span>
    <span v-if="hint" class="ui-field__hint">{{ hint }}</span>
  </label>
</template>

<script setup>
import { ref, useId } from 'vue'

defineOptions({ inheritAttrs: false })

defineProps({
  modelValue: { type: String, default: '' },
  label: { type: String, default: '' },
  hint: { type: String, default: '' },
  placeholder: { type: String, default: '' },
  type: { type: String, default: 'text' },
  autocomplete: { type: String, default: 'off' },
  disabled: Boolean,
  clearable: Boolean
})

defineEmits(['update:modelValue', 'enter'])

const inputId = useId()
const inputRef = ref(null)

defineExpose({
  focus: () => inputRef.value?.focus()
})
</script>

<style scoped>
.ui-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.ui-field__label {
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
  color: var(--content-secondary);
}

.ui-field__control {
  position: relative;
  display: flex;
  align-items: center;
  min-height: 36px;
  border: 1px solid var(--stroke-default);
  border-radius: var(--radius-sm);
  background: var(--surface-3);
  transition:
    border-color var(--dur-hover) var(--ease-standard),
    box-shadow var(--dur-hover) var(--ease-standard);
}

.ui-field__control:focus-within {
  border-color: color-mix(in srgb, var(--accent) 48%, transparent);
  box-shadow: var(--focus-ring);
}

.ui-field__input {
  width: 100%;
  min-width: 0;
  height: 34px;
  padding: 0 12px;
  border: 0;
  outline: 0;
  background: transparent;
  color: var(--content-primary);
  font-size: var(--text-md);
}

.ui-field__input::placeholder {
  color: var(--content-muted);
}

.ui-field__clear {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
  width: 24px;
  height: 24px;
  margin-right: 4px;
  border: 0;
  border-radius: 50%;
  background: var(--surface-sunken);
  color: var(--content-muted);
  cursor: pointer;
}

.ui-field__clear:hover {
  color: var(--content-primary);
}

.ui-field__suffix {
  display: inline-flex;
  align-items: center;
  flex: none;
  padding-right: 10px;
}

.ui-field__hint {
  font-size: var(--text-sm);
  color: var(--content-muted);
  line-height: 1.5;
}

.ui-field.is-disabled .ui-field__control {
  opacity: 0.55;
  background: var(--surface-1);
}
</style>