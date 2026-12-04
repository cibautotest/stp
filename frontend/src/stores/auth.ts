import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import router from '@/router'
import { login as apiLogin, logout as apiLogout, getCurrentUser, updateMySettings as apiUpdateMySettings, changeMyPassword as apiChangeMyPassword } from '@/api'

export interface UserInfo {
  id: number
  username: string
  displayName: string
  role: 'sysadmin' | 'general'
  status: number
  executeServiceUrl?: string
  createdAt?: string
}

export const useAuthStore = defineStore('auth', () => {
  const token = ref('')
  const user = ref<UserInfo | null>(null)
  const initialized = ref(false)
  /** 进行中的会话恢复请求（App.vue 与路由守卫并发调用 init 时共用） */
  let pendingInit: Promise<void> | null = null

  const isAuthenticated = computed(() => !!user.value)
  const isSysadmin = computed(() => user.value?.role === 'sysadmin')

  async function login(username: string, password: string, captchaKey?: string, captchaCode?: string): Promise<boolean> {
    try {
      const res: any = await apiLogin(username, password, captchaKey, captchaCode)
      token.value = res.token || ''
      user.value = res.user
      return true
    } catch (error: any) {
      // 验证码错误（后端 400）向上抛，登录页需区分提示并刷新验证码；其他错误（401 等）维持 boolean 语义
      const msg = error?.response?.data?.error || error?.message || ''
      if (msg.includes('验证码')) {
        throw new Error(msg)
      }
      console.error('Login failed:', error)
      return false
    }
  }

  async function logout() {
    try {
      await apiLogout()
    } catch {
      // The local session is cleared even when the server is unavailable.
    }
    token.value = ''
    user.value = null
    router.push('/login')
  }

  /**
   * 恢复登录态。App.vue 挂载与路由守卫都会调用，这里用进行中的 Promise 去重，保证只发一次 /auth/me；
   * 已初始化后再次调用直接返回。
   */
  function init(): Promise<void> {
    if (initialized.value) return Promise.resolve()
    if (!pendingInit) {
      pendingInit = (async () => {
        try {
          const userInfo: any = await getCurrentUser()
          user.value = userInfo
        } catch (error) {
          token.value = ''
          user.value = null
        } finally {
          initialized.value = true
          pendingInit = null
        }
      })()
    }
    return pendingInit
  }

  async function updateMySettings(data: { displayName?: string; executeServiceUrl?: string }) {
    const userInfo: any = await apiUpdateMySettings(data)
    user.value = userInfo
    return userInfo
  }

  async function changeMyPassword(data: { oldPassword: string; newPassword: string }) {
    return apiChangeMyPassword(data)
  }

  return {
    token,
    user,
    initialized,
    isAuthenticated,
    isSysadmin,
    login,
    logout,
    init,
    updateMySettings,
    changeMyPassword
  }
})
