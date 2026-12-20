<template>
  <div class="nodes-view">
    <div class="toolbar">
      <div class="toolbar-left">
        <span class="title">执行节点</span>
        <span class="subtitle">项目执行方式为「平台节点」时，用例由平台排入作业队列，由下列节点领取并在一次性容器中执行；平台不会主动访问节点。</span>
      </div>
      <div class="toolbar-right">
        <el-button @click="fetchNodes">
          <el-icon><Refresh /></el-icon>刷新
        </el-button>
        <el-button type="primary" @click="openCreateDialog">
          <el-icon><Plus /></el-icon>创建节点
        </el-button>
      </div>
    </div>

    <el-alert
      v-if="!currentImage"
      type="warning"
      :closable="false"
      show-icon
      title="尚未配置执行引擎镜像"
      description="在下方填写完整镜像名并保存；节点本地没有该镜像时，执行会直接报错。"
      class="image-alert"
    />

    <div class="panel">
      <el-table v-loading="loading" :data="nodes" stripe class="nodes-table">
        <el-table-column prop="name" label="节点名称" min-width="140" />
        <el-table-column prop="status" label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status)" size="small">{{ statusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="maxConcurrent" label="并发" width="70" align="center" />
        <el-table-column label="运行中作业" width="110" align="center">
          <template #default="{ row }">{{ row.runningJobIds?.length || 0 }}</template>
        </el-table-column>
        <el-table-column label="本地镜像" min-width="220">
          <template #default="{ row }">
            <span v-if="!row.localImages?.length" class="muted">—</span>
            <el-tag v-for="img in row.localImages" :key="img" size="small" class="image-tag">{{ img }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="容量" width="140" align="center">
          <template #default="{ row }">{{ capacityText(row) }}</template>
        </el-table-column>
        <el-table-column label="最近心跳" width="170" align="center">
          <template #default="{ row }">{{ formatTime(row.lastHeartbeatAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="110" align="center" fixed="right">
          <template #default="{ row }">
            <el-button
              :type="row.status === 'DISABLED' ? 'success' : 'warning'"
              link
              size="small"
              @click="toggleEnabled(row)"
            >
              {{ row.status === 'DISABLED' ? '启用' : '禁用' }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <div class="panel">
      <div class="panel-header">
        <span class="panel-title">执行引擎镜像</span>
        <span v-if="currentImage" class="current-image">当前镜像：<b>{{ currentImage }}</b></span>
      </div>
      <el-form :inline="true" class="publish-form" @submit.prevent>
        <el-form-item label="执行镜像">
          <el-input v-model="imageForm.image" placeholder="registry.example.com/stp/execute-service:1.0.0" style="width: 460px" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="publishing" @click="publish">保存</el-button>
        </el-form-item>
      </el-form>
      <div class="hint">填写完整镜像名即可；平台不会通知节点拉取镜像，节点本地没有该镜像时执行会直接报错。</div>
      <el-table :data="images" size="small" stripe class="images-table">
        <el-table-column prop="image" label="镜像名" min-width="280" />
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.isCurrent === 1" type="success" size="small">当前</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="保存时间" width="170" align="center">
          <template #default="{ row }">{{ formatTime(row.publishedAt) }}</template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog v-model="showCreateDialog" title="创建执行节点" width="560px" :destroy-on-close="true">
      <el-form label-width="90px">
        <el-form-item label="节点名称">
          <el-input v-model="createForm.name" placeholder="例如：执行节点-01" />
        </el-form-item>
        <el-form-item label="并发数">
          <el-input-number v-model="createForm.maxConcurrent" :min="1" :max="32" />
          <span class="form-hint">同时运行的作业容器数（每个容器约 2 核 / 2G）</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="showCreateDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="create">创建</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="showTokenDialog" title="节点已创建" width="640px" :close-on-click-modal="false">
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        title="节点凭证只显示这一次，请立即复制保存"
      />
      <div class="token-block">
        <div class="token-label">节点凭证</div>
        <div class="token-row">
          <el-input :model-value="created?.token" readonly />
          <el-button @click="copyText(created?.token || '')">复制</el-button>
        </div>
        <div class="token-label">接入命令（在节点主机上执行；平台地址须为 agent 容器内可达的地址）</div>
        <pre class="command-block">{{ joinCommand }}</pre>
        <el-button size="small" @click="copyText(joinCommand)">复制命令</el-button>
      </div>
      <template #footer>
        <el-button type="primary" @click="showTokenDialog = false">我已保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import {
  createExecutionNode,
  getEngineImages,
  getExecutionNodes,
  publishEngineImage,
  setExecutionNodeEnabled
} from '@/api/nodes'
import type { EngineImageVersion, ExecutionNode, NodeCreateResult } from '@/types'
import { formatDate } from '@/utils'

const loading = ref(false)
const saving = ref(false)
const publishing = ref(false)
const showCreateDialog = ref(false)
const showTokenDialog = ref(false)
const nodes = ref<ExecutionNode[]>([])
const images = ref<EngineImageVersion[]>([])
const created = ref<NodeCreateResult | null>(null)
const createForm = ref({ name: '', maxConcurrent: 2 })
const imageForm = ref({ image: '' })

const currentImage = computed(() => images.value.find(i => i.isCurrent === 1)?.image || '')

const joinCommand = computed(() => [
  'docker run -d --name stp-agent --restart unless-stopped \\',
  '  -v /var/run/docker.sock:/var/run/docker.sock -v /stp-jobs:/stp-jobs \\',
  `  -e STP_PLATFORM_URL=${window.location.origin} \\`,
  `  -e STP_NODE_TOKEN=${created.value?.token || ''} \\`,
  '  <agent 镜像地址>'
].join('\n'))

const formatTime = (d?: string | null) => d ? formatDate(d, 'YYYY-MM-DD HH:mm') : '—'
const statusText = (s: string) => s === 'ONLINE' ? '在线' : s === 'DISABLED' ? '已禁用' : '离线'
const statusType = (s: string) => s === 'ONLINE' ? 'success' : s === 'DISABLED' ? 'info' : 'warning'
const capacityText = (row: ExecutionNode) => row.cpuCores ? `${row.cpuCores} 核 / ${Math.round((row.memoryMb || 0) / 1024)}G` : '—'

const copyText = async (text: string) => {
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选择文本复制')
  }
}

const fetchNodes = async () => {
  loading.value = true
  try {
    const [nodeList, imageList] = await Promise.all([getExecutionNodes(), getEngineImages()])
    nodes.value = Array.isArray(nodeList) ? nodeList : (nodeList as any)?.data || []
    images.value = Array.isArray(imageList) ? imageList : (imageList as any)?.data || []
  } catch (error: any) {
    ElMessage.error(error?.message || '加载执行节点失败')
  } finally {
    loading.value = false
  }
}

const openCreateDialog = () => {
  createForm.value = { name: '', maxConcurrent: 2 }
  showCreateDialog.value = true
}

const create = async () => {
  if (!createForm.value.name.trim()) {
    ElMessage.warning('请输入节点名称')
    return
  }
  saving.value = true
  try {
    created.value = await createExecutionNode({
      name: createForm.value.name.trim(),
      maxConcurrent: createForm.value.maxConcurrent
    }) as unknown as NodeCreateResult
    showCreateDialog.value = false
    showTokenDialog.value = true
    await fetchNodes()
  } catch (error: any) {
    ElMessage.error(error?.message || '创建节点失败')
  } finally {
    saving.value = false
  }
}

const toggleEnabled = async (row: ExecutionNode) => {
  const enable = row.status === 'DISABLED'
  try {
    if (!enable) {
      await ElMessageBox.confirm(`禁用后节点"${row.name}"不能再领取新作业（运行中的作业会继续执行完毕），确定禁用吗？`, '禁用节点', { type: 'warning' })
    }
    await setExecutionNodeEnabled(row.id, enable)
    ElMessage.success(enable ? '节点已启用' : '节点已禁用')
    await fetchNodes()
  } catch (e: any) {
    if (e !== 'cancel') ElMessage.error(e?.message || '操作失败')
  }
}

const publish = async () => {
  const image = imageForm.value.image.trim()
  if (!image) {
    ElMessage.warning('请输入执行镜像')
    return
  }
  publishing.value = true
  try {
    await publishEngineImage({ image })
    ElMessage.success('执行镜像已保存')
    imageForm.value = { image: '' }
    await fetchNodes()
  } catch (error: any) {
    ElMessage.error(error?.message || '保存失败')
  } finally {
    publishing.value = false
  }
}

onMounted(fetchNodes)
</script>

<style lang="scss" scoped>
.nodes-view {
  .toolbar {
    display: flex; justify-content: space-between; align-items: center; gap: 16px; margin-bottom: 20px;
    background: var(--color-bg-card); padding: 16px 20px; border-radius: var(--border-radius-large); border: 1px solid var(--color-border-lighter);
    .toolbar-left { display: flex; flex-direction: column; gap: 4px; }
    .toolbar-right { display: flex; align-items: center; gap: 12px; flex-shrink: 0; }
    .title { font-size: 18px; font-weight: 600; color: var(--color-text-primary); }
    .subtitle { font-size: 12px; color: var(--color-text-secondary); line-height: 1.5; }
  }
  .image-alert { margin-bottom: 20px; }
  .panel {
    background: var(--color-bg-card); border-radius: 8px; padding: 20px; border: 1px solid var(--color-border-lighter); margin-bottom: 20px;
    .panel-header { display: flex; align-items: center; gap: 16px; margin-bottom: 12px; }
    .panel-title { font-size: 15px; font-weight: 600; color: var(--color-text-primary); }
    .current-image { font-size: 12px; color: var(--color-text-secondary); b { color: var(--color-text-primary); font-weight: 500; } }
  }
  .nodes-table, .images-table {
    :deep(.el-table__header th) { background: var(--color-bg-page); }
  }
  .publish-form { margin-bottom: 4px; }
  .hint { line-height: 1.5; color: var(--color-text-secondary); font-size: 12px; margin-bottom: 12px; }
  .muted { color: var(--color-text-secondary); }
  .image-tag { margin: 2px 6px 2px 0; font-family: monospace; }
  .form-hint { margin-left: 12px; font-size: 12px; color: var(--color-text-secondary); }
  .token-block {
    margin-top: 16px;
    .token-label { font-size: 13px; color: var(--color-text-secondary); margin: 12px 0 6px; }
    .token-row { display: flex; gap: 8px; }
  }
  .command-block {
    margin: 0 0 8px; padding: 12px; background: var(--color-bg-page); border-radius: 6px;
    font-size: 12px; line-height: 1.6; white-space: pre-wrap; word-break: break-all;
  }
}
</style>
