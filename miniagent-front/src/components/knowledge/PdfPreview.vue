<template>
  <div class="pdf-preview">
    <div v-if="!error" class="pdf-toolbar">
      <div class="pdf-controls" role="group" aria-label="PDF 翻页">
        <IconButton label="上一页" :disabled="page <= 1 || loading" @click="changePage(-1)">
          <Icon name="chevron-left" :size="18" />
        </IconButton>
        <div class="pdf-page">
          <input
            :value="page"
            aria-label="跳转页码"
            title="跳转页码"
            inputmode="numeric"
            autocomplete="off"
            :readonly="!total || loading"
            @focus="$event.target.select()"
            @blur="$event.target.value = page"
            @keydown.enter.prevent="jumpToPage"
            @keydown.esc.stop.prevent="$event.target.blur()"
          />
          <span role="status" :aria-label="`第 ${page} 页，共 ${total} 页`">/ {{ total || '?' }}</span>
        </div>
        <IconButton label="下一页" :disabled="!total || page >= total || loading" @click="changePage(1)">
          <Icon name="chevron-right" :size="18" />
        </IconButton>
      </div>
      <div class="pdf-controls" role="group" aria-label="PDF 缩放与刷新">
        <IconButton label="缩小" :disabled="zoom <= 1 || loading" @click="zoom -= 0.25">
          <Icon name="minus" :size="16" />
        </IconButton>
        <button type="button" class="pdf-fit" title="适应宽度" :disabled="loading" @click="zoom = 1">
          {{ Math.round(zoom * 100) }}%
        </button>
        <IconButton label="放大" :disabled="zoom >= 2 || loading" @click="zoom += 0.25">
          <Icon name="plus" :size="16" />
        </IconButton>
        <IconButton label="重新加载" :disabled="loading" @click="load">
          <Icon name="refresh" :size="16" />
        </IconButton>
      </div>
    </div>

    <div v-if="error" class="pdf-state">
      <p>{{ error }}</p>
      <Button variant="ghost" size="sm" @click="load">重试</Button>
    </div>

    <div
      v-else
      ref="scrollRef"
      class="pdf-scroll"
      tabindex="0"
      aria-label="PDF 阅读区"
      :aria-busy="loading"
      @keydown.left.exact="onArrowKey($event, -1)"
      @keydown.right.exact="onArrowKey($event, 1)"
    >
      <div v-if="loading" class="pdf-state pdf-state--loading">
        <Spinner :size="22" />
        <span>正在加载 PDF…</span>
      </div>
      <canvas ref="canvasRef" class="pdf-canvas" :class="{ 'is-hidden': loading }" :aria-label="`PDF 第 ${page} 页`"></canvas>
    </div>
  </div>
</template>

<script setup>
import { nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import * as pdfjsLib from 'pdfjs-dist'
import pdfWorker from 'pdfjs-dist/build/pdf.worker.min.mjs?url'
import { tokenStore } from '@/utils/auth'
import Button from '@/ui/Button.vue'
import IconButton from '@/ui/IconButton.vue'
import Icon from '@/ui/Icon.vue'
import Spinner from '@/ui/Spinner.vue'

pdfjsLib.GlobalWorkerOptions.workerSrc = pdfWorker

const props = defineProps({
  docId: { type: [String, Number], required: true },
  initialPage: { type: Number, default: 1 }
})

const canvasRef = ref(null)
const scrollRef = ref(null)
const page = ref(1)
const total = ref(0)
const zoom = ref(1)
const loading = ref(false)
const error = ref('')

let loadingTask = null
let previewDocument = null
let renderTask = null
let renderEpoch = 0
let resizeFrame = 0
let resizeObserver = null

function destroyDocument() {
  renderEpoch += 1
  renderTask?.cancel?.()
  renderTask = null
  try {
    previewDocument?.destroy?.()
  } catch {
    /* ignore */
  }
  try {
    loadingTask?.destroy?.()
  } catch {
    /* ignore */
  }
  previewDocument = null
  loadingTask = null
}

function clampPage(target, totalPages = total.value) {
  const parsed = Math.trunc(Number(target) || 1)
  if (!totalPages || totalPages < 1) return Math.max(1, parsed)
  return Math.min(totalPages, Math.max(1, parsed))
}

async function load() {
  destroyDocument()
  const current = renderEpoch
  loading.value = true
  error.value = ''
  page.value = clampPage(props.initialPage, 0)
  total.value = 0

  try {
    const token = tokenStore.getToken()
    loadingTask = pdfjsLib.getDocument({
      url: `/api/documents/${props.docId}/file`,
      httpHeaders: token ? { Authorization: `Bearer ${token}` } : {}
    })
    const document = await loadingTask.promise
    if (current !== renderEpoch) return
    previewDocument = document
    total.value = previewDocument.numPages
    await nextTick()
    await renderPage(clampPage(props.initialPage, previewDocument.numPages))
  } catch (loadError) {
    if (current === renderEpoch) {
      const unauthorized = loadError?.status === 401
        || /401|unauthorized/i.test(loadError?.message || '')
      if (unauthorized) {
        tokenStore.clear()
        if (window.location.pathname !== '/login') {
          window.location.href = '/login'
        }
        return
      }
      error.value = loadError?.status === 404 ? '找不到这份 PDF 原件。' : 'PDF 加载失败，请稍后重试。'
    }
  } finally {
    if (current === renderEpoch) {
      loading.value = false
    }
  }
}

async function renderPage(pageNumber) {
  if (!previewDocument) return
  const current = renderEpoch
  const pdfPage = await previewDocument.getPage(pageNumber)
  if (current !== renderEpoch) return

  const unscaled = pdfPage.getViewport({ scale: 1 })
  const availableWidth = (scrollRef.value?.clientWidth || 720) - 24
  const scale = Math.min(2.2, availableWidth / unscaled.width) * zoom.value
  const viewport = pdfPage.getViewport({ scale })
  const canvas = canvasRef.value
  if (!canvas) return

  const dpr = Math.min(window.devicePixelRatio || 1, 2)
  canvas.width = Math.floor(viewport.width * dpr)
  canvas.height = Math.floor(viewport.height * dpr)
  canvas.style.width = `${Math.floor(viewport.width)}px`
  canvas.style.height = `${Math.floor(viewport.height)}px`

  renderTask?.cancel?.()
  renderTask = pdfPage.render({
    canvasContext: canvas.getContext('2d'),
    viewport,
    transform: dpr !== 1 ? [dpr, 0, 0, dpr, 0, 0] : undefined
  })
  await renderTask.promise
  if (current !== renderEpoch) return
  page.value = pageNumber
}

async function goToPage(target) {
  if (!previewDocument || loading.value) return
  const current = renderEpoch
  const targetPage = clampPage(target, total.value)
  if (targetPage === page.value && !error.value) return
  loading.value = true
  error.value = ''
  try {
    await renderPage(targetPage)
    if (current === renderEpoch) scrollRef.value?.scrollTo(0, 0)
  } catch (renderError) {
    if (current === renderEpoch && renderError?.name !== 'RenderingCancelledException') {
      error.value = 'PDF 页面渲染失败，请重试。'
    }
  } finally {
    if (current === renderEpoch) loading.value = false
  }
}

function jumpToPage(event) {
  const target = event.target.value.trim()
  event.target.value = page.value
  if (!/^\d+$/.test(target)) return
  goToPage(target)
  scrollRef.value?.focus({ preventScroll: true })
}

function onArrowKey(event, direction) {
  if (event.currentTarget.scrollWidth > event.currentTarget.clientWidth) return
  event.preventDefault()
  changePage(direction)
}

async function changePage(delta) {
  const next = page.value + delta
  if (next < 1 || next > total.value) return
  await goToPage(next)
}

function scheduleResize() {
  if (resizeFrame) cancelAnimationFrame(resizeFrame)
  resizeFrame = requestAnimationFrame(() => {
    resizeFrame = 0
    if (!loading.value && previewDocument) {
      renderPage(page.value).catch(() => {
        /* 尺寸变化时的重渲染失败不覆盖当前页面 */
      })
    }
  })
}

watch(() => props.docId, load)
watch(zoom, scheduleResize)

watch(
  () => props.initialPage,
  (nextPage) => {
    if (previewDocument && !loading.value) {
      goToPage(nextPage)
    }
  }
)

defineExpose({ goToPage })

// 错误态会移除滚动容器；重试后新节点出现时才重新挂观察器。
watch(scrollRef, (next, previous) => {
  if (previous) resizeObserver?.unobserve(previous)
  if (next) resizeObserver?.observe(next)
})

onMounted(() => {
  resizeObserver = new ResizeObserver(scheduleResize)
  if (scrollRef.value) resizeObserver.observe(scrollRef.value)
  load()
})

onBeforeUnmount(() => {
  resizeObserver?.disconnect()
  resizeObserver = null
  if (resizeFrame) cancelAnimationFrame(resizeFrame)
  destroyDocument()
})
</script>

<style scoped>
.pdf-preview {
  display: flex;
  flex-direction: column;
  height: 100%;
  overflow: hidden;
  border-radius: var(--radius-md);
  border: 1px solid var(--stroke-default);
  background: var(--surface-3);
}

.pdf-toolbar {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  flex: none;
  align-items: center;
  padding: 5px 8px;
  border-bottom: 1px solid var(--stroke-subtle);
}

.pdf-controls {
  display: flex;
  align-items: center;
}

.pdf-page,
.pdf-fit {
  color: var(--content-secondary);
  font-size: var(--text-sm);
  font-variant-numeric: tabular-nums;
  text-align: center;
  min-width: 46px;
}

.pdf-page {
  display: flex;
  align-items: center;
  gap: 6px;
  white-space: nowrap;
}

.pdf-page input {
  width: 5ch;
  height: 26px;
  border: 1px solid var(--stroke-default);
  background: var(--surface-1);
  border-radius: var(--radius-xs);
  font-variant-numeric: tabular-nums;
  text-align: center;
  color: var(--content-primary);
}

.pdf-page input:focus {
  border-color: var(--accent);
  outline: none;
  box-shadow: var(--focus-ring);
}

.pdf-fit {
  border: 0;
  padding: 5px 4px;
  border-radius: var(--radius-sm);
  background: transparent;
  cursor: pointer;
}

.pdf-fit:hover {
  background: var(--accent-soft);
}

.pdf-scroll {
  position: relative;
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 12px;
  scrollbar-gutter: stable;
  outline-offset: -2px;
  background: var(--surface-sunken);
}

.pdf-canvas {
  display: block;
  margin: 0 auto;
  border-radius: var(--radius-xs);
  background: var(--media-page);
  box-shadow: var(--elevation-1);
}

.pdf-canvas.is-hidden {
  display: none;
}

.pdf-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  flex: 1;
  padding: 12px;
  color: var(--content-muted);
  font-size: var(--text-base);
  text-align: center;
}

.pdf-state--loading {
  position: absolute;
  inset: 0;
}

@media (max-width: 380px) {
  .pdf-toolbar {
    padding: 5px 2px;
    justify-content: space-evenly;
  }

  .pdf-controls .ui-icon-btn {
    --icon-btn-size: 28px;
  }
}
</style>
