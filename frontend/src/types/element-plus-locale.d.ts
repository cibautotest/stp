// element-plus 的 dist/locale 产物未附带类型声明，此处补充声明以通过类型检查
declare module 'element-plus/dist/locale/zh-cn.mjs' {
  import type { Language } from 'element-plus/es/locale'
  const zhCn: Language
  export default zhCn
}
