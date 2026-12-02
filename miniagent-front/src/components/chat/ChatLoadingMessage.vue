<template>
  <article class="message-row assistant">
    <div class="message-side" aria-hidden="true">
      <div class="assistant-avatar">
        <BrandMark variant="ink" :size="18" />
      </div>
    </div>

    <div class="message-stack assistant">
      <div class="message-meta">
        <span>Ragent</span>
        <span class="thinking-label">思考中</span>
      </div>
      <div class="message-bubble loading-bubble" aria-hidden="true">
        <span></span>
        <span></span>
        <span></span>
      </div>
    </div>
  </article>
</template>

<script setup>
import BrandMark from '@/components/brand/BrandMark.vue'
</script>

<style scoped>
.message-row.assistant {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  padding: 6px 0 16px;
}

.message-side {
  flex: none;
  padding-top: 20px;
}

.assistant-avatar {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-xs);
  background: var(--surface-2);
  color: var(--content-muted);
}

.message-stack.assistant {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 5px;
}

.message-meta {
  display: flex;
  align-items: center;
  gap: 7px;
  min-height: 20px;
  font-size: var(--text-sm);
  color: var(--content-muted);
}

.loading-bubble {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 38px;
  padding: 0 14px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-lg) var(--radius-lg) var(--radius-lg) var(--radius-xs);
  background: var(--surface-1);
}

.loading-bubble span {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--accent);
  animation: loading-dot 1.2s ease-in-out infinite;
}

.loading-bubble span:nth-child(2) {
  animation-delay: 0.16s;
}

.loading-bubble span:nth-child(3) {
  animation-delay: 0.32s;
}

@media (prefers-reduced-motion: reduce) {
  .loading-bubble span {
    animation: none;
  }
}
</style>