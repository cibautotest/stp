<template>
  <el-dialog
    :model-value="modelValue"
    title="AI 参数化"
    width="860px"
    append-to-body
    :close-on-click-modal="false"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
    @closed="abortAi"
  >
    <div v-loading="connecting" class="pz-body">
      <div class="pz-row">
        <span class="pz-label">执行环境</span>
        <el-tag v-if="proposal?.environmentName" type="primary" effect="plain">{{ proposal?.environmentName }}</el-tag>
        <span v-else class="pz-muted">{{ environmentId ? '—' : '未选择' }}</span>
        <span class="pz-muted pz-hint">只替换能对上环境变量的数据；其余保持原文</span>
      </div>
      <el-alert v-if="error" type="error" :closable="false" show-icon class="pz-alert" :title="error" />

      <!-- 执行过程：阶段时间线 + 发给 AI 的变量 + AI 思考过程 + AI 映射与校验结论 -->
      <div v-if="started && !error" class="pz-process">
        <div class="pz-process-head" @click="processOpen = !processOpen">
          <span class="chev" :class="{ open: processOpen }">▶</span>
          <span>执行过程</span>
          <span class="pz-muted">{{ processSummary }}</span>
          <span v-if="aiRunning" class="pz-timer">AI 已等待 {{ elapsed }} 秒</span>
        </div>
        <div v-show="processOpen" class="pz-process-body">
          <div class="pz-steps">
            <div v-for="s in steps" :key="s.key" class="pz-step" :class="'is-' + s.status">
              <span class="pz-step-dot">{{ stepIcon(s.status) }}</span>
              <span class="pz-step-title">{{ s.title }}</span>
              <span class="pz-step-detail">{{ s.detail }}</span>
            </div>
          </div>
          <div v-if="variables.length" class="pz-vars">
            <div class="pz-sub">发给 AI 的变量（{{ variables.length }} 个；值只对已出现在描述中的变量附带）</div>
            <el-tag
              v-for="v in variables"
              :key="v.name"
              size="small"
              :type="v.valueIncluded ? 'success' : 'info'"
              effect="plain"
              disable-transitions
              class="pz-var-tag"
            >{{ v.name }}<template v-if="v.valueIncluded"> · 含值</template></el-tag>
          </div>
          <div v-if="reasoning || aiRunning" class="pz-block">
            <div class="pz-sub">AI 思考过程<span v-if="!reasoning" class="pz-muted">（模型尚未输出思考内容…）</span></div>
            <pre ref="reasoningBox" class="pz-reasoning">{{ reasoning }}</pre>
          </div>
          <div v-if="verdicts.length || aiError" class="pz-block">
            <div class="pz-sub">AI 返回的映射与校验结论</div>
            <el-alert v-if="aiError" type="warning" :closable="false" show-icon :title="`AI 不可用：${aiError}。仅精确匹配可用。`" />
            <el-table v-if="verdicts.length" :data="verdicts" size="small" max-height="220">
              <el-table-column label="类型" width="96">
                <template #default="{ row }">{{ row.type === 'disambiguate' ? '同值选变量' : '语义映射' }}</template>
              </el-table-column>
              <el-table-column label="变量" prop="variable" width="150">
                <template #default="{ row }"><code>{{ row.variable ? '${' + row.variable + '}' : '—' }}</code></template>
              </el-table-column>
              <el-table-column label="原文片段" prop="text" show-overflow-tooltip />
              <el-table-column label="结论" min-width="200">
                <template #default="{ row }">
                  <el-tag v-if="row.accepted" size="small" type="success" disable-transitions>采纳</el-tag>
                  <template v-else><el-tag size="small" type="danger" disable-transitions>丢弃</el-tag><span class="pz-reason">{{ row.reason }}</span></template>
                </template>
              </el-table-column>
            </el-table>
          </div>
        </div>
      </div>

      <!-- 替换候选：精确匹配到达即可勾选；语义替换在 AI 完成后追加 -->
      <div v-if="!error && complete && !groups.length" class="pz-empty">
        {{ stopped ? '已停止 AI，且精确匹配没有发现可参数化的内容' : '未发现可参数化的内容（所选环境的变量值没有出现在描述中）' }}
      </div>
      <div v-for="g in groups" :key="g.item.id" class="pz-group" :class="{ 'pz-semantic': g.item.kind === 'semantic' }">
        <div class="pz-group-head">
          <el-checkbox
            :model-value="allChecked(g)"
            :indeterminate="someChecked(g) && !allChecked(g)"
            @change="toggleAll(g, $event as boolean)"
          />
          <code class="pz-var">{{ '${' + g.item.variable + '}' }}</code>
          <span class="pz-arrow">←</span>
          <code class="pz-text">{{ g.item.text }}</code>
          <el-tag v-if="g.item.kind === 'disambiguate'" size="small" type="info" effect="plain" disable-transitions>同值多变量</el-tag>
          <el-tag v-else-if="g.item.kind === 'semantic'" size="small" type="warning" effect="plain" disable-transitions>语义替换 · 执行值将变为 {{ g.item.value ?? '（空）' }}</el-tag>
          <el-tag v-else size="small" type="success" effect="plain" disable-transitions>精确匹配</el-tag>
        </div>
        <div v-if="g.item.candidates && g.item.candidates.length > 1" class="pz-candidates">
          候选：
          <el-radio-group :model-value="g.item.variable" size="small" @change="pickCandidate(g, $event as string)">
            <el-radio-button v-for="c in g.item.candidates" :key="c" :label="c">{{ c }}</el-radio-button>
          </el-radio-group>
        </div>
        <div v-for="(row, i) in g.item.occurrences" :key="row.index" class="pz-occ">
          <el-checkbox v-model="g.checked[i]" />
          <span class="pz-line">第 {{ row.line }} 行</span>
          <span class="pz-diff">
            <span>{{ diff(row.before, row.after).prefix }}</span>
            <del>{{ diff(row.before, row.after).removed }}</del>
            <ins>{{ diff(row.before, row.after).added }}</ins>
            <span>{{ diff(row.before, row.after).suffix }}</span>
          </span>
        </div>
      </div>
    </div>
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button v-if="aiRunning" @click="stopAi">停止 AI，仅用精确匹配</el-button>
      <el-button type="primary" :loading="applying" :disabled="!selectedCount || !started" @click="apply">
        应用到 NLP 与 YAML（{{ selectedCount }} 处）
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { applyParameterization, streamParameterization } from '@/api/parameterization'
import type { ParameterizeProposal, ParameterizeVariableInfo, ParameterizeVerdict } from '@/api/parameterization'
import { buildProcessSteps, buildSelections, diffLine, groupProposals, elapsedSeconds } from '@/utils/parameterize'
import type { ParameterizeGroup, ParameterizeProcessState, ProcessStepStatus } from '@/utils/parameterize'

/**
 * NLP 自动参数化的差异确认弹窗（流式）：打开即建立 SSE，过程面板实时展示
 * 阶段时间线（精确匹配 → 发送变量 → AI 思考 → 校验）、发给 AI 的变量、AI 思考原文、AI 映射与校验结论。
 * 精确匹配结果到达即可勾选/应用；语义替换在 AI 完成后追加（默认不勾选）。可随时"停止 AI"，关闭弹窗自动中断。
 */
const props = defineProps<{
  modelValue: boolean
  projectId: string | null | undefined
  environmentId: string | null | undefined
  /** 业务 NLP（不含登录拼接） */
  nlp: string
  /** 已生成的 YAML（可选，应用时同步套用同一批映射） */
  yaml?: string | null
}>()
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  (e: 'apply', payload: { nlp: string; yaml: string | null; yamlReplaced: number }): void
}>()

const connecting = ref(false)
const applying = ref(false)
const error = ref('')
const proposal = ref<ParameterizeProposal | null>(null)
const groups = ref<ParameterizeGroup[]>([])
const processOpen = ref(true)
const reasoningBox = ref<HTMLElement>()

// ── 过程状态 ──
const started = ref(false)
const exactReceived = ref(false)
const variablesReceived = ref(false)
const variables = ref<ParameterizeVariableInfo[]>([])
const aiStartedAt = ref<number | null>(null)
const aiDone = ref(false)
const aiError = ref<string | null>(null)
const verdicts = ref<ParameterizeVerdict[]>([])
const reasoning = ref('')
const stopped = ref(false)
const complete = ref(false)
const now = ref(Date.now())
let timer: ReturnType<typeof setInterval> | null = null
let controller: AbortController | null = null

const aiRunning = computed(() => started.value && !aiDone.value && !stopped.value && !complete.value)
const elapsed = computed(() => elapsedSeconds(aiStartedAt.value, now.value))
const selectedCount = computed(() => groups.value.reduce((n, g) => n + g.checked.filter(Boolean).length, 0))
const diff = diffLine

const processState = computed<ParameterizeProcessState>(() => ({
  started: started.value,
  exactReceived: exactReceived.value,
  exactCount: groups.value.filter(g => g.item.kind !== 'semantic').reduce((n, g) => n + g.item.occurrences.length, 0),
  variablesReceived: variablesReceived.value,
  aiStartedAt: aiStartedAt.value,
  aiDone: aiDone.value,
  aiError: aiError.value,
  verdicts: verdicts.value,
  stopped: stopped.value,
  complete: complete.value,
}))
const steps = computed(() => buildProcessSteps(processState.value, now.value))
const processSummary = computed(() => {
  if (error.value) return '失败'
  if (stopped.value) return '已停止 AI'
  if (aiError.value) return `AI 不可用，仅精确匹配（${steps.value[0].detail}）`
  if (complete.value) {
    const v = verdicts.value
    return `精确匹配 ${steps.value[0].detail}；AI 返回 ${v.length} 条，采纳 ${v.filter(x => x.accepted).length} 条`
  }
  if (exactReceived.value) return `精确匹配 ${steps.value[0].detail}；AI 思考中…`
  return '连接中…'
})
const stepIcon = (s: ProcessStepStatus) => ({ pending: '○', running: '●', done: '✓', error: '✕', skipped: '–' })[s]

const startTimer = () => { stopTimer(); now.value = Date.now(); timer = setInterval(() => { now.value = Date.now() }, 500) }
const stopTimer = () => { if (timer) { clearInterval(timer); timer = null } }

const reset = () => {
  stopTimer()
  abortAi()
  proposal.value = null
  groups.value = []
  processOpen.value = true
  started.value = false
  exactReceived.value = false
  variablesReceived.value = false
  variables.value = []
  aiStartedAt.value = null
  aiDone.value = false
  aiError.value = null
  verdicts.value = []
  reasoning.value = ''
  stopped.value = false
  complete.value = false
  error.value = ''
}

const load = async () => {
  reset()
  if (!props.projectId || !props.environmentId) {
    error.value = '请先为用例选择执行环境'
    return
  }
  connecting.value = true
  controller = new AbortController()
  try {
    const res = await streamParameterization({
      projectId: props.projectId,
      environmentId: props.environmentId,
      nlp: props.nlp.trim(),
    }, {
      exact: items => {
        connecting.value = false
        started.value = true
        exactReceived.value = true
        groups.value = groupProposals({ items }).groups
      },
      variables: list => {
        variablesReceived.value = true
        variables.value = list
        aiStartedAt.value = Date.now()
        startTimer()
      },
      reasoning: delta => {
        reasoning.value += delta
        nextTick(() => { if (reasoningBox.value) reasoningBox.value.scrollTop = reasoningBox.value.scrollHeight })
      },
      ai: payload => {
        aiDone.value = true
        verdicts.value = payload.verdicts || []
        if (payload.error) aiError.value = payload.error
      },
    }, controller.signal)
    proposal.value = res
    complete.value = true
    // 合并最终提案（语义替换追加在末尾），保留用户对已有分组的勾选
    const merged = groupProposals(res).groups
    for (const g of merged) {
      const old = groups.value.find(o => o.item.id === g.item.id || (o.item.text === g.item.text && o.item.kind === g.item.kind))
      if (old) g.checked = old.checked
    }
    groups.value = merged
  } catch (e: any) {
    if (e?.name === 'AbortError') {
      if (!stopped.value) { /* 弹窗关闭：不提示 */ }
      return
    }
    error.value = e?.message || '计算替换候选失败'
  } finally {
    stopTimer()
    connecting.value = false
  }
}

/** 用户主动停止：中断 SSE，保留已到的精确匹配结果，语义替换视为无 */
const stopAi = () => {
  stopped.value = true
  complete.value = true
  aiDone.value = true
  stopTimer()
  controller?.abort()
}
const abortAi = () => { controller?.abort(); controller = null }

watch(() => props.modelValue, (v) => { if (v) load() }, { immediate: true })
onBeforeUnmount(() => { stopTimer(); abortAi() })

const allChecked = (g: ParameterizeGroup) => g.checked.length > 0 && g.checked.every(Boolean)
const someChecked = (g: ParameterizeGroup) => g.checked.some(Boolean)
const toggleAll = (g: ParameterizeGroup, v: boolean) => { g.checked = g.checked.map(() => v) }
const pickCandidate = (g: ParameterizeGroup, variable: string) => {
  g.item.variable = variable
  // 候选变量变化后，对照里的占位符名随之变化（仅展示；替换由后端按 variable 执行）
  g.item.occurrences = g.item.occurrences.map(o => {
    const d = diffLine(o.before, o.after)
    return { ...o, after: d.prefix + '${' + variable + '}' + d.suffix }
  })
}

const apply = async () => {
  const selections = buildSelections(groups.value)
  if (!selections.length) return
  if (aiRunning.value) stopAi()
  applying.value = true
  try {
    const res = await applyParameterization({ nlp: props.nlp.trim(), yamlScript: props.yaml ?? undefined, selections }) as any
    if (props.yaml && !res.yamlReplaced) ElMessage.info('YAML 中未找到对应片段，如需同步请重新生成脚本')
    else ElMessage.success(`已替换 ${res.nlpReplaced} 处${res.yamlReplaced ? `，YAML 同步 ${res.yamlReplaced} 处` : ''}`)
    emit('apply', { nlp: res.nlp, yaml: res.yaml ?? null, yamlReplaced: res.yamlReplaced })
    emit('update:modelValue', false)
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || e?.message || '应用失败')
  } finally {
    applying.value = false
  }
}
</script>

<style scoped lang="scss">
.pz-body { min-height: 160px; }
.pz-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
  font-size: 13px;
}
.pz-label { width: 60px; color: #909399; }
.pz-hint { margin-left: auto; }
.pz-muted { color: #909399; font-size: 12px; }
.pz-alert { margin-bottom: 12px; }
.pz-empty { color: #909399; font-size: 13px; text-align: center; padding: 18px 0; }

.pz-process {
  border: 1px solid #ebeef5;
  border-radius: 6px;
  margin-bottom: 12px;
  background: #fafbfc;
}
.pz-process-head {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  font-size: 13px;
  font-weight: 600;
  color: #303133;
  cursor: pointer;
  user-select: none;
  .chev { color: #909399; font-size: 11px; transition: transform 0.15s; &.open { transform: rotate(90deg); } }
}
.pz-timer { margin-left: auto; color: #e6a23c; font-weight: 500; font-size: 12px; }
.pz-process-body { padding: 4px 12px 10px; border-top: 1px dashed #ebeef5; }
.pz-steps { display: flex; flex-wrap: wrap; gap: 6px 18px; padding: 8px 0 4px; }
.pz-step {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: #909399;
  &.is-running { color: var(--el-color-primary); .pz-step-dot { animation: pz-blink 1s infinite; } }
  &.is-done { color: #67c23a; .pz-step-detail { color: #606266; } }
  &.is-error { color: #f56c6c; .pz-step-detail { color: #f56c6c; } }
  &.is-skipped { color: #c0c4cc; text-decoration: line-through; .pz-step-detail { text-decoration: none; } }
}
@keyframes pz-blink { 50% { opacity: 0.3; } }
.pz-step-title { color: inherit; }
.pz-step-detail { font-size: 12px; }
.pz-sub { font-size: 12px; color: #606266; margin: 8px 0 6px; }
.pz-var-tag { margin: 0 6px 6px 0; }
.pz-block { margin-top: 4px; }
.pz-reasoning {
  margin: 0;
  padding: 8px 10px;
  max-height: 160px;
  overflow: auto;
  border: 1px solid #dcdfe6;
  border-radius: 4px;
  background: #f5f7fa;
  color: #606266;
  font-size: 12px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
  font-family: Consolas, 'Courier New', monospace;
}
.pz-reason { margin-left: 6px; color: #f56c6c; font-size: 12px; }

.pz-group {
  border: 1px solid #ebeef5;
  border-radius: 6px;
  padding: 8px 12px;
  margin-bottom: 10px;
  background: #fff;
  &.pz-semantic { border-color: #f3d19e; background: #fdf6ec; }
}
.pz-group-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  font-size: 13px;
  padding-bottom: 6px;
}
.pz-var { color: var(--el-color-primary); font-weight: 600; }
.pz-text { color: #303133; }
.pz-arrow { color: #909399; }
.pz-desc { color: #909399; font-size: 12px; }
.pz-candidates {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: #606266;
  margin: 0 0 6px 24px;
}
.pz-occ {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 4px 0 4px 12px;
  font-size: 13px;
}
.pz-line { width: 56px; color: #909399; font-size: 12px; flex: none; }
.pz-diff {
  font-family: Consolas, 'Courier New', monospace;
  word-break: break-all;
  del { background: #fef0f0; color: #f56c6c; text-decoration: line-through; padding: 0 2px; border-radius: 3px; }
  ins { background: #f0f9eb; color: #67c23a; text-decoration: none; padding: 0 2px; border-radius: 3px; }
}
code {
  background: #f0f2f5;
  padding: 0 6px;
  border-radius: 3px;
  font-family: Consolas, 'Courier New', monospace;
}
</style>
