<template>
  <el-dialog
    :model-value="modelValue"
    width="760px"
    top="7vh"
    :close-on-click-modal="true"
    class="cache-dialog"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <template #header>
      <div class="cache-head">
        <span class="title">Midscene 缓存</span>
        <span class="meta">{{ caseName || '未命名用例' }} · {{ tabs.length }} 份缓存</span>
      </div>
    </template>

    <div v-if="loading" class="skeleton">
      <el-skeleton :rows="8" animated />
    </div>
    <template v-else>
      <div v-if="tabs.length" class="cache-tabs-wrap">
        <el-tabs v-model="activeKey" class="cache-tabs">
          <el-tab-pane v-for="tab in tabs" :key="tab.key" :name="tab.key">
            <template #label>
              <span class="cache-tab-label">
                <span class="tab-label-text" :title="tab.label">{{ tab.label }}</span>
                <span class="tab-size">{{ formatCacheSize(tab.bytes) }}</span>
              </span>
            </template>
          </el-tab-pane>
        </el-tabs>

        <div v-if="activeTab" class="cache-panel">
          <div class="cache-panel-head">
            <code class="panel-key">{{ activeTab.sublabel || activeTab.label }}</code>
            <span class="panel-size">{{ formatCacheSize(activeTab.bytes) }}</span>
            <div class="grow" />
            <el-button
              size="small"
              plain
              :disabled="!activeTab.content.trim()"
              @click="copyActive"
            >复制内容</el-button>
            <el-button
              size="small"
              type="danger"
              plain
              :loading="deletingKey === activeTab.key"
              :disabled="deletingAll"
              @click="deleteActiveTab"
            >删除该缓存</el-button>
          </div>
          <CacheContentView :key="activeTab.key" :content="activeTab.content" />
        </div>
      </div>
      <div v-else class="cache-empty">暂无缓存文件</div>
    </template>

    <template #footer>
      <div class="cache-footer">
        <el-button
          type="danger"
          plain
          :loading="deletingAll"
          :disabled="!tabs.length || !!deletingKey"
          @click="emit('delete-all')"
        >删除全部缓存</el-button>
        <div class="grow" />
        <el-button @click="emit('update:modelValue', false)">关闭</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { CaseCacheShard } from '@/types'
import { buildCacheTabs, formatCacheSize, type CacheTab, type DeleteCacheTabPayload } from '@/utils/cacheView'
import CacheContentView from './CacheContentView.vue'

/**
 * 用例 Midscene 缓存查看弹窗
 * - 页签：基础缓存（单一缓存）+ 各环境分片缓存（按环境名展示）
 * - 内容：按 caches[] 节点可收缩展开
 * - 删除：删除当前页签对应缓存 / 删除全部缓存（确认与接口调用由父组件处理）
 */
const props = withDefaults(defineProps<{
  modelValue: boolean
  content?: string
  loading?: boolean
  caseName?: string
  /** 分片缓存（含占位符的用例按环境保存） */
  shards?: CaseCacheShard[]
  /** cacheKey → 环境名称（查不到时回退显示 cacheKey） */
  shardLabels?: Record<string, string>
  /** 当前用例所选环境：打开时优先定位到对应环境页签 */
  environmentId?: string | null
  /** 正在删除的页签 key（按钮 loading 态） */
  deletingKey?: string | null
  deletingAll?: boolean
}>(), {
  content: '',
  loading: false,
  caseName: '',
  shards: () => [],
  shardLabels: () => ({}),
  environmentId: null,
  deletingKey: null,
  deletingAll: false,
})

const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'delete-tab', payload: DeleteCacheTabPayload): void
  (e: 'delete-all'): void
}>()

const tabs = computed<CacheTab[]>(() => buildCacheTabs(props.content, props.shards, props.shardLabels))
const activeKey = ref('')

const pickActiveKey = (preferEnv = false) => {
  const list = tabs.value
  if (!list.length) { activeKey.value = ''; return }
  if (!preferEnv && list.some(t => t.key === activeKey.value)) return
  if (props.environmentId) {
    const envKey = `env_${props.environmentId}`
    if (list.some(t => t.key === envKey)) { activeKey.value = envKey; return }
  }
  if (!preferEnv && list.some(t => t.key === activeKey.value)) return
  activeKey.value = list[0].key
}

// 打开弹窗时优先定位当前环境中；页签集合变化（删除单个 / 重新加载）时保持选中或回退首个
watch(() => props.modelValue, (visible) => {
  if (visible) pickActiveKey(true)
})
watch(tabs, () => {
  if (props.modelValue) pickActiveKey(false)
})

const activeTab = computed(() => tabs.value.find(t => t.key === activeKey.value) || null)

const copyActive = async () => {
  try {
    await navigator.clipboard.writeText(activeTab.value?.content || '')
    ElMessage.success('缓存内容已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选择')
  }
}

const deleteActiveTab = () => {
  const tab = activeTab.value
  if (!tab) return
  emit('delete-tab', {
    kind: tab.kind,
    cacheKey: tab.cacheKey,
    key: tab.key,
    label: tab.label,
  })
}
</script>

<style scoped lang="scss">
.cache-head {
  display: flex;
  align-items: baseline;
  gap: 10px;

  .title { font-size: 14.5px; font-weight: 600; color: var(--color-text-primary); }

  .meta {
    font-family: Consolas, 'Courier New', monospace;
    font-size: 11px;
    color: var(--color-text-secondary);
  }
}

.skeleton { padding: 6px 0; }
.cache-empty { padding: 24px 0; text-align: center; color: var(--color-text-secondary); font-size: 13px; }

.cache-tabs-wrap {
  min-height: 0;
}

.cache-tabs {
  :deep(.el-tabs__header) { margin-bottom: 10px; }
  :deep(.el-tabs__nav-wrap::after) { height: 1px; background: var(--color-border-lighter); }
  :deep(.el-tabs__item) { height: 36px; padding: 0 12px; font-size: 12.5px; }
}

.cache-tab-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  max-width: 190px;

  .tab-label-text {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .tab-size {
    flex: 0 0 auto;
    padding: 0 5px;
    border-radius: 4px;
    background: var(--color-bg-hover);
    font-family: Consolas, 'Courier New', monospace;
    font-size: 10px;
    line-height: 16px;
    color: var(--color-text-secondary);
  }
}

.cache-panel-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;

  .panel-key {
    font-family: Consolas, 'Courier New', monospace;
    font-size: 11px;
    color: var(--color-text-secondary);
  }

  .panel-size {
    font-family: Consolas, 'Courier New', monospace;
    font-size: 11px;
    color: var(--color-text-secondary);
  }
}

.cache-footer {
  display: flex;
  align-items: center;
  width: 100%;
}

.grow { flex: 1; }
</style>
