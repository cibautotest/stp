import request from './axios'

// 获取图形验证码（免鉴权）：{ key, image }，image 为 PNG base64 data URI
export interface CaptchaInfo { key: string; image: string }
export const getCaptcha = () => {
  return request.get<CaptchaInfo>('/platform/auth/captcha')
}

// 登录（带验证码时后端强校验；插件等客户端可省略验证码字段）
export const login = (username: string, password: string, captchaKey?: string, captchaCode?: string) => {
  return request.post('/platform/auth/login', { username, password, captchaKey, captchaCode })
}

export const logout = () => {
  return request.post('/platform/auth/logout')
}

// 获取当前用户信息（启动时的会话恢复）：未登录返回 403 属正常情况，不弹"拒绝访问"
export const getCurrentUser = () => {
  return request.get('/platform/auth/me', { skipErrorToast: true })
}

export const updateMySettings = (data: { displayName?: string; executeServiceUrl?: string }) => {
  return request.put('/platform/auth/me/settings', data)
}

export const changeMyPassword = (data: { oldPassword: string; newPassword: string }) => {
  return request.put('/platform/users/me/password', data)
}

// 注册页可选项目（免鉴权，仅返回 id/name/description）
export interface RegisterProjectOption {
  id: string
  name: string
  description?: string
}

// 按项目名称模糊搜索（免鉴权），name 为空时返回最近更新的若干项目
export const searchRegisterProjects = (name?: string, size = 20) => {
  return request.get<RegisterProjectOption[]>('/platform/auth/register/projects', {
    params: { name: name || undefined, size }
  })
}

// 登录页自助注册（免鉴权）：用户名 + 密码 + 确认密码 + 所属项目
export const registerUser = (data: {
  username: string
  password: string
  confirmPassword: string
  projectIds: string[]
}) => {
  return request.post('/platform/auth/register', data)
}
