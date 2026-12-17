<template>
  <span class="library-folder" :class="{ 'is-empty': empty }" aria-hidden="true">
    <span v-if="!empty" class="folder-paper"></span>
    <span class="folder-cover"></span>
  </span>
</template>

<script setup>
defineProps({ empty: Boolean })
</script>

<style scoped>
.library-folder {
  --folder: #3156e6;
  --folder-light: #92c6ff;
  position: relative;
  display: inline-block;
  flex: none;
  width: 48px;
  height: 34px;
  margin: 6px 4px 0 0;
  border-radius: 0 5px 6px 6px;
  background: linear-gradient(140deg, var(--folder), color-mix(in srgb, var(--folder) 76%, black));
  box-shadow: 0 4px 7px -3px color-mix(in srgb, var(--folder) 42%, transparent);
}

.library-folder.is-empty {
  --folder: #7184b8;
  --folder-light: #c2d1ee;
}

.library-folder::before {
  content: '';
  position: absolute;
  top: -5px;
  left: 0;
  width: 24px;
  height: 8px;
  border-radius: 4px 4px 0 0;
  background: var(--folder);
  transform: skewX(28deg);
  transform-origin: top left;
}

.folder-paper {
  position: absolute;
  inset: 2px 5px 4px;
  transform: translateY(var(--folder-lift, 0)) rotate(-6deg);
  border-radius: 3px;
  background:
    linear-gradient(var(--folder-light) 0 0) 5px 4px / 16px 2px no-repeat,
    linear-gradient(160deg, white 12%, var(--folder-light));
  box-shadow: -1px -2px color-mix(in srgb, var(--folder) 25%, white);
}

.folder-paper::after {
  content: '';
  position: absolute;
  top: 3px;
  right: -2px;
  width: 8px;
  height: 12px;
  background: #ffca61;
  border-radius: 2px;
}

.folder-cover {
  position: absolute;
  inset: 9px 0 0;
  border-radius: 4px 4px 6px 6px;
  background: linear-gradient(150deg, var(--folder-light), var(--folder) 88%);
  box-shadow: inset 0 1px 1px #ffffff90, inset 0 -1px 1px #00000012;
  transform: skewX(var(--folder-skew, -6deg));
  transform-origin: bottom;
}

.folder-cover::before {
  content: '';
  position: absolute;
  inset: 6px auto auto 6px;
  width: 12px;
  height: 2px;
  border-radius: 2px;
  background: #ffffffec;
}

.folder-cover::after {
  content: '';
  position: absolute;
  right: 5px;
  bottom: 4px;
  width: 12px;
  height: 12px;
  background: #ffffffd6;
  mask: url('/favicon.svg') center / contain no-repeat;
}

@media (prefers-reduced-motion: no-preference) {
  .folder-paper, .folder-cover {
    transition: transform var(--dur-modal) var(--spring-soft);
  }
}
</style>
