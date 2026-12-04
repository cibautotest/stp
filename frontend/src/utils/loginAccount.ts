/**
 * 登录账户下拉的选中值约定：真实账户是 id 字符串，"不用登录"与"新建登录账号…"是两个哨兵值。
 * 哨兵值必须是非空字符串：空字符串会被 el-select 当成未选择而显示占位文字，用户看不出当前是"不用登录"。
 * 凡是按"当前选了什么账户"分支的地方都用这里的判断，不要在模板里写 !id 或与哨兵值直接比较。
 */
export const NO_LOGIN_ACCOUNT = '__NONE__'
export const NEW_LOGIN_ACCOUNT = '__NEW__'

/** 不用登录：哨兵值或空值（项目刚切换、尚未加载账户列表时） */
export function isNoLoginAccount(id: string | null | undefined): boolean {
  return !id || id === NO_LOGIN_ACCOUNT
}

export function isNewLoginAccount(id: string | null | undefined): boolean {
  return id === NEW_LOGIN_ACCOUNT
}

/** 已保存的真实账户 */
export function isSavedAccount(id: string | null | undefined): boolean {
  return !!id && id !== NO_LOGIN_ACCOUNT && id !== NEW_LOGIN_ACCOUNT
}

/** 不用登录时用例自己要填目标网址；选了账户（含新建）时以登录网址为入口 */
export function needsTargetUrl(id: string | null | undefined): boolean {
  return isNoLoginAccount(id)
}

export type EnvLoginType = 'none' | 'cas' | 'local'

/**
 * 环境的登录类型 = 其默认账户的类型；没有默认账户即免登录。
 * 环境本身不单独保存登录类型（后端只存默认账户引用），这里只是把账户类型翻译成界面上的单选项。
 */
export function loginTypeOf(method: { type?: string | null } | null | undefined): EnvLoginType {
  return method?.type === 'cas' || method?.type === 'local' ? method.type : 'none'
}

/**
 * 环境弹窗里切换登录类型后，默认账户该落成谁：
 * - 切到免登录 → 清空
 * - 当前账户仍属于新类型 → 保留用户的选择
 * - 否则取该类型下的第一个账户；该类型下没有账户则清空
 */
export function resolveDefaultAccount(
  currentId: string | null | undefined,
  nextType: EnvLoginType,
  accounts: { id: string; type?: string | null }[],
): string {
  if (nextType === 'none') return ''
  if (accounts.some(a => a.id === currentId && loginTypeOf(a) === nextType)) return currentId as string
  return accounts.find(a => loginTypeOf(a) === nextType)?.id ?? ''
}

/**
 * 确认执行弹窗里可以换的账户：环境没有"登录类型"字段，类型由默认账户推出，只用来筛选候选。
 * - 环境默认账户是 CAS / 本地登录 → 只列同类型的账户
 * - 环境没有默认账户（或默认账户已不在列表里）→ 列出全部账户
 * 免登录类型的项不算账户（"不登录"是下拉里单独的一项）；当前生效的账户即使不符合筛选也要在列表里，否则下拉显示不出选中项。
 */
export function candidateAccounts<T extends { id: string; type?: string | null }>(
  accounts: T[],
  environmentDefaultLoginId: string | null | undefined,
  effectiveId: string | null | undefined,
): T[] {
  const real = accounts.filter(a => loginTypeOf(a) !== 'none')
  const envType = loginTypeOf(real.find(a => a.id === environmentDefaultLoginId))
  const picked = envType === 'none' ? real : real.filter(a => loginTypeOf(a) === envType)
  const effective = real.find(a => a.id === effectiveId && !picked.some(p => p.id === a.id))
  return effective ? [...picked, effective] : picked
}

export interface LoginDecisionInput {
  /** 确认执行弹窗里选的账户；空串 = 不登录 */
  selected: string
  /** 用例直绑的账户 */
  caseLoginMethodId: string | null | undefined
  /** 所选环境的默认账户 */
  environmentDefaultLoginId: string | null | undefined
  /** 用户是否勾了"后续都用这个账户" */
  remember: boolean
}

export interface LoginDecision {
  /** 传给执行接口的临时账户：null = 不覆盖；空串 = 本次不登录；其余 = 账户 id */
  override: string | null
  /** 要写回用例的绑定：null = 不改；空串 = 解绑；其余 = 账户 id */
  persist: string | null
  /** 没法按用户意图做到时给用户看的原因 */
  warning: string | null
}

/**
 * 确认执行弹窗里的账户选择怎么落地：
 * 生效账户 = 用例直绑 > 环境默认。没改账户就不覆盖；改了只影响本次执行；
 * 勾了"后续都用这个账户"才写回用例绑定，之后点"执行"直接按它跑。
 */
export function loginDecision(input: LoginDecisionInput): LoginDecision {
  const selected = input.selected
  const direct = input.caseLoginMethodId || ''
  const effective = direct || input.environmentDefaultLoginId || ''
  const unchanged = selected === effective
  if (!input.remember) {
    return { override: unchanged ? null : selected, persist: null, warning: null }
  }
  // 记住"不登录"：解绑后会回落到环境默认账户，做不到时如实说明
  if (!selected && input.environmentDefaultLoginId) {
    return {
      override: selected,
      persist: null,
      warning: '该环境配置了环境默认账户，解绑后仍会使用它；要固定为不登录，请先在项目设置里清除该环境的环境默认账户',
    }
  }
  return { override: unchanged ? null : selected, persist: direct === selected ? null : selected, warning: null }
}
