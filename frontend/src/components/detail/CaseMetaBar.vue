<template>
  <header class="meta-bar">
    <button class="back-btn" title="返回用例列表" @click="emit('back')">
      <el-icon><ArrowLeft /></el-icon>
    </button>

    <div class="who">
      <div class="name-row">
        <el-input
          v-if="editingName"
          ref="nameInputRef"
          v-model="nameDraft"
          size="small"
          class="name-input"
          @blur="commitName"
          @keydown.enter="commitName"
          @keydown.esc="cancelName"
        />
        <h1 v-else class="case-name" title="点击修改用例名称" @click="startEditName">
          {{ detail.name || '未命名用例' }}
        </h1>
      </div>

      <div class="meta-row">
        <!-- 空间不足时先省略"项目 / 创建"，执行状态和登录标识保持可见 -->
        <span class="meta-lead">
          <span class="meta-shrink">项目 <b>{{ projectName }}</b></span>
          <i class="sep" />
          <span class="meta-shrink">创建 <b>{{ formatDateTime(detail.createdAt) }}</b></span>
          <i class="sep" />
          <span>最近执行</span>
          <span class="exec-state" :class="statusClass">
            <i class="dot" />
            {{ statusText }}
          </span>
          <span class="exec-time">{{ formatDateTime(detail.executedAt) }}</span>
          <el-tooltip :content="reportAvailable ? '查看最近执行报告' : '暂无执行报告'" placement="top">
            <button class="eye-btn" :disabled="!reportAvailable" @click="emit('view-report')">
              <el-icon><View /></el-icon>
            </button>
          </el-tooltip>
        </span>
        <i class="sep" />
        <button
          class="login-chip"
          :class="{ disabled: loginDisabled }"
          :title="`${loginLabel}（点击${loginDisabled ? '编辑；统一登录已禁用，登录由脚本自行完成' : '编辑登录方式'}）`"
          @click="emit('edit-login')"
        >
          <i class="dot" :class="{ cached: loginCacheStatus === 'cached' }" />
          <span class="login-text">{{ loginLabel }}</span>
        </button>
        <i class="sep" />
        <span class="mono id-text" :title="detail.id">{{ detail.id }}</span>
        <button class="copy-btn" title="复制用例 ID" @click="copyId">⧉</button>
      </div>
    </div>

    <div class="ops">
      <!-- 执行配置：用例级保存执行参数，点击执行直接按配置执行 -->
      <el-tooltip content="配置该用例的执行方式、登录账户、执行模式、浏览器与定位精度；保存后点击执行直接按此配置执行" placement="top" :show-after="300">
        <el-button @click="emit('config')">执行配置</el-button>
      </el-tooltip>
      <el-tooltip :content="running ? '用例正在执行中' : '按已保存的执行配置直接执行'" placement="top" :show-after="300">
        <el-button type="primary" :loading="running" :disabled="running" @click="emit('execute')">
          {{ running ? '执行中' : '执行' }}
        </el-button>
      </el-tooltip>
      <el-tooltip v-if="running" content="停止当前执行任务" placement="top" :show-after="300">
        <el-button type="danger" plain @click="emit('stop')">停止</el-button>
      </el-tooltip>
      <el-tooltip v-if="hasRecentReport" content="查看最近一次执行的步骤与截图" placement="top" :show-after="300">
        <el-button @click="emit('view-steps')">查看测试记录</el-button>
      </el-tooltip>
      <el-tooltip content="查看测试地址、测试描述、脚本按当前环境替换占位符后的内容" placement="top" :show-after="300">
        <el-button @click="emit('preview')">替换预览</el-button>
      </el-tooltip>
      <el-button @click="emit('view-cache')">查看缓存</el-button>
      <el-button :loading="saving" class="save-btn" @click="emit('save')">
        保存
        <i v-if="dirty" class="dirty" />
      </el-button>
    </div>

    <div v-if="running" class="progress"><i /></div>
  </header>
</template>

<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { ArrowLeft, View } from '@element-plus/icons-vue'
import type { TestCase, CaseStatusType } from '@/types'
import { formatDate } from '@/utils'
import { resolveProjectName } from '@/utils/projectName'
import { useProjectStore } from '@/stores/project'

/**
 * 用例详情顶部元信息条
 * - 身份：名称（内联编辑）、项目、创建时间、最近执行状态与时间、报告入口、登录方式、用例 ID
 * - 操作：执行（弹出执行确认框）、查看缓存、保存
 */
const props = withDefaults(defineProps<{
  detail: TestCase
  loginLabel?: string
  loginCacheStatus?: 'cached' | 'uncached' | ''
  loginDisabled?: boolean
  running?: boolean
  saving?: boolean
  dirty?: boolean
  reportAvailable?: boolean
  hasRecentReport?: boolean
}>(), {
  loginLabel: '免登录',
  loginCacheStatus: '',
  loginDisabled: false,
  running: false,
  saving: false,
  dirty: false,
  reportAvailable: false,
  hasRecentReport: false,
})

const emit = defineEmits<{
  (e: 'back'): void
  (e: 'save'): void
  (e: 'execute'): void
  (e: 'stop'): void
  (e: 'view-steps'): void
  (e: 'config'): void
  (e: 'preview'): void
  (e: 'view-cache'): void
  (e: 'view-report'): void
  (e: 'edit-login'): void
  (e: 'rename', name: string): void
}>()

const STATUS_TEXT: Record<CaseStatusType, string> = {
  SUCCESS: '成功',
  FAILED: '失败',
  RUNNING: '执行中',
  PENDING: '未执行',
  UNKNOWN: '未知',
}

const statusText = computed(() => {
  if (props.running) return '执行中'
  return STATUS_TEXT[props.detail.status as CaseStatusType] || '未执行'
})

const statusClass = computed(() => {
  if (props.running) return 'running'
  const status = props.detail.status
  if (status === 'SUCCESS') return 'success'
  if (status === 'FAILED') return 'failed'
  return 'idle'
})

const formatDateTime = (value?: string) => value ? formatDate(value, 'YYYY-MM-DD HH:mm') : '-'

// ── 所属项目：用例接口只给 projectId，按项目列表查出名称（列表里没有时拉一次全量，避免分页导致漏掉） ──
const projectStore = useProjectStore()
const projectName = computed(() =>
  resolveProjectName(props.detail.projectId, projectStore.projects, projectStore.currentProject),
)
watch(
  () => props.detail.projectId,
  (id) => {
    if (id && !projectStore.projects.some((p) => p.id === id)) projectStore.fetchAllProjects().catch(() => {})
  },
  { immediate: true },
)

// ── 名称内联编辑 ──
const editingName = ref(false)
const nameDraft = ref('')
const nameInputRef = ref<{ focus: () => void }>()

const startEditName = () => {
  nameDraft.value = props.detail.name || ''
  editingName.value = true
  nextTick(() => nameInputRef.value?.focus())
}

const commitName = () => {
  editingName.value = false
  const next = nameDraft.value.trim()
  if (!next || next === (props.detail.name || '')) return
  emit('rename', next)
}

const cancelName = () => {
  editingName.value = false
  nameDraft.value = props.detail.name || ''
}

const copyId = async () => {
  if (!props.detail.id) return
  try {
    await navigator.clipboard.writeText(props.detail.id)
    ElMessage.success('用例 ID 已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选择')
  }
}
</script>

<style scoped lang="scss">
.meta-bar {
  position: sticky;
  top: 0;
  z-index: 20;
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 1px 26px 0;
  height: 66px;
  background: rgba(255, 255, 255, 0.88);
  backdrop-filter: saturate(180%) blur(14px);
  border-bottom: 1px solid var(--color-border-base);
}

.back-btn {
  flex: 0 0 auto;
  width: 30px;
  height: 30px;
  display: grid;
  place-items: center;
  border: 1px solid var(--color-border-base);
  border-radius: 7px;
  background: var(--color-bg-card);
  color: var(--color-text-regular);
  cursor: pointer;
  transition: all var(--duration-fast) var(--ease-standard);

  &:hover { border-color: var(--color-border-base); color: var(--color-text-primary); }
}

.who { flex: 1; min-width: 0; }

.name-row { display: flex; align-items: center; gap: 9px; }

.case-name {
  margin: 0;
  padding: 1px 6px;
  margin-left: -6px;
  font-size: 17.5px;
  font-weight: 600;
  letter-spacing: -0.35px;
  line-height: 1.35;
  border-radius: 5px;
  cursor: text;
  max-width: 40ch;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  transition: all var(--duration-fast) var(--ease-standard);

  &:hover { background: var(--color-bg-page); }
}

.name-input { width: 320px; }

.meta-row {
  display: flex;
  align-items: center;
  gap: 7px;
  margin-top: 1px;
  font-size: 11.5px;
  color: var(--color-text-secondary);
  white-space: nowrap;
  /* 左侧区域被右侧按钮挤压时在行内截断，而不是溢出到按钮下面 */
  overflow: hidden;

  .meta-lead {
    display: flex;
    align-items: center;
    gap: 7px;
    flex: 1 1 auto;
    min-width: 0;
    overflow: hidden;
  }

  .meta-shrink {
    flex: 0 1 auto;
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  b { font-weight: 500; color: var(--color-text-primary); }

  .sep {
    width: 1px;
    height: 9px;
    background: var(--color-bg-hover);
  }

  .mono {
    font-family: Consolas, 'Courier New', monospace;
    letter-spacing: -0.2px;
  }

  .id-text {
    max-width: 150px;
    overflow: hidden;
    text-overflow: ellipsis;
  }
}

.exec-state {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-weight: 500;
  color: var(--color-success-text);

  .dot { width: 6px; height: 6px; border-radius: 50%; background: currentColor; }

  &.running { color: var(--color-warning-text); .dot { animation: pulse 1.4s ease-in-out infinite; } }
  &.failed { color: var(--color-danger-text); }
  &.idle { color: var(--color-text-secondary); }
}

@keyframes pulse { 0%, 100% { opacity: 1; } 50% { opacity: 0.3; } }

.exec-time {
  font-family: Consolas, 'Courier New', monospace;
  font-size: 11px;
  color: var(--color-text-secondary);
}

.eye-btn,
.copy-btn {
  display: grid;
  place-items: center;
  width: 22px;
  height: 22px;
  border: 1px solid transparent;
  border-radius: 5px;
  background: transparent;
  color: var(--color-text-secondary);
  cursor: pointer;
  transition: all var(--duration-fast) var(--ease-standard);

  &:hover:not(:disabled) { color: var(--color-primary-text); background: var(--color-primary-soft); border-color: var(--color-primary-border); }
  &:disabled { cursor: not-allowed; opacity: 0.45; }
}

.copy-btn { font-size: 11px; }

.login-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  flex: none;
  height: 21px;
  padding: 0 7px;
  border: 1px solid var(--color-border-base);
  border-radius: 5px;
  background: var(--color-bg-card);
  font-size: 11px;
  color: var(--color-text-regular);
  cursor: pointer;
  transition: all var(--duration-fast) var(--ease-standard);

  &:hover { border-color: var(--color-primary-border); color: var(--color-primary-text); background: var(--color-primary-soft); }

  .dot {
    flex: none;
    width: 5px;
    height: 5px;
    border-radius: 50%;
    background: var(--color-bg-hover);
    &.cached { background: var(--color-success-text); }
  }

  /* 标识可能带"环境默认 ·"前缀；正常不收缩，完整内容也在 title 里 */
  .login-text {
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  /* 统一登录被禁用：整体降饱和，避免误以为仍会代登录 */
  &.disabled {
    color: var(--color-text-secondary);
    background: var(--color-bg-page);
    border-style: dashed;

    &:hover { border-color: var(--color-border-base); color: var(--color-text-regular); background: var(--color-bg-page); }
  }
}

.ops {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: 0 0 auto;
}

.save-btn { position: relative; }

.dirty {
  position: absolute;
  top: 6px;
  right: 6px;
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: var(--color-warning-text);
}

.progress {
  position: absolute;
  left: 0;
  right: 0;
  bottom: -1px;
  height: 2px;
  overflow: hidden;

  i {
    display: block;
    height: 100%;
    width: 40%;
    background: linear-gradient(90deg, var(--color-primary), var(--color-cyan));
    animation: slide 1.4s ease-in-out infinite;
  }
}

@keyframes slide {
  0% { transform: translateX(-100%); }
  100% { transform: translateX(280%); }
}

@media (max-width: 1180px) {
  .meta-row .mono,
  .meta-row .sep:last-of-type { display: none; }
}
</style>
