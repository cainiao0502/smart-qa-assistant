<template>
  <div class="library-tools">
    <div class="library-search">
      <Icon name="search" :size="19" />
      <TextField
        ref="searchRef"
        v-model="query"
        :placeholder="`搜索${noun}`"
        :aria-label="`搜索${noun}`"
        clearable
        @keydown.esc="clearQuery"
      />
    </div>
    <SelectMenu v-model="filter" :options="options" :label="filterLabel" class="library-filter" />
    <span class="library-count" role="status">
      <template v-if="query.trim() || filter !== options[0].value">匹配 {{ count }} 项</template>
    </span>
    <IconButton :label="`刷新${noun}列表`" :disabled="loading" @click="$emit('refresh')">
      <Icon name="refresh" :size="18" :class="{ 'is-loading': loading }" />
    </IconButton>
    <slot />
  </div>
</template>

<script setup>
import { ref } from 'vue'
import Icon from '@/ui/Icon.vue'
import TextField from '@/ui/TextField.vue'
import SelectMenu from '@/ui/SelectMenu.vue'
import IconButton from '@/ui/IconButton.vue'

const query = defineModel('query', { type: String, required: true })
const filter = defineModel('filter', { type: String, required: true })

const props = defineProps({
  noun: { type: String, required: true },
  filterLabel: { type: String, required: true },
  options: { type: Array, required: true },
  count: { type: Number, required: true },
  loading: Boolean
})

defineEmits(['refresh'])

const searchRef = ref(null)

function clearQuery(event) {
  if (event.isComposing || event.keyCode === 229 || !query.value) return
  event.stopPropagation()
  query.value = ''
}

function reset() {
  query.value = ''
  filter.value = props.options[0].value
  searchRef.value?.focus()
}

defineExpose({ reset })
</script>

<style scoped>
.library-tools {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 20px;
}

.library-search {
  position: relative;
  width: min(310px, 40%);
  min-width: 0;
}

.library-search > .ui-icon {
  position: absolute;
  z-index: 1;
  top: 50%;
  left: 11px;
  transform: translateY(-50%);
  color: var(--content-muted);
  pointer-events: none;
}

.library-search :deep(.ui-field__input) {
  padding-left: 38px;
}

.library-search:focus-within > .ui-icon {
  color: var(--accent);
}

.library-filter {
  width: 126px;
  flex: none;
}

.library-count {
  flex: 1;
  color: var(--content-muted);
  font-size: var(--text-sm);
  font-variant-numeric: tabular-nums;
}

.is-loading {
  animation: library-refresh 1s linear infinite;
}

@keyframes library-refresh {
  to { transform: rotate(360deg); }
}

@media (max-width: 720px) {
  .library-tools {
    gap: 6px;
    margin-bottom: 14px;
  }

  .library-search {
    flex: 1;
  }

  .library-filter {
    width: 105px;
  }

  .library-count {
    display: none;
  }
}
</style>
