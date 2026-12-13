<template>
  <div ref="rootRef" class="pi-wrap">
    <!-- 有变量树且非密码框：用 el-autocomplete（属性透传给内部 el-input），在未闭合的 ${ 内逐级给出候选 -->
    <el-autocomplete
      v-if="suggestOn"
      ref="acRef"
      :model-value="modelValue"
      value-key="apply"
      :fetch-suggestions="fetchSuggestions"
      :trigger-on-focus="false"
      :debounce="0"
      hide-loading
      popper-class="pi-suggest"
      :placeholder="placeholder"
      :type="type"
      :disabled="disabled"
      :readonly="readonly"
      :clearable="clearable"
      :autocomplete="autocomplete"
      :size="size"
      @update:model-value="onInput"
      @select="onSelect"
    >
      <template v-if="names.length" #suffix>
        <span
          ref="dotRef"
          class="pi-dot"
          :class="`is-${worst}`"
          title="查看占位符来源"
          @click.stop="showSources"
        ></span>
      </template>
      <template #default="{ item }">
        <div class="pi-sg">
          <span v-if="item.source" class="pi-sg-tag" :class="`is-${item.source}`">{{ sourceLabel(item.source) }}</span>
          <code class="pi-sg-name">{{ item.label }}</code>
          <span v-if="item.kind !== 'special'" class="pi-sg-tag" :class="`is-${item.kind}`">{{ kindLabel(item.kind) }}</span>
          <span v-if="item.kind === 'special'" class="pi-sg-value">打开全景变量树，搜索后点叶子插入</span>
          <span v-else-if="item.value !== undefined" class="pi-sg-value" :title="item.value">{{ item.value || '（空值）' }}</span>
          <span v-else class="pi-sg-value">{{ item.path }}</span>
        </div>
      </template>
    </el-autocomplete>
    <el-input
      v-else
      :model-value="modelValue"
      :placeholder="placeholder"
      :type="type"
      :disabled="disabled"
      :readonly="readonly"
      :clearable="clearable"
      :show-password="showPassword"
      :autocomplete="autocomplete"
      :size="size"
      @update:model-value="onInput"
    >
      <template v-if="names.length" #suffix>
        <span
          ref="dotRef"
          class="pi-dot"
          :class="`is-${worst}`"
          title="查看占位符来源"
          @click.stop="showSources"
        ></span>
      </template>
    </el-input>
    <!-- 来源列表：挂在 body，点弹层外任意位置 / 滚动 / Esc 关闭 -->
    <Teleport to="body">
      <div
        v-if="popover.visible"
        ref="popoverEl"
        class="pi-popover"
        :style="{ left: popover.left + 'px', top: popover.top + 'px' }"
      >
        <PlaceholderPopover :names="names" :resolution="resolution" :environment-name="environmentName" @rewrite="onRewrite" />
      </div>
    </Teleport>
    <!-- 登录方式等项目级共享字段只能引用环境变量：出现 ${case.…} 时提示（不拦截保存） -->
    <div v-if="envOnly && hasCaseRef" class="pi-warn">登录方式只能引用环境变量：${{ '{' + caseRefName + '}' }} 执行时将原样输出</div>
    <!-- 联想列表里"展示全部变量…"打开的全景选择器 -->
    <VariablePickerDialog
      v-model="pickerVisible"
      :variables="variables ?? null"
      :environment-name="environmentName"
      @pick="onPickPath"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import PlaceholderPopover from '@/components/common/PlaceholderPopover.vue'
import VariablePickerDialog from '@/components/common/VariablePickerDialog.vue'
import {
  completePlaceholder,
  placeholderNames,
  placeholderQueryAt,
  placeholderStatusOf,
  replacePathAt,
  suggestPaths,
  SHOW_ALL_LABEL,
  VARIABLE_SOURCE_LABEL,
  rewritePlaceholder,
  type PlaceholderStatus,
  type PathCandidate,
  type VariableSourcePrefix,
} from '@/utils/placeholder'
import { useAnchoredPopover } from '@/composables/useAnchoredPopover'
import type { JsonValue } from '@/utils/variableTree'
import type { PlaceholderResolution } from '@/types'

/** 联想候选项：apply 为选中后输入框的完整内容（el-autocomplete 按此字段回填），caret 为回填后的光标位置 */
interface SuggestItem {
  label: string
  /** special = 列表最上方的"展示全部变量…"（不插入文本，打开全景选择器） */
  kind: PathCandidate['kind'] | 'special'
  path: string
  value?: string
  /** 所属变量组（用例变量 / 环境变量） */
  source?: VariableSourcePrefix
  apply: string
  caret: number
}

const sourceLabel = (source: VariableSourcePrefix) => VARIABLE_SOURCE_LABEL[source]

/**
 * 占位符感知输入框：el-input + 右侧状态点。
 * 原生 el-input 无法对子串做 hover，这里以状态点 + 弹层列出字段内每个占位符的来源作为等价体验。
 * 传入 variables（当前环境的嵌套变量树）时启用联想补全：`${贷款[0].` 之后逐级给出候选，
 * 对象自动续 "."、数组自动续 "["、叶子自动闭合 "}"；密码框不启用。
 * 用于登录方式字段、用例测试地址、YAML 表单的指令 / 值 / URL。
 */
const props = withDefaults(defineProps<{
  modelValue?: string
  placeholder?: string
  type?: string
  disabled?: boolean
  readonly?: boolean
  clearable?: boolean
  showPassword?: boolean
  autocomplete?: string
  size?: 'small' | 'default' | 'large'
  resolution?: PlaceholderResolution | null
  environmentName?: string | null
  /** 当前环境的嵌套变量树（或带 case / env 来源的虚拟变量树）；不传（undefined）则不启用补全 */
  variables?: JsonValue | null
  /** 仅允许引用环境变量的字段（登录方式）：出现 ${case.…} 时给出提示 */
  envOnly?: boolean
}>(), {
  modelValue: '',
  placeholder: '',
  type: 'text',
  disabled: false,
  readonly: false,
  clearable: false,
  showPassword: false,
  autocomplete: 'off',
  size: 'default',
  resolution: null,
  environmentName: null,
  envOnly: false,
})

const emit = defineEmits<{ (e: 'update:modelValue', value: string): void }>()

const rootRef = ref<HTMLElement | null>(null)
const dotRef = ref<HTMLElement | null>(null)
const acRef = ref<any>(null)
// 状态点右侧对齐的来源列表弹层
const { el: popoverEl, state: popover, open: openPopover, close: closePopover } = useAnchoredPopover<null>()

const names = computed(() => placeholderNames(props.modelValue || ''))
const worst = computed<PlaceholderStatus>(() => {
  const statuses = names.value.map((n) => placeholderStatusOf(n, props.resolution))
  if (statuses.includes('invalid')) return 'invalid'
  if (statuses.includes('unresolved')) return 'unresolved'
  return 'ok'
})

const kindLabel = (kind: PathCandidate['kind'] | 'special') =>
  kind === 'special' ? '' : kind === 'object' ? '对象' : kind === 'array' ? '数组' : '变量'

const suggestOn = computed(() =>
  props.variables !== undefined && !props.showPassword && props.type !== 'password' && !props.readonly && !props.disabled)

/** 光标所在的输入框原生元素（补全后要把光标放回右括号之后） */
const nativeInput = (): HTMLInputElement | null => {
  const fromAc = acRef.value?.inputRef?.ref as HTMLInputElement | undefined
  return fromAc ?? (rootRef.value?.querySelector('input') as HTMLInputElement | null) ?? null
}

/** 按光标处正在输入的路径片段给出候选；queryString 为输入框最新内容（props 此时可能还落后一个字符） */
const fetchSuggestions = (queryString: string, cb: (items: SuggestItem[]) => void) => {
  const value = queryString || props.modelValue || ''
  const caret = nativeInput()?.selectionStart ?? value.length
  const ctx = placeholderQueryAt(value.slice(0, caret))
  if (!ctx) { cb([]); return }
  const items: SuggestItem[] = [{
    // 列表最上方：全景展示当前环境的全部变量（点叶子插入完整路径）
    label: SHOW_ALL_LABEL,
    kind: 'special',
    path: '',
    apply: value,
    caret,
  }]
  items.push(...suggestPaths(props.variables ?? null, ctx).map((c) => {
    const done = completePlaceholder(value, caret, c)
    return { label: c.label, kind: c.kind, path: c.path, value: c.value, source: c.source, apply: done ? done.value : value, caret: done ? done.caret : caret }
  }))
  cb(items)
}

/** 字段里第一个未转义的 ${case.…} 引用（不含 ${}） */
const caseRefName = computed(() => {
  const m = /\$\{(case\.[^}\n]{1,200})\}/.exec(props.modelValue || '')
  return m ? m[1] : ''
})
const hasCaseRef = computed(() => props.envOnly && !!caseRefName.value)

/** 解析链卡片的"改写"：把文本里的 ${name} 换成 ${target} */
const onRewrite = (name: string, target: string) => {
  emit('update:modelValue', rewritePlaceholder(props.modelValue || '', name, target))
  closePopover()
}

/** 打开全景选择器时记下光标：选中后用完整路径替换 `${` 之后的全部内容 */
let pickerCaret = 0
const pickerVisible = ref(false)

const onSelect = (item: SuggestItem) => {
  if (item.kind === 'special') {
    pickerCaret = nativeInput()?.selectionStart ?? (props.modelValue || '').length
    pickerVisible.value = true
    return
  }
  // el-autocomplete 已按 apply 回填内容；把光标放到补全结果之后，便于继续输入
  nextTick(() => {
    const input = nativeInput()
    if (!input) return
    input.focus()
    if (input.value !== item.apply) input.value = item.apply
    input.setSelectionRange(item.caret, item.caret)
    // 对象补完 "."、数组补完 "[" 后继续给出下一级候选：模拟一次输入事件，
    // 走与手打字符完全相同的链路（el-autocomplete 只在 input 事件里取数据）
    if (item.kind !== 'leaf') input.dispatchEvent(new Event('input'))
  })
}

/** 全景选择器选中叶子：整段替换占位符内容并补右括号 */
const onPickPath = (path: string) => {
  const applied = replacePathAt(props.modelValue || '', pickerCaret, path)
  if (!applied) return
  emit('update:modelValue', applied.value)
  nextTick(() => {
    const input = nativeInput()
    if (!input) return
    if (input.value !== applied.value) input.value = applied.value
    input.focus()
    input.setSelectionRange(applied.caret, applied.caret)
  })
}

const showSources = () => {
  if (!dotRef.value) return
  // 按下状态点时共享逻辑已先行收起旧弹层，这里只需重新打开
  openPopover(null, dotRef.value.getBoundingClientRect(), 'end')
}

// 字段内容变化后占位符集合可能改变，旧弹层内容随之失效：直接收起
watch(names, () => closePopover())

const onInput = (v: string | number) => emit('update:modelValue', String(v ?? ''))
</script>

<style scoped lang="scss">
.pi-wrap {
  width: 100%;
}
.pi-warn {
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--color-warning);
  word-break: break-all;
}
.pi-dot {
  display: inline-block;
  width: 10px;
  height: 10px;
  border-radius: 50%;
  cursor: pointer;
  vertical-align: middle;
  box-shadow: 0 0 0 2px rgba(255, 255, 255, 0.8);
  &.is-ok { background: var(--el-color-primary); }
  &.is-unresolved { background: var(--color-warning); }
  &.is-invalid { background: var(--color-danger); }
}
.pi-popover {
  position: fixed;
  z-index: 9999;
  width: 380px;
  max-width: calc(100vw - 16px);
  background: var(--color-bg-card);
  border: 1px solid var(--color-border-base);
  border-radius: 6px;
  padding: 10px 12px;
  box-shadow: var(--shadow-dark);
  max-height: 70vh;
  overflow: auto;
}
/* 联想下拉（挂在 body，需全局样式）：名称 + 类型标签 + 取值 */
:global(.pi-suggest) {
  .el-autocomplete-suggestion__list li {
    height: auto;
    line-height: 20px;
    padding: 7px 16px;
  }
}
.pi-sg {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.pi-sg-name {
  flex: 0 0 auto;
  font-family: Consolas, 'Courier New', monospace;
  color: var(--color-text-primary);
}
.pi-sg-tag {
  flex: 0 0 auto;
  padding: 0 5px;
  border-radius: 3px;
  font-size: 11px;
  line-height: 16px;
  &.is-object { background: color-mix(in srgb, var(--color-info) 16%, transparent); color: var(--color-text-secondary); }
  &.is-array { background: color-mix(in srgb, var(--color-warning) 16%, transparent); color: var(--color-warning-text); }
  &.is-leaf { background: color-mix(in srgb, var(--color-primary) 14%, transparent); color: var(--color-primary-text); }
  /* 来源标签：用例变量 / 环境变量 */
  &.is-case { background: color-mix(in srgb, var(--color-success) 18%, transparent); color: var(--color-success); }
  &.is-env { background: color-mix(in srgb, var(--color-info) 16%, transparent); color: var(--color-text-secondary); }
}
.pi-sg-value {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--color-text-secondary);
  font-size: 12px;
}
</style>
