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
