<template>
  <el-dialog
    :model-value="modelValue"
    width="720px"
    top="8vh"
    :close-on-click-modal="true"
    class="cache-dialog"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <template #header>
      <div class="cache-head">
        <span class="title">Midscene 缓存</span>
        <span class="meta">{{ fileName }} · {{ sizeText }}</span>
      </div>
    </template>

    <div v-if="loading" class="skeleton">
      <el-skeleton :rows="8" animated />
    </div>
    <template v-else>
      <div v-if="content && String(content).trim()" class="cache-group">
        <div class="cache-group-title">基础缓存</div>
        <pre class="cache-body">{{ content }}</pre>
      </div>
      <div v-if="!content?.trim() && !shards.length" class="cache-empty">暂无缓存文件</div>
      <!-- 含占位符的用例：缓存按环境分片（cacheKey = env_{环境ID} / base） -->
      <div v-for="shard in shards" :key="shard.cacheKey" class="cache-group">
        <div class="cache-group-title">
          分片缓存 · {{ shardLabel(shard.cacheKey) }}
          <code class="cache-key">{{ shard.cacheKey }}</code>
        </div>
        <pre class="cache-body">{{ shard.content }}</pre>
      </div>
    </template>

    <template #footer>
      <el-button @click="copyContent">复制内容</el-button>
      <el-button type="primary" @click="emit('update:modelValue', false)">关闭</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { ElMessage } from 'element-plus'
import type { CaseCacheShard } from '@/types'

/**
 * 用例 Midscene 缓存查看弹窗
 * 内容来自 GET /platform/cases/{id}/caches（基础缓存 + 按环境分片），此处只做展示与复制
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
}>(), {
  content: '',
  loading: false,
  caseName: '',
  shards: () => [],
  shardLabels: () => ({}),
})

const emit = defineEmits<{ (e: 'update:modelValue', value: boolean): void }>()

const fileName = computed(() => props.caseName ? `${props.caseName}.cache.yaml` : 'cache.yaml')
const shardLabel = (cacheKey: string) => props.shardLabels?.[cacheKey] || cacheKey

const sizeText = computed(() => {
  const bytes = new Blob([props.content || '']).size
  if (!bytes) return '0 KB'
  return bytes > 1024 * 1024
    ? `${(bytes / 1024 / 1024).toFixed(1)} MB`
    : `${(bytes / 1024).toFixed(1)} KB`
})

const copyContent = async () => {
  try {
    await navigator.clipboard.writeText(props.content || '')
    ElMessage.success('缓存内容已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选择')
  }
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
.cache-group { margin-bottom: 12px; }
.cache-group-title {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 6px;
  font-size: 12px;
  font-weight: 600;
  color: var(--color-text-regular);
  .cache-key { font-weight: 400; color: var(--color-text-secondary); }
}

.cache-body {
  margin: 0;
  padding: 14px 16px;
  max-height: 56vh;
  overflow: auto;
  background: var(--code-bg);
  color: var(--code-text);
  border-radius: 7px;
  font-family: Consolas, 'Courier New', monospace;
  font-size: 11.5px;
  line-height: 1.85;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
