import { describe, it, expect } from 'vitest'
import {
  emptyNewAccountForm,
  effectiveLoginUrl,
  validateNewAccount,
  extraStepsToNlp,
  toCreatePayload,
  type NewAccountFormData,
} from './newLoginAccount'

/**
 * 新建登录账户表单（创建页与执行确认框共用）：登录网址在选了环境时默认取环境地址。
 */
const form = (over: Partial<NewAccountFormData> = {}): NewAccountFormData => ({ ...emptyNewAccountForm(), loginUrl: 'https://sso.example.com/login', username: 'zhangsan', password: 'pw', ...over })

describe('effectiveLoginUrl：登录网址的取值', () => {
  it('填了登录网址 → 用填写的', () => {
    expect(effectiveLoginUrl(' https://sso.example.com/login ', 'https://sit.example.com')).toBe('https://sso.example.com/login')
  })

  it('没填但选了环境 → 默认取环境地址', () => {
    expect(effectiveLoginUrl('', 'https://sit.example.com')).toBe('https://sit.example.com')
    expect(effectiveLoginUrl('   ', ' https://sit.example.com ')).toBe('https://sit.example.com')
  })

  it('都没填 → 空', () => {
    expect(effectiveLoginUrl('', '')).toBe('')
    expect(effectiveLoginUrl('  ', undefined)).toBe('')
    expect(effectiveLoginUrl('', null)).toBe('')
  })
})

describe('validateNewAccount：保存前校验', () => {
  it('信息完整 → 通过', () => {
    expect(validateNewAccount(form(), '')).toBeNull()
  })

  it('登录网址留空但选了环境 → 视为已填（默认环境地址），通过', () => {
    expect(validateNewAccount(form({ loginUrl: '' }), 'https://sit.example.com')).toBeNull()
  })

  it('登录网址留空且没选环境 → 提示填写', () => {
    expect(validateNewAccount(form({ loginUrl: '' }), '')).toContain('登录网址')
  })

  it('账号或密码缺失 → 提示', () => {
    expect(validateNewAccount(form({ username: ' ' }), '')).toContain('账号和密码')
    expect(validateNewAccount(form({ password: '' }), '')).toContain('账号和密码')
  })

  it('补充步骤不完整 → 提示', () => {
    expect(validateNewAccount(form({ extraSteps: [{ valueType: '', customName: '', desc: 'x' }] }), '')).toContain('动态值类型')
    expect(validateNewAccount(form({ extraSteps: [{ valueType: '自定义', customName: '', desc: 'x' }] }), '')).toContain('名称')
    expect(validateNewAccount(form({ extraSteps: [{ valueType: '滑块验证', customName: '', desc: '' }] }), '')).toContain('补充步骤')
  })
})

describe('toCreatePayload：转成登录方式接口的请求体', () => {
  it('登录网址取 effectiveLoginUrl，账号即角色名，补充步骤转成 [动态] 文本', () => {
    const payload = toCreatePayload(form({ loginUrl: '', extraSteps: [{ valueType: '图形验证码', customName: '', desc: ' 识别图形验证码 ' }] }), 'p1', 'https://sit.example.com')
    expect(payload.projectId).toBe('p1')
    expect(payload.type).toBe('cas')
    expect(payload.name).toBe('cas登录-zhangsan')
    expect(payload.roleName).toBe('zhangsan')
    expect(payload.loginUrl).toBe('https://sit.example.com')
    expect(payload.stepsNlp).toBe('[动态] 识别图形验证码')
  })

  it('没有补充步骤 → stepsNlp 为 undefined', () => {
    expect(toCreatePayload(form(), 'p1', '').stepsNlp).toBeUndefined()
  })

  it('extraStepsToNlp：每步一行，空白步骤忽略', () => {
    expect(extraStepsToNlp([{ valueType: '滑块验证', customName: '', desc: '拖动滑块' }, { valueType: '滑块验证', customName: '', desc: '  ' }])).toBe('[动态] 拖动滑块')
  })
})
