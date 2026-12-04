import { describe, it, expect } from 'vitest'
import {
  NO_LOGIN_ACCOUNT,
  NEW_LOGIN_ACCOUNT,
  isNoLoginAccount,
  isNewLoginAccount,
  isSavedAccount,
  needsTargetUrl,
  loginTypeOf,
  resolveDefaultAccount,
  candidateAccounts,
  loginDecision,
} from './loginAccount'

/**
 * 登录账户下拉的选中值是字符串：真实账户是 id，另外两个特殊项是哨兵值。
 * 这些判断散落在模板条件里时最容易出错（例如用 !id 判断"不用登录"，而哨兵值非空字符串）。
 */
describe('loginAccount 哨兵值', () => {
  it('哨兵值都是非空字符串，且互不相同（空字符串会被下拉当成未选择而显示占位文字）', () => {
    expect(NO_LOGIN_ACCOUNT).toBeTruthy()
    expect(NEW_LOGIN_ACCOUNT).toBeTruthy()
    expect(NO_LOGIN_ACCOUNT).not.toBe(NEW_LOGIN_ACCOUNT)
  })

  it('isNoLoginAccount：哨兵值与空值都算不用登录，新建项与真实 id 不算', () => {
    expect(isNoLoginAccount(NO_LOGIN_ACCOUNT)).toBe(true)
    expect(isNoLoginAccount('')).toBe(true)
    expect(isNoLoginAccount(null)).toBe(true)
    expect(isNoLoginAccount(undefined)).toBe(true)
    expect(isNoLoginAccount(NEW_LOGIN_ACCOUNT)).toBe(false)
    expect(isNoLoginAccount('2128834917638832129')).toBe(false)
  })

  it('isNewLoginAccount：只认新建项', () => {
    expect(isNewLoginAccount(NEW_LOGIN_ACCOUNT)).toBe(true)
    expect(isNewLoginAccount(NO_LOGIN_ACCOUNT)).toBe(false)
    expect(isNewLoginAccount('2128834917638832129')).toBe(false)
    expect(isNewLoginAccount('')).toBe(false)
  })

  it('isSavedAccount：只有真实账户 id 为真', () => {
    expect(isSavedAccount('2128834917638832129')).toBe(true)
    expect(isSavedAccount(NO_LOGIN_ACCOUNT)).toBe(false)
    expect(isSavedAccount(NEW_LOGIN_ACCOUNT)).toBe(false)
    expect(isSavedAccount('')).toBe(false)
  })

  it('needsTargetUrl：只有"不用登录"时用例自己需要目标网址（选了账户时以登录网址为入口）', () => {
    expect(needsTargetUrl(NO_LOGIN_ACCOUNT)).toBe(true)
    expect(needsTargetUrl('')).toBe(true)
    expect(needsTargetUrl('2128834917638832129')).toBe(false)
    expect(needsTargetUrl(NEW_LOGIN_ACCOUNT)).toBe(false)
  })
})

describe('环境弹窗：登录类型与默认账户', () => {
  const accounts = [
    { id: 'a-cas', type: 'cas' as const },
    { id: 'a-local-1', type: 'local' as const },
    { id: 'a-local-2', type: 'local' as const },
  ]

  it('loginTypeOf：环境的登录类型就是默认账户的类型，没有默认账户即免登录', () => {
    expect(loginTypeOf(null)).toBe('none')
    expect(loginTypeOf(undefined)).toBe('none')
    expect(loginTypeOf({ type: 'cas' })).toBe('cas')
    expect(loginTypeOf({ type: 'local' })).toBe('local')
    expect(loginTypeOf({ type: 'none' })).toBe('none')
  })

  it('切到免登录时清空默认账户', () => {
    expect(resolveDefaultAccount('a-local-1', 'none', accounts)).toBe('')
  })

  it('切换登录类型时：当前账户仍是该类型则保留，否则取该类型的第一个账户', () => {
    expect(resolveDefaultAccount('a-local-1', 'local', accounts)).toBe('a-local-1')
    expect(resolveDefaultAccount('a-local-1', 'cas', accounts)).toBe('a-cas')
    expect(resolveDefaultAccount('', 'local', accounts)).toBe('a-local-1')
  })

  it('该类型下没有账户时回落为空（不保留其它类型的账户）', () => {
    expect(resolveDefaultAccount('a-cas', 'local', [accounts[0]])).toBe('')
  })
})

describe('candidateAccounts：确认执行弹窗里可换的账户', () => {
  const accounts = [
    { id: 'a-cas', type: 'cas' as const },
    { id: 'a-local-1', type: 'local' as const },
    { id: 'a-local-2', type: 'local' as const },
    { id: 'a-none', type: 'none' as const },
  ]

  it('环境默认账户是本地登录 → 只列本地登录账户（登录类型只用来筛选候选）', () => {
    expect(candidateAccounts(accounts, 'a-local-1', 'a-local-1').map(a => a.id)).toEqual(['a-local-1', 'a-local-2'])
  })

  it('环境默认账户是 CAS → 只列 CAS 账户', () => {
    expect(candidateAccounts(accounts, 'a-cas', 'a-cas').map(a => a.id)).toEqual(['a-cas'])
  })

  it('环境没有默认账户 → 列出全部账户（不含免登录类型的项）', () => {
    expect(candidateAccounts(accounts, null, null).map(a => a.id)).toEqual(['a-cas', 'a-local-1', 'a-local-2'])
  })

  it('用例直绑的账户不在环境登录类型下时也要出现在候选里，保证当前生效账户能选中', () => {
    expect(candidateAccounts(accounts, 'a-cas', 'a-local-2').map(a => a.id)).toEqual(['a-cas', 'a-local-2'])
  })
})

describe('loginDecision：确认执行弹窗里的账户选择怎么落到本次执行与用例绑定', () => {
  // selected：弹窗里选的账户（空串 = 不登录）；case：用例直绑；envDefault：所选环境的默认账户
  const decide = (selected: string, o: { case?: string | null; envDefault?: string | null; remember: boolean }) =>
    loginDecision({ selected, caseLoginMethodId: o.case ?? null, environmentDefaultLoginId: o.envDefault ?? null, remember: o.remember })

  it('没改账户、也不记住 → 不覆盖、不改绑定', () => {
    expect(decide('a', { case: 'a', remember: false })).toEqual({ override: null, persist: null, warning: null })
    expect(decide('', { remember: false })).toEqual({ override: null, persist: null, warning: null })
  })

  it('临时换账户、不记住 → 只覆盖本次执行，不改用例绑定', () => {
    expect(decide('b', { case: 'a', remember: false })).toEqual({ override: 'b', persist: null, warning: null })
  })

  it('选了"不登录"而当前有生效账户（直绑或环境默认）→ 本次覆盖为不登录', () => {
    expect(decide('', { case: 'a', remember: false }).override).toBe('')
    expect(decide('', { envDefault: 'e', remember: false }).override).toBe('')
  })

  it('换账户并记住 → 写回用例绑定，本次也用它', () => {
    expect(decide('b', { case: 'a', remember: true })).toEqual({ override: 'b', persist: 'b', warning: null })
  })

  it('当前用的是环境默认账户，不改账户只点记住 → 把它固定为用例绑定（之后换环境默认账户不影响这条用例）', () => {
    expect(decide('e', { envDefault: 'e', remember: true })).toEqual({ override: null, persist: 'e', warning: null })
  })

  it('想记住"不登录"，但所选环境有默认账户 → 解绑后会回落到环境默认，无法做到，给出原因且不写回', () => {
    const d = decide('', { envDefault: 'e', remember: true })
    expect(d.persist).toBeNull()
    expect(d.override).toBe('')
    expect(d.warning).toContain('环境默认账户')
  })

  it('想记住"不登录"且环境没有默认账户 → 清掉用例的直绑', () => {
    expect(decide('', { case: 'a', remember: true })).toEqual({ override: '', persist: '', warning: null })
  })
})