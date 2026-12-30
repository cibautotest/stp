<template>
  <section class="script-panel">
    <div class="panel-head">
      <span class="idx">02</span>
      <h2>脚本</h2>
      <div class="tabs">
        <button v-if="!hideYaml" class="tab" :class="{ on: activeTab === 'yaml' }" @click="activeTab = 'yaml'">
          YAML 脚本
        </button>
        <button class="tab" :class="{ on: activeTab === 'code' }" @click="activeTab = 'code'">
          Playwright 脚本
          <span v-if="errorCount" class="badge err">{{ errorCount }}</span>
        </button>
      </div>
      <div class="grow" />
      <template v-if="activeTab === 'code'">
        <el-button
          size="small"
          type="primary"
          :loading="savingScript"
          :disabled="!scriptDirty"
          @click="emit('save-script')"
        >保存脚本</el-button>
      </template>
      <button
        v-if="collapsible"
        type="button"
        class="collapse-btn"
        title="收起脚本面板"
        @click="emit('collapse')"
      >
        <el-icon><ArrowRight /></el-icon>
      </button>
    </div>

    <!-- YAML 原始内容（只读占位符感知编辑器） -->
    <div v-show="activeTab === 'yaml'" class="script-body">
      <PlaceholderEditor
        v-if="yaml"
        class="raw"
        language="yaml"
        readonly
        :model-value="yaml"
        :min-rows="12"
        :resolution="placeholderResolution"
        
        :environment-name="environmentName"
      />
      <div v-else class="empty">
        <el-empty description="暂无 YAML 脚本：在左侧描述后点击「根据描述重新生成脚本」" :image-size="72" />
      </div>
      <div class="raw-foot">
        <span>yaml · {{ yamlLineCount }} lines</span>
        <div class="grow" />
        <span>只读预览</span>
      </div>
    </div>

    <!-- Playwright IDE -->
    <div v-show="activeTab === 'code'" class="script-body ide">
      <el-alert
        v-if="scriptStatus === 'STALE'"
        type="warning"
        :closable="false"
        show-icon
        class="stale-alert"
        title="录制脚本已过期：NLP/YAML 已修改，请以 NLP/YAML 模式重新执行成功以重新录制"
      />

      <div v-if="script" class="ide-wrap">
        <div class="ide-top">
          <span class="file">test-case.spec.ts</span>
          <span v-if="scriptDirty" class="dirty-flag">未保存</span>
          <span class="lang">TypeScript</span>
          <div class="grow" />
          <button class="link" @click="copyScript">复制</button>
        </div>

        <div class="ide-main">
          <CodeViewer
            ref="editorRef"
            :code="script"
            height="100%"
            editable
            lint
            :placeholder-resolution="placeholderResolution"
            
            :environment-name="environmentName"
            :variables="variables"
            @update:code="onCodeChange"
            @update:cursor="onCursor"
          />
        </div>

        <div class="problems" :class="{ open: problemsOpen }">
          <div class="problems-head" @click="problemsOpen = !problemsOpen">
            <span class="cnt err" :class="{ zero: errorCount === 0 }">✕ {{ errorCount }}</span>
            <span class="cnt warn" :class="{ zero: warnCount === 0 }">⚠ {{ warnCount }}</span>
            <div class="grow" />
            <span class="chev">▶</span>
          </div>
          <div class="plist">
            <div
              v-for="(issue, i) in issues"
              :key="i"
              class="pitem"
              @click="gotoIssue(issue.line)"
            >
              <span class="ico" :class="issue.severity === 'error' ? 'e' : 'w'">
                {{ issue.severity === 'error' ? '✕' : '⚠' }}
              </span>
              <span class="loc">{{ issue.line }}:{{ issue.column }}</span>
              <span class="txt">{{ issue.message }}</span>
              <span class="src">{{ issue.code }}</span>
            </div>
            <div v-if="!issues.length" class="pempty">没有发现问题</div>
          </div>
        </div>

        <div class="statusbar">
          <span>Ln {{ cursor.line }}, Col {{ cursor.column }}</span>
          <span>空格: 2</span>
          <span>UTF-8</span>
          <div class="grow" />
          <span>Playwright · TypeScript</span>
          <span class="err-count">✕ {{ errorCount }}</span>
        </div>
      </div>

      <div v-else class="empty">
        <el-empty description="该用例尚未录制脚本：以 NLP/YAML 模式执行成功后会自动录制" :image-size="72" />
      </div>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { ArrowRight } from '@element-plus/icons-vue'
import { CodeViewer, PlaceholderEditor } from '@/components/code'
import { analyzeScript } from '@/utils/script-diagnostics'
import type { PlaceholderResolution } from '@/types'
import type { JsonValue } from '@/utils/variableTree'

/**
 * 右侧脚本面板：YAML 原始内容与 Playwright IDE 互斥切换
 * - YAML 只读展示（占位符高亮 / 点击查看来源），不做可视化编排
 * - Playwright 可编辑，带语法高亮、诊断（行内波浪线 + 问题面板）与行定位
 */
const props = withDefaults(defineProps<{
  yaml?: string
  script?: string
  scriptStatus?: 'NONE' | 'RECORDED' | 'STALE'
  scriptDirty?: boolean
  savingScript?: boolean
  /** 占位符解析结果；传入即启用高亮 / 悬停 / 点击 */
  placeholderResolution?: PlaceholderResolution | null
  environmentName?: string | null
  /** 当前环境的嵌套变量树；传入即启用录制脚本编辑器的 `${` 内逐级补全 */
  variables?: JsonValue | null
  /** 是否显示收起按钮（详情页展开时传入） */
  collapsible?: boolean
  /** 隐藏 YAML 页签（步骤编排首期：仅保留 Playwright 录制脚本展示） */
  hideYaml?: boolean
}>(), {
  yaml: '',
  script: '',
  scriptStatus: 'NONE',
  scriptDirty: false,
  savingScript: false,
  placeholderResolution: undefined,
  environmentName: null,
  variables: undefined,
  collapsible: false,
  hideYaml: false,
})

const emit = defineEmits<{
  (e: 'update:script', value: string): void
  (e: 'save-script'): void
  (e: 'collapse'): void
}>()

const activeTab = ref<'yaml' | 'code'>(props.hideYaml ? 'code' : 'yaml')
const problemsOpen = ref(false)
const editorRef = ref<InstanceType<typeof CodeViewer>>()
const cursor = ref({ line: 1, column: 1 })

defineExpose({
  /** 供详情页在脚本生成回写后切回 YAML 页签 */
  setActiveTab: (tab: 'yaml' | 'code') => { activeTab.value = tab },
})

const issues = computed(() => analyzeScript(props.script || ''))
const errorCount = computed(() => issues.value.filter(i => i.severity === 'error').length)
const warnCount = computed(() => issues.value.filter(i => i.severity === 'warning').length)
const yamlLineCount = computed(() => (props.yaml || '').split('\n').length)

const onCodeChange = (value: string) => emit('update:script', value)
const onCursor = (pos: { line: number; column: number }) => { cursor.value = pos }

const gotoIssue = (line: number) => editorRef.value?.gotoLine(line)

const copyScript = async () => {
  try {
    await navigator.clipboard.writeText(props.script || '')
    ElMessage.success('脚本已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选择')
  }
}
</script>

<style scoped lang="scss">
.script-panel {
  display: flex;
  flex-direction: column;
  min-height: 0;
  background: var(--color-bg-card);
  border: 1px solid var(--color-border-base);
  border-radius: 14px;
  box-shadow: var(--shadow-light);
  overflow: hidden;
}

.panel-head {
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

  .collapse-btn {
    flex: 0 0 auto;
    display: grid;
    place-items: center;
    width: 24px;
    height: 24px;
    margin-left: 2px;
    border: 1px solid var(--color-primary);
    border-radius: 6px;
    background: var(--color-primary);
    color: var(--color-bg-card);
    cursor: pointer;
    transition: all var(--duration-fast) var(--ease-standard);

    .el-icon { font-size: 13px; }

    &:hover {
      border-color: var(--color-primary-text);
      background: var(--color-primary-text);
    }
  }
}

.grow { flex: 1; }

.tabs {
  display: inline-flex;
  gap: 2px;
  padding: 2px;
  margin-left: 8px;
  background: var(--color-bg-hover);
  border-radius: 7px;
}

.tab {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 5px 12px;
  border: none;
  border-radius: 5px;
  background: transparent;
  font-size: 12.5px;
  font-weight: 500;
  color: var(--color-text-regular);
  cursor: pointer;
  transition: color var(--duration-fast) var(--ease-standard), background-color var(--duration-fast) var(--ease-standard), box-shadow var(--duration-fast) var(--ease-standard);

  &:hover { color: var(--color-text-primary); }
  &.on { background: var(--color-bg-card); color: var(--color-text-primary); box-shadow: var(--shadow-base); }
}

.badge {
  font-family: Consolas, monospace;
  font-size: 10px;
  font-weight: 600;
  padding: 0 4px;
  border-radius: 3px;
  background: var(--color-bg-page);
  border: 1px solid var(--color-border-lighter);
  color: var(--color-text-secondary);

  &.err { background: var(--color-danger-soft); border-color: var(--color-danger-border); color: var(--color-danger-text); }
}

.script-body {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  // 两个标签页用 v-show 切换：元素从 display:none 变为可见时动画会重新播放，以此做切换淡入
  animation: script-body-in var(--duration-base) var(--ease-enter);
}

@keyframes script-body-in {
  from { opacity: 0; }
  to { opacity: 1; }
}

.raw {
  flex: 1;
  min-height: 0;
  border: none;
  border-radius: 0;
  background: var(--color-bg-card);
  color: var(--color-text-primary);
  font-size: 12.5px;

  :deep(.cm-scroller) {
    font-family: Consolas, 'Courier New', monospace;
    line-height: 1.85;
    padding: 16px 18px;
    tab-size: 2;
  }
}

.raw-foot {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  padding: 8px 16px;
  border-top: 1px solid var(--color-border-lighter);
  font-family: Consolas, monospace;
  font-size: 11px;
  color: var(--color-text-secondary);
}

.empty {
  flex: 1;
  display: grid;
  place-items: center;
  background: var(--color-bg-card);
}

/* ── IDE ── */
.ide { background: var(--code-bg); }

.stale-alert { margin: 10px 12px 0; }

.ide-wrap {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  margin: 0;
  padding: 0;
}

.ide-top {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 10px;
  height: 34px;
  padding: 0 12px;
  background: var(--code-bg);
  border-bottom: 1px solid var(--code-border);
  font-size: 11.5px;
  color: var(--code-text-secondary);

  .file { font-family: Consolas, monospace; color: var(--code-text); }

  .dirty-flag {
    font-size: 10px;
    color: var(--code-warning-text);
    border: 1px solid var(--code-warning-border);
    background: var(--code-warning-bg);
    border-radius: 3px;
    padding: 0 5px;
  }

  .lang {
    font-family: Consolas, monospace;
    font-size: 10px;
    padding: 1px 6px;
    border-radius: 3px;
    background: var(--code-bg-hover);
    border: 1px solid var(--code-border);
  }

  .link {
    border: none;
    background: none;
    color: var(--code-text-secondary);
    font-size: 11.5px;
    padding: 2px 6px;
    border-radius: 4px;
    cursor: pointer;

    &:hover { background: var(--code-bg-hover); color: var(--code-text); }
  }
}

.ide-main {
  flex: 1;
  min-height: 0;
  display: flex;
  overflow: hidden;

  :deep(.code-viewer) { flex: 1; min-width: 0; }
}

.problems {
  flex: 0 0 auto;
  max-height: 34px;
  overflow: hidden;
  background: var(--code-bg);
  border-top: 1px solid var(--code-border);
  transition: max-height var(--duration-slow) var(--ease-standard);

  &.open { max-height: 190px; }
}

.problems-head {
  display: flex;
  align-items: center;
  gap: 12px;
  height: 33px;
  padding: 0 12px;
  cursor: pointer;
  font-size: 11.5px;
  color: var(--code-text-secondary);

  .cnt {
    font-family: Consolas, monospace;
    &.err { color: var(--code-danger); }
    &.warn { color: var(--code-warning); }
    &.zero { color: var(--code-text-muted); }
  }

  .chev {
    font-size: 8px;
    transition: transform var(--duration-slow) var(--ease-standard);
  }
}

.problems.open .problems-head .chev { transform: rotate(90deg); }

.plist {
  max-height: 150px;
  overflow-y: auto;
  border-top: 1px solid var(--code-border);
}

.pitem {
  display: flex;
  gap: 9px;
  padding: 6px 12px;
  font-size: 11.5px;
  color: var(--code-text);
  cursor: pointer;
  border-bottom: 1px solid var(--code-border);

  &:hover { background: var(--code-bg-hover); }

  .ico { flex: 0 0 auto; &.e { color: var(--code-danger); } &.w { color: var(--code-warning); } }
  .loc { flex: 0 0 auto; font-family: Consolas, monospace; color: var(--code-text-muted); }
  .txt { flex: 1; }
  .src { flex: 0 0 auto; font-family: Consolas, monospace; font-size: 10.5px; color: var(--code-text-muted); }
}

.pempty {
  padding: 10px 12px;
  font-size: 11.5px;
  color: var(--code-text-muted);
}

.statusbar {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 14px;
  height: 26px;
  padding: 0 12px;
  background: var(--code-bg);
  border-top: 1px solid var(--code-border);
  font-family: Consolas, monospace;
  font-size: 10.5px;
  color: var(--code-text-secondary);

  .err-count { color: var(--code-danger); }
}
</style>
