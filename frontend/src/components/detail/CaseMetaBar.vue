<template>
  <header class="meta-bar">
    <!-- 第一行：整行展示用例名称；名称前复制按钮复制用例 ID（页面不再展示 ID） -->
    <div class="title-row">
      <el-tooltip content="复制用例 ID" placement="top" :show-after="300">
        <button type="button" class="copy-id-btn" aria-label="复制用例 ID" @click="copyId">
          <el-icon><CopyDocument /></el-icon>
        </button>
      </el-tooltip>
      <el-input
        v-if="editingName"
        ref="nameInputRef"
        v-model="nameDraft"
        class="name-input"
        @blur="commitName"
        @keydown.enter="commitName"
        @keydown.esc="cancelName"
      />
      <h1
        v-else
        class="case-name"
        :title="`${detail.name || '未命名用例'}（点击修改用例名称）`"
        @click="startEditName"
      >
        {{ detail.name || '未命名用例' }}
      </h1>
    </div>

    <!-- 第二行起：全部操作按钮（登录选项 / 环境选择 / 执行配置 …） -->
    <div class="ops-row">
      <el-tooltip content="切换当前用例的登录账户；也可打开登录方式管理新建或修改登录方式" placement="top" :show-after="300">
        <div class="ctl login-ctl">
          <span class="ctl-label">登录选项</span>
          <el-select
            :model-value="loginMethodId"
            class="login-select"
            :loading="loginLoading"
            placeholder="免登录"
            popper-class="login-select-popper"
            @change="onLoginChange"
          >
            <el-option value="" :label="loginEmptyLabel" />
            <el-option v-for="m in loginOptions" :key="m.id" :value="m.id" :label="m.label">
              <div class="login-opt">
                <span class="login-opt-label">{{ m.label }}</span>
                <span class="cache-tag" :class="m.cacheStatus === 'cached' ? 'is-cached' : 'is-uncached'">
                  {{ m.cacheStatus === 'cached' ? '已缓存' : '未缓存' }}
                </span>
              </div>
            </el-option>
            <el-option value="__MANAGE__" class="login-manage-option">
              <span class="login-option-new"><el-icon><Setting /></el-icon>登录方式管理…</span>
            </el-option>
          </el-select>
        </div>
      </el-tooltip>

      <el-tooltip content="环境选择仅对本用例生效；${env.路径} 从所选环境取值，${case.路径} 取用例变量" placement="top" :show-after="300">
        <div class="ctl env-ctl">
          <span class="ctl-label">环境选择</span>
          <EnvironmentSelect
            :model-value="environmentId"
            :project-id="detail.projectId"
            width="128px"
            placeholder="不使用"
            @update:model-value="emit('update:environmentId', $event)"
          />
        </div>
      </el-tooltip>

      <el-tooltip content="配置该用例的执行方式、登录账户、执行模式、浏览器与定位精度" placement="top" :show-after="300">
        <el-button @click="emit('config')">执行配置</el-button>
      </el-tooltip>
      <el-tooltip content="查看和编辑当前用例的变量（在右侧抽屉中打开）" placement="top" :show-after="300">
        <el-button class="vars-btn" @click="emit('open-vars')">
          用例变量
          <span v-if="caseVarCount" class="vars-count">{{ caseVarCount }}</span>
          <i v-if="caseVarsDirty" class="vars-dirty" title="用例变量有未保存的修改" />
        </el-button>
      </el-tooltip>
      <el-tooltip :content="running ? '用例正在执行中' : '按已保存的执行配置直接执行'" placement="top" :show-after="300">
        <el-button type="primary" :loading="running" :disabled="running" @click="emit('execute')">
          {{ running ? '执行中' : '执行' }}
        </el-button>
      </el-tooltip>
      <el-tooltip v-if="running" content="停止当前执行任务" placement="top" :show-after="300">
        <el-button type="danger" plain @click="emit('stop')">停止</el-button>
      </el-tooltip>
      <el-tooltip :content="dirty ? '有未保存的修改' : '保存当前用例的修改'" placement="top" :show-after="300">
        <el-button :loading="saving" class="save-btn" @click="emit('save')">
          保存
          <i v-if="dirty" class="dirty-dot" />
        </el-button>
      </el-tooltip>
      <el-tooltip v-if="hasRecentReport" content="查看最近一次执行的步骤与截图" placement="top" :show-after="300">
        <el-button @click="emit('view-steps')">查看测试记录</el-button>
      </el-tooltip>
      <el-tooltip content="查看测试地址、测试描述、脚本按当前环境替换占位符后的内容" placement="top" :show-after="300">
        <el-button @click="emit('preview')">替换预览</el-button>
      </el-tooltip>
      <el-button @click="emit('view-cache')">查看缓存</el-button>
    </div>

    <div v-if="running" class="progress"><i /></div>
  </header>
</template>

<script setup lang="ts">
import { nextTick, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { CopyDocument, Setting } from '@element-plus/icons-vue'
import type { TestCase } from '@/types'
import EnvironmentSelect from '@/components/env/EnvironmentSelect.vue'

export interface LoginOption {
  id: string
  label: string
  cacheStatus?: 'cached' | 'uncached' | ''
}

/**
 * 用例详情主区顶部：第一行整行展示用例名称（内联编辑，名称前复制用例 ID）；
 * 第二行起为全部操作按钮：登录选项（下拉）/ 环境选择（下拉）/ 执行配置 / 用例变量 / 执行 / 保存 / 查看测试记录 / 替换预览 / 查看缓存。
 */
const props = withDefaults(defineProps<{
  detail: TestCase
  running?: boolean
  saving?: boolean
  dirty?: boolean
  hasRecentReport?: boolean
  environmentId?: string | null
  caseVarCount?: number
  caseVarsDirty?: boolean
  loginMethodId?: string
  loginOptions?: LoginOption[]
  loginEmptyLabel?: string
  loginLoading?: boolean
}>(), {
  running: false,
  saving: false,
  dirty: false,
  hasRecentReport: false,
  environmentId: null,
  caseVarCount: 0,
  caseVarsDirty: false,
  loginMethodId: '',
  loginOptions: () => [],
  loginEmptyLabel: '免登录',
  loginLoading: false,
})

const emit = defineEmits<{
  (e: 'save'): void
  (e: 'execute'): void
  (e: 'stop'): void
  (e: 'view-steps'): void
  (e: 'config'): void
  (e: 'preview'): void
  (e: 'view-cache'): void
  (e: 'rename', name: string): void
  (e: 'update:environmentId', value: string | null): void
  (e: 'open-vars'): void
  (e: 'select-login', value: string): void
  (e: 'manage-login'): void
}>()

const onLoginChange = (value: string) => {
  if (value === '__MANAGE__') {
    emit('manage-login')
    return
  }
  emit('select-login', value)
}

// ── 复制用例 ID ──
const copyId = async () => {
  if (!props.detail.id) return
  try {
    await navigator.clipboard.writeText(props.detail.id)
    ElMessage.success('用例 ID 已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选择')
  }
}

// ── 名称内联编辑 ──
const editingName = ref(false)
const nameDraft = ref('')
const nameInputRef = ref<{ focus: () => void }>()

const startEditName = () => {
  nameDraft.value = props.detail.name || ''
  editingName.value = true
  nextTick(() => nameInputRef.value?.focus())
}

const commitName = () => {
  editingName.value = false
  const next = nameDraft.value.trim()
  if (!next || next === (props.detail.name || '')) return
  emit('rename', next)
}

const cancelName = () => {
  editingName.value = false
  nameDraft.value = props.detail.name || ''
}
</script>

<style scoped lang="scss">
.meta-bar {
  position: relative;
  flex: 0 0 auto;
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 12px 18px;
  background: var(--color-bg-card);
  border-bottom: 1px solid var(--color-border-base);
}

.title-row {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.copy-id-btn {
  flex: 0 0 auto;
  display: grid;
  place-items: center;
  width: 28px;
  height: 28px;
  border: 1px solid var(--color-border-base);
  border-radius: 7px;
  background: var(--color-bg-card);
  color: var(--color-text-secondary);
  cursor: pointer;
  transition: all var(--duration-fast) var(--ease-standard);

  .el-icon { font-size: 15px; }

  &:hover {
    border-color: var(--color-primary-border);
    color: var(--color-primary-text);
    background: var(--color-primary-soft);
  }
}

.case-name {
  flex: 1;
  min-width: 0;
  margin: 0;
  padding: 2px 5px;
  margin-left: -5px;
  font-size: 18px;
  font-weight: 600;
  letter-spacing: -0.35px;
  line-height: 1.4;
  color: var(--color-text-primary);
  border-radius: 5px;
  cursor: text;
  white-space: normal;
  overflow-wrap: anywhere;
  transition: all var(--duration-fast) var(--ease-standard);

  &:hover { background: var(--color-bg-page); }
}

.name-input {
  flex: 1;
  min-width: 0;
}

.ops-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;

  :deep(.el-button) {
    padding-left: 10px;
    padding-right: 10px;
  }

  :deep(.el-button + .el-button) { margin-left: 0; }
}

.ctl {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.ctl-label {
  flex: 0 0 auto;
  font-size: 11px;
  color: var(--color-text-secondary);
  white-space: nowrap;
}

.login-select { width: 170px; }

.login-opt {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.login-opt-label {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.login-option-new {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--color-primary);
  font-weight: 500;
}

.vars-count {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 16px;
  height: 16px;
  padding: 0 4px;
  margin-left: 4px;
  border-radius: 8px;
  background: var(--color-bg-hover);
  font-size: 10.5px;
  line-height: 1;
  color: var(--color-text-secondary);
}

.vars-dirty {
  display: inline-block;
  width: 5px;
  height: 5px;
  margin-left: 4px;
  border-radius: 50%;
  background: var(--color-warning);
  vertical-align: middle;
}

.save-btn {
  position: relative;

  .dirty-dot {
    position: absolute;
    top: 5px;
    right: 5px;
    width: 6px;
    height: 6px;
    border-radius: 50%;
    background: var(--color-danger);
    box-shadow: 0 0 0 1px var(--color-bg-card);
  }
}

.progress {
  position: absolute;
  left: 0;
  right: 0;
  bottom: -1px;
  height: 2px;
  overflow: hidden;

  i {
    display: block;
    height: 100%;
    width: 40%;
    background: linear-gradient(90deg, var(--color-primary), var(--color-cyan));
    animation: slide 1.4s ease-in-out infinite;
  }
}

@keyframes slide {
  0% { transform: translateX(-100%); }
  100% { transform: translateX(280%); }
}
</style>
