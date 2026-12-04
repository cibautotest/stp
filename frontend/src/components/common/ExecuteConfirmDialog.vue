<template>
  <el-dialog
    :model-value="modelValue"
    title="执行确认"
    width="640px"
    :close-on-click-modal="false"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
    @open="onOpen"
  >
    <div v-loading="loading">
      <div class="ec-row">
        <span class="ec-label">用例</span>
        <span>{{ caseName || caseId }}</span>
      </div>
      <div class="ec-row">
        <span class="ec-label">执行环境</span>
        <el-tag v-if="environmentName" type="primary" effect="plain">{{ environmentName }}</el-tag>
        <span v-else class="ec-muted">该用例未设置环境（占位符无值，执行时将原样输出）</span>
        <span class="ec-muted ec-hint">环境在用例详情页的"执行环境"中修改并保存</span>
      </div>
      <el-alert
        v-if="unresolved.length"
        type="warning"
        :closable="false"
        show-icon
        class="ec-alert"
        :title="`未解析占位符：${unresolved.join(', ')}（执行时将原样输出）`"
      />
      <div v-if="rows.length" class="ec-params">
        <div class="ec-sub">参数（留空 = 不覆盖，沿用环境取值）</div>
        <el-table :data="rows" size="small">
          <el-table-column label="参数" prop="name" width="160">
            <template #default="{ row }"><code>{{ '${' + row.name + '}' }}</code></template>
          </el-table-column>
          <el-table-column label="来源" width="110">
            <template #default="{ row }"><el-tag size="small" :type="sourceType(row.source)" disable-transitions>{{ sourceLabel(row.source) }}</el-tag></template>
          </el-table-column>
          <el-table-column label="本次取值（可改）">
            <template #default="{ row }">
              <el-input v-model="row.value" size="small" :placeholder="row.resolved ?? '（留空不覆盖）'" />
            </template>
          </el-table-column>
        </el-table>
      </div>
      <div v-else class="ec-muted ec-noparams">脚本中没有任何占位符</div>
    </div>
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="loading" @click="confirm">确认执行</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { resolvePlaceholders } from '@/api'
import { buildParamOverrides } from '@/utils/placeholder'
import type { PlaceholderResolution, PlaceholderSource } from '@/types'

/**
 * 单条执行确认框：显示用例自己的执行环境名、未解析占位符提示、可编辑的参数表（留空 = 不覆盖）。
 * 确认后 emit('confirm', { environmentId, params })，由调用方发起执行；取消不执行。
 * 环境由用例字段决定（仅展示），执行请求不带环境 ID，由后端按用例字段解析。
 */
const props = defineProps<{
  modelValue: boolean
  caseId: string
  caseName?: string
  projectId: string | null | undefined
  /** 用例设置的执行环境（用例字段，仅用于展示与解析预览） */
  environmentId?: string | null
  /** 用例声明的参数（JSON 字符串） */
  paramsJson?: string | null
  /** 参与扫描的脚本文本 */
  texts?: string[]
}>()
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  (e: 'confirm', payload: { environmentId: string | null; params: Record<string, string> }): void
}>()

const loading = ref(false)
const resolution = ref<PlaceholderResolution | null>(null)
const rows = ref<Array<{ name: string; source: PlaceholderSource | 'unresolved'; resolved?: string; value: string }>>([])
const unresolved = ref<string[]>([])
const environmentName = ref<string | null>(null)
const localEnvId = ref<string | null>(null)

const sourceType = (s: PlaceholderSource | 'unresolved') => s === 'env' ? 'primary' : s === 'override' ? 'success' : 'warning'
const sourceLabel = (s: PlaceholderSource | 'unresolved') => s === 'env' ? '环境变量' : s === 'override' ? '执行传入' : '取不到值'

const load = async () => {
  if (!props.projectId) return
  loading.value = true
  try {
    const res = await resolvePlaceholders({
      projectId: props.projectId,
      environmentId: localEnvId.value || undefined,

      texts: props.texts || [],
    }) as unknown as PlaceholderResolution
    resolution.value = res
    unresolved.value = res.unresolved || []
    environmentName.value = res.environmentName ?? null
    const names = Array.from(new Set([...Object.keys(res.values || {}), ...unresolved.value]))
    rows.value = names.map((name) => ({
      name,
      source: res.sources?.[name] || 'unresolved',
      resolved: res.values?.[name],
      value: '',
    }))
  } catch (error: any) {
    console.error('解析占位符失败:', error)
  } finally {
    loading.value = false
  }
}

const onOpen = () => {
  // 环境取用例自己的设置（用例字段）
  localEnvId.value = props.environmentId || null
  rows.value = []
  unresolved.value = []
  load()
}
watch(() => props.modelValue, (v) => { if (v) onOpen() }, { immediate: true })

const confirm = () => {
  // 不带环境 ID：后端按用例字段解析，环境已删除时自动按"无环境"执行而不是 400
  emit('confirm', {
    environmentId: null,
    params: buildParamOverrides(rows.value),
  })
  emit('update:modelValue', false)
}
</script>

<style scoped lang="scss">
.ec-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
  font-size: 13px;
}
.ec-label { width: 70px; color: #909399; }
.ec-hint { margin-left: auto; }
.ec-muted { color: #909399; font-size: 12px; }
.ec-alert { margin-bottom: 12px; }
.ec-sub { font-size: 12px; color: #606266; margin-bottom: 6px; }
.ec-noparams { margin-top: 8px; }
code {
  background: #f0f2f5;
  padding: 0 6px;
  border-radius: 3px;
  font-family: Consolas, 'Courier New', monospace;
}
</style>
