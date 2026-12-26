<template>
  <div class="detail-page">
    <div class="detail-view">
      <!-- 左侧：用例基础信息（占满详情页高度，默认展开，可收起） -->
      <CaseInfoSidebar
        :detail="detail"
        :directory-name="directoryName"
        :running="executing"
        :report-available="reportAvailable"
        :collapsed="infoSidebarCollapsed"
        @back="goBack"
        @toggle="infoSidebarCollapsed = !infoSidebarCollapsed"
        @view-report="goReport"
      />

      <!-- 右侧主区：第一行用例名称 + 第二行起全部操作按钮 + 工作区 -->
      <div class="main-col">
        <CaseMetaBar
          :detail="detail"
          :running="executing"
          :saving="saving"
          :dirty="dirty"
          :has-recent-report="hasRecentReport"
          :environment-id="caseEnvId"
          :case-var-count="caseVarCount"
          :case-vars-dirty="caseVarsDirty"
          :login-method-id="loginSelectValue"
          :login-options="loginOptions"
          :login-empty-label="loginEmptyLabel"
          :login-loading="loginSwitching"
          @save="handleSave()"
          @execute="handleExecute"
          @stop="handleStop"
          @view-steps="openStepsDrawer"
          @config="openExecutionConfig"
          @preview="previewVisible = true"
          @view-cache="viewCache"
          @rename="handleRename"
          @update:environment-id="caseEnvId = $event"
          @open-vars="openVarsDrawer"
          @select-login="selectLoginMethod"
          @manage-login="openLoginDialog"
        />

        <div
          ref="workspaceRef"
          class="workspace"
          :class="{ 'is-code-open': scriptPanelOpen, 'is-resizing': resizing }"
          :style="{ '--split-width': scriptPaneWidthCss }"
        >
      <!-- 左：原始描述（默认占满工作区；代码面板展开后按分割比例让出右侧） -->
      <section class="desc-pane">
        <div class="pane-head">
          <span class="idx">01</span>
          <h2>测试描述</h2>
          <span class="hint">原始输入 · AI 据此解析或生成脚本</span>
        </div>
        <div class="desc-body">
          <div class="desc-inner">
            <div class="url-row">
              <label class="url-label">测试地址</label>
              <PlaceholderInput
                v-model="testUrl"
                class="url-input"
                size="small"
                :disabled="urlLocked"
                :placeholder="urlPlaceholder"
                clearable
                :variables="variables"
                :resolution="resolution"
                :environment-name="environmentName"
              />
              <el-tag v-if="urlLocked" size="small" type="success" effect="plain" class="url-tag">
                取自登录缓存
              </el-tag>
              <el-tag v-else-if="urlRequired && !testUrl.trim()" size="small" type="danger" effect="plain" class="url-tag">
                必填
              </el-tag>
              <el-tooltip v-else-if="!urlRequired" :content="urlOptionalTip" placement="top">
                <el-tag size="small" type="info" effect="plain" class="url-tag">可选</el-tag>
              </el-tooltip>
            </div>


          <!-- 测试描述：默认以步骤气泡展示（一步一行一个气泡，可直接改、增删、排序），可切换回文本编辑 -->
          <transition name="fade" mode="out-in">
            <StepBubbles v-if="stepsVisible" v-model="steps" :picker="pick.picker" class="desc-steps" :variables="variables" :resolution="resolution" :environment-name="environmentName" />
            <PlaceholderEditor
              v-else
              v-model="nlpText"
              class="desc-input"
              :min-rows="4"
              placeholder="用自然语言描述测试步骤，例如：打开 xxx 页面，输入账号密码，点击查询按钮，等待结果加载"
              :variables="variables"
              :resolution="resolution"
              :environment-name="environmentName"
            />
          </transition>
            <div class="desc-foot">
              <span class="stat">{{ nlpLineCount }} 行 · {{ nlpText.length }} 字符</span>
              <div class="desc-foot-actions">
                <el-button link class="desc-foot-btn" @click="stepsVisible ? switchToText() : switchToSteps()">
                  <el-icon><Switch /></el-icon>
                  {{ stepsVisible ? '切换为文本编辑' : '切换为步骤气泡' }}
                </el-button>
                <el-button link type="primary" :disabled="!nlpText.trim()" @click="parameterizeVisible = true">
                  <el-icon><Operation /></el-icon>智能参数化
                </el-button>
                <el-button link type="primary" :disabled="!nlpText.trim()" @click="openOptimize">
                  <el-icon><MagicStick /></el-icon>AI 优化
                </el-button>
                <el-button
                  link
                  type="primary"
                  :loading="generatingScript"
                  @click="openGenerateScript"
                >
                  <el-icon><Refresh /></el-icon>根据描述重新生成脚本
                </el-button>
              </div>
            </div>
          </div>
        </div>
      </section>

      <!-- 折叠态入口：右侧边缘中部竖排「脚本」标签，带未保存与错误角标 -->
      <button
        v-if="!scriptPanelOpen"
        type="button"
        class="script-handle"
        title="展开脚本面板（YAML / Playwright）"
        @click="openScriptPanel"
      >
        <el-icon class="handle-icon"><ArrowLeft /></el-icon>
        <span class="handle-text">脚本</span>
        <span v-if="scriptDirty" class="handle-dirty" title="脚本有未保存的修改" />
        <span v-if="scriptErrors" class="handle-err" :title="`Playwright 脚本有 ${scriptErrors} 个错误`">{{ scriptErrors }}</span>
      </button>

      <!-- 展开态分隔线：拖拽调整宽度，双击恢复 50/50 -->
      <div
        v-if="scriptPanelOpen"
        class="split-divider"
        title="拖拽调整宽度，双击恢复 50/50"
        @pointerdown="startSplitResize"
        @dblclick="resetSplitRatio"
      >
        <span class="split-grip" />
      </div>

      <!-- 右：脚本面板（保持挂载，收起时不销毁编辑状态） -->
      <aside class="script-pane" :aria-hidden="!scriptPanelOpen">
        <ScriptPanel
          ref="scriptPanelRef"
          collapsible
          :yaml="yamlContent"
          :script="scriptDraft"
          :script-status="scriptStatus"
          :script-dirty="scriptDirty"
          :saving-script="savingScript"
          :placeholder-resolution="resolution"
          :variables="variables"
          :environment-name="environmentName"
          @update:script="scriptDraft = $event"
          @save-script="saveScript"
          @collapse="scriptPanelOpen = false"
        />
      </aside>
    </div>
      </div>
    </div>

    <!-- 用例级执行配置：保存后点击执行直接按此配置执行，不再每次弹框 -->
    <ExecuteConfirmDialog
      v-model="executionConfigVisible"
      config-mode
      :case-id="detail.id || ''"
      :case-name="detail.name"
      :project-id="detail.projectId"
      :environment-id="caseEnvId"
      :case-variables="caseVariablesDraft"
      :texts="confirmTexts"
      :login-methods="confirmLoginCandidates"
      :case-login-method-id="detail.loginMethodId"
      :selected-login-method-id="effectiveExecutionConfig.loginMethodId"
      :environment-default-login-id="caseEnv?.defaultLoginMethodId"
      :environment-base-url="caseEnv?.baseUrl"
      :target-url="noLoginEntryUrl"
      :execution-mode="effectiveExecutionConfig.executionMode"
      :headless="effectiveExecutionConfig.headless"
      :deep-locate="effectiveExecutionConfig.deepLocate"
      :replanning-cycle-limit="effectiveExecutionConfig.replanningCycleLimit"
      :dispatch-mode="effectiveExecutionConfig.dispatchMode"
      :param-overrides="effectiveExecutionConfig.params"
      :yaml-available="!!yamlContent.trim()"
      :code-mode-available="codeModeAvailable"
      @confirm="saveExecutionConfig"
    />

    <!-- 替换预览：由顶部"替换预览"按钮打开，按当前环境解析结果展示占位符替换后的内容 -->
    <el-dialog v-model="previewVisible" title="替换预览" width="760px" append-to-body>
      <div class="preview-dialog">
        <ResolvedPreview :text="testUrl" :resolution="resolution" title="测试地址" />
        <ResolvedPreview :text="nlpText" :resolution="resolution" title="测试描述（NLP）" />
        <ResolvedPreview :text="yamlContent" :resolution="resolution" title="YAML 脚本" />
        <ResolvedPreview :text="scriptDraft" :resolution="resolution" title="录制脚本" />
        <el-empty v-if="!previewHasPlaceholder" description="当前内容没有占位符（如 ${name}），无需替换" :image-size="60" />
      </div>
    </el-dialog>

    <!-- 智能参数化三栏工作台：左栏 AI 解析（手动触发）、中栏候选勾选、右栏替换后预览；采纳后只写回描述草稿 -->
    <NlpParameterizeWorkbench
      v-model="parameterizeVisible"
      :nlp="nlpText"
      :project-id="detail.projectId"
      :environment-id="caseEnvId"
      :environment-name="caseEnvName"
      :case-variables="caseVariablesDraft"
      :step-contexts="currentStepContexts"
      source="detail"
      @update:environment-id="caseEnvId = $event"
      @adopt="onParameterizeAdopt"
    />

    <!-- AI 优化三栏工作台：左栏思考过程、中栏变量替换候选、右栏优化后步骤；应用后只写回描述草稿 -->
    <NlpOptimizeWorkbench
      v-model="optimizeVisible"
      :nlp="nlpText"
      :project-id="detail.projectId"
      :environment-id="caseEnvId"
      :environment-name="caseEnvName"
      :case-variables="caseVariablesDraft"
      :step-contexts="currentStepContexts"
      source="detail"
      @update:environment-id="caseEnvId = $event"
      @apply="onOptimizeApply"
      @discard="onOptimizeDiscard"
    />

    <!-- 缓存查看（无缓存时不打开，由 viewCache 决定）：基础缓存 + 各环境分片页签，节点可折叠，支持删除 -->
    <CacheDialog
      v-model="cacheDialog"
      :content="cacheText"
      :loading="cacheLoading"
      :case-name="detail.name"
      :shards="cacheShards"
      :shard-labels="shardLabels"
      :environment-id="caseEnvId"
      :deleting-key="cacheDeletingKey"
      :deleting-all="cacheDeletingAll"
      @delete-tab="handleDeleteCacheTab"
      @delete-all="handleDeleteAllCache"
    />

    <!-- 用例变量抽屉：编辑草稿停留在此，底部保存只提交用例变量；未保存关闭时三选确认 -->
    <el-drawer
      v-model="varsDrawerVisible"
      size="min(840px, 94vw)"
      append-to-body
      class="case-vars-drawer"
      :before-close="handleVarsDrawerBeforeClose"
    >
      <template #header>
        <div class="vars-drawer-head">
          <span class="title">用例变量</span>
          <span class="meta">{{ caseVarCount }} 个变量</span>
          <span v-if="caseVarsDirty" class="dirty-flag">未保存</span>
        </div>
      </template>
      <div class="vars-drawer-body">
        <p class="vars-drawer-tip">仅在当前用例内生效；修改后点击下方「保存」提交，未保存关闭时会提示是否保存。</p>
        <CaseVariablesEditor
          v-model="caseVariablesDraft"
          v-model:sources="caseVariableSourcesDraft"
          :reference-count="caseRefCount"
        />
      </div>
      <template #footer>
        <div class="vars-drawer-footer">
          <span v-if="caseVarsDirty" class="footer-hint">有未保存的修改</span>
          <span v-else class="footer-hint is-saved">已保存</span>
          <div class="grow" />
          <el-button @click="requestCloseVarsDrawer">关闭</el-button>
          <el-button type="primary" :loading="savingVars" :disabled="!caseVarsDirty" @click="saveCaseVariables()">保存</el-button>
        </div>
      </template>
    </el-drawer>

    <!-- 关闭用例变量抽屉前的三选确认：保存并关闭 / 不保存 / 取消 -->
    <el-dialog
      v-model="varsCloseConfirmVisible"
      title="用例变量未保存"
      width="440px"
      append-to-body
      :close-on-click-modal="false"
      class="vars-close-dialog"
      @update:model-value="onVarsCloseConfirmVisibility"
    >
      <p class="vars-close-text">用例变量有未保存的修改，是否保存后再关闭？</p>
      <template #footer>
        <el-button @click="cancelVarsClose">取消</el-button>
        <el-button type="danger" plain :disabled="savingVars" @click="discardVarsAndClose">不保存</el-button>
        <el-button type="primary" :loading="savingVars" @click="saveVarsAndClose">保存并关闭</el-button>
      </template>
    </el-dialog>

    <!-- 执行记录抽屉（步骤状态 + 截图；提交执行后自动打开一次，之后可通过「查看测试记录」再次打开） -->
    <el-drawer
      v-model="stepsDrawerVisible"
      :title="stepsDrawerTitle"
      size="72%"
      append-to-body
      destroy-on-close
      class="case-steps-drawer"
    >
      <ExecutionStepsPanel
        v-if="stepsDrawerReportId"
        :report-id="stepsDrawerReportId"
        show-report-link
        @finished="onStepsDrawerFinished"
      />
    </el-drawer>

    <!-- 登录方式管理：绑定已有登录方式，或展开表单新建 / 修改（字段行与创建页「新建登录账号」共用同一套样式） -->
    <el-dialog v-model="loginDialog" title="登录方式管理" width="640px" class="login-dialog" :close-on-click-modal="false">
      <el-alert
        class="login-dialog-alert"
        type="info"
        :closable="false"
        show-icon
        title="修改登录信息（网址/账号/密码/补充步骤）后，原登录缓存将失效，下次执行时重新登录生成新缓存"
      />
      <div class="login-form">
        <div class="login-field-row">
          <span class="login-field-label">绑定登录方式</span>
          <el-select v-model="loginSelectedId" class="login-field-input" placeholder="选择登录方式">
            <el-option value="" :label="unbindLoginLabel" />
            <el-option v-for="m in bindableLoginMethods" :key="m.id" :value="m.id" :label="`${m.type === 'cas' ? 'CAS 登录' : '本地登录'} · ${m.username || m.name}`">
              <span>{{ m.type === 'cas' ? 'CAS 登录' : '本地登录' }} · {{ m.username || m.name }}</span>
              <span class="cache-tag" :class="m.cacheStatus === 'cached' ? 'is-cached' : 'is-uncached'">
                {{ m.cacheStatus === 'cached' ? '已缓存' : '未缓存' }}
              </span>
            </el-option>
            <el-option value="__NEW__" label="新建登录方式…">
              <span class="login-option-new"><el-icon><Plus /></el-icon>新建登录方式…</span>
            </el-option>
          </el-select>
        </div>
      </div>
      <el-collapse-transition>
        <div v-if="loginSelectedId" class="login-form login-new-form">
          <span class="login-form-title">{{ loginSelectedId === '__NEW__' ? '新建登录方式' : '登录方式信息' }}</span>
          <div class="login-field-row">
            <span class="login-field-label">类型</span>
            <el-radio-group v-model="loginForm.type" class="login-field-input">
              <el-radio label="cas">CAS 登录</el-radio>
              <el-radio label="local">本地登录</el-radio>
            </el-radio-group>
          </div>
          <div class="login-field-row">
            <span class="login-field-label">登录网址</span>
            <PlaceholderInput v-model="loginForm.loginUrl" class="login-field-input" placeholder="例如：https://sso.example.com/login" :variables="envVariables" env-only :resolution="resolution" :environment-name="environmentName" />
          </div>
          <div class="login-field-row">
            <span class="login-field-label">账号</span>
            <PlaceholderInput v-model="loginForm.username" class="login-field-input" placeholder="登录账号（可用 ${name} 引用参数）" :variables="envVariables" env-only :resolution="resolution" :environment-name="environmentName" />
          </div>
          <div class="login-field-row">
            <span class="login-field-label">密码</span>
            <PlaceholderInput v-model="loginForm.password" class="login-field-input" show-password placeholder="登录密码" env-only :resolution="resolution" :environment-name="environmentName" />
          </div>
          <div class="login-field-row">
            <span class="login-field-label">统一登录</span>
            <div class="login-enabled-row">
              <el-switch
                v-model="loginForm.enabled"
                :active-value="1"
                :inactive-value="0"
                active-text="启用"
                inactive-text="禁用"
                inline-prompt
              />
              <span class="login-enabled-hint">
                禁用后平台不再代登录，登录步骤需由用例自身的描述或脚本完成
              </span>
            </div>
          </div>
          <div v-for="(s, i) in loginForm.extraSteps" :key="i" class="login-form login-extra-step">
            <div class="login-field-row">
              <span class="login-field-label">动态值类型</span>
              <el-select v-model="s.valueType" placeholder="请选择动态值" class="login-field-input">
                <el-option v-for="opt in dynamicValueOptions" :key="opt" :label="opt" :value="opt" />
              </el-select>
            </div>
            <div v-if="s.valueType === '自定义'" class="login-field-row">
              <span class="login-field-label">自定义名称</span>
              <el-input v-model="s.customName" class="login-field-input" placeholder="请输入动态值名称" />
            </div>
            <div class="login-field-row">
              <span class="login-field-label">补充步骤</span>
              <PlaceholderInput v-model="s.desc" class="login-field-input" placeholder="该动态值的处理步骤，如：识别图形验证码并填入" :variables="envVariables" env-only :resolution="resolution" :environment-name="environmentName" />
              <el-button type="danger" link @click="loginForm.extraSteps.splice(i, 1)">删除</el-button>
            </div>
          </div>
          <el-button type="primary" link @click="loginForm.extraSteps.push({ valueType: '', customName: '', desc: '' })">
            <el-icon><Plus /></el-icon>新增补充步骤（验证码等动态值，执行时不缓存）
          </el-button>
        </div>
      </el-collapse-transition>
      <template #footer>
        <div class="login-dialog-footer">
          <el-button
            v-if="loginSelectedId && loginSelectedId !== '__NEW__'"
            type="danger"
            plain
            :loading="loginDeleting"
            @click="removeLoginMethod"
          >删除该登录方式</el-button>
          <div class="login-dialog-footer-right">
            <el-button @click="loginDialog = false">关闭</el-button>
            <el-button type="primary" :loading="loginSaving" @click="applyLoginChanges">
              {{ loginSelectedId === '' ? '确认换绑' : loginSelectedId === '__NEW__' ? '保存并绑定' : '保存并应用' }}
            </el-button>
          </div>
        </div>
      </template>
    </el-dialog>

    <AiScriptGeneratorDialog
      v-model="streamDialog"
      v-model:nlp="generatorNlp"
      v-model:yaml="streamedScript"
      :reasoning="streamedReasoning"
      :generating="generatingScript"
      :project-id="detail.projectId || null"
      :environment-id="caseEnvId"
      :variables="variables"
      @regenerate="generateScript()"
      @confirm="confirmGeneratedScript"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowLeft, MagicStick, Plus, Refresh, Switch } from '@element-plus/icons-vue'
import { CaseMetaBar, CaseInfoSidebar, ScriptPanel, CacheDialog, ExecutionStepsPanel } from '@/components/detail'
import { AiScriptGeneratorDialog, ExecuteConfirmDialog, PlaceholderInput, ResolvedPreview, NlpOptimizeWorkbench, NlpParameterizeWorkbench, StepBubbles } from '@/components/common'
import { PlaceholderEditor } from '@/components/code'
import { usePlaceholderResolution } from '@/composables/usePlaceholderResolution'
import { usePlaceholderSuggestions } from '@/composables/usePlaceholderSuggestions'
import {
  caseVariablesTree, isTestUrlAcceptable, placeholderNames as placeholderNamesOf,
  scanPlaceholders, stripLineComments, variableSourceOf,
} from '@/utils/placeholder'
import { countLeaves } from '@/utils/variableTree'
import CaseVariablesEditor from '@/components/common/CaseVariablesEditor.vue'
import { candidateAccounts } from '@/utils/loginAccount'
import type { ExecuteConfirmPayload } from '@/components/common/ExecuteConfirmDialog.vue'
import { parseCaseExecutionConfig, serializeCaseExecutionConfig } from '@/utils/caseExecutionConfig'
import { modeOptionState } from '@/utils/executionOptions'
import type { CaseExecutionConfig } from '@/types'
import { confirmSteps, stepsToNlp, type BubbleStep } from '@/utils/stepBubbles'
import {
  applyContextsToSteps, contextsFromSteps, parseStepContexts, serializeStepContexts,
  stepContextsPayload, validateStepsContexts,
} from '@/utils/stepContexts'
import { loadCaseSteps, saveCaseSteps, stepsFromText } from '@/utils/caseStepsStorage'
import { useParameterCandidates } from '@/composables/useParameterCandidates'
import { reportOptimizeAdoption } from '@/api/nlp'
import { useCaseStore, useConfigStore, useAuthStore } from '@/stores'
import { analyzeScript } from '@/utils/script-diagnostics'
import {
  SPLIT_DEFAULT_RATIO, SPLIT_HANDLE_WIDTH, clampSplitRatio, nextSplitRatio,
} from '@/utils/detailLayout'
import { getCase, getCaseCaches, updateCase, streamNlpToYaml, getEnvironments } from '@/api'
import { getLoginMethods, createLoginMethod, updateLoginMethod, deleteLoginMethod, deleteCaseBaseCache, deleteCaseCacheShard, deleteAllCaseCaches, getCaseDirectories, type CaseDirectory, type LoginMethod, type LoginMethodType } from '@/api/cases'
import type { DeleteCacheTabPayload } from '@/utils/cacheView'
import { resolveDirectoryPath } from '@/utils/caseDirectory'
import { cancelReport, getReportSteps } from '@/api/reports'
import type { CaseCacheShard, Environment, TestCase } from '@/types'

/**
 * 用例详情工作台
 * - 左侧：基础信息侧栏（用例名称、目录、时间、状态 + 报告入口，可收起/展开，默认展开）
 * - 主区顶部：第一行用例名称（前置复制 ID 按钮），第二行起全部操作按钮（登录选项/环境选择下拉等）
 * - 主区工作区：测试描述（默认占满；右侧竖排「脚本」标签可展开代码面板 50/50 可拖拽）
 * - 用例变量：顶部按钮打开的右侧抽屉（独立保存）
 */
const route = useRoute()
const router = useRouter()
const caseStore = useCaseStore()
const configStore = useConfigStore()
const authStore = useAuthStore()

const detail = ref<TestCase>({})
const nlpText = ref('')
const yamlContent = ref('')
const scriptDraft = ref('')
const testUrl = ref('')
const executionMode = ref<'NLP' | 'YAML' | 'CODE'>('NLP')

const saving = ref(false)
const executing = ref(false)
const savingScript = ref(false)
const generatingScript = ref(false)
const loginSwitching = ref(false)

// ── 左侧基础信息侧栏（默认展开，当前页面内切换，不持久化） ──
const infoSidebarCollapsed = ref(false)
const directories = ref<CaseDirectory[]>([])
const directoryName = computed(() => resolveDirectoryPath(directories.value, detail.value.directoryId))

// ── 描述 / 脚本双栏布局：默认收起，展开后 50/50 可拖拽（不记忆任何状态） ──
const workspaceRef = ref<HTMLElement | null>(null)
const scriptPanelRef = ref<InstanceType<typeof ScriptPanel> | null>(null)
const scriptPanelOpen = ref(false)
const splitRatio = ref(SPLIT_DEFAULT_RATIO)
const resizing = ref(false)
let resizeStartX = 0
let resizeStartRatio = SPLIT_DEFAULT_RATIO
let resizeUsableWidth = 0

/** 右栏宽度 = (1 - 左栏占比) × (容器宽度 - 分隔线宽) */
const scriptPaneWidthCss = computed(() => {
  const right = 1 - splitRatio.value
  return `calc(${(right * 100).toFixed(4)}% - ${(right * SPLIT_HANDLE_WIDTH).toFixed(2)}px)`
})

/** 收起状态下在竖向标签上提示 Playwright 诊断错误数（展开后由面板内部展示） */
const scriptErrors = computed(() =>
  scriptPanelOpen.value
    ? 0
    : analyzeScript(scriptDraft.value || '').filter(issue => issue.severity === 'error').length,
)

/** 当前工作区可用于左右双栏的宽度（内容宽 - 分隔线） */
const currentUsableSplitWidth = (): number => {
  const ws = workspaceRef.value
  if (!ws) return 0
  const style = window.getComputedStyle(ws)
  const inner = ws.clientWidth - parseFloat(style.paddingLeft || '0') - parseFloat(style.paddingRight || '0')
  return Math.max(0, inner - SPLIT_HANDLE_WIDTH)
}

const clampCurrentSplitRatio = () => {
  if (resizing.value) return
  const usable = currentUsableSplitWidth()
  if (usable <= 0) return
  splitRatio.value = clampSplitRatio(splitRatio.value, usable)
}

const openScriptPanel = () => {
  clampCurrentSplitRatio()
  scriptPanelOpen.value = true
}
const resetSplitRatio = () => { splitRatio.value = SPLIT_DEFAULT_RATIO }

const onSplitResizeMove = (e: PointerEvent) => {
  if (!resizing.value) return
  splitRatio.value = nextSplitRatio(resizeStartRatio, e.clientX - resizeStartX, resizeUsableWidth)
}

const stopSplitResize = () => {
  window.removeEventListener('pointermove', onSplitResizeMove)
  window.removeEventListener('pointerup', stopSplitResize)
  window.removeEventListener('pointercancel', stopSplitResize)
  resizing.value = false
}

const startSplitResize = (e: PointerEvent) => {
  if (e.button !== 0) return
  const ws = workspaceRef.value
  if (!ws) return
  const leftWidth = ws.querySelector<HTMLElement>('.desc-pane')?.getBoundingClientRect().width ?? 0
  const rightWidth = ws.querySelector<HTMLElement>('.script-pane')?.getBoundingClientRect().width ?? 0
  const usable = leftWidth + rightWidth
  if (usable <= 0) return
  e.preventDefault()
  resizeStartX = e.clientX
  resizeStartRatio = splitRatio.value
  resizeUsableWidth = usable
  resizing.value = true
  window.addEventListener('pointermove', onSplitResizeMove)
  window.addEventListener('pointerup', stopSplitResize)
  window.addEventListener('pointercancel', stopSplitResize)
}

// ── 执行记录（最近报告状态恢复 / 停止 / 抽屉） ──
const hasRecentReport = computed(() => Boolean(detail.value.lastReportId))
const stepsDrawerVisible = ref(false)
const stepsDrawerReportId = ref<number | null>(null)
const stepsDrawerTitle = computed(() => (detail.value.name ? `执行记录 - ${detail.value.name}` : '执行记录'))
const isActiveReportStatus = (status?: string | null) => !!status && ['pending', 'starting', 'running'].includes(status)
let reportWatchTimer: number | null = null
let reportWatchSeq = 0

const clearReportWatch = () => {
  if (reportWatchTimer != null) {
    window.clearTimeout(reportWatchTimer)
    reportWatchTimer = null
  }
  reportWatchSeq++
}

const openStepsDrawer = () => {
  if (!detail.value.lastReportId) return
  stepsDrawerReportId.value = detail.value.lastReportId
  stepsDrawerVisible.value = true
}

/** 抽屉内报告到终态时刷新用例状态（最后报告状态、执行结果等） */
const onStepsDrawerFinished = () => {
  void refreshExecutionResult()
}

/**
 * 页面重新进入时的“执行中”恢复：按最近报告状态轮询；
 * 报告进入终态后复位按钮并刷新用例状态。
 */
const startReportWatch = (reportId: number) => {
  clearReportWatch()
  const seq = reportWatchSeq
  const tick = async () => {
    if (seq !== reportWatchSeq) return
    try {
      const res = await getReportSteps(reportId)
      if (seq !== reportWatchSeq) return
      detail.value = { ...detail.value, lastReportStatus: res.status }
      const active = isActiveReportStatus(res.status)
      executing.value = active
      if (!active) {
        clearReportWatch()
        await refreshExecutionResult()
        if (res.status === 'success') ElMessage.success('执行完成')
        else if (res.status === 'error') ElMessage.error('执行失败')
        else if (res.status === 'cancel') ElMessage.info('执行已取消')
        return
      }
    } catch {
      if (seq !== reportWatchSeq) return
    }
    reportWatchTimer = window.setTimeout(() => { void tick() }, 1000)
  }
  void tick()
}

/** 停止当前用例的执行（批量任务会停止整个批量执行单元） */
const handleStop = async () => {
  const reportId = detail.value.lastReportId
  if (!reportId) return
  try {
    await ElMessageBox.confirm(
      '确定停止该用例的执行吗？如该用例属于批量执行，将结束整个批量任务。',
      '停止执行',
      { type: 'warning', confirmButtonText: '停止', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    const res = await cancelReport(reportId)
    clearReportWatch()
    executing.value = false
    detail.value = { ...detail.value, lastReportStatus: 'cancel', status: 'FAILED' }
    if (res?.warning) ElMessage.warning(res.warning)
    else ElMessage.success('已停止执行')
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || e?.message || '停止执行失败')
  } finally {
    await refreshExecutionResult()
  }
}

// ── 占位符与环境 ──
/** 用例自己的执行环境（草稿，保存后写入 test_cases.environment_id）；null = 不使用环境 */
const caseEnvId = ref<string | null>(null)
const savedEnvId = computed(() => detail.value.environmentId || null)
/** 用例变量草稿（JSON 字符串）：修改先留在抽屉草稿，由抽屉底部「保存」独立提交；null = 没有用例变量 */
const caseVariablesDraft = ref<string | null>(null)
const caseVariableSourcesDraft = ref<string | null>(null)
const savedCaseVariables = computed(() => detail.value.caseVariables || null)
/** 本用例对各用例变量的引用数：统计草稿文本里 `${case.路径}` 的出现次数（录制脚本只看代码） */
const caseRefCounts = computed(() => {
  const out: Record<string, number> = {}
  for (const text of confirmTexts.value) {
    for (const token of scanPlaceholders(text)) {
      if (token.type === 'placeholder' && token.name && variableSourceOf(token.name) === 'case') {
        out[token.name] = (out[token.name] || 0) + 1
      }
    }
  }
  return out
})
const caseRefCount = (path: string) => caseRefCounts.value[`case.${path}`] || 0
const caseVarsDirty = computed(() => (caseVariablesDraft.value || null) !== (savedCaseVariables.value || null))
const caseVarCount = computed(() => countLeaves(caseVariablesTree(caseVariablesDraft.value)))

// ── 用例变量抽屉：独立保存，未保存关闭三选确认 ──
const varsDrawerVisible = ref(false)
const varsCloseConfirmVisible = ref(false)
const savingVars = ref(false)
let pendingVarsCloseDone: (() => void) | null = null

/** 把抽屉草稿恢复到最近一次已保存的用例变量（不保存关闭时使用） */
const resetCaseVariablesDraft = () => {
  caseVariablesDraft.value = detail.value.caseVariables || null
  caseVariableSourcesDraft.value = detail.value.caseVariableSources || null
}

const openVarsDrawer = () => {
  resetCaseVariablesDraft()
  varsDrawerVisible.value = true
}

/** 保存用例变量：只提交 caseVariables / caseVariableSources，不改页面其他字段草稿 */
const saveCaseVariables = async (): Promise<boolean> => {
  const id = detail.value.id
  if (!id) { ElMessage.warning('缺少用例 ID'); return false }
  savingVars.value = true
  try {
    const updated = await updateCase(String(id), {
      caseVariables: caseVariablesDraft.value || '{}',
      caseVariableSources: caseVariableSourcesDraft.value || undefined,
    }) as unknown as TestCase
    const nextVars = updated?.caseVariables ?? null
    const nextSources = updated?.caseVariableSources ?? null
    detail.value = { ...detail.value, caseVariables: nextVars, caseVariableSources: nextSources }
    caseVariablesDraft.value = nextVars
    caseVariableSourcesDraft.value = nextSources
    ElMessage.success('用例变量已保存')
    return true
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || e?.message || '保存用例变量失败')
    return false
  } finally {
    savingVars.value = false
  }
}

const finishVarsClose = () => {
  varsCloseConfirmVisible.value = false
  const done = pendingVarsCloseDone
  pendingVarsCloseDone = null
  if (done) done()
  else varsDrawerVisible.value = false
}

const cancelVarsClose = () => {
  varsCloseConfirmVisible.value = false
  pendingVarsCloseDone = null
}

/** 确认弹窗自身被关闭（X / ESC）等同取消 */
const onVarsCloseConfirmVisibility = (visible: boolean) => {
  if (!visible) cancelVarsClose()
}

/** 抽屉底部「关闭」按钮：无改动直接关，有改动走三选确认 */
const requestCloseVarsDrawer = () => {
  if (!varsDrawerVisible.value) return
  if (!caseVarsDirty.value) { varsDrawerVisible.value = false; return }
  pendingVarsCloseDone = null
  varsCloseConfirmVisible.value = true
}

/** 抽屉 X / 遮罩 / ESC 关闭前的拦截 */
const handleVarsDrawerBeforeClose = (done: () => void) => {
  if (!caseVarsDirty.value) { done(); return }
  pendingVarsCloseDone = done
  varsCloseConfirmVisible.value = true
}

const discardVarsAndClose = () => {
  resetCaseVariablesDraft()
  finishVarsClose()
}

const saveVarsAndClose = async () => {
  if (savingVars.value) return
  const ok = await saveCaseVariables()
  if (ok) finishVarsClose()
}
/** 执行确认弹窗参与解析的文本（以界面当前内容为准，与执行时自动保存的内容一致） */
// 录制脚本只扫描代码：整行注释里的示例占位符（如头部说明里的 ${name}）不是用例引用的参数
const confirmTexts = computed(() => [nlpText.value, yamlContent.value, stripLineComments(scriptDraft.value), testUrl.value])
const executionConfigVisible = ref(false)
/** 替换预览弹窗（顶部"替换预览"按钮打开）：测试地址 / 描述 / YAML / 录制脚本按当前环境解析结果展示 */
const previewVisible = ref(false)
const previewHasPlaceholder = computed(() => placeholderNamesOf([testUrl.value, nlpText.value, yamlContent.value, scriptDraft.value]).length > 0)
/** AI 优化弹窗（描述区底部按钮打开）：统一优化服务 full 模式，应用后把优化结果写回描述草稿 */
const optimizeVisible = ref(false)
// 待优化的是当前气泡合成的文本：用户在气泡上改过的内容会作为这一次优化的输入
const openOptimize = () => { if (nlpText.value.trim()) optimizeVisible.value = true }
/** 智能参数化工作台（描述区底部按钮打开）：进入只做本地精确匹配，AI 解析需手动触发 */
const parameterizeVisible = ref(false)

/** 采纳参数化结果：写回描述草稿；步骤按新文本重建（参数化不改行结构，上下文按行位置保留） */
const onParameterizeAdopt = ({ nlp }: { nlp: string }) => {
  const nextSteps = confirmSteps(stepsFromText(nlp, steps.value))
  syncing = true
  steps.value = nextSteps
  if (stepsVisible.value) saveCaseSteps(route.params.id as string, nextSteps)
  nlpText.value = nlp
  void nextTick(() => { syncing = false })
  ElMessage.success(yamlContent.value.trim() ? '参数化结果已采纳；YAML 脚本需根据新描述重新生成' : '参数化结果已采纳，保存后生效')
}

/** 放弃优化（未应用就关闭工作台）：只上报采纳统计，不改动页面草稿 */
const onOptimizeDiscard = ({ optimizeId }: { optimizeId?: string | null }) => {
  void reportOptimizeAdoption(optimizeId, { action: 'discard', caseId: detail.value.id })
}
const onOptimizeApply = ({ nlp, steps: appliedSteps, optimizeId, candidates }: {
  nlp: string
  steps?: BubbleStep[]
  optimizeId?: string | null
  candidates?: Parameters<typeof pick.reset>[0]
}) => {
  const accepted = appliedSteps?.length
    ? confirmSteps(appliedSteps)
    : confirmSteps(stepsFromText(nlp, steps.value))
  // 应用=用户已确认，清掉「需人工检查 / 待确认」标记；上下文已由工作台按 sourceIndex 回挂
  syncing = true
  steps.value = accepted
  stepsVisible.value = true
  // 记住这批气泡的操作类型：刷新或从列表回到本页后仍带操作类型
  saveCaseSteps(route.params.id as string, accepted)
  nlpText.value = nlp
  void nextTick(() => { syncing = false })
  pick.reset(candidates ?? null)
  void reportOptimizeAdoption(optimizeId, { action: 'apply', caseId: detail.value.id, finalNlp: nlp })
  ElMessage.success(yamlContent.value.trim() ? '测试描述已更新；YAML 脚本需根据新描述重新生成' : '测试描述已更新，保存后生效')
}

// ── 步骤气泡：用例描述默认一步一行一个气泡，气泡的增删改与文本（nlpText）双向同步 ──
const steps = ref<BubbleStep[]>([])
const stepsVisible = ref(false)
const pick = useParameterCandidates(steps)
/** 当前步骤上下文（JSON 稀疏对象），传给工作台做 sourceIndex 回挂 / 只读展示 */
const currentStepContexts = computed(() => serializeStepContexts(contextsFromSteps(steps.value)))
/** 同一轮更新内由程序互相写入时不回头再同步，避免气泡对象被反复重建 */
let syncing = false

/** 加载用例后：默认按气泡展示；操作类型从会话记录恢复，步骤上下文从用例 stepContexts 回填 */
const initSteps = () => {
  syncing = true
  const base = loadCaseSteps(route.params.id as string, nlpText.value) ?? stepsFromText(nlpText.value)
  steps.value = applyContextsToSteps(base, parseStepContexts(detail.value.stepContexts))
  pick.reset(null)
  stepsVisible.value = !!nlpText.value.trim()
  void nextTick(() => { syncing = false })
}
const switchToText = () => { stepsVisible.value = false }
const switchToSteps = () => {
  syncing = true
  steps.value = stepsFromText(nlpText.value, steps.value)
  stepsVisible.value = true
  void nextTick(() => { syncing = false })
}

watch(steps, () => {
  if (syncing || !stepsVisible.value) return
  const text = stepsToNlp(steps.value)
  if (text === nlpText.value) return
  syncing = true
  nlpText.value = text
  saveCaseSteps(route.params.id as string, steps.value)
  void nextTick(() => { syncing = false })
}, { deep: true })

// 文本被直接修改（文本编辑模式 / 生成脚本回写）或气泡增删改：始终按行匹配同步步骤，保留能对上的上下文
watch(nlpText, () => {
  if (syncing) return
  if (nlpText.value === stepsToNlp(steps.value)) return
  syncing = true
  steps.value = stepsFromText(nlpText.value, steps.value)
  if (stepsVisible.value) saveCaseSteps(route.params.id as string, steps.value)
  void nextTick(() => { syncing = false })
})

// ── 缓存查看 / 删除 ──
const cacheDialog = ref(false)
const cacheText = ref('')
const cacheLoading = ref(false)
const cacheShards = ref<CaseCacheShard[]>([])
const cacheDeletingKey = ref<string | null>(null)
const cacheDeletingAll = ref(false)
/** 分片 cacheKey → 环境名称 */
const shardLabels = ref<Record<string, string>>({})

// ── 脚本生成（流式） ──
const streamDialog = ref(false)
const streamedScript = ref('')
const streamedReasoning = ref('')
const generatorNlp = ref('')

// ── 派生状态 ──
const cleanNlp = (nlp: string) => (nlp || '').replace(/\s*\|\s*YAML已更新[：:].*$/g, '').trim()
const normalizedSavedNlp = computed(() => cleanNlp(detail.value.nlp || ''))
const scriptStatus = computed(() => (detail.value.scriptStatus || 'NONE') as 'NONE' | 'RECORDED' | 'STALE')
const codeModeAvailable = computed(() => scriptStatus.value === 'RECORDED')
/** 用户是否配置了个人执行机地址：存量用例无执行配置时，有则默认本地执行，否则默认平台节点 */
const hasUserExecuteServiceUrl = computed(() => !!authStore.user?.executeServiceUrl?.trim())
/** 用例生效执行配置：已保存配置优先，存量无配置给默认值（不登录 / NLP / 有头 / 深度定位 / 执行方式默认规则） */
const effectiveExecutionConfig = computed<CaseExecutionConfig>(() => {
  const config = parseCaseExecutionConfig(detail.value.executionConfig, hasUserExecuteServiceUrl.value)
  const matched = modeOptionState({ yaml: !!yamlContent.value.trim(), code: codeModeAvailable.value })
    .find(o => o.mode === config.executionMode)
  if (!matched || !matched.available) config.executionMode = 'NLP'
  return config
})
const scriptDirty = computed(() => scriptDraft.value !== (detail.value.script || ''))
const nlpLineCount = computed(() => nlpText.value.split('\n').length)
const reportAvailable = computed(() => Boolean(detail.value.htmlReportPath))

const dirty = computed(() =>
  nlpText.value !== normalizedSavedNlp.value
  || yamlContent.value !== (detail.value.yamlFlow || '')
  || testUrl.value.trim() !== (detail.value.url || '').trim()
  || executionMode.value !== (detail.value.executionMode || 'NLP')
  || caseEnvId.value !== savedEnvId.value
  || caseVarsDirty.value
  || serializeStepContexts(contextsFromSteps(steps.value)) !== serializeStepContexts(parseStepContexts(detail.value.stepContexts)),
)

/** 离开页面 / 刷新前是否要提醒：页面草稿或脚本草稿有未保存改动 */
const hasUnsavedChanges = computed(() => dirty.value || scriptDirty.value)

const handleBeforeUnload = (e: BeforeUnloadEvent) => {
  if (!hasUnsavedChanges.value) return
  e.preventDefault()
  e.returnValue = ''
}

const handleWindowResize = () => {
  if (scriptPanelOpen.value) clampCurrentSplitRatio()
}

onBeforeRouteLeave(async () => {
  if (!hasUnsavedChanges.value) return true
  try {
    await ElMessageBox.confirm(
      '当前页面有未保存的修改，离开后将丢失，确定离开吗？',
      '未保存提醒',
      { type: 'warning', confirmButtonText: '离开', cancelButtonText: '留在此页' },
    )
    return true
  } catch {
    return false
  }
})



/**
 * 目标网址是否必填：没有生效的登录账户、也没有选执行环境时必须填（与创建页一致）；
 * 有账户时以登录网址为入口，选了环境时以环境地址为入口，都可以留空。
 */
const urlRequired = computed(() => {
  const m = currentLoginMethod.value
  const loginEnabled = m && (m.enabled ?? 1) !== 0
  return !loginEnabled && !caseEnvId.value
})
const urlOptionalTip = computed(() => (caseEnvId.value
  ? '留空则以执行环境的地址为入口；可用 ${baseUrl} 引用环境地址'
  : '有用例自己的登录账户（或环境默认账户）时以登录网址为入口，目标网址可以留空'))
const urlPlaceholder = computed(() => (urlRequired.value
  ? 'https://example.com/page（必填，执行时优先作为目标地址；可用 ${baseUrl} 引用环境地址）'
  : caseEnvId.value
    ? '可选，留空则使用执行环境地址；可用 ${baseUrl} 引用环境地址'
    : '可选，留空则登录后停在当前页；可用 ${baseUrl} 引用环境地址'))

/** 目标网址校验（保存与执行前统一拦截） */
const requireUrl = (): boolean => {
  const url = testUrl.value.trim()
  if (!url) return !urlRequired.value
  // 以占位符开头（如 ${baseUrl}/order）也合法：协议与域名在执行时由环境变量补出
  if (!isTestUrlAcceptable(url)) {
    ElMessage.warning('测试地址需以 http:// 或 https:// 开头，或以占位符开头（如 ${baseUrl}/order）')
    return false
  }
  return true
}

/** 从录制脚本中提取内联 YAML（历史用例可能只存了脚本） */
const extractYamlFromScript = (script: string): string => {
  if (!script) return ''
  const match = script.match(/runYaml\(`([\s\S]*?)`\)/)
  return match && match[1] ? match[1].trim() : ''
}

// ── 数据加载 ──
const fetchCaseDetail = async () => {
  const id = route.params.id as string
  if (!id) return
  try {
    const res = await getCase(id) as unknown as TestCase
    detail.value = res || {}
    // 恢复“执行中”状态：以最近报告状态为准（离开页面重新进入仍能正确展示停止/执行中）
    executing.value = isActiveReportStatus(res?.lastReportStatus)
    if (executing.value && res?.lastReportId) startReportWatch(res.lastReportId)
    else clearReportWatch()
    nlpText.value = cleanNlp(res?.nlp || '')
    initSteps()
    yamlContent.value = res?.yamlFlow || extractYamlFromScript(res?.script || '')
    scriptDraft.value = res?.script || ''
    testUrl.value = res?.url || ''
    caseEnvId.value = res?.environmentId || null
    caseVariablesDraft.value = res?.caseVariables || null
    caseVariableSourcesDraft.value = res?.caseVariableSources || null
    const savedMode = res?.executionMode
    executionMode.value = savedMode === 'YAML'
      ? 'YAML'
      : (savedMode === 'CODE' && res?.scriptStatus === 'RECORDED' ? 'CODE' : 'NLP')
    if (res?.projectId) {
      const pid = res.projectId
      const [lms, envs, dirs] = await Promise.all([
        getLoginMethods(pid).catch(() => []),
        getEnvironments(pid).catch(() => []),
        getCaseDirectories(pid).catch(() => []),
      ])
      loginMethods.value = lms as unknown as LoginMethod[]
      environments.value = envs as unknown as Environment[]
      directories.value = dirs as unknown as CaseDirectory[]
    }
  } catch {
    ElMessage.error('获取用例详情失败')
  }
}

/** 执行结束后只刷新执行结果字段，避免覆盖用户正在编辑的内容 */
const refreshExecutionResult = async () => {
  const id = route.params.id as string
  if (!id) return
  try {
    const res = await getCase(id) as unknown as TestCase
    if (!res) return
    detail.value = {
      ...detail.value,
      status: res.status,
      executedAt: res.executedAt,
      htmlReportPath: res.htmlReportPath,
      lastReportId: res.lastReportId,
      lastReportStatus: res.lastReportStatus,
      scriptStatus: res.scriptStatus,
      scriptRecordedAt: res.scriptRecordedAt,
      updatedAt: res.updatedAt ?? detail.value.updatedAt,
    }
    if (!scriptDirty.value && res.script) scriptDraft.value = res.script
  } catch { /* 刷新失败不阻断 */ }
}

/** 打开执行配置弹窗：以当前生效配置为初值，保存后写入用例执行配置字段 */
const openExecutionConfig = () => {
  if (!detail.value.id) { ElMessage.warning('缺少用例 ID'); return }
  executionConfigVisible.value = true
}

/** 保存执行配置到用例（execution_config），同时同步旧的执行模式 / 登录绑定字段 */
const saveExecutionConfig = async (payload: ExecuteConfirmPayload) => {
  const id = detail.value.id
  if (!id) { ElMessage.warning('缺少用例 ID'); return }
  const current = effectiveExecutionConfig.value
  const config: CaseExecutionConfig = {
    dispatchMode: payload.dispatchMode || current.dispatchMode,
    loginMethodId: payload.loginMethodId ?? current.loginMethodId,
    executionMode: payload.executionMode,
    headless: payload.headless,
    deepLocate: payload.deepLocate === true,
    replanningCycleLimit: payload.replanningCycleLimit ?? null,
    params: payload.params || {},
  }
  const serialized = serializeCaseExecutionConfig(config)
  try {
    const updated = await updateCase(String(id), {
      executionConfig: serialized,
      executionMode: config.executionMode,
      loginMethodId: config.loginMethodId,
    }) as unknown as TestCase
    detail.value = {
      ...detail.value,
      ...(updated || {}),
      executionConfig: updated?.executionConfig ?? serialized,
      executionMode: config.executionMode,
      loginMethodId: updated?.loginMethodId ?? config.loginMethodId,
    }
    executionMode.value = config.executionMode
    await reloadLoginMethods()
    ElMessage.success('执行配置已保存')
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || e?.message || '保存执行配置失败')
  }
}

/** 执行前校验：测试地址；通过后直接按已保存的执行配置执行 */
const handleExecute = async () => {
  if (executing.value) return
  if (!detail.value.id) { ElMessage.warning('缺少用例 ID'); return }
  if (!requireUrl()) return
  await doExecute(effectiveExecutionConfig.value)
}

/**
 * 按用例执行配置发起执行：未保存的改动先落库，保证执行内容与界面一致；
 * 登录账户 / 执行模式 / 有头无头 / 定位精度 / 执行方式 / 参数覆盖均取配置。
 */
const doExecute = async (config: CaseExecutionConfig) => {
  const id = detail.value.id
  if (!id) { ElMessage.warning('缺少用例 ID'); return }
  if (dirty.value) {
    const saved = await handleSave(true)
    if (!saved) return
  }

  executing.value = true
  try {
    const mode = config.executionMode
    const customYaml = mode === 'YAML' ? yamlContent.value : undefined
    const options = {
      loginMethodId: config.loginMethodId,
      params: Object.keys(config.params || {}).length ? config.params : undefined,
      deepLocate: config.deepLocate,
      replanningCycleLimit: config.replanningCycleLimit ?? undefined,
      dispatchMode: config.dispatchMode,
    }
    const res = await caseStore.runCase(String(id), customYaml, config.headless, mode, options) as any
    const executionId = res?.executionId
    if (!executionId) {
      executing.value = false
      ElMessage.error(res?.errorDetail || res?.response?.data?.error || '执行提交失败')
      return
    }
    clearReportWatch()
    const reportId = res?.reportId ? Number(res.reportId) : null
    detail.value = { ...detail.value, lastReportId: reportId ?? detail.value.lastReportId ?? null, lastReportStatus: 'running' }
    // 提交成功后默认打开一次执行记录抽屉（关闭后不重复弹出，可通过「查看测试记录」再次打开）
    if (reportId) {
      stepsDrawerReportId.value = reportId
      stepsDrawerVisible.value = true
      // 以报告步骤接口轮询执行状态：终态后复位按钮、刷新用例并提示结果
      startReportWatch(reportId)
    } else {
      executing.value = false
      await refreshExecutionResult()
    }
  } catch (e: any) {
    executing.value = false
    ElMessage.error(e?.message || '执行失败')
  }
}

// ── 保存 ──
/** 保存用例；返回是否成功（执行前静默保存失败时阻断执行） */
const handleSave = async (silent = false): Promise<boolean> => {
  const id = detail.value.id
  if (!id) { ElMessage.warning('缺少用例 ID'); return false }
  if (!requireUrl()) return false
  // 环境有改动才提交（清空 = ''，后端归一为 null）
  const envChanged = caseEnvId.value !== savedEnvId.value
  const varsChanged = caseVarsDirty.value
  // 步骤上下文以当前文本对齐后的步骤为准：nlp 与 stepContexts 成对提交，避免行结构变化时错位
  const finalNlp = nlpText.value.trim()
  const stepsForSave = stepsFromText(finalNlp, steps.value)
  const contextError = validateStepsContexts(stepsForSave)
  if (contextError) { ElMessage.warning(contextError); return false }
  const stepContextsJson = serializeStepContexts(contextsFromSteps(stepsForSave))
  saving.value = true
  try {
    const updated = await updateCase(String(id), {
      nlp: finalNlp,
      stepContexts: stepContextsJson,
      yamlFlow: yamlContent.value,
      url: testUrl.value.trim(),
      executionMode: executionMode.value,
      environmentId: envChanged ? (caseEnvId.value || '') : undefined,
      // 用例变量：有改动才提交；清空时提交 {}（后端保存为空表）
      caseVariables: varsChanged ? (caseVariablesDraft.value || '{}') : undefined,
      caseVariableSources: varsChanged ? (caseVariableSourcesDraft.value || undefined) : undefined,
    }) as unknown as TestCase
    detail.value = {
      ...detail.value,
      ...(updated || {}),
      nlp: finalNlp,
      stepContexts: updated?.stepContexts ?? stepContextsJson,
      yamlFlow: yamlContent.value,
      url: testUrl.value.trim(),
      executionMode: executionMode.value,
      environmentId: envChanged ? (updated?.environmentId ?? caseEnvId.value) : detail.value.environmentId,
    }
    if (varsChanged) {
      caseVariablesDraft.value = updated?.caseVariables ?? null
      caseVariableSourcesDraft.value = updated?.caseVariableSources ?? null
    }
    if (!silent) ElMessage.success('保存成功')
    return true
  } catch {
    ElMessage.error('保存失败')
    return false
  } finally {
    saving.value = false
  }
}

const handleRename = async (name: string) => {
  const id = detail.value.id
  if (!id) return
  try {
    const updated = await updateCase(String(id), { name }) as unknown as TestCase
    detail.value = { ...detail.value, ...(updated || {}), name }
    ElMessage.success('名称已更新')
  } catch {
    ElMessage.error('名称更新失败')
  }
}

const saveScript = async () => {
  const id = detail.value.id
  if (!id) return
  if (!scriptDraft.value.trim()) { ElMessage.warning('脚本内容不能为空'); return }
  savingScript.value = true
  try {
    const updated = await updateCase(String(id), { script: scriptDraft.value }) as unknown as TestCase
    detail.value = { ...detail.value, ...(updated || {}), script: scriptDraft.value }
    ElMessage.success('脚本已保存')
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || e?.message || '脚本保存失败')
  } finally {
    savingScript.value = false
  }
}

// ── 缓存 / 报告 / 导航 ──
/** 拉取用例缓存数据（单一基础缓存 + 环境分片）并解析分片环境名称 */
const fetchCaseCacheData = async (id: string, showEmptyTip: boolean): Promise<boolean> => {
  const res = await getCaseCaches(String(id)) as unknown as { cacheContent: string; shards: CaseCacheShard[] }
  const text = String(res?.cacheContent ?? '')
  cacheText.value = text
  cacheShards.value = Array.isArray(res?.shards) ? res.shards : []
  // 分片 cacheKey = env_{环境ID} → 环境名称（已删除的环境回退显示 cacheKey）
  const envIds = cacheShards.value.map(s => s.cacheKey.replace(/^env_/, ''))
  if (detail.value.projectId && envIds.length) {
    try {
      const envs = await getEnvironments(detail.value.projectId) as unknown as any[]
      const labels: Record<string, string> = {}
      for (const env of (Array.isArray(envs) ? envs : [])) if (envIds.includes(String(env.id))) labels[`env_${env.id}`] = env.name
      shardLabels.value = labels
    } catch { shardLabels.value = {} }
  } else {
    shardLabels.value = {}
  }
  const hasAny = !!text.trim() || cacheShards.value.length > 0
  if (!hasAny && showEmptyTip) {
    cacheDialog.value = false
    ElMessage.info('该用例暂无缓存文件')
  }
  return hasAny
}

const viewCache = async () => {
  const id = detail.value.id
  if (!id) return
  cacheLoading.value = true
  cacheDialog.value = true
  cacheText.value = ''
  cacheShards.value = []
  shardLabels.value = {}
  try {
    await fetchCaseCacheData(String(id), true)
  } catch {
    cacheDialog.value = false
    ElMessage.info('该用例暂无缓存文件')
  } finally {
    cacheLoading.value = false
  }
}

/** 删除单个页签对应的缓存（基础缓存 / 某个环境分片） */
const handleDeleteCacheTab = async (payload: DeleteCacheTabPayload) => {
  const id = detail.value.id
  if (!id || cacheDeletingKey.value || cacheDeletingAll.value) return
  try {
    await ElMessageBox.confirm(
      `确定删除「${payload.label}」缓存吗？删除后该环境下次执行将重新生成缓存，不再复用已有定位/节点结果。`,
      '删除缓存',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch { return }
  cacheDeletingKey.value = payload.key
  try {
    if (payload.kind === 'legacy') await deleteCaseBaseCache(String(id))
    else await deleteCaseCacheShard(String(id), payload.cacheKey || '')
    const hasAny = await fetchCaseCacheData(String(id), false)
    if (!hasAny) {
      cacheDialog.value = false
      ElMessage.success('缓存已全部删除')
    } else {
      ElMessage.success(`已删除「${payload.label}」缓存`)
    }
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || e?.message || '删除缓存失败')
  } finally {
    cacheDeletingKey.value = null
  }
}

/** 删除当前用例全部缓存（基础缓存 + 所有环境分片） */
const handleDeleteAllCache = async () => {
  const id = detail.value.id
  if (!id || cacheDeletingAll.value || cacheDeletingKey.value) return
  try {
    await ElMessageBox.confirm(
      '确定删除该用例的全部缓存吗（基础缓存 + 所有环境分片）？删除后各环境下次执行都将重新生成缓存。',
      '删除全部缓存',
      { type: 'warning', confirmButtonText: '全部删除', cancelButtonText: '取消' },
    )
  } catch { return }
  cacheDeletingAll.value = true
  try {
    await deleteAllCaseCaches(String(id))
    cacheText.value = ''
    cacheShards.value = []
    shardLabels.value = {}
    cacheDialog.value = false
    ElMessage.success('全部缓存已删除')
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || e?.message || '删除全部缓存失败')
  } finally {
    cacheDeletingAll.value = false
  }
}

const goReport = () => {
  const url = detail.value.htmlReportPath
  if (url) window.open(url, '_blank')
  else ElMessage.info('该用例暂无执行报告')
}

const goBack = () => router.push('/cases')

// ── 脚本生成（流式） ──
const generateScript = async (nlp = generatorNlp.value) => {
  if (!nlp.trim()) { ElMessage.warning('请输入测试描述'); return }
  generatorNlp.value = nlp
  // 当前描述对应的步骤上下文（按行匹配迁移到弹窗里可能被编辑过的 nlp）
  const stepsForGenerate = stepsFromText(nlp, steps.value)
  const contextError = validateStepsContexts(stepsForGenerate)
  if (contextError) { ElMessage.warning(contextError); return }
  const stepContexts = stepContextsPayload(stepsForGenerate)
  generatingScript.value = true
  streamedScript.value = ''
  streamedReasoning.value = ''
  streamDialog.value = true
  try {
    const yaml = await streamNlpToYaml(nlp.trim(), chunk => { streamedScript.value += chunk }, reasoning => { streamedReasoning.value += reasoning }, stepContexts)
    streamedScript.value = yaml
  } catch (e: any) {
    ElMessage.error(e.message || '脚本生成失败')
  } finally {
    generatingScript.value = false
  }
}

const openGenerateScript = async () => {
  if (!nlpText.value.trim()) { ElMessage.warning('请先填写测试描述'); return }
  if (yamlContent.value.trim()) {
    try {
      await ElMessageBox.confirm(
        '重新生成会完整覆盖现有 YAML 脚本，手动调整过的步骤将丢失。确认继续？',
        '覆盖现有脚本',
        { type: 'warning', confirmButtonText: '仍然覆盖', cancelButtonText: '取消' },
      )
    } catch { return }
  }
  generatorNlp.value = nlpText.value
  await generateScript()
}

const confirmGeneratedScript = async ({ nlp, yaml }: { nlp: string; yaml: string }) => {
  const id = detail.value.id
  if (!id) return
  const nextNlp = nlp.trim()
  // 回写文本可能改过行结构：步骤与上下文按行匹配迁移后与 nlp 成对提交
  const nextSteps = stepsFromText(nextNlp, steps.value)
  const contextError = validateStepsContexts(nextSteps)
  if (contextError) { ElMessage.warning(contextError); return }
  const stepContextsJson = serializeStepContexts(contextsFromSteps(nextSteps))
  try {
    const updated = await updateCase(String(id), { nlp: nextNlp, stepContexts: stepContextsJson, yamlFlow: yaml }) as unknown as TestCase
    syncing = true
    steps.value = nextSteps
    nlpText.value = nextNlp
    yamlContent.value = yaml
    void nextTick(() => { syncing = false })
    detail.value = { ...detail.value, ...(updated || {}), nlp: nextNlp, stepContexts: updated?.stepContexts ?? stepContextsJson, yamlFlow: yaml }
    streamDialog.value = false
    // 生成脚本回写后自动展开代码面板并切到 YAML 页签，方便立刻检查新脚本
    scriptPanelRef.value?.setActiveTab('yaml')
    scriptPanelOpen.value = true
    ElMessage.success('测试描述与 YAML 脚本已回写')
  } catch (e: any) {
    ElMessage.error(e?.message || '回写用例失败')
  }
}

// ── 登录方式（换绑 / 编辑 / 新建 / 删除） ──
const loginMethods = ref<LoginMethod[]>([])
/** 用例所属项目的环境列表：用来找所选环境的默认登录账户 */
const environments = ref<Environment[]>([])
const caseEnv = computed(() => environments.value.find(e => e.id === caseEnvId.value) || null)
const caseEnvName = computed(() => caseEnv.value?.name || '')
/** 用例直接绑定的账户 */
const directLoginMethod = computed(() =>
  loginMethods.value.find(m => m.id === detail.value.loginMethodId),
)
/**
 * 生效的登录账户：用例直绑 > 所选环境的默认账户 > 无（与后端执行时的解析顺序一致）。
 * 页面上的登录标识、目标网址是否必填、地址锁定都按它算。
 */
const currentLoginMethod = computed(() => {
  const direct = directLoginMethod.value
  if (direct) return direct
  const envDefaultId = caseEnv.value?.defaultLoginMethodId
  return envDefaultId ? loginMethods.value.find(m => m.id === envDefaultId) : undefined
})
/** 登录方式弹窗里"不绑定"一项的含义：所选环境有默认账户时，不绑定 = 使用环境默认账户 */
const unbindLoginLabel = computed(() => (
  caseEnv.value?.defaultLoginMethodId
    ? '不直接绑定（使用所选环境的默认登录账户）'
    : '免登录（不执行登录阶段）'
))

/**
 * 测试地址锁定规则：绑定的登录方式已启用且缓存就绪时，地址取该登录方式的登录地址并禁止编辑；
 * 无绑定、禁用或未缓存时开放编辑（默认带出用例已保存的地址）。
 */
const urlLocked = computed(() => {
  const m = currentLoginMethod.value
  return !!m && (m.enabled ?? 1) !== 0 && m.cacheStatus === 'cached' && !!m.loginUrl
})

watch(urlLocked, (locked) => {
  if (locked) testUrl.value = currentLoginMethod.value?.loginUrl || ''
}, { immediate: true })

watch(() => currentLoginMethod.value?.loginUrl, (url) => {
  if (urlLocked.value && url) testUrl.value = url
})

interface ExtraStep { valueType: string; customName: string; desc: string }
const dynamicValueOptions = ['图形验证码', '短信验证码', '滑块验证', '邮件验证码', '自定义']
const bindableLoginMethods = computed(() => loginMethods.value.filter(m => m.type !== 'none'))
/** 确认执行弹窗里可换的账户：按环境登录类型筛选（类型由环境默认账户推出） */
const confirmLoginCandidates = computed(() => candidateAccounts(
  loginMethods.value,
  caseEnv.value?.defaultLoginMethodId,
  effectiveExecutionConfig.value.loginMethodId || detail.value.loginMethodId || caseEnv.value?.defaultLoginMethodId,
))
/** 选"不登录"时的入口：用例测试地址，其次 YAML 里的 web.url（与后端取目标网址的顺序一致）；都没有则弹窗拦截 */
const noLoginEntryUrl = computed(() => testUrl.value.trim()
  || (executionMode.value === 'YAML' && /^\s*url:\s*\S/m.test(yamlContent.value) ? 'yaml' : ''))
const loginDialog = ref(false)
const loginSelectedId = ref('')
const loginSaving = ref(false)
const loginDeleting = ref(false)
const loginForm = ref<{ type: LoginMethodType; loginUrl: string; username: string; password: string; enabled: number; extraSteps: ExtraStep[] }>({
  type: 'local', loginUrl: '', username: '', password: '', enabled: 1, extraSteps: [],
})

// ── 占位符解析（需在 loginForm 声明之后：登录方式弹窗内字段参与扫描） ──

const placeholderTexts = computed(() => [
  nlpText.value, yamlContent.value, scriptDraft.value, testUrl.value,
  loginForm.value.loginUrl, loginForm.value.username, loginForm.value.password,
])
const placeholderNames = computed(() => placeholderNamesOf(placeholderTexts.value))
const caseProjectId = computed(() => detail.value.projectId || null)
// 占位符预览按用例自己设置的（草稿）环境解析
const { resolution, environmentName } = usePlaceholderResolution(
  caseProjectId,
  placeholderTexts,
  computed(() => caseEnvId.value),
)
/** 变量树：用例上下文 → 带来源的虚拟树（用例变量 + 环境变量），联想同时列出两套并带 case. / env. 前缀 */
const { variables, envVariables } = usePlaceholderSuggestions(caseProjectId, caseEnvId, caseVariablesDraft)

const stepsNlpToExtra = (stepsNlp?: string): ExtraStep[] =>
  (stepsNlp || '').split('\n').map(l => l.trim()).filter(Boolean)
    .map(l => ({ valueType: '自定义', customName: '', desc: l.replace(/^\[动态\]\s*/, '') }))

const extraStepsToNlp = (steps: ExtraStep[]): string =>
  steps.filter(s => s.desc.trim()).map(s => `[动态] ${s.desc.trim()}`).join('\n')

const fillLoginForm = (m?: LoginMethod) => {
  loginForm.value = m
    ? { type: m.type, loginUrl: m.loginUrl || '', username: m.username || '', password: m.password || '', enabled: m.enabled ?? 1, extraSteps: stepsNlpToExtra(m.stepsNlp) }
    : { type: 'local', loginUrl: '', username: '', password: '', enabled: 1, extraSteps: [] }
}

watch(loginSelectedId, id => {
  if (id === '__NEW__') fillLoginForm()
  else if (id) fillLoginForm(loginMethods.value.find(m => m.id === id))
})

const openLoginDialog = () => {
  loginSelectedId.value = detail.value.loginMethodId || ''
  loginDialog.value = true
}

// ── 顶部「登录选项」下拉框：与环境下拉同形态，切换即保存绑定；末项进入登录方式管理弹窗 ──
const loginMethodOptionLabel = (m: LoginMethod) => `${m.type === 'cas' ? 'CAS 登录' : '本地登录'} · ${m.username || m.name}${(m.enabled ?? 1) === 0 ? '（已禁用）' : ''}`
const loginOptions = computed(() => bindableLoginMethods.value.map(m => ({
  id: m.id,
  label: loginMethodOptionLabel(m),
  cacheStatus: (m.cacheStatus === 'cached' ? 'cached' : m.cacheStatus === 'uncached' ? 'uncached' : '') as 'cached' | 'uncached' | '',
})))
const loginSelectValue = computed(() => {
  const id = detail.value.loginMethodId || ''
  return bindableLoginMethods.value.some(m => m.id === id) ? id : ''
})
const loginEmptyLabel = computed(() => {
  const envDefaultId = caseEnv.value?.defaultLoginMethodId
  const m = envDefaultId ? loginMethods.value.find(item => item.id === envDefaultId) : undefined
  if (!m) return '免登录'
  return `跟随环境默认（${loginMethodOptionLabel(m)}）`
})

/** 下拉切换登录选项：立即绑定/解绑用例登录方式（与登录方式管理弹窗的保存语义一致） */
const selectLoginMethod = async (value: string) => {
  const caseId = detail.value.id
  if (!caseId) return
  if ((detail.value.loginMethodId || '') === value) return
  loginSwitching.value = true
  try {
    const updated = await updateCase(String(caseId), { loginMethodId: value }) as unknown as TestCase
    detail.value = { ...detail.value, ...(updated || {}), loginMethodId: updated?.loginMethodId ?? value }
    ElMessage.success(value
      ? '登录选项已切换'
      : (caseEnv.value?.defaultLoginMethodId ? '已改为跟随环境默认登录账户' : '已改为免登录'))
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || e?.message || '切换登录选项失败')
  } finally {
    loginSwitching.value = false
  }
}

const validateLoginForm = (): string | null => {
  const f = loginForm.value
  if (!f.loginUrl.trim()) return '请输入登录网址'
  if (!f.username.trim() || !f.password.trim()) return '请输入账号和密码'
  for (const s of f.extraSteps) {
    if (!s.desc.trim()) continue
    if (!s.valueType) return '请选择补充步骤的动态值类型'
    if (s.valueType === '自定义' && !s.customName.trim()) return '请输入自定义动态值名称'
  }
  return null
}

const reloadLoginMethods = async () => {
  const pid = detail.value.projectId
  if (pid) { try { loginMethods.value = await getLoginMethods(pid) as unknown as LoginMethod[] } catch { /* 刷新失败不阻断 */ } }
}

const buildMethodPayload = () => {
  const f = loginForm.value
  return {
    // projectId 一并提交：后端已放宽为可选（缺省沿用原值），这里显式带上避免歧义
    projectId: detail.value.projectId,
    type: f.type,
    name: `${f.type}登录-${f.username.trim()}`,
    roleName: f.username.trim(),
    loginUrl: f.loginUrl.trim(),
    username: f.username.trim(),
    password: f.password,
    enabled: f.enabled,
    stepsNlp: extraStepsToNlp(f.extraSteps) || undefined,
  }
}

const applyLoginChanges = async () => {
  const caseId = detail.value.id
  if (!caseId) { ElMessage.warning('缺少用例 ID'); return }
  const selected = loginSelectedId.value

  if (selected === '') {
    if (!detail.value.loginMethodId) { loginDialog.value = false; return }
    loginSaving.value = true
    try {
      const updated = await updateCase(String(caseId), { loginMethodId: '' }) as unknown as TestCase
      detail.value = { ...detail.value, ...(updated || {}), loginMethodId: '' }
      ElMessage.success(caseEnv.value?.defaultLoginMethodId ? '已解绑，该用例将使用所选环境的默认登录账户' : '已解绑，该用例将免登录执行')
      loginDialog.value = false
    } catch (e: any) { ElMessage.error(e?.response?.data?.error || e?.message || '解绑失败') } finally { loginSaving.value = false }
    return
  }

  const err = validateLoginForm()
  if (err) { ElMessage.warning(err); return }
  loginSaving.value = true
  try {
    if (selected === '__NEW__') {
      const pid = detail.value.projectId
      if (!pid) { ElMessage.warning('缺少项目信息，无法新建登录方式'); return }
      // projectId 放在展开之后，确保不被载荷内的同名字段覆盖
      const created = await createLoginMethod({ ...buildMethodPayload(), projectId: String(pid) }) as unknown as LoginMethod
      const updated = await updateCase(String(caseId), { loginMethodId: created.id }) as unknown as TestCase
      detail.value = { ...detail.value, ...(updated || {}), loginMethodId: created.id }
      await reloadLoginMethods()
      ElMessage.success('登录方式已创建并绑定该用例')
    } else {
      await updateLoginMethod(selected, buildMethodPayload())
      if (detail.value.loginMethodId !== selected) {
        const updated = await updateCase(String(caseId), { loginMethodId: selected }) as unknown as TestCase
        detail.value = { ...detail.value, ...(updated || {}), loginMethodId: selected }
      }
      await reloadLoginMethods()
      ElMessage.success('登录方式已保存（登录信息若有变更，原缓存失效）')
    }
    loginDialog.value = false
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || e?.message || '保存失败')
  } finally {
    loginSaving.value = false
  }
}

const removeLoginMethod = async () => {
  const methodId = loginSelectedId.value
  const caseId = detail.value.id
  if (!methodId || methodId === '__NEW__' || !caseId) return
  try {
    await ElMessageBox.confirm(
      '删除后不可恢复；若同项目其他用例也绑定了该登录方式，删除将被拒绝。当前用例如有绑定将先解绑。确认删除？',
      '删除登录方式',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch { return }
  loginDeleting.value = true
  try {
    if (detail.value.loginMethodId === methodId) {
      const updated = await updateCase(String(caseId), { loginMethodId: '' }) as unknown as TestCase
      detail.value = { ...detail.value, ...(updated || {}), loginMethodId: '' }
    }
    await deleteLoginMethod(methodId)
    await reloadLoginMethods()
    loginSelectedId.value = ''
    ElMessage.success('登录方式已删除')
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || e?.message || '删除失败')
    await reloadLoginMethods()
  } finally {
    loginDeleting.value = false
  }
}

onMounted(async () => {
  window.addEventListener('beforeunload', handleBeforeUnload)
  window.addEventListener('resize', handleWindowResize)
  await configStore.fetchAIConfig()
  await caseStore.fetchCases()
  await fetchCaseDetail()
})

onBeforeUnmount(() => {
  window.removeEventListener('beforeunload', handleBeforeUnload)
  window.removeEventListener('resize', handleWindowResize)
  if (resizing.value) stopSplitResize()
  clearReportWatch()
})
</script>

<style scoped lang="scss">
.detail-page {
  /* 抵消 MainLayout 的 20px 内边距，撑满内容区（header 60px + 上下 20px） */
  margin: -20px;
  height: calc(100vh - 100px);
  background: var(--color-bg-page);
  overflow: hidden;
}

.detail-view {
  display: flex;
  align-items: stretch;
  height: 100%;
  min-height: 0;
  overflow: hidden;
}

.main-col {
  flex: 1;
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.workspace {
  position: relative;
  flex: 1;
  min-height: 0;
  padding: 16px 20px 18px;
  display: flex;
  align-items: stretch;
}

.desc-pane {
  flex: 1 1 auto;
  min-width: 0;
  display: flex;
  flex-direction: column;
  min-height: 0;
  background: var(--color-bg-card);
  border: 1px solid var(--color-border-base);
  border-radius: 14px;
  box-shadow: var(--shadow-light);
  overflow: hidden;
}

.pane-head {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 9px;
  height: 46px;
  padding: 0 16px;
  border-bottom: 1px solid var(--color-border-lighter);

  .idx {
    font-family: Consolas, monospace;
    font-size: 10px;
    font-weight: 600;
    letter-spacing: 1.4px;
    color: var(--color-text-secondary);
  }

  h2 { margin: 0; font-size: 13px; font-weight: 600; color: var(--color-text-primary); }
  .hint { font-size: 11.5px; color: var(--color-text-secondary); }
}

.desc-body {
  flex: 1;
  display: flex;
  flex-direction: column;
  padding: 10px 14px 8px;
  min-height: 0;
}

/* 描述内容最大宽度 960px 居中：代码面板收起、描述区撑满时避免超长行难扫读 */
.desc-inner {
  flex: 1;
  min-height: 0;
  width: 100%;
  max-width: 960px;
  margin: 0 auto;
  display: flex;
  flex-direction: column;
}

/* 测试地址：用例级权威地址，登录缓存就绪时锁定为登录地址 */
.url-row {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 8px;
  padding-bottom: 8px;

  .url-label {
    flex: 0 0 auto;
    font-size: 11px;
    font-weight: 600;
    letter-spacing: 0.4px;
    color: var(--color-text-secondary);
  }

  .url-input { flex: 1; }
  .url-tag { flex: 0 0 auto; }
}

/* ── 脚本面板：默认收起，右侧竖排标签展开；展开后 50/50 可拖拽 ── */
.script-handle {
  position: absolute;
  right: 20px;
  top: 50%;
  transform: translateY(-50%);
  z-index: 5;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  width: 26px;
  padding: 9px 0 10px;
  border: 1px solid var(--color-border-base);
  border-right: none;
  border-radius: 8px 0 0 8px;
  background: var(--color-bg-card);
  color: var(--color-text-regular);
  box-shadow: var(--shadow-light);
  cursor: pointer;
  transition: all var(--duration-fast) var(--ease-standard);

  &:hover {
    border-color: var(--color-primary-border);
    background: var(--color-primary-soft);
    color: var(--color-primary-text);
  }

  .handle-icon { font-size: 12px; }

  .handle-text {
    writing-mode: vertical-rl;
    font-size: 12px;
    font-weight: 600;
    letter-spacing: 2px;
    line-height: 1;
  }

  .handle-dirty {
    width: 6px;
    height: 6px;
    border-radius: 50%;
    background: var(--color-warning);
  }

  .handle-err {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-width: 16px;
    height: 16px;
    padding: 0 3px;
    border: 1px solid var(--color-danger-border);
    border-radius: 8px;
    background: var(--color-danger-soft);
    color: var(--color-danger-text);
    font-family: Consolas, monospace;
    font-size: 10px;
    font-weight: 600;
    line-height: 1;
  }
}

.split-divider {
  flex: 0 0 10px;
  width: 10px;
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: col-resize;
  touch-action: none;
  user-select: none;

  .split-grip {
    width: 4px;
    height: 40px;
    border-radius: 999px;
    background: var(--color-border-dark);
    transition: background var(--duration-fast) var(--ease-standard), height var(--duration-fast) var(--ease-standard);
  }

  &:hover .split-grip {
    height: 56px;
    background: var(--color-primary);
  }
}

.workspace.is-resizing .split-grip {
  height: 56px;
  background: var(--color-primary);
}

.script-pane {
  flex: 0 0 auto;
  width: 0;
  min-width: 0;
  min-height: 0;
  display: flex;
  opacity: 0;
  visibility: hidden;
  overflow: hidden;
  pointer-events: none;
  transition:
    width var(--duration-base) var(--ease-standard),
    opacity var(--duration-fast) var(--ease-standard),
    visibility 0s linear var(--duration-base);

  :deep(.script-panel) {
    flex: 1;
    min-width: 0;
  }
}

.workspace.is-code-open .script-pane {
  width: var(--split-width);
  opacity: 1;
  visibility: visible;
  pointer-events: auto;
  transition:
    width var(--duration-base) var(--ease-standard),
    opacity var(--duration-fast) var(--ease-standard),
    visibility 0s linear 0s;
}

.workspace.is-resizing {
  cursor: col-resize;
  user-select: none;

  .script-pane { transition: none; }
}

.desc-input {
  flex: 1;
  min-height: 0;
  resize: none;
  display: block;
  font-size: 14px;

  &:focus-within { background: var(--color-bg-card); }
  :deep(.cm-scroller) {
    line-height: 1.8;
    padding: 12px 14px;
    font-family: inherit;
  }
}

/* 替换预览弹窗内容：各文本块纵向排列 */
.preview-dialog {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

/* 用例参数：折叠条 + 面板 */
.params-bar {
  flex: 0 0 auto;
  padding-bottom: 8px;
}

.params-toggle {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 3px 10px;
  border: 1px solid var(--color-border-base);
  border-radius: 6px;
  background: var(--color-bg-page);
  color: var(--color-text-regular);
  font-size: 12px;
  cursor: pointer;

  &:hover { border-color: var(--color-border-base); color: var(--color-text-primary); }

  .chev { font-size: 9px; color: var(--color-text-secondary); transition: transform var(--duration-fast) var(--ease-standard); }
  .chev.open { transform: rotate(90deg); }
  .params-count { font-weight: 600; color: var(--color-primary-text); }
  .params-ph { color: var(--color-text-secondary); }
}

.params-body {
  flex: 0 0 auto;
  max-height: 260px;
  overflow: auto;
  margin-bottom: 8px;
}

/* 步骤气泡：与文本编辑区占同样的位置，可滚动 */
.desc-steps {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 10px 12px;
  border: 1px solid var(--color-border-light);
  border-radius: var(--border-radius-base);
  background: var(--color-bg-card);
}

.desc-foot {
  flex: 0 0 auto;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 10px;
  padding-top: 8px;
  font-size: 12px;
  color: var(--color-text-secondary);

  // 字数统计横排，不参与压缩
  .stat { flex: none; white-space: nowrap; font-family: Consolas, monospace; }
}

// 操作按钮整组靠右；面板窄时整组换行，而不是把文字挤成竖排
.desc-foot-actions {
  margin-left: auto;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 2px 10px;

  .el-button { margin-left: 0; }
}

.grow { flex: 1; }

.login-dialog-alert {
  width: 100%;
  margin-bottom: 14px;
}

// 下拉里的「新建登录方式」入口
.login-option-new {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--color-primary);
  font-weight: 500;
}

.login-enabled-row {
  display: flex;
  align-items: center;
  gap: 10px;

  .login-enabled-hint { font-size: 12px; color: var(--color-text-secondary); line-height: 1.5; }
}

.login-dialog-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;

  .login-dialog-footer-right { display: flex; gap: 0; }
}

/* ── 用例变量抽屉 ── */
:global(.case-vars-drawer .el-drawer__header) {
  margin-bottom: 0;
  padding: 16px 20px;
  border-bottom: 1px solid var(--color-border-lighter);
  color: var(--color-text-primary);
}

:global(.case-vars-drawer .el-drawer__body) {
  min-height: 0;
  overflow: auto;
  padding: 16px 20px;
}

:global(.case-vars-drawer .el-drawer__footer) {
  padding: 12px 20px;
  border-top: 1px solid var(--color-border-lighter);
}

.vars-drawer-head {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 15px;
  font-weight: 600;

  .meta {
    font-size: 12px;
    font-weight: 400;
    color: var(--color-text-secondary);
  }

  .dirty-flag {
    padding: 0 6px;
    border: 1px solid var(--color-warning-border);
    border-radius: 4px;
    background: var(--color-warning-soft);
    color: var(--color-warning-text);
    font-size: 11px;
    font-weight: 500;
    line-height: 18px;
  }
}

.vars-drawer-body {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vars-drawer-tip {
  margin: 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--color-text-secondary);
}

.vars-drawer-footer {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;

  .footer-hint {
    font-size: 12px;
    color: var(--color-warning-text);

    &.is-saved { color: var(--color-text-secondary); }
  }
}

.vars-close-text {
  margin: 0;
  font-size: 13px;
  line-height: 1.6;
  color: var(--color-text-regular);
}

/* 窄屏：展开代码面板改为覆盖式滑入，避免两栏都挤到不可用 */
@media (max-width: 1023px) {
  .split-divider { display: none; }

  .workspace.is-code-open .script-pane {
    position: absolute;
    top: 16px;
    right: 20px;
    bottom: 18px;
    z-index: 6;
    width: min(720px, calc(100% - 40px));
    border-radius: 14px;
    background: var(--color-bg-card);
    box-shadow: var(--shadow-dark);
  }
}

@media (max-width: 760px) {
  .detail-page { height: auto; overflow: visible; }
  .detail-view { flex-direction: column; height: auto; overflow: visible; }
  .main-col { min-height: 540px; }
  .workspace { flex-direction: column; }
  .desc-pane { min-height: 420px; }
  .workspace.is-code-open .script-pane { width: calc(100% - 40px); }
}
</style>
