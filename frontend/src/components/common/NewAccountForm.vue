<template>
  <div class="login-form login-new-form">
    <div class="login-field-row">
      <span class="login-field-label">登录类型</span>
      <el-radio-group :model-value="modelValue.type" class="login-field-input" @update:model-value="patch({ type: $event as LoginMethodType })">
        <el-radio label="cas">CAS 登录</el-radio>
        <el-radio label="local">本地登录</el-radio>
      </el-radio-group>
    </div>
    <div class="login-field-row">
      <span class="login-field-label">登录网址</span>
      <PlaceholderInput
        :model-value="modelValue.loginUrl"
        :placeholder="defaultLoginUrl ? '默认取执行环境的地址，可修改' : '例如：https://sso.example.com/login'"
        class="login-field-input"
        :variables="variables"
        :resolution="resolution"
        :environment-name="environmentName"
        env-only
        @update:model-value="patch({ loginUrl: $event })"
      />
    </div>
    <div class="login-field-row">
      <span class="login-field-label">账号</span>
      <PlaceholderInput
        :model-value="modelValue.username"
        placeholder="登录账号（可用参数占位符引用环境变量）"
        class="login-field-input"
        :variables="variables"
        :resolution="resolution"
        :environment-name="environmentName"
        env-only
        @update:model-value="patch({ username: $event })"
      />
    </div>
    <div class="login-field-row">
      <span class="login-field-label">密码</span>
      <PlaceholderInput
        :model-value="modelValue.password"
        placeholder="登录密码"
        show-password
        class="login-field-input"
        :resolution="resolution"
        :environment-name="environmentName"
        env-only
        @update:model-value="patch({ password: $event })"
      />
    </div>
    <div v-for="(step, si) in modelValue.extraSteps" :key="si" class="login-form login-extra-step">
      <div class="login-field-row">
        <span class="login-field-label">动态值类型</span>
        <el-select :model-value="step.valueType" placeholder="请选择动态值" class="login-field-input" @update:model-value="patchStep(si, { valueType: $event })">
          <el-option v-for="opt in DYNAMIC_VALUE_OPTIONS" :key="opt" :label="opt" :value="opt" />
        </el-select>
      </div>
      <div v-if="step.valueType === '自定义'" class="login-field-row">
        <span class="login-field-label">自定义名称</span>
        <el-input :model-value="step.customName" placeholder="请输入动态值名称" class="login-field-input" @update:model-value="patchStep(si, { customName: $event })" />
      </div>
      <div class="login-field-row">
        <span class="login-field-label">补充步骤</span>
        <el-input :model-value="step.desc" placeholder="该动态值的处理步骤，如：识别图形验证码并填入" class="login-field-input" @update:model-value="patchStep(si, { desc: $event })" />
        <el-button type="danger" link @click="removeStep(si)">删除</el-button>
      </div>
    </div>
    <el-button type="primary" link @click="addStep">
      <el-icon><Plus /></el-icon>新增补充步骤
    </el-button>
    <div v-if="showSave" class="login-new-actions">
      <el-button type="primary" :loading="saving" @click="emit('save')">确认保存</el-button>
      <slot name="save-tip">
        <span class="field-tip">保存后自动选中（角色名默认为账号）</span>
      </slot>
    </div>
  </div>
</template>

<script setup lang="ts">
import { watch } from 'vue'
import { Plus } from '@element-plus/icons-vue'
import PlaceholderInput from './PlaceholderInput.vue'
import type { LoginMethodType } from '@/api/cases'
import type { PlaceholderResolution } from '@/types'
import type { JsonValue } from '@/utils/variableTree'
import type { NewAccountExtraStep, NewAccountFormData } from '@/utils/newLoginAccount'

/**
 * 新建登录账户的内联表单（创建页与执行确认框共用）。
 * 选了执行环境时登录网址默认带出环境地址；用户没填或仍等于上一个环境地址时，随环境切换而更新。
 * 表单只负责编辑，是否立即保存由调用方决定（showSave + save 事件，或在确认时统一保存）。
 */
const props = withDefaults(defineProps<{
  modelValue: NewAccountFormData
  /** 已选执行环境的地址；有值时作为登录网址的默认值 */
  defaultLoginUrl?: string | null
  /** 当前环境的嵌套变量树（传入后账号 / 网址输入框启用占位符联想） */
  variables?: JsonValue | null
  resolution?: PlaceholderResolution | null
  environmentName?: string | null
  /** 是否显示「确认保存」按钮（创建页立即保存）；确认框在「确认执行」时统一保存，不显示 */
  showSave?: boolean
  saving?: boolean
}>(), {
  defaultLoginUrl: null,
  resolution: null,
  environmentName: null,
  showSave: false,
  saving: false,
})

const emit = defineEmits<{
  (e: 'update:modelValue', v: NewAccountFormData): void
  (e: 'save'): void
}>()

const DYNAMIC_VALUE_OPTIONS = ['图形验证码', '短信验证码', '滑块验证', '邮件验证码', '自定义']

const patch = (over: Partial<NewAccountFormData>) => emit('update:modelValue', { ...props.modelValue, ...over })
const patchStep = (index: number, over: Partial<NewAccountExtraStep>) => patch({
  extraSteps: props.modelValue.extraSteps.map((s, i) => (i === index ? { ...s, ...over } : s)),
})
const addStep = () => patch({ extraSteps: [...props.modelValue.extraSteps, { valueType: '', customName: '', desc: '' }] })
const removeStep = (index: number) => patch({ extraSteps: props.modelValue.extraSteps.filter((_, i) => i !== index) })

watch(() => props.defaultLoginUrl, (url, previous) => {
  const target = (url || '').trim()
  if (!target) return
  const current = props.modelValue.loginUrl.trim()
  if (!current || current === (previous || '').trim()) patch({ loginUrl: target })
}, { immediate: true })
</script>
