<template>
  <el-dialog
    :model-value="modelValue"
    title="环境配置"
    width="min(1100px, 94vw)"
    top="5vh"
    :close-on-click-modal="false"
    class="env-config-dialog"
    destroy-on-close
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
  >
    <EnvironmentEditor v-if="projectId" :project-id="projectId" @changed="onChanged" />
  </el-dialog>
</template>

<script setup lang="ts">
import EnvironmentEditor from './EnvironmentEditor.vue'

/** 环境配置悬浮窗：在当前页面内查看与配置项目下全部环境（不跳转页面） */
defineProps<{ modelValue: boolean; projectId: string }>()
const emit = defineEmits<{ (e: 'update:modelValue', v: boolean): void; (e: 'changed'): void }>()
const onChanged = () => emit('changed')
</script>
