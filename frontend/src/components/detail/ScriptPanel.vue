<template>
  <section class="script-panel">
    <div class="panel-head">
      <span class="idx">02</span>
      <h2>脚本</h2>
      <div class="tabs">
        <button class="tab" :class="{ on: activeTab === 'yaml' }" @click="activeTab = 'yaml'">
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
}>(), {
  yaml: '',
  script: '',
  scriptStatus: 'NONE',
  scriptDirty: false,
  savingScript: false,
  placeholderResolution: undefined,
  environmentName: null,
  variables: undefined,
})

const emit = defineEmits<{
  (e: 'update:script', value: string): void
  (e: 'save-script'): void
}>()

const activeTab = ref<'yaml' | 'code'>('yaml')
const problemsOpen = ref(false)
const editorRef = ref<InstanceType<typeof CodeViewer>>()
const cursor = ref({ line: 1, column: 1 })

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
  background: #fff;
  border: 1px solid #e2e8f0;
  border-radius: 14px;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
  overflow: hidden;
}

.panel-head {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 9px;
  height: 46px;
  padding: 0 16px;
  border-bottom: 1px solid #eef2f7;

  .idx {
    font-family: Consolas, monospace;
    font-size: 10px;
    font-weight: 600;
    letter-spacing: 1.4px;
    color: #94a3b8;
  }

  h2 { margin: 0; font-size: 13px; font-weight: 600; color: #334155; }
}

.grow { flex: 1; }

.tabs {
  display: inline-flex;
  gap: 2px;
  padding: 2px;
  margin-left: 8px;
  background: #eef2f7;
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
  color: #64748b;
  cursor: pointer;
  transition: 0.16s ease;

  &:hover { color: #334155; }
  &.on { background: #fff; color: #0f172a; box-shadow: 0 1px 2px rgba(15, 23, 42, 0.09); }
}

.badge {
  font-family: Consolas, monospace;
  font-size: 10px;
  font-weight: 600;
  padding: 0 4px;
  border-radius: 3px;
  background: #f8fafc;
  border: 1px solid #eef2f7;
  color: #94a3b8;

  &.err { background: #fef2f2; border-color: #fecaca; color: #dc2626; }
}

.script-body {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.raw {
  flex: 1;
  min-height: 0;
  border: none;
  border-radius: 0;
  background: #fbfcfe;
  color: #334155;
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
  border-top: 1px solid #eef2f7;
  font-family: Consolas, monospace;
  font-size: 11px;
  color: #94a3b8;
}

.empty {
  flex: 1;
  display: grid;
  place-items: center;
  background: #fbfcfe;
}

/* ── IDE ── */
.ide { background: #0d1117; }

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
  background: #11161d;
  border-bottom: 1px solid #161b22;
  font-size: 11.5px;
  color: #8b97a8;

  .file { font-family: Consolas, monospace; color: #c9d6e4; }

  .dirty-flag {
    font-size: 10px;
    color: #fbbf24;
    border: 1px solid #4a3a12;
    background: #221a06;
    border-radius: 3px;
    padding: 0 5px;
  }

  .lang {
    font-family: Consolas, monospace;
    font-size: 10px;
    padding: 1px 6px;
    border-radius: 3px;
    background: #1a222c;
    border: 1px solid #222c38;
  }

  .link {
    border: none;
    background: none;
    color: #8b97a8;
    font-size: 11.5px;
    padding: 2px 6px;
    border-radius: 4px;
    cursor: pointer;

    &:hover { background: #1a222c; color: #c9d6e4; }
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
  background: #0f151c;
  border-top: 1px solid #161b22;
  transition: max-height 0.2s ease;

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
  color: #8b97a8;

  .cnt {
    font-family: Consolas, monospace;
    &.err { color: #ff7b72; }
    &.warn { color: #d29922; }
    &.zero { color: #5d6b7d; }
  }

  .chev {
    font-size: 8px;
    transition: transform 0.2s;
  }
}

.problems.open .problems-head .chev { transform: rotate(90deg); }

.plist {
  max-height: 150px;
  overflow-y: auto;
  border-top: 1px solid #131a22;
}

.pitem {
  display: flex;
  gap: 9px;
  padding: 6px 12px;
  font-size: 11.5px;
  color: #a9b6c6;
  cursor: pointer;
  border-bottom: 1px solid #12181f;

  &:hover { background: #141b24; }

  .ico { flex: 0 0 auto; &.e { color: #ff7b72; } &.w { color: #d29922; } }
  .loc { flex: 0 0 auto; font-family: Consolas, monospace; color: #5d6b7d; }
  .txt { flex: 1; }
  .src { flex: 0 0 auto; font-family: Consolas, monospace; font-size: 10.5px; color: #4a5666; }
}

.pempty {
  padding: 10px 12px;
  font-size: 11.5px;
  color: #5d6b7d;
}

.statusbar {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 14px;
  height: 26px;
  padding: 0 12px;
  background: #11161d;
  border-top: 1px solid #161b22;
  font-family: Consolas, monospace;
  font-size: 10.5px;
  color: #6b7785;

  .err-count { color: #ff7b72; }
}
</style>
