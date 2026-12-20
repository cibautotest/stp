<template>
  <div class="project-settings">
    <div class="toolbar">
      <span class="title">项目设置</span>
      <el-button type="primary" @click="showCreate = true">创建项目</el-button>
    </div>

    <el-card class="settings-card">
      <el-form label-width="130px" style="max-width: 760px">
        <el-form-item label="当前项目">
          <span class="project-name">{{ currentProject?.name || '暂无项目' }}</span>
          <div class="hint">项目设置仅作用于当前所选项目；如需配置其他项目，请先在顶部导航栏切换项目。</div>
        </el-form-item>
      </el-form>

      <el-tabs v-if="currentProject" v-model="activeTab" class="settings-tabs">
        <el-tab-pane label="执行设置" name="execution">
          <el-form label-width="130px" style="max-width: 760px">
            <el-form-item label="流量染色注入">
              <el-switch v-model="trafficTaggingEnabled" active-text="开启" inactive-text="关闭" />
              <div class="hint">开启后，该项目执行时会向业务 fetch/XHR 请求注入 SkyWalking SW8 及测试流量标识请求头。</div>
            </el-form-item>

            <el-form-item label="报文发送 Kafka">
              <el-switch v-model="apiExchangeKafkaEnabled" active-text="开启" inactive-text="关闭" />
              <div class="hint">开启后，该项目执行时会采集浏览器 fetch/XHR 请求与响应报文，并由执行机发送到 Kafka。</div>
            </el-form-item>

            <el-form-item label="执行方式">
              <el-radio-group v-model="executionMode">
                <el-radio label="PLATFORM">平台节点</el-radio>
                <el-radio label="LOCAL">本地执行机</el-radio>
              </el-radio-group>
              <div class="hint">
                平台节点：用例由平台排入作业队列，交给管理员接入的执行节点在一次性容器中执行（固定无头模式，不读取 AI 配置里的浏览器设置，也不使用本机文件）。
                本地执行机：由项目配置的执行机地址执行，需要自行部署执行引擎。项目执行方式优先于个人设置里的执行机地址：选择平台节点时不会使用个人执行机，选择本地执行机时才按个人设置优先解析执行机地址。
              </div>
            </el-form-item>

            <el-form-item v-if="executionMode === 'LOCAL'" label="执行机地址">
              <el-input v-model="executeServiceUrl" placeholder="例如：http://execute.example.com:3001" clearable />
              <div class="hint">该地址作为项目默认配置；用户配置了自己的执行机时会优先使用用户配置。</div>
            </el-form-item>

            <el-form-item label="SkyWalking 地址">
              <el-input v-model="skywalkingGraphqlUrl" placeholder="例如：http://skywalking.example.com:12800/graphql" clearable />
              <div class="hint">用于该项目接口链路图谱查询，需填写 SkyWalking GraphQL endpoint。</div>
            </el-form-item>

            <el-form-item>
              <el-button type="primary" :disabled="!currentProject" :loading="saving" @click="save">保存</el-button>
            </el-form-item>
          </el-form>
        </el-tab-pane>

        <el-tab-pane label="测试环境" name="environment">
          <EnvironmentEditor v-if="projectId" :key="projectId" :project-id="projectId" @changed="onEnvironmentsChanged" />
        </el-tab-pane>
      </el-tabs>
      <el-empty v-else description="暂无项目，请先点击右上角「创建项目」" :image-size="80" />
    </el-card>

    <el-dialog v-model="showCreate" title="创建项目" width="420px">
      <el-form>
        <el-form-item label="项目名称" required>
          <el-input v-model="newName" />
        </el-form-item>
        <el-form-item label="项目描述">
          <el-input v-model="newDescription" type="textarea" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="showCreate = false">取消</el-button>
        <el-button type="primary" @click="create">创建</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { getProjectById, updateProject } from '@/api'
import { useProjectStore } from '@/stores'
import EnvironmentEditor from '@/components/env/EnvironmentEditor.vue'
import type { Project } from '@/types'

const projectStore = useProjectStore()
/** 项目设置只作用于当前所选项目，不再拉取项目列表（列表接口 size 上限 100，size=9999 会被校验拦截） */
const currentProject = computed(() => projectStore.currentProject)
const projectId = computed(() => currentProject.value?.id || '')
const activeTab = ref('execution')
const executeServiceUrl = ref('')
const executionMode = ref<'PLATFORM' | 'LOCAL'>('PLATFORM')
const skywalkingGraphqlUrl = ref('')
const trafficTaggingEnabled = ref(false)
const apiExchangeKafkaEnabled = ref(false)
const saving = ref(false)
const showCreate = ref(false)
const newName = ref('')
const newDescription = ref('')

/** 把项目最新数据同步回 store（列表项与当前项目不保证是同一引用） */
const syncToStore = (latest: Project) => {
  const index = projectStore.projects.findIndex(p => p.id === latest.id)
  if (index >= 0) projectStore.projects[index] = latest
  if (projectStore.currentProject?.id === latest.id) projectStore.currentProject = latest
}

const selectProject = () => {
  executeServiceUrl.value = currentProject.value?.executeServiceUrl || ''
  executionMode.value = currentProject.value?.executionMode === 'LOCAL' ? 'LOCAL' : 'PLATFORM'
  skywalkingGraphqlUrl.value = currentProject.value?.skywalkingGraphqlUrl || ''
  trafficTaggingEnabled.value = !!currentProject.value?.trafficTaggingEnabled
  apiExchangeKafkaEnabled.value = !!currentProject.value?.apiExchangeKafkaEnabled
}

/** 拉取当前项目的最新配置；失败时回退展示 store 中已有的项目数据 */
const load = async () => {
  const id = projectId.value
  if (!id) return
  try {
    const latest = await getProjectById(id) as unknown as Project
    if (latest?.id && projectId.value === id) syncToStore(latest)
  } catch { /* 拦截器已提示，继续用本地数据展示 */ }
  selectProject()
}

const save = async () => {
  const target = currentProject.value
  if (!target?.id) return
  saving.value = true
  try {
    const payload: Project = {
      ...target,
      executeServiceUrl: executeServiceUrl.value.trim(),
      executionMode: executionMode.value,
      skywalkingGraphqlUrl: skywalkingGraphqlUrl.value.trim(),
      trafficTaggingEnabled: trafficTaggingEnabled.value,
      apiExchangeKafkaEnabled: apiExchangeKafkaEnabled.value
    }
    const updated = await updateProject(target.id, payload) as unknown as Project
    syncToStore(updated?.id ? updated : payload)
    ElMessage.success('项目设置已保存')
  } catch (error: any) {
    ElMessage.error(error?.message || '保存失败')
  } finally {
    saving.value = false
  }
}

/** 环境保存 / 删除后：刷新环境列表版本号，通知各页面的环境下拉与占位符预览更新 */
const onEnvironmentsChanged = async () => {
  await projectStore.refreshEnvironments(projectId.value)
}

const create = async () => {
  if (!newName.value.trim()) {
    ElMessage.warning('请输入项目名称')
    return
  }
  const created = await projectStore.addProject(newName.value.trim(), newDescription.value.trim())
  if (!created) return
  projectStore.selectProject(created)
  showCreate.value = false
  newName.value = ''
  newDescription.value = ''
  ElMessage.success('项目创建成功')
}

// 首次进入或顶部切换项目时，重新加载当前项目配置
watch(projectId, load, { immediate: true })
</script>

<style scoped lang="scss">
// 与其它页面同一套卡片外观：1px 边框、无阴影
.toolbar {
  background: var(--color-bg-card);
  padding: 16px 20px;
  margin-bottom: 16px;
  border: 1px solid var(--color-border-lighter);
  border-radius: var(--border-radius-large);
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.title { font-size: 18px; font-weight: 600; color: var(--color-text-primary); }
.project-name { font-size: 15px; font-weight: 600; color: var(--color-text-primary); }
.hint { line-height: 1.5; color: var(--color-text-secondary); font-size: 12px; margin-top: 6px; }
.settings-card {
  border: 1px solid var(--color-border-lighter);
  border-radius: var(--border-radius-large);
  box-shadow: none;
}
.settings-tabs { margin-top: 8px; }
</style>
