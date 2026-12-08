import { needsTargetUrl } from './loginAccount'

/**
 * 创建页「目标网址」输入框的显示与必填规则。
 * 不用登录时用例自己要有入口地址；选了执行环境后入口取环境地址（执行时由后端按环境 baseUrl 兜底），
 * 所以只有「免登录且未选执行环境」才显示并要求填写。选了账户（含新建）时入口取登录网址，与是否选环境无关。
 */
export function showEntryUrl(loginMethodId: string | null | undefined, environmentId: string | null | undefined): boolean {
  return needsTargetUrl(loginMethodId) && !environmentId?.trim()
}

/** 目标网址是否必填：与显示条件一致（隐藏即不必填） */
export function entryUrlRequired(loginMethodId: string | null | undefined, environmentId: string | null | undefined): boolean {
  return showEntryUrl(loginMethodId, environmentId)
}
