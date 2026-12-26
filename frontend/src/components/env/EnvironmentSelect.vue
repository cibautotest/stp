<template>
  <div class="env-select">
    <el-select
      :model-value="modelValue || undefined"
      :placeholder="placeholder"
      :loading="projectStore.environmentsLoading"
      :disabled="disabled"
      clearable
      :style="{ width }"
      popper-class="env-select-popper"
      @change="onChange"
    >
      <el-option
        v-for="env in projectStore.environments"
        :key="env.id"
        :label="env.name"
        :value="env.id"
      />
      <el-option v-if="!projectStore.environments.length" :value="'__none__'" label="未配置环境" disabled />
      <el-option :value="'__config__'" class="env-config-option">
        <span class="env-config-btn"><el-icon><Setting /></el-icon> 环境配置</span>
      </el-option>
    </el-select>
    <EnvironmentConfigDialog v-model="configVisible" :project-id="projectId || ''" @changed="onConfigChanged" />
  </div>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { useProjectStore } from '@/stores/project'
import EnvironmentConfigDialog from './EnvironmentConfigDialog.vue'

/**
 * 环境选择下拉：展示项目下环境名称，选中 / 清除只通过 v-model 回传给调用方（不自动保存）。
 * 用于"给单个用例指定执行环境"这类场景；末尾"环境配置"打开悬浮窗，悬浮窗保存后刷新下拉并 emit('changed')。
 */
const props = withDefaults(defineProps<{
  projectId: string | null | undefined
  modelValue?: string | null
  placeholder?: string
  disabled?: boolean
  /** 下拉宽度，默认 220px；顶部操作区等紧凑位置可传入更窄的值 */
  width?: string
}>(), {
  modelValue: null,
  placeholder: '不使用环境',
  disabled: false,
  width: '220px',
})

const emit = defineEmits<{ (e: 'update:modelValue', v: string | null): void; (e: 'change', v: string | null): void; (e: 'changed'): void }>()

const projectStore = useProjectStore()
const configVisible = ref(false)

watch(() => props.projectId, (pid) => { if (pid) projectStore.fetchEnvironments(pid) }, { immediate: true })

const onChange = (value: string) => {
  if (value === '__config__') { configVisible.value = true; return }
  const normalized = value || null
  emit('update:modelValue', normalized)
  emit('change', normalized)
}

const onConfigChanged = async () => {
  await projectStore.refreshEnvironments(props.projectId || undefined)
  emit('changed')
}
</script>

<style scoped lang="scss">
.env-select {
  display: inline-flex;
  align-items: center;
}
.env-config-option {
  border-top: 1px solid var(--color-border-light);
  justify-content: center;
  color: var(--el-color-primary);
}
.env-config-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 13px;
}
</style>
