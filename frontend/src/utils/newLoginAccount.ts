import type { LoginMethod, LoginMethodType } from '@/api/cases'

/**
 * 新建登录账户的表单（创建页与执行确认框共用）。
 * 选了执行环境时登录网址默认取环境地址：表单里带出来，留空保存也按环境地址处理。
 */
export interface NewAccountExtraStep { valueType: string; customName: string; desc: string }

export interface NewAccountFormData {
  type: LoginMethodType
  loginUrl: string
  username: string
  password: string
  extraSteps: NewAccountExtraStep[]
}

export const emptyNewAccountForm = (): NewAccountFormData => ({
  type: 'cas', loginUrl: '', username: '', password: '', extraSteps: [],
})

/** 登录网址的最终取值：填了用填的；留空则取所选环境的地址；都没有为空 */
export function effectiveLoginUrl(loginUrl: string | null | undefined, envBaseUrl: string | null | undefined): string {
  const own = (loginUrl || '').trim()
  if (own) return own
  return (envBaseUrl || '').trim()
}

/** 保存前校验，通过返回 null，否则返回给用户看的原因 */
export function validateNewAccount(form: NewAccountFormData, envBaseUrl: string | null | undefined): string | null {
  if (!effectiveLoginUrl(form.loginUrl, envBaseUrl)) return '请输入登录网址'
  if (!form.username.trim() || !form.password.trim()) return '请输入账号和密码'
  for (const s of form.extraSteps) {
    if (!s.valueType) return '请选择补充步骤的动态值类型'
    if (s.valueType === '自定义' && !s.customName.trim()) return '请输入自定义动态值名称'
    if (!s.desc.trim()) return '请填写补充步骤内容'
  }
  return null
}

/** 补充步骤（结构化）→ stepsNlp 存储文本（[动态] 前缀，与执行引擎兼容） */
export function extraStepsToNlp(steps: NewAccountExtraStep[]): string {
  return steps.filter(s => s.desc.trim()).map(s => `[动态] ${s.desc.trim()}`).join('\n')
}

/** 转成新建登录方式接口的请求体（账号即角色名，角色名默认 "{type}登录-{账号}"） */
export function toCreatePayload(
  form: NewAccountFormData, projectId: string, envBaseUrl: string | null | undefined,
): Omit<LoginMethod, 'id' | 'cacheStatus'> {
  const username = form.username.trim()
  return {
    projectId,
    type: form.type,
    name: `${form.type}登录-${username}`,
    roleName: username,
    loginUrl: effectiveLoginUrl(form.loginUrl, envBaseUrl),
    username,
    password: form.password,
    stepsNlp: extraStepsToNlp(form.extraSteps) || undefined,
  }
}
