<template>
  <aside class="case-sidebar" :class="{ 'is-collapsed': collapsed }">
    <div class="side-head" :class="{ 'is-collapsed': collapsed }">
      <button
        type="button"
        class="icon-btn back-btn"
        title="返回用例列表"
        aria-label="返回用例列表"
        @click="emit('back')"
      >
        <el-icon><ArrowLeft /></el-icon>
      </button>
      <span v-if="!collapsed" class="side-title">用例信息</span>
      <button
        type="button"
        class="icon-btn toggle-btn"
        :title="collapsed ? '展开用例信息' : '收起用例信息'"
        :aria-label="collapsed ? '展开用例信息' : '收起用例信息'"
        @click="emit('toggle')"
      >
        <el-icon><component :is="collapsed ? Expand : Fold" /></el-icon>
      </button>
    </div>

    <div v-if="!collapsed" class="side-body">
      <div class="info-item info-name-item">
        <span class="info-label">用例名称</span>
        <div class="info-name" :title="caseName">{{ caseName }}</div>
      </div>
      <div class="info-item">
        <span class="info-label">目录</span>
        <span class="info-value" :title="directoryName || ''">{{ directoryName || '-' }}</span>
      </div>
      <div class="info-item">
        <span class="info-label">创建时间</span>
        <span class="info-value mono">{{ formatDateTime(detail.createdAt) }}</span>
      </div>
      <div class="info-item">
        <span class="info-label">更新时间</span>
        <span class="info-value mono">{{ formatDateTime(detail.updatedAt) }}</span>
      </div>
      <div class="info-item">
        <span class="info-label">最近执行时间</span>
        <span class="info-value mono">{{ formatDateTime(detail.executedAt) }}</span>
      </div>
      <div class="info-item status-item">
        <span class="info-label">状态</span>
        <span class="exec-state" :class="statusClass">
          <i class="dot" />
          {{ statusText }}
        </span>
        <el-tooltip :content="reportAvailable ? '查看最近执行报告' : '暂无执行报告'" placement="top" :show-after="300">
          <button
            type="button"
            class="icon-btn eye-btn"
            :disabled="!reportAvailable"
            title="查看最近执行报告"
            aria-label="查看最近执行报告"
            @click="emit('view-report')"
          >
            <el-icon><View /></el-icon>
          </button>
        </el-tooltip>
      </div>
    </div>

    <span v-else class="rail-text" aria-hidden="true">用例信息</span>
  </aside>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { ArrowLeft, Expand, Fold, View } from '@element-plus/icons-vue'
import type { CaseStatusType, TestCase } from '@/types'
import { formatDate } from '@/utils'

/**
 * 用例详情左侧基础信息侧栏（占满详情页高度，可收起/展开，默认展开）：
 * 展示用例名称、目录、创建时间、更新时间、最近执行时间与状态（状态后眼睛图标查看报告）。
 */
const props = withDefaults(defineProps<{
  detail: TestCase
  directoryName?: string
  running?: boolean
  reportAvailable?: boolean
  collapsed?: boolean
}>(), {
  directoryName: '',
  running: false,
  reportAvailable: false,
  collapsed: false,
})

const emit = defineEmits<{
  (e: 'back'): void
  (e: 'toggle'): void
  (e: 'view-report'): void
}>()

const STATUS_TEXT: Record<CaseStatusType, string> = {
  SUCCESS: '成功',
  FAILED: '失败',
  RUNNING: '执行中',
  PENDING: '未执行',
  UNKNOWN: '未知',
}

const caseName = computed(() => props.detail.name || '未命名用例')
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
const formatDateTime = (value?: string | null) => (value ? formatDate(value, 'YYYY-MM-DD HH:mm:ss') : '-')
</script>

<style scoped lang="scss">
.case-sidebar {
  flex: 0 0 auto;
  width: 280px;
  height: 100%;
  min-height: 0;
  display: flex;
  flex-direction: column;
  background: var(--color-bg-card);
  border-right: 1px solid var(--color-border-base);
  overflow: hidden;
  transition: width var(--duration-base) var(--ease-standard);

  &.is-collapsed { width: 46px; }
}

.side-head {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 8px;
  height: 46px;
  padding: 0 10px 0 12px;
  border-bottom: 1px solid var(--color-border-lighter);

  &.is-collapsed {
    height: auto;
    flex-direction: column;
    gap: 8px;
    padding: 10px 0;
    border-bottom: none;
  }
}

.side-title {
  flex: 1;
  min-width: 0;
  font-size: 13px;
  font-weight: 600;
  color: var(--color-text-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.icon-btn {
  flex: 0 0 auto;
  display: grid;
  place-items: center;
  width: 28px;
  height: 28px;
  border: 1px solid var(--color-border-base);
  border-radius: 7px;
  background: var(--color-bg-card);
  color: var(--color-text-secondary);
  cursor: pointer;
  transition: all var(--duration-fast) var(--ease-standard);

  &:hover:not(:disabled) {
    border-color: var(--color-primary-border);
    color: var(--color-primary-text);
    background: var(--color-primary-soft);
  }

  &:disabled {
    opacity: 0.45;
    cursor: not-allowed;
  }
}

.side-body {
  flex: 1;
  min-height: 0;
  overflow: auto;
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 14px 14px 16px;
}

.info-item {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  font-size: 12px;
  line-height: 1.5;
}

.info-label {
  flex: 0 0 68px;
  color: var(--color-text-secondary);
  white-space: nowrap;
}

.info-value {
  flex: 1;
  min-width: 0;
  color: var(--color-text-regular);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.info-name-item {
  flex-direction: column;
  gap: 4px;

  .info-label { flex: none; }
}

.info-name {
  width: 100%;
  color: var(--color-text-primary);
  font-size: 13px;
  font-weight: 600;
  line-height: 1.5;
  word-break: break-word;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.mono {
  font-family: Consolas, 'Courier New', monospace;
  font-size: 11.5px;
}

.status-item { align-items: center; }

.exec-state {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-weight: 500;
  color: var(--color-success-text);

  .dot {
    width: 6px;
    height: 6px;
    border-radius: 50%;
    background: currentColor;
  }

  &.running {
    color: var(--color-warning-text);
    .dot { animation: sidebar-pulse 1.4s ease-in-out infinite; }
  }
  &.failed { color: var(--color-danger-text); }
  &.idle { color: var(--color-text-secondary); }
}

@keyframes sidebar-pulse {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.3; }
}

.eye-btn {
  width: 22px;
  height: 22px;
  margin-left: 2px;
  border-radius: 5px;
  border-color: transparent;
  background: transparent;

  &:hover:not(:disabled) {
    border-color: var(--color-primary-border);
    color: var(--color-primary-text);
    background: var(--color-primary-soft);
  }
}

.rail-text {
  margin: 10px auto 0;
  writing-mode: vertical-rl;
  font-size: 11.5px;
  letter-spacing: 3px;
  color: var(--color-text-secondary);
  user-select: none;
}

@media (max-width: 760px) {
  .case-sidebar {
    width: 100%;
    height: auto;
    border-right: none;
    border-bottom: 1px solid var(--color-border-base);

    &.is-collapsed { width: 100%; }
  }

  .side-head.is-collapsed {
    flex-direction: row;
    padding: 8px 12px;
  }

  .side-body {
    overflow: visible;
  }

  .rail-text { display: none; }
}
</style>
