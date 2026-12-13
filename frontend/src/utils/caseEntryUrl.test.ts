import { describe, it, expect } from 'vitest'
import { showEntryUrl, entryUrlRequired } from './caseEntryUrl'
import { NO_LOGIN_ACCOUNT } from './loginAccount'

/**
 * 创建页「目标网址」的显示与必填规则（execution-entry-unify）：
 * 无执行环境时沿用登录方式判断（免登录必填）；选了执行环境后以环境地址为入口，网址框隐藏、不再必填。
 */
describe('caseEntryUrl 目标网址显示规则', () => {
  it('无环境 + 免登录：显示且必填（现状保持）', () => {
    expect(showEntryUrl(NO_LOGIN_ACCOUNT, null)).toBe(true)
    expect(entryUrlRequired(NO_LOGIN_ACCOUNT, null)).toBe(true)
    expect(showEntryUrl('', undefined)).toBe(true)
  })

  it('有环境 + 免登录：隐藏，不必填（入口取环境地址）', () => {
    expect(showEntryUrl(NO_LOGIN_ACCOUNT, '2128834917638832129')).toBe(false)
    expect(entryUrlRequired(NO_LOGIN_ACCOUNT, '2128834917638832129')).toBe(false)
  })

  it('有登录账户：无论是否选环境都隐藏（入口取登录网址）', () => {
    expect(showEntryUrl('2128834917638832129', null)).toBe(false)
    expect(showEntryUrl('2128834917638832129', '2128834917638832128')).toBe(false)
  })

  it('环境 id 为空白串时视为未选环境', () => {
    expect(showEntryUrl(NO_LOGIN_ACCOUNT, '')).toBe(true)
    expect(showEntryUrl(NO_LOGIN_ACCOUNT, '   ')).toBe(true)
  })
})
