<template>
  <div class="ui-progress" :class="[`is-${tone}`, `is-${size}`]">
    <div
      class="ui-progress__track"
      role="progressbar"
      :aria-valuemin="0"
      :aria-valuemax="100"
      :aria-valuenow="indeterminate ? undefined : clamped"
      :aria-label="label || '进度'"
    >
      <span
        class="ui-progress__fill"
        :class="{ 'is-indeterminate': indeterminate }"
        :style="indeterminate ? undefined : { width: `${clamped}%` }"
      ></span>
    </div>
    <span v-if="label || showValue" class="ui-progress__meta">
      <span v-if="label">{{ label }}</span>
      <span v-if="showValue && !indeterminate" class="ui-progress__value">{{ clamped }}%</span>
    </span>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  value: { type: Number, default: 0 },
  indeterminate: Boolean,
  tone: {
    type: String,
    default: 'accent',
    validator: (value) => ['accent', 'success', 'warning', 'danger', 'info'].includes(value)
  },
  size: {
    type: String,
    default: 'sm',
    validator: (value) => ['sm', 'md'].includes(value)
  },
  label: { type: String, default: '' },
  showValue: Boolean
})

const clamped = computed(() => Math.max(0, Math.min(100, Math.round(props.value))))
</script>

<style scoped>
.ui-progress {
  display: flex;
  flex-direction: column;
  gap: 5px;
  width: 100%;
}

.ui-progress__track {
  position: relative;
  width: 100%;
  height: 4px;
  overflow: hidden;
  border-radius: var(--radius-pill);
  background: var(--surface-sunken);
}

.ui-progress.is-md .ui-progress__track {
  height: 6px;
}

.ui-progress__fill {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: var(--accent);
  transition: width var(--dur-pop) var(--ease-standard);
}

.ui-progress.is-success .ui-progress__fill {
  background: var(--status-success);
}

.ui-progress.is-warning .ui-progress__fill {
  background: var(--status-warning);
}

.ui-progress.is-danger .ui-progress__fill {
  background: var(--status-danger);
}

.ui-progress.is-info .ui-progress__fill {
  background: var(--status-info);
}

.ui-progress__fill.is-indeterminate {
  width: 35%;
  animation: progress-slide 1.2s var(--ease-standard) infinite;
}

.ui-progress__meta {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  color: var(--content-muted);
  font-size: var(--text-xs);
}

.ui-progress__value {
  font-family: var(--font-mono);
  font-variant-numeric: tabular-nums;
}

@keyframes progress-slide {
  0% {
    transform: translateX(-100%);
  }
  100% {
    transform: translateX(320%);
  }
}

@media (prefers-reduced-motion: reduce) {
  .ui-progress__fill {
    transition: none;
  }

  .ui-progress__fill.is-indeterminate {
    animation: none;
    width: 100%;
    opacity: 0.55;
  }
}
</style>