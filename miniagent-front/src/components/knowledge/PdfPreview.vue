<template>
  <div class="pdf-preview">
    <div class="pdf-toolbar">
      <Button variant="secondary" size="sm" :disabled="page <= 1 || loading" @click="changePage(-1)">
        上一页
      </Button>
      <span class="pdf-page">{{ page }} / {{ total || '?' }}</span>
      <Button
        variant="secondary"
        size="sm"
        :disabled="!total || page >= total || loading"
        @click="changePage(1)"
      >
        下一页
      </Button>
      <span class="pdf-spacer"></span>
      <Button v-if="!error" variant="ghost" size="sm" :disabled="loading" @click="load">重新加载</Button>
    </div>

    <div v-if="error" class="pdf-state">
      <p>{{ error }}</p>
      <Button variant="ghost" size="sm" @click="load">重试</Button>
    </div>

    <div v-else class="pdf-scroll" ref="scrollRef">
      <div v-if="loading" class="pdf-state pdf-state--loading">
        <Spinner :size="22" />
        <span>正在加载 PDF…</span>
      </div>
      <canvas ref="canvasRef" class="pdf-canvas" :class="{ 'is-hidden': loading }"></canvas>
    </div>
  </div>
</template>

<script setup>
import { nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import * as pdfjsLib from 'pdfjs-dist'
import pdfWorker from 'pdfjs-dist/build/pdf.worker.min.mjs?url'
import { tokenStore } from '@/utils/auth'
import Button from '@/ui/Button.vue'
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
    previewDocument = await loadingTask.promise
    if (current !== renderEpoch) return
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
      error.value = loadError?.message || 'PDF 加载失败'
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
  const availableWidth = Math.max(320, (scrollRef.value?.clientWidth || 720) - 24)
  const scale = Math.max(0.5, Math.min(2.2, availableWidth / unscaled.width))
  const viewport = pdfPage.getViewport({ scale })
  const canvas = canvasRef.value
  if (!canvas) return

  const dpr = window.devicePixelRatio || 1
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
  if (!previewDocument) return
  const targetPage = clampPage(target, total.value)
  if (targetPage === page.value && !error.value) return
  loading.value = true
  error.value = ''
  try {
    await renderPage(targetPage)
    if (scrollRef.value) scrollRef.value.scrollTop = 0
  } catch (renderError) {
    error.value = renderError?.message || 'PDF 页面渲染失败'
  } finally {
    loading.value = false
  }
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
  gap: 10px;
  height: min(680px, calc(100vh - 280px));
  min-height: 320px;
}

.pdf-toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: none;
}

.pdf-page {
  min-width: 64px;
  color: var(--content-secondary);
  font-family: var(--font-mono);
  font-size: var(--text-sm);
  font-variant-numeric: tabular-nums;
  text-align: center;
}

.pdf-spacer {
  flex: 1;
}

.pdf-scroll {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 12px;
  border: 1px solid var(--stroke-subtle);
  border-radius: var(--radius-md);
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
  min-height: 240px;
  color: var(--content-muted);
  font-size: var(--text-base);
  text-align: center;
}

.pdf-state--loading {
  position: absolute;
  inset: 0;
  min-height: 0;
}

.pdf-scroll {
  position: relative;
}
</style>