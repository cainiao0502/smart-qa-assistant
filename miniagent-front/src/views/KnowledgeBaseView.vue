<template>
  <section class="kb-page">
    <div class="kb-shell glass-panel">
      <header class="kb-hero">
        <div class="kb-hero-copy">
          <span class="soft-chip">知识库管理中心</span>
          <h1>把每一个知识库变成清晰、可管理的业务资产面板</h1>
          <p>在这里创建知识库、查看文档规模和索引体量，并快速进入具体文档工作区。</p>
        </div>
        <el-button type="primary" size="large" @click="showCreateDialog = true">
          <el-icon><Plus /></el-icon>
          新建知识库
        </el-button>
      </header>

      <section class="kb-stats">
        <article v-for="card in statsCards" :key="card.label" class="stat-card">
          <div class="stat-icon" :style="{ background: card.bgColor, color: card.color }">
            <el-icon><component :is="card.icon" /></el-icon>
          </div>
          <div class="stat-copy">
            <span>{{ card.label }}</span>
            <strong>{{ card.value }}</strong>
            <small>{{ card.description }}</small>
          </div>
        </article>
      </section>

      <section class="kb-board glass-panel" v-loading="loading">
        <div class="kb-board-header">
          <div>
            <span class="section-heading">全部知识库</span>
            <h2>{{ knowledgeBases.length }} 个知识库正在服务你的问答系统</h2>
          </div>
          <span class="board-tip">点击卡片可直接进入文档管理页</span>
        </div>

        <div v-if="knowledgeBases.length" class="kb-grid">
          <article
            v-for="kb in knowledgeBases"
            :key="kb.id"
            class="kb-card"
            @click="goToDocuments(kb.id)"
          >
            <div class="kb-card-header">
              <div class="kb-card-icon">
                <el-icon><Folder /></el-icon>
              </div>

              <el-dropdown trigger="click" @command="(command) => handleCommand(command, kb)">
                <button class="more-btn" type="button" @click.stop>
                  <el-icon><MoreFilled /></el-icon>
                </button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item command="view">
                      <el-icon><View /></el-icon>
                      查看文档
                    </el-dropdown-item>
                    <el-dropdown-item v-if="kb.role === 'OWNER'" command="share">
                      <el-icon><Share /></el-icon>
                      成员权限
                    </el-dropdown-item>
                    <el-dropdown-item v-if="kb.role === 'OWNER'" command="delete" divided>
                      <el-icon><Delete /></el-icon>
                      删除知识库
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </div>

            <div class="kb-card-body">
              <div class="kb-card-title-row">
                <h3>{{ kb.name }}</h3>
                <span v-if="kb.hasIndexAnomaly" class="kb-health-badge">索引异常</span>
                <span
                  v-if="kb.role && kb.role !== 'OWNER'"
                  class="kb-role-badge"
                  :class="String(kb.role).toLowerCase()"
                >
                  {{ kb.role === 'EDITOR' ? '共享 · 可编辑' : '共享 · 只读' }}
                </span>
              </div>
              <p>{{ kb.description || '这个知识库还没有补充描述，你可以后续继续完善。' }}</p>
              <small v-if="kb.hasIndexAnomaly" class="kb-warning-text">
                有 {{ kb.zeroChunkDocumentCount }} 个文档已显示为已索引，但切片数量为 0，问答可能不稳定。
              </small>
            </div>

            <div class="kb-card-metrics">
              <div class="metric-pill">
                <span>文档</span>
                <strong>{{ kb.documentCount || 0 }}</strong>
              </div>
              <div class="metric-pill">
                <span>切片</span>
                <strong>{{ kb.chunkCount || 0 }}</strong>
              </div>
            </div>

            <div class="kb-card-footer">
              <span>{{ formatDate(kb.createdAt) }}</span>
              <div class="kb-card-link">
                进入工作区
                <el-icon><ArrowRight /></el-icon>
              </div>
            </div>
          </article>
        </div>

        <div v-else class="kb-empty">
          <div class="kb-empty-icon">
            <el-icon><Folder /></el-icon>
          </div>
          <h3>还没有知识库</h3>
          <p>先创建一个知识库，再把文档装进去，聊天页才能开始基于内容回答。</p>
          <el-button type="primary" @click="showCreateDialog = true">
            <el-icon><Plus /></el-icon>
            立即创建
          </el-button>
        </div>
      </section>
    </div>

    <el-dialog
      v-model="showCreateDialog"
      title="创建知识库"
      width="480px"
      :close-on-click-modal="false"
    >
      <el-form :model="createForm" label-position="top">
        <el-form-item label="名称" required>
          <el-input
            v-model="createForm.name"
            maxlength="128"
            show-word-limit
            placeholder="例如：项目文档、产品 FAQ、研发规范"
          />
        </el-form-item>
        <el-form-item label="描述">
          <el-input
            v-model="createForm.description"
            type="textarea"
            :rows="6"
            :autosize="{ minRows: 4, maxRows: 12 }"
            maxlength="5000"
            show-word-limit
            placeholder="详细描述这个知识库覆盖的主题范围、适用对象、核心文档、业务规则与使用边界。"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="showCreateDialog = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="handleCreate">创建知识库</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="showShareDialog"
      :title="shareTargetKb ? `成员权限 · ${shareTargetKb.name}` : '成员权限'"
      width="560px"
      :close-on-click-modal="false"
    >
      <div v-loading="memberLoading" class="share-body">
        <div class="share-add">
          <el-input
            v-model="shareForm.username"
            placeholder="对方用户名"
            maxlength="64"
            @keyup.enter="handleShare"
          />
          <el-select v-model="shareForm.role" class="share-role-select">
            <el-option label="只读" value="VIEWER" />
            <el-option label="可编辑" value="EDITOR" />
          </el-select>
          <el-button type="primary" :loading="sharing" @click="handleShare">添加</el-button>
        </div>

        <ul v-if="members.length" class="share-list">
          <li v-for="member in members" :key="member.userId" class="share-item">
            <div class="share-item-copy">
              <strong>{{ member.username }}</strong>
              <span class="share-role-tag" :class="String(member.role || '').toLowerCase()">
                {{ roleLabel(member.role) }}
              </span>
            </div>
            <el-button
              v-if="!member.owner"
              link
              type="danger"
              @click="handleRemoveMember(member)"
            >
              移除
            </el-button>
          </li>
        </ul>
        <p v-else class="share-empty">还没有共享成员。</p>

        <p class="share-hint">
          只读成员可以提问与查看文档；可编辑成员还能上传/删除文档、触发重建索引。
          仅所有者可以管理成员与删除知识库。
        </p>
      </div>
    </el-dialog>
  </section>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { docApi, kbApi } from '@/api'
import {
  ArrowRight,
  ChatLineSquare,
  Delete,
  Document,
  Folder,
  MoreFilled,
  Plus,
  Share,
  View
} from '@element-plus/icons-vue'

const router = useRouter()

const loading = ref(false)
const creating = ref(false)
const showCreateDialog = ref(false)
const knowledgeBases = ref([])

const showShareDialog = ref(false)
const shareTargetKb = ref(null)
const members = ref([])
const memberLoading = ref(false)
const sharing = ref(false)
const shareForm = ref({ username: '', role: 'VIEWER' })

const createForm = ref({
  name: '',
  description: ''
})

const totalDocuments = computed(() => {
  return knowledgeBases.value.reduce((sum, kb) => sum + (kb.documentCount || 0), 0)
})

const totalChunks = computed(() => {
  return knowledgeBases.value.reduce((sum, kb) => sum + (kb.chunkCount || 0), 0)
})

const statsCards = computed(() => [
  {
    label: '知识库总数',
    value: knowledgeBases.value.length,
    description: '按主题组织你的业务内容',
    icon: Folder,
    color: '#8c3322',
    bgColor: 'rgba(166, 61, 42, 0.12)'
  },
  {
    label: '文档总量',
    value: totalDocuments.value,
    description: '已上传并可持续扩充的资料',
    icon: Document,
    color: '#8c3322',
    bgColor: 'rgba(5, 150, 105, 0.12)'
  },
  {
    label: '已生成切片',
    value: totalChunks.value,
    description: 'RAG 检索所依赖的语义颗粒度',
    icon: ChatLineSquare,
    color: '#0f6aa8',
    bgColor: 'rgba(59, 130, 246, 0.12)'
  }
])

function formatDate(value) {
  if (!value) return '刚刚创建'
  return new Date(value).toLocaleDateString('zh-CN', {
    year: 'numeric',
    month: 'short',
    day: 'numeric'
  })
}

async function fetchKnowledgeBases() {
  loading.value = true
  try {
    const response = await kbApi.list()
    const list = response.data || []

    knowledgeBases.value = await Promise.all(list.map(async (kb) => {
      const docsResponse = await docApi.list(kb.id)
      const docs = docsResponse.data || []
      return {
        ...kb,
        documentCount: docs.length,
        chunkCount: docs.reduce((sum, item) => sum + (item.chunkCount || 0), 0),
        zeroChunkDocumentCount: docs.filter((item) => item?.status === 'INDEXED' && (!item.chunkCount || item.chunkCount <= 0)).length,
        hasIndexAnomaly: docs.some((item) => item?.status === 'INDEXED' && (!item.chunkCount || item.chunkCount <= 0))
      }
    }))
  } catch (error) {
    ElMessage.error(error.message || '获取知识库列表失败')
  } finally {
    loading.value = false
  }
}

async function handleCreate() {
  if (!createForm.value.name.trim()) {
    ElMessage.warning('请输入知识库名称')
    return
  }

  creating.value = true
  try {
    await kbApi.create(createForm.value)
    ElMessage.success('知识库创建成功')
    showCreateDialog.value = false
    createForm.value = { name: '', description: '' }
    await fetchKnowledgeBases()
  } catch (error) {
    ElMessage.error(error.message || '创建知识库失败')
  } finally {
    creating.value = false
  }
}

function goToDocuments(kbId) {
  router.push({ path: `/kb/${kbId}/docs` })
}

async function handleCommand(command, kb) {
  if (command === 'view') {
    goToDocuments(kb.id)
    return
  }

  if (command === 'share') {
    await openShareDialog(kb)
    return
  }

  if (command === 'delete') {
    try {
      await ElMessageBox.confirm(
        `删除知识库“${kb.name}”会一并删除其文档与切片数据，确定继续吗？`,
        '删除知识库',
        {
          type: 'warning',
          confirmButtonText: '删除',
          cancelButtonText: '取消'
        }
      )
      await kbApi.delete(kb.id)
      ElMessage.success('知识库已删除')
      await fetchKnowledgeBases()
    } catch (error) {
      if (error !== 'cancel') {
        ElMessage.error(error.message || '删除知识库失败')
      }
    }
  }
}

async function openShareDialog(kb) {
  shareTargetKb.value = kb
  shareForm.value = { username: '', role: 'VIEWER' }
  members.value = []
  showShareDialog.value = true
  await loadMembers()
}

async function loadMembers() {
  if (!shareTargetKb.value) return
  memberLoading.value = true
  try {
    const response = await kbApi.listMembers(shareTargetKb.value.id)
    members.value = response.data || []
  } catch (error) {
    ElMessage.error(error.message || '加载成员失败')
  } finally {
    memberLoading.value = false
  }
}

async function handleShare() {
  if (!shareTargetKb.value || !shareForm.value.username.trim()) {
    ElMessage.warning('请输入对方用户名')
    return
  }
  sharing.value = true
  try {
    await kbApi.addMember(shareTargetKb.value.id, {
      username: shareForm.value.username.trim(),
      role: shareForm.value.role
    })
    ElMessage.success('成员权限已更新')
    shareForm.value.username = ''
    await loadMembers()
    await fetchKnowledgeBases()
  } catch (error) {
    ElMessage.error(error.message || '添加成员失败')
  } finally {
    sharing.value = false
  }
}

async function handleRemoveMember(member) {
  if (!shareTargetKb.value) return
  try {
    await ElMessageBox.confirm(
      `移除成员“${member.username}”后，对方将无法再访问该知识库。`,
      '移除成员',
      { type: 'warning', confirmButtonText: '移除', cancelButtonText: '取消' }
    )
    await kbApi.removeMember(shareTargetKb.value.id, member.userId)
    ElMessage.success('成员已移除')
    await loadMembers()
    await fetchKnowledgeBases()
  } catch (error) {
    if (error !== 'cancel') {
      ElMessage.error(error.message || '移除成员失败')
    }
  }
}

function roleLabel(role) {
  if (role === 'OWNER') return '所有者'
  if (role === 'EDITOR') return '可编辑'
  return '只读'
}

onMounted(() => {
  fetchKnowledgeBases()
})
</script>

<style scoped>
.kb-page {
  height: 100%;
}

.kb-shell {
  height: 100%;
  border-radius: var(--radius-xl);
  padding: 16px;
  display: flex;
  flex-direction: column;
  gap: 14px;
  background:
    linear-gradient(180deg, rgba(255, 255, 255, 0.88), rgba(248, 250, 252, 0.9));
}

.kb-hero {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  padding: 22px 24px;
  border-radius: 24px;
  background:
    linear-gradient(180deg, rgba(255, 255, 255, 0.96), rgba(248, 250, 252, 0.96)),
    radial-gradient(circle at top left, rgba(166, 61, 42, 0.12), transparent 34%);
  border: 1px solid var(--border-light);
  box-shadow: var(--shadow-xs);
}

.kb-hero-copy {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.kb-hero h1 {
  max-width: 780px;
  font-size: 24px;
  line-height: 1.24;
  margin: 10px 0 8px;
  color: var(--text-primary);
}

.kb-hero p {
  max-width: 680px;
  color: var(--text-secondary);
  line-height: 1.6;
  font-size: 13px;
}

.kb-stats {
  display: grid;
  grid-template-columns: 2fr 1fr 1fr;
  gap: 12px;
}

.stat-card {
  display: flex;
  gap: 12px;
  padding: 16px;
  border-radius: 20px;
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.94), rgba(248, 250, 252, 0.96));
  border: 1px solid var(--border-light);
  box-shadow: var(--shadow-xs);
  transition:
    transform var(--transition-fast),
    box-shadow var(--transition-fast),
    border-color var(--transition-fast);
}

.stat-card:hover {
  transform: translateY(-2px);
  border-color: rgba(166, 61, 42, 0.2);
  box-shadow: var(--shadow-sm);
}

.stat-icon {
  width: 44px;
  height: 44px;
  border-radius: 14px;
  display: grid;
  place-items: center;
  font-size: 18px;
  flex-shrink: 0;
}

.stat-copy {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.stat-copy span {
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 700;
}

.stat-copy strong {
  font-size: 20px;
  color: var(--text-primary);
}

.stat-copy small {
  color: var(--text-muted);
  line-height: 1.5;
}

.kb-board {
  flex: 1;
  min-height: 0;
  border-radius: 24px;
  padding: 18px;
  overflow: auto;
  background:
    linear-gradient(180deg, rgba(255, 255, 255, 0.92), rgba(248, 250, 252, 0.96));
  border: 1px solid var(--border-light);
  box-shadow: var(--shadow-xs);
}

.kb-board-header {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 14px;
}

.kb-board-header h2 {
  margin-top: 8px;
  font-size: 18px;
  color: var(--text-primary);
}

.board-tip {
  color: var(--text-muted);
  font-size: 12px;
}

.kb-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(280px, 1fr));
  gap: 12px;
}

.kb-card {
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-height: 200px;
  padding: 18px;
  border-radius: 20px;
  background:
    linear-gradient(180deg, rgba(255, 255, 255, 0.98), rgba(248, 250, 252, 0.96));
  border: 1px solid var(--border-light);
  cursor: pointer;
  box-shadow: var(--shadow-xs);
  transition:
    transform var(--transition-fast),
    box-shadow var(--transition-fast),
    border-color var(--transition-fast);
}

.kb-card:hover {
  transform: translateY(-4px);
  border-color: rgba(166, 61, 42, 0.28);
  box-shadow: var(--shadow-xs);
}

.kb-card-header,
.kb-card-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.kb-card-icon,
.kb-empty-icon {
  width: 44px;
  height: 44px;
  border-radius: 14px;
  display: grid;
  place-items: center;
  background: linear-gradient(135deg, rgba(166, 61, 42, 0.14), rgba(166, 61, 42, 0.06));
  color: var(--primary-strong);
  font-size: 18px;
  box-shadow: var(--shadow-xs);
}

.more-btn {
  width: 32px;
  height: 32px;
  border: 1px solid var(--border-light);
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.94);
  color: var(--text-secondary);
  display: grid;
  place-items: center;
  cursor: pointer;
  transition:
    background var(--transition-fast),
    color var(--transition-fast),
    border-color var(--transition-fast);
}

.more-btn:hover {
  background: #ffffff;
  color: var(--primary-strong);
  border-color: rgba(166, 61, 42, 0.24);
}

.kb-card-body {
  flex: 1;
}

.kb-card-title-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 6px;
}

.kb-card-body h3 {
  font-size: 16px;
  margin-bottom: 0;
  color: var(--text-primary);
}

.kb-card-body p {
  color: var(--text-secondary);
  line-height: 1.6;
  font-size: 12px;
}

.kb-health-badge {
  display: inline-flex;
  align-items: center;
  padding: 3px 9px;
  border-radius: 999px;
  background: rgba(162, 115, 44, 0.14);
  color: #c07a12;
  font-size: 11px;
  font-weight: 600;
}

.kb-warning-text {
  display: block;
  margin-top: 8px;
  color: #b87715;
  font-size: 11px;
  line-height: 1.5;
}

.kb-card-metrics {
  display: flex;
  gap: 10px;
}

.metric-pill {
  flex: 1;
  padding: 10px 12px;
  border-radius: 14px;
  background: linear-gradient(180deg, rgba(248, 250, 252, 0.96), rgba(252, 254, 252, 0.98));
  border: 1px solid var(--border-light);
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.metric-pill span {
  color: var(--text-secondary);
  font-size: 11px;
  font-weight: 700;
}

.metric-pill strong {
  font-size: 16px;
  color: var(--text-primary);
}

.kb-card-footer {
  color: var(--text-muted);
  font-size: 12px;
  padding-top: 2px;
  border-top: 1px solid var(--border-light);
}

.kb-card-link {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--primary-strong);
  font-weight: 600;
}

.kb-empty {
  min-height: 420px;
  display: grid;
  place-items: center;
  text-align: center;
  padding: 20px;
  color: var(--text-secondary);
}

.kb-empty h3 {
  font-size: 24px;
  margin: 18px 0 10px;
  color: var(--text-primary);
}

.kb-empty p {
  max-width: 420px;
  margin: 0 auto 18px;
  color: var(--text-secondary);
  line-height: 1.7;
}

.kb-empty-icon {
  width: 58px;
  height: 58px;
  border-radius: 18px;
  font-size: 22px;
}

:deep(.el-dialog__body) {
  color: var(--text-primary);
}

:deep(.el-form-item__label) {
  color: var(--text-primary) !important;
  font-weight: 700;
}

@media (max-width: 900px) {
  .kb-shell,
  .kb-board {
    padding: 14px;
  }

  .kb-hero,
  .kb-board-header {
    flex-direction: column;
    align-items: flex-start;
  }

  .kb-stats {
    grid-template-columns: 1fr;
  }

  .kb-hero h1 {
    font-size: 20px;
  }

  .kb-board-header h2 {
    font-size: 16px;
  }
}

.kb-role-badge {
  flex-shrink: 0;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0.02em;
}

.kb-role-badge.viewer {
  background: rgba(59, 130, 246, 0.12);
  color: #1d4ed8;
}

.kb-role-badge.editor {
  background: rgba(16, 185, 129, 0.14);
  color: #047857;
}

.share-body {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.share-add {
  display: flex;
  gap: 8px;
}

.share-role-select {
  width: 112px;
  flex-shrink: 0;
}

.share-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-height: 260px;
  overflow-y: auto;
}

.share-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 12px;
  border-radius: 12px;
  background: rgba(248, 250, 252, 0.9);
  border: 1px solid var(--border-light);
}

.share-item-copy {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.share-item-copy strong {
  font-size: 13px;
  color: var(--text-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.share-role-tag {
  flex-shrink: 0;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 10px;
  background: rgba(120, 108, 84, 0.1);
  color: var(--text-secondary);
}

.share-role-tag.owner {
  background: rgba(166, 61, 42, 0.12);
  color: #8c3322;
}

.share-role-tag.editor {
  background: rgba(16, 185, 129, 0.14);
  color: #047857;
}

.share-empty,
.share-hint {
  margin: 0;
  font-size: 12px;
  color: var(--text-muted);
  line-height: 1.6;
}
</style>

