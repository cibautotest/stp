<template>
  <div class="placeholder-popover">
    <div v-if="names.length > 1" class="pp-header">字段内占位符</div>
    <div v-for="item in items" :key="item.name" class="pp-item" :class="`is-${item.status}`">
      <div class="pp-name">
        <code>{{ '${' + item.name + '}' }}</code>
        <span class="pp-tag" :class="`is-${item.status}`">{{ statusLabel(item.status) }}</span>
      </div>
      <div v-if="item.status === 'ok'" class="pp-result">
        将替换为 <b>{{ item.value }}</b>
        <span v-if="item.source === 'env'" class="pp-source">（环境变量<template v-if="environmentName"> {{ environmentName }}</template>）</span>
        <span v-else-if="item.source === 'case'" class="pp-source">（用例变量）</span>
        <span v-else class="pp-source">（执行时传入）</span>
      </div>
      <div v-else class="pp-result is-warn">
        ⚠ {{ item.reason }}
        <el-button v-if="item.suggestion && canRewrite" link type="primary" size="small" @click="emit('rewrite', item.name, item.suggestion)">改写为 ${{ '${' + item.suggestion + '}' }}</el-button>
      </div>
      <!-- 解析链：执行时传入 → 环境变量 → 用例变量 → 结果 -->
      <div class="pp-chain">
        <span class="pp-level" :class="{ hit: item.source === 'override' }">执行时传入：{{ item.levels.override ?? '（未指定）' }}</span>
        <span class="pp-arrow">→</span>
        <span class="pp-level" :class="{ hit: item.source === 'env' }">环境变量<template v-if="environmentName"> {{ environmentName }}</template>：{{ item.levels.env ?? '（未配置）' }}</span>
        <span class="pp-arrow">→</span>
        <span class="pp-level" :class="{ hit: item.source === 'case' }">用例变量：{{ item.levels.case ?? '（未配置）' }}</span>
        <template v-if="item.value !== undefined">
          <span class="pp-arrow">→</span>
          <span class="pp-level is-final">结果：{{ item.value }}</span>
        </template>
      </div>
    </div>
    <div v-if="!items.length" class="pp-empty">该用例未设置环境，占位符执行时将原样输出</div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { PlaceholderResolution, PlaceholderSource } from '@/types'
import { classifyPlaceholders, placeholderReasonOf, rewriteSuggestionOf, type PlaceholderStatus } from '@/utils/placeholder'

/**
 * 占位符解析链卡片：按 执行时传入 → 环境变量 → 用例变量 展示各级取值与最终结果。
 * names 传多个时渲染列表（供单行输入框使用），单个时即点击弹出的详情卡片。
 * 不带前缀的引用在环境里没有、用例变量里有同路径时，给出"改写为 ${case.路径}"的入口（rewrite 事件由宿主落盘）。
 */
const props = withDefaults(defineProps<{
  /** 要展示的占位符路径（不含 ${}） */
  names: string[]
  /** 来源分析结果 */
  resolution?: PlaceholderResolution | null
  /** 环境名称（用于标注来源） */
  environmentName?: string | null
  /** 宿主能否改写文本；false 时只显示建议写法，不显示按钮 */
  canRewrite?: boolean
}>(), {
  resolution: null,
  environmentName: null,
  canRewrite: true,
})

const emit = defineEmits<{
  /** 把文本里的 `${name}` 改写为 `${target}` */
  (e: 'rewrite', name: string, target: string): void
}>()

const statusLabel = (s: PlaceholderStatus) =>
  s === 'ok' ? '有取值' : s === 'invalid' ? '不可用' : '取不到值'

const items = computed(() => {
  const res = props.resolution
  return props.names.map((name) => {
    const row = classifyPlaceholders([name], res)[0]
    const level = res?.levels?.[name] || {}
    return {
      name,
      status: row.status,
      source: row.status === 'ok' ? ((res?.sources?.[name] || 'env') as PlaceholderSource) : null,
      value: row.value,
      reason: row.reason ?? placeholderReasonOf(name, res),
      suggestion: rewriteSuggestionOf(name, res),
      levels: { override: level.override ?? undefined, env: level.env ?? undefined, case: level.case ?? undefined },
    }
  })
})
</script>

<style scoped lang="scss">
.placeholder-popover {
  min-width: 280px;
  max-width: 460px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--color-text-primary);
}
.pp-header {
  font-weight: 600;
  margin-bottom: 4px;
  color: var(--color-text-regular);
}
.pp-item + .pp-item {
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px dashed var(--color-border-lighter);
}
.pp-name {
  display: flex;
  align-items: center;
  gap: 8px;
  word-break: break-all;
}
.pp-name code {
  font-family: Consolas, 'Courier New', monospace;
  background: var(--color-bg-page);
  padding: 1px 6px;
  border-radius: 3px;
}
.pp-tag {
  flex: 0 0 auto;
  font-size: 11px;
  padding: 0 6px;
  border-radius: 10px;
  &.is-ok { background: var(--el-color-primary-light-9); color: var(--el-color-primary); }
  &.is-unresolved { background: var(--color-warning-soft); color: var(--color-warning); }
  &.is-invalid { background: var(--color-danger-soft); color: var(--color-danger); }
}
.pp-result {
  margin-top: 2px;
  word-break: break-all;
  b { color: var(--el-color-primary); }
  &.is-warn { color: var(--color-warning); }
}
.pp-source { color: var(--color-text-secondary); }
.pp-chain {
  margin-top: 4px;
  padding: 4px 8px;
  background: var(--color-bg-page);
  border-radius: 4px;
  color: var(--color-text-secondary);
  word-break: break-all;
}
.pp-level.hit { color: var(--el-color-primary); font-weight: 600; }
.pp-level.is-final { color: var(--color-success); font-weight: 600; }
.pp-arrow { margin: 0 4px; }
.pp-empty { color: var(--color-text-secondary); }
</style>
