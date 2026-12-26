<template>
  <el-dialog
    :model-value="modelValue"
    title="智能参数化"
    width="96%"
    top="4vh"
    :close-on-click-modal="false"
    :before-close="handleBeforeClose"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
  >
    <div class="workbench">
      <!-- 左栏：AI 解析（默认不动模型，点按钮才开始） -->
      <section class="wb-panel wb-left">
        <h3 class="wb-title">AI 解析</h3>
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

        <div class="ai-box">
          <el-button type="primary" :loading="aiRunning" :disabled="!canRunAi" @click="runAi">
            <el-icon><MagicStick /></el-icon>AI 解析参数化
          </el-button>
          <span class="ai-hint">{{ aiHint }}</span>
        </div>

        <div ref="reasoningEl" class="reasoning" @scroll.passive="onReasoningScroll" v-html="renderedReasoning" />

        <div v-if="errorMsg" class="error-box">
          <div class="error-text">{{ errorMsg }}</div>
          <el-button v-if="canRunAi" size="small" type="primary" plain @click="runAi">重试</el-button>
        </div>
      </section>

      <!-- 中栏：参数化结果（精确匹配 + AI 解析），由用户勾选生效范围 -->
      <section class="wb-panel wb-middle">
        <div class="wb-head">
          <h3 class="wb-title">
            参数化结果
            <span v-if="environmentName" class="env-tag">{{ environmentName }}</span>
          </h3>
          <div class="wb-actions">
            <el-button size="small" :disabled="!cards.length || aiRunning" @click="enableAll">全部生效</el-button>
            <el-button size="small" :disabled="!selections.length" @click="clearAll">全部撤销</el-button>
          </div>
        </div>

        <div v-if="!canParameterize" class="empty-box">
          <p class="empty-text">该用例未选择执行环境，也没有用例变量，无法做参数化</p>
          <EnvironmentSelect :project-id="projectId" :model-value="environmentId" @update:model-value="onEnvChange" />
        </div>
        <div v-else-if="!cards.length" class="empty-box">
          <p class="empty-text">{{ exactLoading ? '正在做本地精确匹配…' : '环境变量和用例变量中没有出现在描述里的取值' }}</p>
          <p class="empty-sub">可以点左侧「AI 解析参数化」，让模型找语义相关的变量</p>
        </div>
        <template v-else>
          <p class="card-summary">
            精确匹配 {{ exactCount }} 条 · AI 解析 {{ aiCount }} 条
            <span v-if="pendingChoiceCount" class="card-summary-warn">· {{ pendingChoiceCount }} 条待选择来源</span>
            <span v-if="aiSkipped" class="card-summary-warn">（AI 不可用：{{ aiSkipped }}）</span>
          </p>
          <div class="card-list">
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
                <el-tag v-if="card.requireChoice && !card.variable" size="small" type="danger" effect="plain">用例变量与环境变量同名，请选择来源</el-tag>
                <el-tag v-else size="small" :type="card.kind === 'exact' ? 'success' : 'warning'" effect="plain">
                  {{ card.kind === 'exact' ? '精确匹配' : 'AI 解析' }}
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
        </template>
      </section>

      <!-- 右栏：替换后的预览（只读） -->
      <section class="wb-panel wb-right">
        <div class="wb-head">
          <h3 class="wb-title">替换后预览</h3>
          <span class="hit-count">已替换 {{ replacedHits }}/{{ totalHits }} 处</span>
        </div>
        <PlaceholderEditor
          :value="previewNlp"
          readonly
          language="text"
          :min-rows="18"
          class="preview-editor"
          :placeholder="'勾选左侧结果后，这里显示替换后的文本'"
        />
        <p v-if="!selections.length" class="steps-hint">还没有勾选任何参数化结果，右侧内容与原文一致。</p>
        <p v-else class="steps-hint">勾选 {{ selections.length }} 条，替换后的文本如下；点「采纳」才写回描述。</p>
        <div v-if="contextItems.length" class="ctx-readonly">
          <div class="ctx-readonly-title">本用例已配置 {{ contextItems.length }} 处步骤上下文（只读；参数化只替换步骤内取值，上下文随行保留）</div>
          <div v-for="item in contextItems" :key="item.index" class="ctx-readonly-item" :title="item.text">
            第 {{ item.index + 1 }} 步：{{ item.text }}
          </div>
        </div>
        <p v-if="pendingChoiceCount" class="steps-hint is-warn">
          有 {{ pendingChoiceCount }} 处取值在用例变量和环境变量里同名，尚未选择来源：采纳时这些文字保持原样，不做参数化。
        </p>
      </section>
    </div>

    <template #footer>
      <span class="footer-status">
        <template v-if="exactLoading">正在做本地精确匹配…</template>
        <template v-else-if="aiRunning">AI 正在解析…</template>
        <template v-else-if="errorMsg">AI 解析失败，可重试</template>
      </span>
      <el-button @click="handleBeforeClose()">取消</el-button>
      <el-button type="primary" :disabled="!selections.length || aiRunning" @click="handleAdopt">采纳</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CircleCheck, CircleClose, Loading, MagicStick } from '@element-plus/icons-vue'
import EnvironmentSelect from '@/components/env/EnvironmentSelect.vue'
import { PlaceholderEditor } from '@/components/code'
import {
  applyReplacements, popReplacement, removeReplacement, upsertReplacement,
  type ReplaceCfg,
} from '@/utils/optimizeReplacement'
import {
  exactSelections, mergeSelections, optionLabel, selectedHitCount, toParamCards,
  type ParamCard,
} from '@/utils/parameterizeCards'
import { caseVariablesTree, splitVariableName, VARIABLE_SOURCE_LABEL, variableSourceOf } from '@/utils/placeholder'
import { parseStepContexts } from '@/utils/stepContexts'
import {
  proposeParameterizationLocal, streamParameterize,
  type ParameterizeProposal,
} from '@/api/nlp'

/**
 * 智能参数化三栏工作台（创建页 / 用例详情页共用）：
 * 左栏 = AI 解析（进入时**不调模型**，点按钮才开始，实时展示思考过程）；
 * 中栏 = 参数化结果（精确匹配默认勾选，AI 解析默认不勾选，可换绑、可全部生效/撤销）；
 * 右栏 = 替换后预览（只读，${} 高亮）。
 * 只有点「采纳」才把替换后的文本写回调用页面的描述草稿。
 */
const props = withDefaults(defineProps<{
  modelValue: boolean
  /** 待参数化的描述（一步一行） */
  nlp: string
  projectId?: string | null
  /** 用例当前选择的执行环境；为空时中栏提示先选环境 */
  environmentId?: string | null
  environmentName?: string | null
  /** 用例变量 JSON 字符串（页面草稿）：候选同时来自用例变量与环境变量，变量名带 case. / env. 前缀 */
  caseVariables?: string | null
  source?: 'create' | 'detail'
  /** 当前步骤上下文（JSON 稀疏对象）：只读展示，参数化只替换行内取值、不改行结构 */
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
  adopt: [payload: { nlp: string }]
}>()

interface StageItem { key: string; label: string; state: 'pending' | 'running' | 'done' | 'failed'; elapsedMs: number }

// ── 状态 ──
const baseNlp = ref('')
const cards = ref<ParamCard[]>([])
const selections = ref<ReplaceCfg[]>([])
const exactLoading = ref(false)
const aiRunning = ref(false)
const errorMsg = ref('')
const aiSkipped = ref('')
const environmentName = ref('')
const reasoning = ref('')
/** 只读展示已有步骤上下文（按步骤序号升序） */
const contextItems = computed(() => Object.entries(parseStepContexts(props.stepContexts))
  .map(([index, text]) => ({ index: Number(index), text: text.replace(/\s+/g, ' ').trim() }))
  .sort((a, b) => a.index - b.index))
const stages = ref<StageItem[]>([
  { key: 'exact', label: '本地精确匹配', state: 'pending', elapsedMs: 0 },
  { key: 'ai', label: 'AI 解析参数化', state: 'pending', elapsedMs: 0 },
])
let controller: AbortController | null = null

// ── 派生 ──
const exactCount = computed(() => cards.value.filter(card => card.kind === 'exact').length)
const aiCount = computed(() => cards.value.filter(card => card.kind === 'ai').length)
/** 两边同名、尚未选择来源的卡片数 */
const pendingChoiceCount = computed(() => cards.value.filter(card => card.requireChoice && !card.variable).length)
/** 有环境或有用例变量即可参数化（两者都没有时提示先选环境） */
const hasCaseVariables = computed(() => !!props.caseVariables && Object.keys(caseVariablesTree(props.caseVariables)).length > 0)
const canParameterize = computed(() => !!props.environmentId || hasCaseVariables.value)
const totalHits = computed(() => cards.value.reduce((sum, card) => sum + card.occurrences, 0))
const replacedHits = computed(() => selectedHitCount(cards.value, selections.value))
const previewNlp = computed(() => applyReplacements(baseNlp.value, selections.value))
const canRunAi = computed(() => !!props.projectId && canParameterize.value && !!baseNlp.value.trim() && !exactLoading.value)
const aiHint = computed(() => {
  if (!canParameterize.value) return '先选择执行环境或添加用例变量'
  if (!baseNlp.value.trim()) return '没有可参数化的内容'
  if (aiRunning.value) return '模型正在解析语义匹配…'
  if (aiCount.value) return '已解析，可重复执行以刷新结果'
  return '让模型找语义相关的变量（更慢，也可只保留精确匹配）'
})

const isEnabled = (literal: string) => selections.value.some(cfg => cfg.literal === literal)

// ── 左栏：reasoning 自动贴底 ──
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

const escapeHtml = (text: string) => text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
const renderedReasoning = computed(() => {
  const source = reasoning.value || (aiRunning.value ? '正在解析…' : '点左侧「AI 解析参数化」开始，只有本地精确匹配不会调用模型')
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

const setStage = (key: string, state: StageItem['state'], elapsedMs?: number) => {
  const target = stages.value.find(stage => stage.key === key)
  if (!target) return
  target.state = state
  if (typeof elapsedMs === 'number') target.elapsedMs = elapsedMs
}

// ── 交互 ──
const toggle = (card: ParamCard) => {
  // 两边同名且未选择来源：不允许勾选（不替用户选来源）
  if (card.requireChoice && !card.variable) return
  selections.value = isEnabled(card.literal)
    ? removeReplacement(selections.value, card.literal)
    : upsertReplacement(selections.value, { literal: card.literal, variable: card.variable, source: card.kind })
}
const enableAll = () => {
  // 未选择来源的卡片保持原样，不勾选
  selections.value = cards.value
    .filter(card => card.variable)
    .map(card => ({ literal: card.literal, variable: card.variable, source: card.kind }))
}
const clearAll = () => { selections.value = [] }
const rebind = (card: ParamCard, variable: string) => {
  card.variable = variable
  // 待选择来源的卡片：用户选了来源即为明确选择，直接生效
  if (isEnabled(card.literal) || card.requireChoice) {
    selections.value = upsertReplacement(selections.value, { literal: card.literal, variable, source: card.kind })
  }
}

// ── 精确匹配（进入即做，不调模型） ──
const reset = () => {
  controller?.abort()
  controller = null
  baseNlp.value = props.nlp || ''
  cards.value = []
  selections.value = []
  errorMsg.value = ''
  aiSkipped.value = ''
  reasoning.value = ''
  aiRunning.value = false
  exactLoading.value = false
  environmentName.value = props.environmentName || ''
  followReasoning = true
  stages.value = [
    { key: 'exact', label: '本地精确匹配', state: 'pending', elapsedMs: 0 },
    { key: 'ai', label: 'AI 解析参数化', state: 'pending', elapsedMs: 0 },
  ]
}

const applyProposal = (proposal?: ParameterizeProposal | null, keepSelection = false) => {
  if (!proposal) return
  const previous = keepSelection ? selections.value : []
  cards.value = toParamCards(proposal.items)
  selections.value = keepSelection ? mergeSelections(cards.value, previous) : exactSelections(cards.value)
  if (proposal.environmentName) environmentName.value = proposal.environmentName
  if (proposal.aiSkipped) aiSkipped.value = proposal.aiSkipped
}

const loadExact = async (envOverride?: string) => {
  // 换环境时父组件的 environmentId 还没更新，允许直接传入新值
  const environmentId = envOverride !== undefined ? envOverride : (props.environmentId || undefined)
  if (!props.projectId || (!environmentId && !hasCaseVariables.value)) return
  const startedAt = Date.now()
  exactLoading.value = true
  setStage('exact', 'running')
  try {
    const proposal = await proposeParameterizationLocal({
      projectId: props.projectId,
      environmentId,
      caseVariables: props.caseVariables || undefined,
      nlp: baseNlp.value,
    })
    applyProposal(proposal)
    setStage('exact', 'done', Date.now() - startedAt)
  } catch (e: any) {
    setStage('exact', 'failed', Date.now() - startedAt)
    errorMsg.value = e?.response?.data?.error || e?.message || '本地精确匹配失败'
  } finally {
    exactLoading.value = false
  }
}

// ── AI 解析（用户手动触发） ──
const runAi = async () => {
  if (!props.projectId || !canParameterize.value) { ElMessage.warning('请先选择执行环境或添加用例变量'); return }
  if (!baseNlp.value.trim()) { ElMessage.warning('没有可参数化的内容'); return }
  controller?.abort()
  controller = new AbortController()
  const signal = controller.signal
  const startedAt = Date.now()
  aiRunning.value = true
  errorMsg.value = ''
  aiSkipped.value = ''
  reasoning.value = ''
  followReasoning = true
  setStage('ai', 'running')
  try {
    await streamParameterize(
      { projectId: props.projectId, environmentId: props.environmentId || undefined, caseVariables: props.caseVariables || undefined, nlp: baseNlp.value },
      (name, payload) => {
        if (name === 'reasoning') {
          reasoning.value += String((payload as { delta?: string })?.delta || '')
        } else if (name === 'complete') {
          // 服务端会重推一次 exact：以 complete 的完整提案为准，保留用户已勾选项
          const proposal = payload as ParameterizeProposal
          applyProposal(proposal, true)
          if (proposal?.aiSkipped) {
            // AI 不可用时后端降级为仅精确匹配：左侧标红说明，别让用户以为解析成功
            setStage('ai', 'failed', Date.now() - startedAt)
            errorMsg.value = `AI 解析不可用：${proposal.aiSkipped}`
          }
        }
      },
      signal,
    )
    const aiStage = stages.value.find(stage => stage.key === 'ai')
    if (aiStage && aiStage.state === 'running') setStage('ai', 'done', Date.now() - startedAt)
  } catch (e: any) {
    if (e?.name === 'AbortError') return
    setStage('ai', 'failed', Date.now() - startedAt)
    errorMsg.value = e?.message || 'AI 解析失败'
  } finally {
    aiRunning.value = false
  }
}

/** 换环境：只重跑本地精确匹配（不调模型），并清空勾选 */
const onEnvChange = async (value: string | null) => {
  emit('update:environmentId', value || null)
  cards.value = []
  selections.value = []
  aiSkipped.value = ''
  stages.value = [
    { key: 'exact', label: '本地精确匹配', state: 'pending', elapsedMs: 0 },
    { key: 'ai', label: 'AI 解析参数化', state: 'pending', elapsedMs: 0 },
  ]
  // props.environmentId 要等父组件更新后才生效，这里直接按新值取数
  if (!value && !hasCaseVariables.value) return
  await loadExact(value || undefined)
}

// ── 采纳 / 关闭 ──
const handleAdopt = () => {
  if (!selections.value.length) { ElMessage.warning('请先勾选要生效的参数化结果'); return }
  if (pendingChoiceCount.value) {
    ElMessage.info(`有 ${pendingChoiceCount.value} 处取值未选择来源，这些文字将保持原样`)
  }
  emit('adopt', { nlp: previewNlp.value })
  emit('update:modelValue', false)
}

const handleBeforeClose = async (done?: () => void) => {
  if (selections.value.length) {
    try {
      await ElMessageBox.confirm('参数化结果尚未采纳，确认放弃？', '智能参数化', {
        type: 'warning', confirmButtonText: '放弃', cancelButtonText: '继续编辑',
      })
    } catch {
      return
    }
  }
  controller?.abort()
  controller = null
  if (done) done()
  else emit('update:modelValue', false)
}

watch(() => props.modelValue, (open) => {
  if (!open) { controller?.abort(); controller = null; return }
  reset()
  void loadExact()
})
</script>

<style scoped lang="scss">
/* 左栏（AI 解析）最宽，中栏（候选卡）最窄，右栏（预览）居中 */
.workbench { display: grid; grid-template-columns: minmax(360px, 1.35fr) minmax(260px, 0.8fr) minmax(0, 1fr); gap: 16px; }
.wb-panel { min-width: 0; display: flex; flex-direction: column; }
.wb-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-bottom: 10px; }
.wb-title { margin: 0; font-size: 15px; color: var(--color-text-primary); display: flex; align-items: center; gap: 8px; }
.wb-actions { display: flex; gap: 6px; flex-shrink: 0; }
.env-tag { padding: 0 6px; border-radius: 3px; background: var(--color-bg-hover); color: var(--color-text-secondary); font-size: 12px; font-weight: normal; }

.stage-list { display: flex; flex-direction: column; gap: 6px; margin-bottom: 10px; }
.stage-item { display: flex; align-items: center; gap: 6px; font-size: 13px; color: var(--color-text-secondary); }
.stage-item.is-running { color: #409eff; }
.stage-item.is-done { color: #67c23a; }
.stage-item.is-failed { color: #f56c6c; }
.stage-dot { width: 8px; height: 8px; border-radius: 50%; border: 1px solid var(--color-border-base); }
.stage-time { margin-left: auto; font-size: 12px; color: var(--color-text-placeholder, #909399); }

.ai-box { display: flex; flex-direction: column; gap: 6px; margin-bottom: 10px; }
.ai-hint { font-size: 12px; color: var(--color-text-secondary); }

.reasoning { flex: 1; min-height: 360px; max-height: 420px; overflow: auto; box-sizing: border-box; padding: 11px 15px; border: 1px solid var(--color-border-base); border-radius: 4px; background: var(--color-bg-page); color: var(--color-text-regular); line-height: 1.6; word-break: break-word; overflow-wrap: anywhere; }
.reasoning :deep(pre) { overflow: auto; padding: 10px; border-radius: 4px; background: var(--code-bg-elev); color: var(--code-text); }
.reasoning :deep(code) { padding: 1px 4px; border-radius: 3px; background: var(--color-bg-hover); font-family: Consolas, Monaco, monospace; }
.reasoning :deep(pre code) { padding: 0; background: transparent; }
.reasoning :deep(h1), .reasoning :deep(h2), .reasoning :deep(h3) { margin: 8px 0; color: var(--color-text-primary); }

.error-box { margin-top: 10px; padding: 10px 12px; border: 1px solid #fbc4c4; border-radius: 4px; background: #fef0f0; }
.error-text { color: #f56c6c; font-size: 13px; line-height: 1.5; margin-bottom: 8px; word-break: break-all; }

.empty-box { flex: 1; min-height: 360px; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 10px; border: 1px dashed var(--color-border-base); border-radius: 4px; background: var(--color-bg-page); }
.empty-text { margin: 0; color: var(--color-text-secondary); font-size: 13px; }
.empty-sub { margin: 0; color: var(--color-text-placeholder, #909399); font-size: 12px; }

.card-summary { margin: 0 0 8px; font-size: 12px; color: var(--color-text-secondary); }
.card-summary-warn { color: #e6a23c; }
.card-list { flex: 1; min-height: 360px; max-height: 420px; overflow: auto; display: flex; flex-direction: column; gap: 8px; }
.replace-card { padding: 10px 12px; border: 1px solid var(--color-border-base); border-radius: 4px; background: var(--color-bg-container); transition: border-color 0.2s, background 0.2s; }
.replace-card.is-on { border-color: #409eff; background: #f4f8ff; }
.replace-card.is-choice { border-style: dashed; }
.card-opt-tag { margin-right: 6px; padding: 0 5px; border-radius: 3px; font-size: 11px; line-height: 16px; }
.card-opt-tag.is-case { background: color-mix(in srgb, var(--color-success) 18%, transparent); color: var(--color-success); }
.card-opt-tag.is-env { background: color-mix(in srgb, var(--color-info) 16%, transparent); color: var(--color-text-secondary); }
.steps-hint.is-warn { color: #e6a23c; }
.card-head { display: flex; align-items: center; gap: 8px; }
.card-literal { flex: 1; min-width: 0; font-family: Consolas, Monaco, monospace; font-size: 13px; color: var(--color-text-primary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.card-body { display: flex; align-items: center; gap: 6px; margin-top: 6px; }
.card-arrow { color: var(--color-text-secondary); }
.card-var { flex: 1; min-width: 0; }
.card-var :deep(.el-select__wrapper) { font-family: Consolas, Monaco, monospace; font-size: 12px; }
.card-count { font-size: 12px; color: var(--color-text-secondary); flex-shrink: 0; }
.card-lines { margin-top: 6px; display: flex; flex-direction: column; gap: 2px; }
.card-line { font-size: 12px; color: var(--color-text-secondary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

.hit-count { font-size: 12px; color: var(--color-text-secondary); }
.preview-editor { flex: 1; }
.preview-editor :deep(.cm-content) { font-size: 13px; }
.steps-hint { margin: 8px 0 0; font-size: 12px; color: var(--color-text-secondary); }
.ctx-readonly {
  margin-top: 10px;
  padding: 8px 10px;
  border-radius: var(--border-radius-base);
  background: var(--el-color-primary-light-9);
  font-size: 12px;
  line-height: 1.6;
  color: var(--color-text-secondary);
}
.ctx-readonly-title { margin-bottom: 4px; font-weight: 600; color: var(--el-color-primary); }
.ctx-readonly-item { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.footer-status { margin-right: 12px; color: var(--color-text-secondary); font-size: 13px; }

@media (max-width: 1200px) {
  .workbench { grid-template-columns: 1fr; }
  .reasoning, .card-list { max-height: 300px; min-height: 220px; }
  .empty-box { min-height: 200px; }
}
</style>
