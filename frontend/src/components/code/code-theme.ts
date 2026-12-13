import { EditorView } from '@codemirror/view'
import { HighlightStyle, syntaxHighlighting } from '@codemirror/language'
import { tags } from '@lezer/highlight'

/**
 * 代码编辑器深色主题（CodeMirror 6）
 *
 * 底色 / 文字 / 选区 / 行号取自 --code-* 令牌，与脚本面板、执行终端、YAML 源码框是同一套；
 * 语法色取自 --code-syn-* 令牌。两处令牌都在 variables.scss 维护，这里不写死颜色值。
 */
const v = (name: string) => `var(--code-${name})`
const tint = (token: string, percent: number) => `color-mix(in srgb, ${v(token)} ${percent}%, transparent)`

const codeEditorTheme = EditorView.theme({
  '&': { color: v('text'), backgroundColor: v('bg') },
  '.cm-content': { caretColor: v('text') },
  '.cm-cursor, .cm-dropCursor': { borderLeftColor: v('text') },
  '&.cm-focused > .cm-scroller > .cm-selectionLayer .cm-selectionBackground, .cm-selectionBackground, .cm-content ::selection': {
    backgroundColor: tint('text', 20),
  },
  '.cm-panels': { backgroundColor: v('bg-elev'), color: v('text') },
  '.cm-panels.cm-panels-top': { borderBottom: `1px solid ${v('border-strong')}` },
  '.cm-panels.cm-panels-bottom': { borderTop: `1px solid ${v('border-strong')}` },
  '.cm-searchMatch': { backgroundColor: tint('warning', 28), outline: `1px solid ${v('warning')}` },
  '.cm-searchMatch.cm-searchMatch-selected': { backgroundColor: tint('warning', 45) },
  '.cm-activeLine': { backgroundColor: v('bg-hover') },
  '.cm-selectionMatch': { backgroundColor: tint('success', 14) },
  '&.cm-focused .cm-matchingBracket, &.cm-focused .cm-nonmatchingBracket': { backgroundColor: tint('text', 18) },
  '.cm-gutters': { backgroundColor: v('bg'), color: v('text-muted'), border: 'none' },
  '.cm-activeLineGutter': { backgroundColor: v('bg-hover'), color: v('text') },
  '.cm-foldPlaceholder': { backgroundColor: 'transparent', border: 'none', color: v('text-secondary') },
  '.cm-tooltip': { border: `1px solid ${v('border-strong')}`, backgroundColor: v('bg-elev') },
  '.cm-tooltip .cm-tooltip-arrow:before': { borderTopColor: 'transparent', borderBottomColor: 'transparent' },
  '.cm-tooltip .cm-tooltip-arrow:after': { borderTopColor: v('bg-elev'), borderBottomColor: v('bg-elev') },
  '.cm-tooltip-autocomplete > ul > li[aria-selected]': { backgroundColor: v('bg-hover'), color: v('text') },
  '.cm-textfield': { backgroundColor: v('bg'), color: v('text'), border: `1px solid ${v('border-strong')}` },
  '.cm-button': { backgroundImage: 'none', backgroundColor: v('bg-hover'), color: v('text'), border: `1px solid ${v('border-strong')}` },
}, { dark: true })

const codeHighlightStyle = HighlightStyle.define([
  { tag: tags.keyword, color: v('syn-keyword') },
  { tag: [tags.name, tags.deleted, tags.character, tags.propertyName, tags.macroName], color: v('syn-variable') },
  { tag: [tags.function(tags.variableName), tags.labelName], color: v('syn-function') },
  { tag: [tags.color, tags.constant(tags.name), tags.standard(tags.name)], color: v('syn-constant') },
  { tag: [tags.definition(tags.name), tags.separator], color: v('text') },
  { tag: [tags.typeName, tags.className, tags.number, tags.changed, tags.annotation, tags.modifier, tags.self, tags.namespace], color: v('syn-type') },
  { tag: [tags.operator, tags.operatorKeyword, tags.url, tags.escape, tags.regexp, tags.link, tags.special(tags.string)], color: v('syn-operator') },
  { tag: [tags.meta, tags.comment], color: v('syn-comment') },
  { tag: tags.strong, fontWeight: 'bold' },
  { tag: tags.emphasis, fontStyle: 'italic' },
  { tag: tags.strikethrough, textDecoration: 'line-through' },
  { tag: tags.link, color: v('syn-comment'), textDecoration: 'underline' },
  { tag: tags.heading, fontWeight: 'bold', color: v('syn-variable') },
  { tag: [tags.atom, tags.bool, tags.special(tags.variableName)], color: v('syn-constant') },
  { tag: [tags.processingInstruction, tags.string, tags.inserted], color: v('syn-string') },
  { tag: tags.invalid, color: v('danger') },
])

/** 编辑器主题 + 语法高亮，作为 Extension 传入 EditorState */
export const codeTheme = [codeEditorTheme, syntaxHighlighting(codeHighlightStyle)]
