<template>
  <div v-if="hasPlaceholder" class="rp">
    <div class="rp-head">
      <span class="rp-title">{{ title }}</span>
      <span class="rp-env">{{ environmentLabel }}</span>
      <span class="rp-legend">
        <i class="rp-dot hit" />参数值
        <i class="rp-dot miss" />未解析
        <span class="rp-tip">高亮内容为参数替换而来，悬浮查看来源</span>
      </span>
    </div>
    <div class="rp-body">
      <template v-for="(seg, i) in segments" :key="i">
        <el-tooltip v-if="seg.kind === 'replaced'" :content="replacedTip(seg)" placement="top" :show-after="120">
          <mark class="rp-hit" :class="{ empty: !seg.text }">{{ seg.text || '（空值）' }}</mark>
        </el-tooltip>
        <el-tooltip
          v-else-if="seg.kind === 'unresolved'"
          content="未解析：所选环境中没有该路径或取不到值，执行时原样输出"
          placement="top"
          :show-after="120"
        >
          <span class="rp-miss">{{ seg.text }}</span>
        </el-tooltip>
        <template v-else>{{ seg.text }}</template>
      </template>
      <span v-if="!segments.length" class="rp-muted">（空）</span>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { placeholderNames, resolvePreview, type PreviewSegment } from '@/utils/placeholder'
import type { PlaceholderResolution, PlaceholderSource } from '@/types'

/**
 * 参数替换预览：把文本中的 ${name} 按当前环境的解析结果渲染出来，
 * 被替换的值高亮、悬浮显示由哪个参数与来源替换而来；无取值的占位符以"未解析"样式原样显示。
 * 文本不含占位符时整体不渲染。
 */
const props = withDefaults(defineProps<{
  text?: string | null
  resolution?: PlaceholderResolution | null
  title?: string
}>(), {
  text: '',
  resolution: null,
  title: '替换预览',
})

const SOURCE_LABEL: Record<PlaceholderSource, string> = {
  override: '执行时传入',
  env: '环境变量',
  case: '用例变量',
}

const hasPlaceholder = computed(() => placeholderNames(props.text).length > 0)
const segments = computed(() => (hasPlaceholder.value ? resolvePreview(props.text, props.resolution) : []))

const environmentLabel = computed(() => {
  const name = props.resolution?.environmentName
  return name ? `环境：${name}` : '未选择环境（占位符执行时原样输出）'
})

const replacedTip = (seg: PreviewSegment) => {
  if (seg.kind !== 'replaced') return ''
  return `由参数 \${${seg.name}} 替换 · 来源：${SOURCE_LABEL[seg.source]} · 值：${seg.text || '（空）'}`
}
</script>

<style scoped lang="scss">
.rp {
  border: 1px solid var(--color-border-base);
  border-radius: 8px;
  background: var(--color-bg-card);
  overflow: hidden;
}

.rp-head {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 5px 10px;
  border-bottom: 1px dashed var(--color-border-lighter);
  font-size: 11px;
  color: var(--color-text-secondary);

  .rp-title { font-weight: 600; color: var(--color-text-regular); letter-spacing: 0.3px; }
  .rp-env { color: var(--color-primary-text); }
  .rp-legend { margin-left: auto; display: inline-flex; align-items: center; gap: 5px; }
  .rp-tip { color: var(--color-text-placeholder); }
}

.rp-dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: 2px;
  &.hit { background: var(--color-warning-soft-hover); border: 1px solid var(--color-warning); }
  &.miss { background: var(--color-bg-card); border: 1px dashed var(--color-text-secondary); margin-left: 8px; }
}

.rp-body {
  padding: 8px 10px;
  font-size: 13px;
  line-height: 1.9;
  color: var(--color-text-primary);
  white-space: pre-wrap;
  word-break: break-word;
  max-height: 180px;
  overflow: auto;
}

.rp-hit {
  background: var(--color-warning-soft-hover);
  color: var(--color-warning-text);
  border-bottom: 2px solid var(--color-warning);
  border-radius: 3px;
  padding: 0 2px;
  cursor: help;

  &.empty { color: var(--color-warning-text); font-style: italic; }
}

.rp-miss {
  color: var(--color-warning-text);
  background: var(--color-orange-soft);
  border: 1px dashed var(--color-warning-border);
  border-radius: 3px;
  padding: 0 3px;
  cursor: help;
}

.rp-muted { color: var(--color-text-secondary); }
</style>
