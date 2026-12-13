<template>
  <el-dialog
    :model-value="modelValue"
    title="变量引用"
    width="640px"
    append-to-body
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
  >
    <div class="vu-head">
      <code class="vu-path">{{ '${' + path + '}' }}</code>
      <span class="vu-count">{{ cases.length }} 个用例引用</span>
    </div>

    <div v-if="cases.length" class="vu-list">
      <div v-for="item in cases" :key="item.caseId" class="vu-item" @click="openCase(item)">
        <span class="vu-name" :title="item.caseName">{{ item.caseName || item.caseId }}</span>
        <el-tag size="small" effect="plain" disable-transitions>{{ item.executionMode || 'NLP' }}</el-tag>
        <span class="vu-open">查看用例</span>
      </div>
    </div>
    <div v-else class="vu-empty">暂无用例引用该变量（引用只与叶子路径有关，与使用哪套环境无关）</div>

    <template #footer>
      <span class="vu-tip">多个环境中的同名路径共享同一份引用统计</span>
      <el-button @click="emit('update:modelValue', false)">关闭</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import type { VariableUsageCase } from '@/api/cases'

/**
 * 变量引用明细：列出引用了某个变量路径的用例（精确按叶子路径匹配，与环境无关）。
 * 点击条目在新标签打开用例详情。
 */
const props = withDefaults(defineProps<{
  modelValue: boolean
  /** 变量路径（不带 ${} ） */
  path: string
  cases?: VariableUsageCase[]
}>(), {
  path: '',
  cases: () => [],
})

const emit = defineEmits<{ (e: 'update:modelValue', v: boolean): void }>()

const router = useRouter()
const cases = computed(() => props.cases ?? [])

const openCase = (item: VariableUsageCase) => {
  const href = router.resolve({ path: `/detail/${item.caseId}` }).href
  window.open(href, '_blank')
}
</script>

<style scoped lang="scss">
.vu-head {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}
.vu-path {
  background: var(--color-bg-page);
  padding: 2px 8px;
  border-radius: 4px;
  color: var(--color-text-primary);
  word-break: break-all;
}
.vu-count { font-size: 12px; color: var(--color-text-secondary); }
.vu-list {
  max-height: 420px;
  overflow: auto;
  border: 1px solid var(--color-border-lighter);
  border-radius: 6px;
}
.vu-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 12px;
  border-bottom: 1px solid var(--color-border-extra-light);
  cursor: pointer;
  transition: background-color var(--duration-fast) var(--ease-standard);
  &:last-child { border-bottom: none; }
  &:hover { background: var(--el-color-primary-light-9); }
}
.vu-name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 13px;
  color: var(--color-text-primary);
}
.vu-open { font-size: 12px; color: var(--el-color-primary); }
.vu-empty { padding: 32px; text-align: center; color: var(--color-text-secondary); font-size: 12px; }
.vu-tip { margin-right: auto; font-size: 12px; color: var(--color-text-placeholder); }
</style>
