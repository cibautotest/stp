<template>
  <div class="report-overview">
    <div v-if="$slots.summary" class="overview-summary">
      <slot name="summary" />
    </div>
    <div class="overview-sections">
      <section v-for="section in sections" :key="section.title" class="overview-section">
        <header class="overview-section-head">
          <h4>{{ section.title }}</h4>
          <span v-if="section.note" class="overview-section-note">{{ section.note }}</span>
        </header>
        <dl v-if="section.items.length" class="overview-kv-grid" :class="`cols-${section.columns || 2}`">
          <div
            v-for="(item, index) in section.items"
            :key="`${item.label}-${index}`"
            class="overview-kv"
            :class="{ 'is-wide': item.wide }"
          >
            <dt>{{ item.label }}</dt>
            <dd>
              <el-tag v-if="item.type === 'tag'" :type="item.tagType || 'info'" size="small" disable-transitions>
                {{ item.value ?? '-' }}
              </el-tag>
              <span v-else-if="item.type === 'list'" class="overview-chips">
                <span v-for="entry in item.entries || []" :key="entry" class="overview-chip">{{ entry }}</span>
                <span v-if="!item.entries?.length" class="overview-empty">无</span>
              </span>
              <span
                v-else
                class="overview-value"
                :class="[item.tone ? `is-${item.tone}` : '', item.mono ? 'is-mono' : '']"
                :title="String(item.value ?? '')"
              >{{ item.value === null || item.value === undefined || item.value === '' ? '-' : item.value }}</span>
            </dd>
          </div>
        </dl>
        <div v-else class="overview-empty-block">{{ section.emptyText || '暂无数据' }}</div>
      </section>
    </div>
    <slot />
  </div>
</template>

<script setup lang="ts">
import type { OverviewSection } from '@/utils/reportOverview'

defineProps<{
  sections: OverviewSection[]
}>()
</script>

<style lang="scss" scoped>
.report-overview {
  display: flex;
  flex-direction: column;
  gap: 18px;
  padding: 6px 2px 16px;
  color: var(--color-text-primary);
}
.overview-summary {
  padding-bottom: 14px;
  border-bottom: 1px solid var(--color-border-light);
}
.overview-sections {
  display: grid;
  grid-template-columns: minmax(0, 1.15fr) minmax(0, 1fr);
  gap: 0 40px;
  align-items: start;
}
.overview-section {
  min-width: 0;
}
.overview-section-head {
  display: flex;
  align-items: baseline;
  gap: 10px;
  padding-bottom: 7px;
  border-bottom: 1px solid var(--color-border-light);
  h4 {
    margin: 0;
    font-size: 13px;
    font-weight: 600;
    letter-spacing: 0.02em;
    color: var(--color-text-primary);
  }
}
.overview-section-note {
  font-size: 12px;
  color: var(--color-text-secondary);
}
.overview-kv-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  column-gap: 24px;
  margin: 0;
  &.cols-1 { grid-template-columns: minmax(0, 1fr); }
  &.cols-3 { grid-template-columns: repeat(3, minmax(0, 1fr)); }
}
.overview-kv {
  display: grid;
  grid-template-columns: 78px minmax(0, 1fr);
  gap: 8px;
  align-items: baseline;
  min-width: 0;
  padding: 6px 0;
  border-bottom: 1px solid var(--color-border-extra-light);
  font-size: 13px;
  line-height: 1.45;
  &.is-wide { grid-column: 1 / -1; }
  dt {
    color: var(--color-text-secondary);
    white-space: nowrap;
  }
  dd {
    margin: 0;
    min-width: 0;
    color: var(--color-text-primary);
  }
}
.overview-value {
  display: inline-block;
  max-width: 100%;
  word-break: break-word;
  &.is-mono {
    font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, "Liberation Mono", "Courier New", monospace;
    font-size: 12px;
  }
  &.is-success { color: var(--color-success, #67c23a); }
  &.is-danger { color: var(--color-danger, #f56c6c); }
  &.is-warning { color: var(--color-warning, #e6a23c); }
  &.is-muted { color: var(--color-text-secondary); }
}
.overview-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.overview-chip {
  display: inline-block;
  padding: 1px 7px;
  border-radius: 3px;
  background: var(--el-fill-color-light);
  color: var(--color-text-regular);
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, "Liberation Mono", "Courier New", monospace;
  font-size: 12px;
  line-height: 1.5;
}
.overview-empty,
.overview-empty-block {
  color: var(--color-text-secondary);
  font-size: 12px;
}
.overview-empty-block {
  padding: 14px 0;
}
@media (max-width: 1100px) {
  .overview-sections {
    grid-template-columns: minmax(0, 1fr);
    gap: 18px;
  }
}
@media (max-width: 720px) {
  .overview-kv-grid,
  .overview-kv-grid.cols-3 {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
