<template>
  <el-dialog
    :model-value="modelValue"
    title="AI 优化"
    width="720px"
    append-to-body
    :close-on-click-modal="false"
    class="optimize-dialog"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <p class="optimize-hint">步骤优化 + 参数识别。优化后的步骤可以直接修改，应用后写回测试描述。</p>
    <div class="optimize-meta">
      <span class="meta-label">环境</span>
      <span>{{ environmentName || '未选择环境' }}</span>
      <span v-if="!environmentId" class="meta-tip">（只优化步骤，不做参数化）</span>
    </div>

    <div v-if="optimizing" class="optimizing">
      <el-icon class="is-loading"><Loading /></el-icon>
      <span>AI 正在优化步骤并识别参数，已等待 {{ elapsed }} 秒</span>
      <span class="optimize-tip">通常需要 1~2 分钟，可以关闭弹窗，结果不会应用</span>
    </div>

    <template v-else-if="meta">
      <div class="result-head">
        <span class="result-title">优化后的步骤</span>
        <span class="result-summary">{{ meta.summary || `${steps.length} 步` }}</span>
      </div>
      <StepBubbles v-model="steps" :picker="pick.picker" />
      <OptimizeNotes ref="notesRef" :result="meta" :steps="steps" :guessed="pick.guessedNames.value" @add-parameter="addParameter" />
    </template>

    <el-empty v-else :image-size="60" description="本次没有拿到优化结果">
      <el-button type="primary" @click="run">重试</el-button>
    </el-empty>

    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :disabled="optimizing || !meta || !stepsToNlp(steps).trim()" @click="apply">应用到测试描述</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref, watch, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import { Loading } from '@element-plus/icons-vue'
import StepBubbles from './StepBubbles.vue'
import OptimizeNotes from './OptimizeNotes.vue'
import { optimizeNlp, reportOptimizeAdoption, type NlpOptimizeNewParameter, type NlpOptimizeResult } from '@/api/nlp'
import { addEnvironmentVariable } from '@/api'
import { replaceLiteralWithPlaceholder } from '@/utils/placeholder'
import { useProjectStore } from '@/stores'
import { resultToSteps, stepsToNlp, type BubbleStep } from '@/utils/stepBubbles'
import { useParameterCandidates } from '@/composables/useParameterCandidates'

/**
 * AI 优化弹窗：打开即调用统一 NLP 优化服务（full 模式），结果以可编辑的步骤气泡展示，
 * 用户点"应用到测试描述"后把气泡合成的一步一行文本交还给调用方。未应用则不改变任何内容。
 */
const props = defineProps<{
  modelValue: boolean
  /** 待优化的描述（打开时取调用方当前的草稿） */
  nlp: string
  projectId?: string | null
  environmentId?: string | null
  environmentName?: string | null
  /** 入口，仅用于统计采纳率 */
  source?: 'create' | 'detail'
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  /** steps / optimizeId 一并交还：调用方可直接用气泡展示，并在落库后上报"已应用" */
  (e: 'apply', payload: { nlp: string; steps: BubbleStep[]; optimizeId: string | null; candidates?: NlpOptimizeResult['candidates'] }): void
}>()

const optimizing = ref(false)
const elapsed = ref(0)
const meta = ref<Pick<NlpOptimizeResult, 'appliedParameters' | 'guessedParameters' | 'suggestions' | 'warnings' | 'summary' | 'newParameters'> | null>(null)
const steps = ref<BubbleStep[]>([])
const notesRef = ref<InstanceType<typeof OptimizeNotes> | null>(null)

/**
 * AI 建议的新变量：写入用例所选的执行环境，并把步骤里的该取值改成 ${变量名}（与创建页一致）。
 * 变量写入后立即生效；步骤改动随"应用到测试描述"一起交还调用方。
 */
const addParameter = async (item: NlpOptimizeNewParameter) => {
  if (!props.environmentId) {
    ElMessage.warning('该用例未选择执行环境，请先在用例详情里选择执行环境')
    notesRef.value?.resetParameterAdding(item.text)
    return
  }
  try {
    await addEnvironmentVariable(props.environmentId, item.name, item.text)
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || e?.message || '加入执行环境失败')
    notesRef.value?.resetParameterAdding(item.text)
    return
  }
  if (props.projectId) {
    try { await useProjectStore().fetchEnvironments(props.projectId) } catch { /* 环境列表刷新失败不影响已写入的变量 */ }
  }
  let replaced = 0
  steps.value = steps.value.map((s) => {
    const next = replaceLiteralWithPlaceholder(s.instruction, item.text, item.name)
    if (next === s.instruction) return s
    replaced++
    return { ...s, instruction: next }
  })
  notesRef.value?.markParameterAdded(item.text)
  ElMessage.success(replaced
    ? `已把「${item.name}」加入执行环境，并把 ${replaced} 个步骤里的取值改为 \${${item.name}}`
    : `已把「${item.name}」加入执行环境；步骤里没有找到可替换的取值`)
}
/** 本次优化的记录 id：弹窗关闭时还没应用 → 上报"放弃" */
let pendingOptimizeId: string | null = null
let applied = false
let lastCandidates: NlpOptimizeResult['candidates'] = undefined
/** 推测参数的候选：最可能的结果已直接替换，用户可点击换成其它候选或自定义 */
const pick = useParameterCandidates(steps)
let timer: number | null = null
/** 每次打开 +1；弹窗关闭后返回的结果因序号对不上而被丢弃 */
let seq = 0

const stopTimer = () => {
  if (timer !== null) { window.clearInterval(timer); timer = null }
}

const reset = () => {
  stopTimer()
  seq += 1
  optimizing.value = false
  elapsed.value = 0
  meta.value = null
  steps.value = []
  pick.reset(null)
  pendingOptimizeId = null
  applied = false
}

/** 弹窗关闭时这次优化还没被应用：上报"放弃"（应用由调用方在落库后上报，因为它知道用例 id 和最终文本） */
const reportDiscardIfPending = () => {
  if (pendingOptimizeId && !applied) void reportOptimizeAdoption(pendingOptimizeId, { action: 'discard' })
}

const run = async () => {
  const nlp = props.nlp.trim()
  if (!nlp) { ElMessage.warning('请先填写测试描述'); return }
  // 重试会覆盖上一次的结果，上一次就算放弃
  reportDiscardIfPending()
  const mine = ++seq
  optimizing.value = true
  elapsed.value = 0
  stopTimer()
  timer = window.setInterval(() => { elapsed.value += 1 }, 1000)
  try {
    const result = await optimizeNlp({ nlp, projectId: props.projectId || null, environmentId: props.environmentId || null, mode: 'full', source: props.source || 'detail' })
    if (mine !== seq) {
      // 弹窗已经关了才返回的结果不会被应用：按放弃上报
      void reportOptimizeAdoption(result.optimizeId, { action: 'discard' })
      return
    }
    steps.value = resultToSteps(result)
    pick.reset(result.candidates)
    pendingOptimizeId = result.optimizeId ?? null
    applied = false
    lastCandidates = result.candidates
    meta.value = {
      appliedParameters: result.appliedParameters || [],
      guessedParameters: result.guessedParameters || [],
      suggestions: result.suggestions || [],
      warnings: result.warnings || [],
      newParameters: result.newParameters || [],
      summary: result.summary || '',
    }
  } catch (e: any) {
    if (mine !== seq) return
    const timedOut = e?.code === 'ECONNABORTED' || /timeout/i.test(e?.message || '')
    ElMessage.error(timedOut ? 'AI 优化超时，请稍后重试' : (e?.response?.data?.error || e?.message || 'AI 优化失败'))
  } finally {
    if (mine === seq) {
      stopTimer()
      optimizing.value = false
    }
  }
}

const apply = () => {
  const nlp = stepsToNlp(steps.value)
  applied = true
  emit('apply', { nlp, steps: steps.value, optimizeId: pendingOptimizeId, candidates: lastCandidates })
  emit('update:modelValue', false)
}

watch(() => props.modelValue, (open) => {
  if (open) {
    reset()
    void run()
  } else {
    reportDiscardIfPending()
    reset()
  }
})

onBeforeUnmount(stopTimer)
</script>

<style lang="scss" scoped>
.optimize-hint {
  margin: 0 0 10px;
  font-size: 13px;
  line-height: 1.6;
  color: var(--color-text-secondary);
}

.optimize-meta {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 14px;
  font-size: 13px;
  color: var(--color-text-regular);

  .meta-label {
    padding: 0 6px;
    border-radius: var(--border-radius-small);
    background: var(--el-fill-color);
    color: var(--color-text-secondary);
  }

  .meta-tip { color: var(--color-text-secondary); }
}

.optimizing {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 14px;
  border-radius: var(--border-radius-base);
  background: var(--el-color-primary-light-9);
  color: var(--color-text-regular);
  font-size: 14px;

  .el-icon { color: var(--color-primary); }
  .optimize-tip { margin-left: auto; font-size: 12px; color: var(--color-text-secondary); }
}

.result-head {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;

  .result-title { font-size: 14px; font-weight: 600; color: var(--color-text-primary); }
  .result-summary { font-size: 12px; color: var(--color-text-secondary); }
}
</style>
