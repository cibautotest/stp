<template>
  <div class="execution-terminal" :class="{ collapsed: isCollapsed }">
    <!-- 简化视图（默认缩小） -->
    <div v-if="isCollapsed" class="terminal-collapsed" @click="toggleCollapse">
      <div class="collapsed-content">
        <el-icon class="status-icon" :class="statusClass">
          <Loading v-if="isRunning" />
          <CircleCheck v-else-if="isSuccess" />
          <CircleClose v-else-if="isFailed" />
          <VideoPause v-else />
        </el-icon>
        <span class="status-text">{{ statusText }}</span>
        <el-button v-if="closable" class="close-btn" text size="small" title="关闭日志" @click.stop="emit('close')">
          <el-icon><Close /></el-icon>
        </el-button>
        <el-icon class="expand-icon"><ArrowDown /></el-icon>
      </div>
    </div>

    <!-- 完整视图 -->
    <div v-else class="terminal-full">
      <div class="terminal-header">
        <span class="terminal-title">
          <el-icon><Monitor /></el-icon>
          {{ title }}
        </span>
        <span class="terminal-count">{{ logs.length }} 行</span>
        <div class="terminal-actions">
          <el-button size="small" text @click="toggleCollapse">
            <el-icon><ArrowUp /></el-icon>
            收起
          </el-button>
          <el-button v-if="closable" size="small" text @click="emit('close')">
            <el-icon><Close /></el-icon>
            关闭
          </el-button>
        </div>
      </div>
      <div ref="logContainer" class="terminal-content">
        <div v-if="logs.length === 0" class="terminal-empty">
          等待执行...
        </div>
        <div v-else class="terminal-logs">
          <div
            v-for="(log, index) in logs"
            :key="index"
            class="log-line"
            :class="log.type"
            :title="log.detail || undefined"
          >
            <span class="log-time">{{ log.time }}</span>
            <span class="log-message">{{ log.message }}</span>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, watch, nextTick } from 'vue'
import {
  Monitor,
  Loading,
  CircleCheck,
  CircleClose,
  VideoPause,
  ArrowUp,
  ArrowDown,
  Close
} from '@element-plus/icons-vue'

const emit = defineEmits<{ (e: 'close'): void }>()

interface LogEntry {
  time: string
  message: string
  type: 'info' | 'success' | 'error' | 'warning'
  /** 文案被截断时的完整内容 */
  detail?: string
}

const props = withDefaults(
  defineProps<{
    logs?: LogEntry[]
    status?: 'idle' | 'running' | 'success' | 'failed'
    title?: string
    /** 显示关闭按钮；点击后由调用方决定是否隐藏（emit close） */
    closable?: boolean
  }>(),
  {
    logs: () => [],
    status: 'idle',
    title: '执行日志',
    closable: false
  }
)

/** 默认收起；执行开始时自动展开，之后由用户自己决定 */
const isCollapsed = ref(props.status === 'idle')
const logContainer = ref<HTMLElement>()

const toggleCollapse = () => {
  isCollapsed.value = !isCollapsed.value
}

watch(() => props.status, (status) => {
  if (status === 'running') isCollapsed.value = false
})

// 计算状态
const isRunning = computed(() => props.status === 'running')
const isSuccess = computed(() => props.status === 'success')
const isFailed = computed(() => props.status === 'failed')

// 状态文本
const statusText = computed(() => {
  if (isRunning.value) return '执行中...'
  if (isSuccess.value) return '执行成功'
  if (isFailed.value) return '执行失败'
  return '等待执行'
})

// 状态样式
const statusClass = computed(() => ({
  running: isRunning.value,
  success: isSuccess.value,
  failed: isFailed.value
}))

// 滚动到底部
const scrollToBottom = () => {
  if (logContainer.value) {
    logContainer.value.scrollTop = logContainer.value.scrollHeight
  }
}

// 有新日志时贴到底部
watch(() => props.logs.length, async () => {
  await nextTick()
  scrollToBottom()
}, { flush: 'post' })
</script>

<style lang="scss" scoped>
.execution-terminal {
  border: 1px solid var(--color-border-base);
  border-radius: 4px;
  background: var(--code-bg);
  overflow: hidden;
  // 两种视图高度固定（收起 38px / 展开约 240px），用 max-height 过渡让下方内容跟着平滑移动
  max-height: 260px;
  transition: max-height var(--duration-slow) var(--ease-standard), background-color var(--duration-base) var(--ease-standard);

  &.collapsed {
    max-height: 38px;
    background: var(--code-bg-elev);

    .terminal-collapsed {
      animation: fadeSlideIn var(--duration-base) var(--ease-enter);
    }
  }

  &:not(.collapsed) {
    .terminal-full {
      animation: fadeSlideIn var(--duration-base) var(--ease-enter);
    }
  }

  .terminal-collapsed {
    padding: 8px 12px;
    cursor: pointer;
    transition: background-color var(--duration-fast) var(--ease-standard);

    &:hover {
      background: var(--code-bg-hover);
    }

    .collapsed-content {
      display: flex;
      align-items: center;
      gap: 8px;
    }

    .status-icon {
      font-size: 16px;

      &.running {
        color: var(--el-color-primary);
        animation: spin 1s linear infinite;
      }

      &.success {
        color: var(--code-success);
      }

      &.failed {
        color: var(--code-danger);
      }
    }

    .status-text {
      color: var(--code-text);
      font-size: 13px;
      flex: 1;
    }

    .close-btn {
      color: var(--code-text-secondary);
      padding: 2px;

      &:hover {
        color: var(--code-text);
        background: var(--code-border-strong);
      }
    }

    .expand-icon {
      color: var(--code-text-secondary);
    }
  }

  .terminal-full {
    .terminal-header {
      display: flex;
      align-items: center;
      justify-content: space-between;
      padding: 8px 12px;
      background: var(--code-bg-hover);
      border-bottom: 1px solid var(--code-border-strong);

      .terminal-title {
        display: flex;
        align-items: center;
        gap: 6px;
        color: var(--code-text);
        font-size: 13px;
        font-weight: 500;
      }

      .terminal-count {
        margin-left: auto;
        color: var(--code-text-secondary);
        font-size: 12px;
      }

      .terminal-actions {
        :deep(.el-button) {
          color: var(--code-text-secondary);

          &:hover {
            color: var(--code-text);
          }
        }
      }
    }

    .terminal-content {
      height: 200px;
      overflow-y: auto;
      padding: 12px;

      &::-webkit-scrollbar {
        width: 6px;
      }

      &::-webkit-scrollbar-track {
        background: var(--code-bg);
      }

      &::-webkit-scrollbar-thumb {
        background: var(--code-border-strong);
        border-radius: 3px;
      }
    }

    .terminal-empty {
      color: var(--code-text-secondary);
      text-align: center;
      padding-top: 60px;
    }

    .terminal-logs {
      font-family: 'Monaco', 'Menlo', monospace;
      font-size: 12px;
    }

    .log-line {
      display: flex;
      gap: 12px;
      padding: 2px 0;
      line-height: 1.5;

      &.info .log-message {
        color: var(--code-text);
      }

      &.success .log-message {
        color: var(--code-success);
      }

      &.error .log-message {
        color: var(--code-danger);
      }

      &.warning .log-message {
        color: var(--code-warning);
      }

      .log-time {
        color: var(--code-text-secondary);
        flex-shrink: 0;
      }

      .log-message {
        word-break: break-all;
      }
    }
  }
}

@keyframes spin {
  from { transform: rotate(0deg); }
  to { transform: rotate(360deg); }
}

@keyframes fadeSlideIn {
  from { opacity: 0; transform: translateY(-8px); }
  to { opacity: 1; transform: translateY(0); }
}
</style>
