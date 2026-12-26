<template>
  <el-dialog
    :model-value="modelValue"
    title="AI 优化"
    width="96%"
    top="4vh"
    :close-on-click-modal="false"
    :before-close="handleBeforeClose"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
  >
    <div class="workbench">
      <!-- 左栏：AI 思考过程（阶段进度 + 模型思考增量） -->
      <section class="wb-panel wb-left">
        <h3 class="wb-title">AI 思考过程</h3>
        <div class="stage-list">
          <div v-for="item in stages" :key="item.key" class="stage-item" :class="'is-' + item.state">
            <el-icon v-if="item.state === 'running'" class="is-loading"><Loading /></el-icon>
            <el-icon v-else-if="item.state === 'done'"><CircleCheck /></el-icon>
            <el-icon v-else-if="item.state === 'failed'"><CircleClose /></el-icon>
            <span v-else class="stage-dot" />
            <span class="stage-label">{{ item.label }}</span>
            <span v-if="item.elapsedMs" class="stage-time">{{ item.elapsedMs }}ms</span>
          </div>
        </div>
        <div ref="reasoningEl" class="reasoning" @scroll.passive="onReasoningScroll" v-html="renderedReasoning" />
        <div v-if="errorMsg" class="error-box">
          <div class="error-text">{{ errorMsg }}</div>
          <el-button size="small" type="primary" plain @click="start">重试</el-button>
        </div>
      </section>

      <!-- 中栏：变量替换候选，由用户决定是否生效 -->
      <section class="wb-panel wb-middle">
        <div class="wb-head">
          <h3 class="wb-title">
            变量替换建议
            <span v-if="environmentName" class="env-tag">{{ environmentName }}</span>
          </h3>
          <div class="wb-actions">
            <el-button size="small" :disabled="!cards.length || loading" @click="enableAll">全部生效</el-button>
            <el-button size="small" :disabled="!enabled.length" @click="undoAll">全部撤销</el-button>
          </div>
        </div>

        <div v-if="!environmentId" class="empty-box">
          <p class="empty-text">该用例未选择执行环境，无法推荐变量替换</p>
          <EnvironmentSelect :project-id="projectId" :model-value="environmentId" @update:model-value="onEnvChange" />
        </div>
        <div v-else-if="!cards.length" class="empty-box">
          <p class="empty-text">{{ loading ? '正在识别取值…' : '当前环境的变量中没有出现在这些步骤里的取值' }}</p>
        </div>
        <div v-else class="card-list">
          <div
            v-for="card in cards"
            :key="card.literal"
            class="replace-card"
            :class="{ 'is-on': isEnabled(card.literal), 'is-choice': card.requireChoice && !card.variable }"
          >
            <div class="card-head">
              <el-checkbox
                :model-value="isEnabled(card.literal)"
                :disabled="card.requireChoice && !card.variable"
                @update:model-value="() => toggle(card)"
              />
              <span class="card-literal" :title="card.literal">{{ card.literal }}</span>
              <el-tag v-if="card.requireChoice && !card.variable" size="small" type="danger" effect="plain">
                用例变量与环境变量同名，请选择来源
              </el-tag>
              <el-tag v-else size="small" :type="card.kind === 'exact' ? 'success' : 'warning'" effect="plain">
                {{ card.kind === 'exact' ? '精确匹配' : 'AI 推测' }}
              </el-tag>
            </div>
            <div class="card-body">
              <span class="card-arrow">→</span>
              <el-select
                :model-value="card.variable || undefined"
                size="small"
                filterable
                class="card-var"
                :placeholder="card.requireChoice ? '请选择用例变量或环境变量' : '选择变量'"
                @update:model-value="(v: string) => rebind(card, v)"
              >
                <el-option v-for="opt in card.options" :key="opt.variable" :label="optionLabel(opt.variable)" :value="opt.variable">
                  <span class="card-opt-tag" :class="`is-${variableSourceOf(opt.variable)}`">{{ VARIABLE_SOURCE_LABEL[variableSourceOf(opt.variable)] }}</span>
                  <span>{{ splitVariableName(opt.variable)?.path ?? opt.variable }}</span>
                </el-option>
              </el-select>
              <span class="card-count">{{ card.occurrences }} 处</span>
            </div>
            <div v-if="card.previews.length" class="card-lines">
              <span v-for="(line, i) in card.previews" :key="i" class="card-line" :title="line">{{ line }}</span>
            </div>
          </div>
        </div>

        <div class="deep-box">
          <el-button
            size="small"
            :loading="deepLoading"
            :disabled="!environmentId || loading"
            @click="runDeep"
          >
            <el-icon><MagicStick /></el-icon>AI 深度识别
          </el-button>
          <span class="deep-hint">让模型再找语义相关的变量（更慢）</span>
        </div>
      </section>

      <!-- 右栏：优化后的步骤 + 变量替换结果 -->
      <section class="wb-panel wb-right">
        <div class="wb-head">
          <h3 class="wb-title">
            优化后步骤
            <span v-if="failed" class="tag-warn">未优化</span>
            <span v-else-if="enabled.length" class="tag-info">已替换 {{ enabled.length }} 项</span>
          </h3>
          <div class="wb-actions">
            <el-button size="small" :disabled="!enabled.length" @click="undoOne">撤销上一步</el-button>
            <el-button size="small" :disabled="!enabled.length" @click="undoAll">全部撤销</el-button>
          </div>
        </div>
        <div v-if="reviewIssues.length" class="review-banner">
          <el-icon><WarningFilled /></el-icon>
          <span class="review-text">{{ reviewIssues.join('；') }}</span>
        </div>
        <div class="steps-box">
          <StepBubbles v-model="displaySteps" :editable="!enabled.length && !failed" :context-editable="false" empty-text="AI 优化尚未返回步骤" />
        </div>
        <p v-if="enabled.length" class="steps-hint">替换生效期间步骤不可编辑；如需手动改步骤，请先撤销全部替换。</p>
        <p v-else-if="failed" class="steps-hint">AI 没有返回结果，右栏是原文。可以重试，或点「用原文继续」。</p>
        <p v-else-if="!loading && displaySteps.length" class="steps-hint">步骤可直接点击编辑，编辑结果会随「应用」写回描述。</p>
      </section>
    </div>

    <template #footer>
      <span class="footer-status">
        <template v-if="loading">AI 正在思考…</template>
        <template v-else-if="errorMsg">优化失败，可重试</template>
        <template v-else-if="displaySteps.length">共 {{ displaySteps.length }} 步</template>
      </span>
      <el-button @click="handleBeforeClose()">取消</el-button>
      <el-button v-if="failed && originalSteps.length" @click="useOriginal">用原文继续</el-button>
      <el-button type="primary" :disabled="loading || !displaySteps.length" @click="handleApply">应用</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CircleCheck, CircleClose, Loading, MagicStick, WarningFilled } from '@element-plus/icons-vue'
import StepBubbles from './StepBubbles.vue'
import EnvironmentSelect from '@/components/env/EnvironmentSelect.vue'
import { nlpToSteps, normalizeInstruction, resultToSteps, stepsToNlp, type BubbleStep } from '@/utils/stepBubbles'
import { applyContextsToSteps, attachContextsBySourceIndex, nonEmptyLines, parseStepContexts } from '@/utils/stepContexts'
import {
  applyReplacements, popReplacement, removeReplacement, upsertReplacement,
  type ReplaceCfg, type ReplaceSource,
} from '@/utils/optimizeReplacement'
import { optionLabel } from '@/utils/parameterizeCards'
import { splitVariableName, VARIABLE_SOURCE_LABEL, variableSourceOf } from '@/utils/placeholder'
import {
  proposeParameterizationLocal, streamOptimize, streamParameterize,
  type NlpOptimizeCandidate, type NlpOptimizeNewParameter, type NlpOptimizeResult,
  type NlpOptimizeStageEvent, type NlpOptimizeStreamComplete,
  type ParameterizeItem, type ParameterizeProposal,
} from '@/api/nlp'

/**
 * AI 优化三栏工作台（创建页 / 用例详情页共用）：
 * 左栏流式展示模型思考过程；中栏按「取值」聚合参数候选，由用户决定是否替换；
 * 右栏是优化后步骤，替换一打开就实时生效（纯前端文本重算），并支持单步撤销 / 全部撤销。
 * 该组件不落库：点「应用」只把结果写回调用页面的草稿。
 */
const props = withDefaults(defineProps<{
  modelValue: boolean
  /** 待优化的步骤文本（一步一行） */
  nlp: string
  projectId?: string | null
  /** 用例 / 创建页当前选择的执行环境；为空时中栏提示先选环境 */
  environmentId?: string | null
  /** 环境名称：流式事件回来之前先用调用方的已知名字 */
  environmentName?: string | null
  /** 用例变量 JSON 字符串（页面草稿）：候选同时来自用例变量与环境变量，变量名带 case. / env. 前缀 */
  caseVariables?: string | null
  source?: 'create' | 'detail'
  /** 当前步骤上下文（JSON 稀疏对象，键为原 nlp 非空行序号），应用优化结果时按 sourceIndex 回挂到输出步骤 */
  stepContexts?: string
}>(), {
  projectId: null,
  environmentId: null,
  environmentName: null,
  caseVariables: null,
  source: 'detail',
  stepContexts: '{}',
})

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  'update:environmentId': [value: string | null]
  apply: [payload: {
    nlp: string
    steps: BubbleStep[]
    optimizeId?: string | null
    candidates: NlpOptimizeCandidate[]
    newParameters: NlpOptimizeNewParameter[]
  }]
  discard: [payload: { optimizeId?: string | null }]
}>()

// ── 状态 ──
const loading = ref(false)
const deepLoading = ref(false)
const errorMsg = ref('')
const failed = ref(false)
const reasoning = ref('')
const environmentName = ref('')
const optimizeId = ref<string | null>(null)
/** 右栏基线：模型优化后的步骤（用户手改时更新）；空 = 还没有结果 */
const baseSteps = ref<BubbleStep[]>([])
/** 失败时的原文兜底步骤，用于「用原文继续」 */
const originalSteps = ref<BubbleStep[]>([])
/** 已生效的替换项 */
const enabled = ref<ReplaceCfg[]>([])
/** AI 返回结果后是否已应用（用于关闭时判断是否上报「放弃」） */
const applied = ref(false)
let controller: AbortController | null = null

interface StageItem { key: string; label: string; state: 'pending' | 'running' | 'done' | 'failed'; elapsedMs: number }

const STAGE_LABELS: Record<string, string> = {
  exact: '本地精确匹配',
  rewrite: '步骤改写（模型）',
  parameterize: '变量候选',
}
const stages = ref<StageItem[]>(['exact', 'rewrite', 'parameterize'].map(key => ({
  key, label: STAGE_LABELS[key], state: 'pending' as const, elapsedMs: 0,
})))

interface ReplaceCard {
  literal: string
  /** 变量名（带 case. / env. 来源前缀）；requireChoice 且未选择来源时为空串 */
  variable: string
  kind: ReplaceSource
  occurrences: number
  previews: string[]
  options: { variable: string }[]
  /** 同一路径在用例变量与环境变量里都有：不预选来源，用户选择后才可生效 */
  requireChoice?: boolean
}
const cards = ref<ReplaceCard[]>([])
/** 环境里还没有对应变量的取值：交给调用页的 OptimizeNotes 决定是否加入执行环境 */
const newParams = ref<NlpOptimizeNewParameter[]>([])

// ── 派生 ──
const escapeHtml = (text: string) => text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
const renderedReasoning = computed(() => {
  const source = reasoning.value || (loading.value ? '正在思考…' : '暂无思考过程')
  return escapeHtml(source)
    .replace(/```(?:\w+)?\n?([\s\S]*?)```/g, '<pre><code>$1</code></pre>')
    .replace(/^### (.*)$/gm, '<h3>$1</h3>')
    .replace(/^## (.*)$/gm, '<h2>$1</h2>')
    .replace(/^# (.*)$/gm, '<h1>$1</h1>')
    .replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
    .replace(/`([^`]+)`/g, '<code>$1</code>')
    .replace(/^- (.*)$/gm, '• $1')
    .replace(/\n/g, '<br>')
})

// ── 左栏跟随最新输出：模型持续吐字时自动滚到底；用户手动上翻查看历史则暂停跟随，滚回底部自动恢复 ──
const reasoningEl = ref<HTMLElement | null>(null)
let followReasoning = true

const onReasoningScroll = () => {
  const el = reasoningEl.value
  if (!el) return
  followReasoning = el.scrollHeight - el.scrollTop - el.clientHeight < 40
}

const scrollReasoningToBottom = () => {
  const el = reasoningEl.value
  if (!el || !followReasoning) return
  el.scrollTop = el.scrollHeight
}

watch(reasoning, () => { void nextTick(scrollReasoningToBottom) }, { flush: 'post' })

/** 右栏展示用：基线步骤按已生效替换实时重算 */
const displaySteps = computed<BubbleStep[]>({
  get: () => (enabled.value.length
    ? baseSteps.value.map(step => ({ ...step, instruction: applyReplacements(step.instruction, enabled.value) }))
    : baseSteps.value),
  set: (list) => {
    // 替换生效期间右栏只读，避免把带 ${变量} 的文本写进基线
    if (enabled.value.length) return
    baseSteps.value = list.map(step => ({ ...step, instruction: normalizeInstruction(step.instruction) }))
  },
})

const isEnabled = (literal: string) => enabled.value.some(item => item.literal === literal)

/**
 * 右栏提醒：只看「整行回退原文」这类原因（模型没返回 / 空指令 / 占位符丢失 / 批量填写不合规），
 * 气泡徽标太隐蔽，这里显式说一句，用户才知道为什么这行没被拆分。
 */
const reviewIssues = computed(() => {
  const out: string[] = []
  for (const step of baseSteps.value) {
    if (step.status !== 'manual_review') continue
    for (const issue of step.issues || []) {
      const text = (issue || '').trim()
      if (text && !out.includes(text)) out.push(text)
    }
  }
  return out.slice(0, 3)
})

// ── 候选卡片 ──
const toCards = (items?: ParameterizeItem[] | null): ReplaceCard[] => (items || [])
  // 待选择来源的条目 variable 为空但候选齐全，照常生成卡片（不预选）
  .filter(item => item && item.text && (item.variable || item.requireChoice) && (item.occurrences?.length || 0) > 0)
  .map(item => ({
    literal: item.text,
    variable: item.variable || '',
    requireChoice: !!item.requireChoice,
    kind: item.kind === 'exact' ? 'exact' : 'ai',
    occurrences: item.occurrences.length,
    previews: item.occurrences.slice(0, 3).map(occ => occ.before || '').filter(Boolean),
    options: [item.variable || '', ...(item.candidates || []), ...(item.alternatives || [])]
      .filter((variable, index, arr) => !!variable && arr.indexOf(variable) === index)
      .map(variable => ({ variable })),
  }))

/** 候选换一批时保留仍存在的已生效项（按取值对齐，换绑过的变量不被覆盖） */
const syncCards = (items?: ParameterizeItem[] | null) => {
  cards.value = toCards(items)
  const literals = new Set(cards.value.map(card => card.literal))
  enabled.value = enabled.value.filter(cfg => literals.has(cfg.literal))
}

/** 整份提案同步：候选 + 新变量建议 + 环境名 */
const applyProposal = (proposal?: ParameterizeProposal | null) => {
  if (!proposal) return
  syncCards(proposal.items)
  newParams.value = (proposal.newVariables || [])
    .filter(item => item && item.text && item.name)
    .map(item => ({
      text: item.text,
      name: item.name,
      reason: item.reason,
      lines: (item.occurrences || []).map(occ => occ.line),
    }))
  if (proposal.environmentName) environmentName.value = proposal.environmentName
}

// ── 交互 ──
const toggle = (card: ReplaceCard) => {
  // 两边同名且未选择来源：不允许勾选（不替用户选来源）
  if (card.requireChoice && !card.variable) return
  enabled.value = isEnabled(card.literal)
    ? removeReplacement(enabled.value, card.literal)
    : upsertReplacement(enabled.value, { literal: card.literal, variable: card.variable, source: card.kind })
}
const enableAll = () => {
  // 未选择来源的卡片保持原样，不勾选
  enabled.value = cards.value
    .filter(card => card.variable)
    .map(card => ({ literal: card.literal, variable: card.variable, source: card.kind }))
}
const undoOne = () => { enabled.value = popReplacement(enabled.value) }
const undoAll = () => { enabled.value = [] }
const rebind = (card: ReplaceCard, variable: string) => {
  card.variable = variable
  // 待选择来源的卡片：用户选了来源即为明确选择，直接生效
  if (isEnabled(card.literal) || card.requireChoice) {
    enabled.value = upsertReplacement(enabled.value, { literal: card.literal, variable, source: card.kind })
  }
}

// ── 流式 ──
const resetState = () => {
  loading.value = false
  errorMsg.value = ''
  failed.value = false
  reasoning.value = ''
  optimizeId.value = null
  baseSteps.value = []
  // 原文气泡保留当前步骤上下文，失败 / 用原文继续时不丢上下文
  originalSteps.value = applyContextsToSteps(nlpToSteps(props.nlp || '', 'manual'), parseStepContexts(props.stepContexts))
  enabled.value = []
  cards.value = []
  newParams.value = []
  applied.value = false
  environmentName.value = props.environmentName || ''
  followReasoning = true
  stages.value.forEach(stage => { stage.state = 'pending'; stage.elapsedMs = 0 })
}

const setStage = (key: string, state: StageItem['state'], elapsedMs?: number) => {
  const target = stages.value.find(stage => stage.key === key)
  if (!target) return
  target.state = state
  if (typeof elapsedMs === 'number') target.elapsedMs = elapsedMs
}

const advanceStages = (currentKey: string, elapsedMs: number) => {
  const index = stages.value.findIndex(stage => stage.key === currentKey)
  stages.value.forEach((stage, i) => {
    if (i < index && stage.state !== 'failed') stage.state = 'done'
  })
  setStage(currentKey, 'running', elapsedMs)
}

const onStage = (event: NlpOptimizeStageEvent) => {
  if (!event?.stage) return
  advanceStages(event.stage, event.elapsedMs || 0)
  if (event.environmentName) environmentName.value = event.environmentName
  if (event.items) syncCards(event.items)
  if (event.stage === 'parameterize') setStage('parameterize', 'done', event.elapsedMs || 0)
}

const onComplete = (payload: NlpOptimizeStreamComplete) => {
  const result: NlpOptimizeResult | undefined = payload?.result
  if (result) {
    // 应用优化结果时按 sourceIndex（原步骤行号）回挂步骤上下文：拆分多条时每条继承同一 context
    const mapped = attachContextsBySourceIndex(
      resultToSteps(result),
      nonEmptyLines(props.nlp || ''),
      parseStepContexts(props.stepContexts),
    )
    baseSteps.value = mapped
    optimizeId.value = payload.optimizeId || result.optimizeId || null
  }
  applyProposal(payload?.proposal)
  stages.value.forEach((stage) => { if (stage.state !== 'failed') stage.state = 'done' })
}

const abort = () => {
  controller?.abort()
  controller = null
}

const start = async () => {
  abort()
  resetState()
  if (!props.nlp?.trim()) { errorMsg.value = '没有可优化的步骤文本'; return }
  loading.value = true
  controller = new AbortController()
  const signal = controller.signal
  try {
    await streamOptimize(
      {
        nlp: props.nlp,
        projectId: props.projectId,
        environmentId: props.environmentId,
        caseVariables: props.caseVariables || undefined,
        mode: 'rewrite',
        source: props.source,
      },
      (name, payload) => {
        if (name === 'stage') onStage(payload as NlpOptimizeStageEvent)
        else if (name === 'reasoning') reasoning.value += String((payload as { delta?: string })?.delta || '')
        else if (name === 'complete') onComplete(payload as NlpOptimizeStreamComplete)
      },
      signal,
    )
  } catch (e: any) {
    if (e?.name === 'AbortError') return
    failed.value = true
    errorMsg.value = e?.message || 'AI 优化失败'
    const running = stages.value.find(stage => stage.state === 'running')
    if (running) running.state = 'failed'
    baseSteps.value = originalSteps.value
  } finally {
    loading.value = false
  }
}

/** AI 深度识别：语义补充候选（额外一次模型调用），思考增量续写到左栏 */
const runDeep = async () => {
  if (!props.projectId || !props.environmentId) {
    ElMessage.warning('请先选择执行环境')
    return
  }
  const nlp = stepsToNlp(baseSteps.value) || props.nlp
  if (!nlp.trim()) return
  deepLoading.value = true
  reasoning.value += '\n\n—— AI 深度识别 ——\n'
  try {
    await streamParameterize(
      { projectId: props.projectId, environmentId: props.environmentId, nlp },
      (name, payload) => {
        if (name === 'reasoning') reasoning.value += String((payload as { delta?: string })?.delta || '')
        else if (name === 'exact') syncCards((payload as { items?: ParameterizeItem[] })?.items)
        else if (name === 'complete') {
          const proposal = payload as ParameterizeProposal
          applyProposal(proposal)
          if (proposal?.aiSkipped) ElMessage.warning(`AI 语义识别不可用：${proposal.aiSkipped}`)
        }
      },
    )
  } catch (e: any) {
    ElMessage.error(e?.message || 'AI 深度识别失败')
  } finally {
    deepLoading.value = false
  }
}

/** 换环境：只重跑本地精确匹配（毫秒级，不再调模型） */
const onEnvChange = async (value: string | null) => {
  emit('update:environmentId', value || null)
  enabled.value = []
  cards.value = []
  if (!props.projectId) return
  try {
    const nlp = stepsToNlp(baseSteps.value) || props.nlp
    if (!nlp?.trim()) return
    if (!value && !props.caseVariables) return
    const proposal = await proposeParameterizationLocal({ projectId: props.projectId, environmentId: value || undefined, caseVariables: props.caseVariables || undefined, nlp })
    applyProposal(proposal)
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || e?.message || '重新识别变量失败')
  }
}

const useOriginal = () => {
  baseSteps.value = originalSteps.value
  failed.value = false
  errorMsg.value = ''
}

const handleApply = () => {
  if (!displaySteps.value.length) return
  applied.value = true
  emit('apply', {
    nlp: stepsToNlp(displaySteps.value),
    steps: displaySteps.value,
    optimizeId: optimizeId.value,
    candidates: [],
    newParameters: newParams.value,
  })
  emit('update:modelValue', false)
}

/** 关闭：有未应用结果时二次确认，放弃则上报 discard（采纳率统计不能断） */
const handleBeforeClose = async (done?: () => void) => {
  const hasWork = !applied.value && (baseSteps.value.length > 0 || enabled.value.length > 0)
  if (hasWork) {
    try {
      await ElMessageBox.confirm('优化结果尚未应用，确认放弃？', 'AI 优化', {
        type: 'warning', confirmButtonText: '放弃', cancelButtonText: '继续编辑',
      })
    } catch {
      return
    }
  }
  if (!applied.value) emit('discard', { optimizeId: optimizeId.value })
  abort()
  if (done) done()
  else emit('update:modelValue', false)
}

watch(() => props.modelValue, (open) => {
  if (open) void start()
  else abort()
})
</script>

<style scoped lang="scss">
/* 左栏（思考过程）最宽，中栏（候选卡）最窄、够放「取值 → 变量」两行即可，右栏（步骤）居中 */
.workbench { display: grid; grid-template-columns: minmax(380px, 1.5fr) minmax(240px, 0.75fr) minmax(0, 1fr); gap: 16px; }
.wb-panel { min-width: 0; display: flex; flex-direction: column; }
.wb-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-bottom: 10px; }
.wb-title { margin: 0; font-size: 15px; color: var(--color-text-primary); display: flex; align-items: center; gap: 8px; }
.wb-actions { display: flex; gap: 6px; flex-shrink: 0; }
.env-tag { padding: 0 6px; border-radius: 3px; background: var(--color-bg-hover); color: var(--color-text-secondary); font-size: 12px; font-weight: normal; }
.tag-warn { padding: 0 6px; border-radius: 3px; background: #fdf6ec; color: #e6a23c; font-size: 12px; font-weight: normal; }
.tag-info { padding: 0 6px; border-radius: 3px; background: #ecf5ff; color: #409eff; font-size: 12px; font-weight: normal; }

.stage-list { display: flex; flex-direction: column; gap: 6px; margin-bottom: 10px; }
.stage-item { display: flex; align-items: center; gap: 6px; font-size: 13px; color: var(--color-text-secondary); }
.stage-item.is-running { color: #409eff; }
.stage-item.is-done { color: #67c23a; }
.stage-item.is-failed { color: #f56c6c; }
.stage-dot { width: 8px; height: 8px; border-radius: 50%; border: 1px solid var(--color-border-base); }
.stage-time { margin-left: auto; font-size: 12px; color: var(--color-text-placeholder, #909399); }

.reasoning { flex: 1; min-height: 420px; max-height: 460px; overflow: auto; box-sizing: border-box; padding: 11px 15px; border: 1px solid var(--color-border-base); border-radius: 4px; background: var(--color-bg-page); color: var(--color-text-regular); line-height: 1.6; word-break: break-word; overflow-wrap: anywhere; }
.reasoning :deep(pre) { overflow: auto; padding: 10px; border-radius: 4px; background: var(--code-bg-elev); color: var(--code-text); }
.reasoning :deep(code) { padding: 1px 4px; border-radius: 3px; background: var(--color-bg-hover); font-family: Consolas, Monaco, monospace; }
.reasoning :deep(pre code) { padding: 0; background: transparent; }
.reasoning :deep(h1), .reasoning :deep(h2), .reasoning :deep(h3) { margin: 8px 0; color: var(--color-text-primary); }

.error-box { margin-top: 10px; padding: 10px 12px; border: 1px solid #fbc4c4; border-radius: 4px; background: #fef0f0; }
.error-text { color: #f56c6c; font-size: 13px; line-height: 1.5; margin-bottom: 8px; word-break: break-all; }

.empty-box { flex: 1; min-height: 420px; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 12px; border: 1px dashed var(--color-border-base); border-radius: 4px; background: var(--color-bg-page); }
.empty-text { margin: 0; color: var(--color-text-secondary); font-size: 13px; }

.card-list { flex: 1; min-height: 420px; max-height: 460px; overflow: auto; display: flex; flex-direction: column; gap: 8px; }
.replace-card { padding: 10px 12px; border: 1px solid var(--color-border-base); border-radius: 4px; background: var(--color-bg-container); transition: border-color 0.2s, background 0.2s; }
.replace-card.is-on { border-color: #409eff; background: #f4f8ff; }
.replace-card.is-choice { border-style: dashed; }
.card-opt-tag { margin-right: 6px; padding: 0 5px; border-radius: 3px; font-size: 11px; line-height: 16px; }
.card-opt-tag.is-case { background: color-mix(in srgb, var(--color-success) 18%, transparent); color: var(--color-success); }
.card-opt-tag.is-env { background: color-mix(in srgb, var(--color-info) 16%, transparent); color: var(--color-text-secondary); }
.card-head { display: flex; align-items: center; gap: 8px; }
.card-literal { flex: 1; min-width: 0; font-family: Consolas, Monaco, monospace; font-size: 13px; color: var(--color-text-primary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.card-body { display: flex; align-items: center; gap: 6px; margin-top: 6px; }
.card-arrow { color: var(--color-text-secondary); }
.card-var { flex: 1; min-width: 0; }
.card-var :deep(.el-select__wrapper) { font-family: Consolas, Monaco, monospace; font-size: 12px; }
.card-count { font-size: 12px; color: var(--color-text-secondary); flex-shrink: 0; }
.card-lines { margin-top: 6px; display: flex; flex-direction: column; gap: 2px; }
.card-line { font-size: 12px; color: var(--color-text-secondary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

.deep-box { margin-top: 10px; display: flex; align-items: center; gap: 8px; }
.deep-hint { font-size: 12px; color: var(--color-text-placeholder, #909399); }

.review-banner { display: flex; align-items: flex-start; gap: 6px; margin-bottom: 8px; padding: 8px 10px; border: 1px solid #f5dab1; border-radius: 4px; background: #fdf6ec; color: #b88230; font-size: 12px; line-height: 1.5; }
.review-text { flex: 1; min-width: 0; }
.steps-box { flex: 1; min-height: 420px; max-height: 460px; overflow: auto; padding: 4px; }
.steps-hint { margin: 8px 0 0; font-size: 12px; color: var(--color-text-secondary); }
.footer-status { margin-right: 12px; color: var(--color-text-secondary); font-size: 13px; }

@media (max-width: 1200px) {
  .workbench { grid-template-columns: 1fr; }
  .reasoning, .card-list, .steps-box { max-height: 320px; min-height: 240px; }
  .empty-box { min-height: 200px; }
}
</style>
