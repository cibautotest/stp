<template>
  <div class="cache-view">
    <div v-if="view.lines.length" class="cache-view-bar">
      <span class="bar-meta">YAML · {{ view.lines.length }} 行 · {{ visibleRows.length }} 行可见</span>
      <el-button link type="primary" size="small" @click="toggleAll">
        {{ allCollapsed ? '全部展开' : '全部收起' }}
      </el-button>
    </div>

    <div v-if="view.lines.length" class="code-scroll">
      <div
        v-for="row in visibleRows"
        :key="row.line.no"
        class="code-row"
        :class="{ 'is-folded': row.folded, 'is-node-head': row.line.isNodeHeader, 'is-foldable': row.line.foldId !== undefined }"
        :title="row.line.foldId !== undefined ? (row.folded ? '点击展开该行' : '点击收起该行') : undefined"
        @click="row.line.foldId !== undefined && toggleFold(row.line.foldId)"
      >
        <button
          v-if="row.line.foldId !== undefined"
          type="button"
          class="fold-btn"
          :title="row.folded ? '展开' : '收起'"
          :aria-label="row.folded ? '展开' : '收起'"
          @click.stop="toggleFold(row.line.foldId)"
        >
          <span class="chev" :class="{ open: !row.folded }">▸</span>
        </button>
        <span v-else class="fold-spacer" />

        <span class="line-no">{{ row.line.no }}</span>
        <code class="line-code">
          <span v-for="(tk, ti) in row.line.tokens" :key="ti" :class="`tok-${tk.cls}`">{{ tk.text }}</span><template v-if="row.folded">
            <span class="fold-ellipsis"> … </span>
            <span v-if="row.summary" class="fold-summary">{{ row.summary }}</span>
            <span class="fold-count">{{ row.hidden }} 行已折叠</span>
          </template>
        </code>
        <span v-if="row.line.locateRef" class="locate-eye-wrap" @click.stop>
          <el-popover
            trigger="click"
            placement="right"
            :width="420"
            popper-class="cache-locate-popper"
          >
            <template #reference>
              <button
                type="button"
                class="locate-eye-btn"
                :title="`查看 locate 缓存：${row.line.locateRef.prompt}`"
                :aria-label="`查看 locate 缓存：${row.line.locateRef.prompt}`"
              >
                <el-icon><View /></el-icon>
              </button>
            </template>
            <div class="locate-pop">
              <div class="pop-title">{{ row.line.locateRef.prompt }}</div>
              <template v-if="row.line.locateRef.matched">
                <div class="pop-meta">
                  已匹配 locate 节点 #{{ row.line.locateRef.nodeIndex }} · {{ row.line.locateRef.xpaths?.length || 0 }} 个 xpath
                </div>
                <pre v-if="row.line.locateRef.nodeYaml" class="pop-code">{{ row.line.locateRef.nodeYaml }}</pre>
                <div v-else class="pop-empty">该 locate 节点暂无缓存数据</div>
              </template>
              <div v-else class="pop-empty">未找到对应 prompt 的 locate 节点</div>
            </div>
          </el-popover>
        </span>
      </div>
    </div>

    <div v-else class="cache-view-empty">暂无缓存内容</div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { View } from '@element-plus/icons-vue'
import { buildCacheCodeView } from '@/utils/cacheView'

interface VisibleRow {
  line: ReturnType<typeof buildCacheCodeView>['lines'][number]
  folded: boolean
  hidden: number
  summary?: string
}

/**
 * 缓存内容展示（类似 JSON Viewer 的代码文本折叠）：
 * 整份 Midscene 缓存 YAML 按行做语法高亮，带行号；
 * 有子级缩进的行左侧有折叠箭头，点击箭头可在文本中收起/展开（节点首行 `- type:` 默认折叠并展示 prompt 摘要）。
 */
const props = defineProps<{ content: string }>()

const view = computed(() => buildCacheCodeView(props.content || ''))
const nodeFoldIds = computed(() => view.value.folds.filter(f => f.isNodeHeader).map(f => f.id))
const foldedIds = ref<Set<number>>(new Set())

const allCollapsed = computed(() => {
  const ids = nodeFoldIds.value
  return ids.length > 0 && ids.every(id => foldedIds.value.has(id))
})

watch(view, (next, prev) => {
  if (next === prev) return
  // 内容切换（页签切换/重新加载/删除）时恢复默认：折叠各缓存节点，展开显示节点列表
  foldedIds.value = new Set(next.folds.filter(f => f.isNodeHeader).map(f => f.id))
}, { immediate: true })

const toggleFold = (id: number) => {
  const next = new Set(foldedIds.value)
  if (next.has(id)) next.delete(id)
  else next.add(id)
  foldedIds.value = next
}

const toggleAll = () => {
  foldedIds.value = allCollapsed.value ? new Set() : new Set(nodeFoldIds.value)
}

/** 按折叠状态过滤可见行：折叠行仅保留首行并追加省略提示，跳过其子行 */
const visibleRows = computed<VisibleRow[]>(() => {
  const { lines, folds } = view.value
  const foldMap = new Map(folds.map(f => [f.id, f]))
  const out: VisibleRow[] = []
  let i = 0
  while (i < lines.length) {
    const line = lines[i]
    if (line.foldId !== undefined && foldedIds.value.has(line.foldId)) {
      const fold = foldMap.get(line.foldId)!
      out.push({
        line,
        folded: true,
        hidden: fold.end - fold.start,
        summary: fold.summary,
      })
      i = fold.end + 1
    } else {
      out.push({ line, folded: false, hidden: 0 })
      i++
    }
  }
  return out
})
</script>

<style scoped lang="scss">
.cache-view {
  display: flex;
  flex-direction: column;
  min-height: 0;
}

.cache-view-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 2px 6px;

  .bar-meta {
    font-size: 11.5px;
    color: var(--color-text-secondary);
  }
}

.code-scroll {
  max-height: 52vh;
  overflow: auto;
  padding: 8px 0;
  border: 1px solid #e2e8f0;
  border-radius: 7px;
  background: #f8fafc;
  color: #1f2937;
  font-family: Consolas, 'Courier New', monospace;
  font-size: 11.5px;
  line-height: 1.85;
}

.code-row {
  display: flex;
  align-items: flex-start;
  min-width: max-content;
  padding-right: 14px;

  &:hover { background: rgba(15, 23, 42, 0.05); }
  &.is-folded { background: rgba(37, 99, 235, 0.06); }
  &.is-foldable { cursor: pointer; }
}

.fold-btn,
.fold-spacer {
  flex: 0 0 auto;
  width: 24px;
  height: 22px;
}

.fold-btn {
  display: grid;
  place-items: center;
  padding: 0;
  border: none;
  border-radius: 4px;
  background: transparent;
  color: #64748b;
  cursor: pointer;
  transition: background 0.15s ease, color 0.15s ease;

  &:hover {
    background: #dbeafe;
    color: #1d4ed8;
  }

  .chev {
    display: inline-block;
    font-size: 15px;
    font-weight: 700;
    line-height: 1;
    transition: transform 0.15s ease;

    &.open { transform: rotate(90deg); }
  }
}

.code-row.is-folded .fold-btn {
  background: #dbeafe;
  color: #1d4ed8;
}

.line-no {
  flex: 0 0 auto;
  width: 38px;
  padding-right: 12px;
  text-align: right;
  color: #94a3b8;
  user-select: none;
}

.line-code {
  flex: 0 0 auto;
  white-space: pre;
  font-family: inherit;
}

.locate-eye-wrap {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  margin-left: 6px;
  height: 22px;
}

.locate-eye-btn {
  display: inline-grid;
  place-items: center;
  width: 20px;
  height: 20px;
  padding: 0;
  border: 1px solid #cbd5e1;
  border-radius: 4px;
  background: #fff;
  color: #64748b;
  cursor: pointer;
  transition: all 0.15s ease;

  .el-icon { font-size: 12px; }

  &:hover {
    border-color: #93c5fd;
    background: #eff6ff;
    color: #1d4ed8;
  }
}

.tok-key { color: #0550ae; }
.tok-str { color: #0a7a52; }
.tok-num { color: #b45309; }
.tok-bool { color: #c026d3; }
.tok-op { color: #7c3aed; }
.tok-punct { color: #64748b; }
.tok-comment { color: #94a3b8; font-style: italic; }
.tok-ws { color: inherit; }
.tok-plain { color: #1f2937; }

.fold-ellipsis {
  color: #64748b;
  font-weight: 700;
}

.fold-summary {
  color: #0550ae;
  font-weight: 600;
}

.fold-count {
  margin-left: 6px;
  padding: 1px 6px;
  border-radius: 4px;
  background: #e2e8f0;
  color: #475569;
  font-size: 10.5px;
  white-space: nowrap;
}

.cache-view-empty {
  padding: 24px 0;
  text-align: center;
  font-size: 13px;
  color: var(--color-text-secondary);
}
</style>

<style lang="scss">
.cache-locate-popper.el-popover {
  padding: 10px 12px;
}

.cache-locate-popper {
  .locate-pop { min-width: 0; }
  .pop-title {
    margin-bottom: 4px;
    font-size: 12.5px;
    font-weight: 600;
    color: #1f2937;
    word-break: break-word;
  }
  .pop-meta {
    margin-bottom: 8px;
    font-size: 11px;
    color: #64748b;
  }
  .pop-code {
    margin: 0;
    padding: 8px 10px;
    max-height: 300px;
    overflow: auto;
    border: 1px solid #e2e8f0;
    border-radius: 6px;
    background: #f8fafc;
    color: #1f2937;
    font-family: Consolas, 'Courier New', monospace;
    font-size: 11.5px;
    line-height: 1.7;
    white-space: pre-wrap;
    word-break: break-all;
  }
  .pop-empty {
    padding: 8px 0;
    font-size: 12px;
    color: #64748b;
  }
}
</style>
