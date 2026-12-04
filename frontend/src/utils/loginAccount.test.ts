import { describe, it, expect } from 'vitest'
import {
  NO_LOGIN_ACCOUNT,
  NEW_LOGIN_ACCOUNT,
  isNoLoginAccount,
  isNewLoginAccount,
  isSavedAccount,
  needsTargetUrl,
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
