<template>
  <div class="login-wrapper">
    <div class="login-card">
      <div class="login-header">
        <span class="brand-mark" aria-hidden="true">ST</span>
        <h1 class="login-title">智能测试平台</h1>
        <p class="login-desc">请登录以继续</p>
      </div>

      <el-form
        ref="formRef"
        :model="formData"
        :rules="rules"
        label-width="0"
        class="login-form"
        @keyup.enter="handleLogin"
      >
        <el-form-item prop="username">
          <el-input
            v-model="formData.username"
            placeholder="用户名"
            :prefix-icon="User"
            size="large"
          />
        </el-form-item>

        <el-form-item prop="password">
          <el-input
            v-model="formData.password"
            type="password"
            placeholder="密码"
            :prefix-icon="Lock"
            size="large"
            show-password
          />
        </el-form-item>

        <el-form-item>
          <el-button
            type="primary"
            size="large"
            class="login-btn"
            :loading="loading"
            @click="handleLogin"
          >
            {{ loading ? '登录中...' : '登 录' }}
          </el-button>
        </el-form-item>
      </el-form>

      <div class="login-footer">
        <span class="hint">还没有账号？</span>
        <el-button link type="primary" size="small" @click="openRegisterDialog">创建用户</el-button>
      </div>

      <!-- 创建用户弹窗 -->
      <el-dialog
        v-model="showRegisterDialog"
        title="创建用户"
        width="460px"
        :close-on-click-modal="false"
        :destroy-on-close="true"
        append-to-body
      >
        <el-form
          ref="registerFormRef"
          :model="registerForm"
          :rules="registerRules"
          label-width="90px"
          class="register-form"
        >
          <el-form-item label="用户名" prop="username">
            <el-input v-model="registerForm.username" placeholder="3-50 位字母、数字、下划线、点或中划线" clearable />
          </el-form-item>
          <el-form-item label="密码" prop="password">
            <el-input v-model="registerForm.password" type="password" show-password placeholder="至少 6 位" />
          </el-form-item>
          <el-form-item label="确认密码" prop="confirmPassword">
            <el-input v-model="registerForm.confirmPassword" type="password" show-password placeholder="再次输入密码" />
          </el-form-item>
          <el-form-item label="所属项目" prop="projectIds">
            <el-select
              v-model="registerForm.projectIds"
              multiple
              filterable
              remote
              reserve-keyword
              clearable
              :remote-method="searchProjects"
              :loading="projectLoading"
              placeholder="输入项目名称搜索，可多选"
              class="register-project-select"
            >
              <el-option v-for="p in projectDisplayOptions" :key="p.id" :label="p.name" :value="p.id">
                <span class="option-name">{{ p.name }}</span>
                <span v-if="p.description" class="option-desc">{{ p.description }}</span>
              </el-option>
            </el-select>
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button @click="showRegisterDialog = false">取消</el-button>
          <el-button type="primary" :loading="registering" @click="handleRegister">创建</el-button>
        </template>
      </el-dialog>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { User, Lock } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import { registerUser, searchRegisterProjects } from '@/api/auth'
import type { RegisterProjectOption } from '@/api/auth'

const router = useRouter()
const authStore = useAuthStore()
const formRef = ref()
const loading = ref(false)

const formData = reactive({
  username: '',
  password: ''
})

const rules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

const handleLogin = async () => {
  if (!formRef.value) return

  await formRef.value.validate(async (valid: boolean) => {
    if (!valid) return

    loading.value = true
    try {
      // 验证码登录暂不启用：不带 captchaKey 登录（后端条件校验，缺省即跳过）
      const success = await authStore.login(formData.username, formData.password)
      if (success) {
        ElMessage.success('登录成功')
        router.push('/home')
      } else {
        ElMessage.error('用户名或密码错误')
      }
    } finally {
      loading.value = false
    }
  })
}

// ===== 创建用户 =====
const showRegisterDialog = ref(false)
const registering = ref(false)
const registerFormRef = ref()
const registerForm = reactive({
  username: '',
  password: '',
  confirmPassword: '',
  projectIds: [] as string[]
})

const validateConfirmPassword = (_rule: any, value: string, callback: Function) => {
  if (!value) {
    callback(new Error('请再次输入密码'))
  } else if (value !== registerForm.password) {
    callback(new Error('两次输入的密码不一致'))
  } else {
    callback()
  }
}

const registerRules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    { min: 3, max: 50, message: '长度在 3 到 50 个字符', trigger: 'blur' },
    {
      pattern: /^[A-Za-z0-9_.-]+$/,
      message: '只能包含字母、数字、下划线、点或中划线',
      trigger: 'blur'
    }
  ],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, max: 128, message: '密码长度 6-128 位', trigger: 'blur' }
  ],
  confirmPassword: [{ required: true, validator: validateConfirmPassword, trigger: 'blur' }],
  projectIds: [{ required: true, type: 'array', min: 1, message: '请至少选择一个所属项目', trigger: 'change' }]
}

const projectOptions = ref<RegisterProjectOption[]>([])
const projectLoading = ref(false)
// 已选项目缓存：远程搜索结果变化后，已选项仍能回显名称
const knownProjects = ref<Record<string, RegisterProjectOption>>({})

let searchSeq = 0
let searchTimer: number | undefined

const searchProjects = (keyword: string) => {
  window.clearTimeout(searchTimer)
  const seq = ++searchSeq
  searchTimer = window.setTimeout(async () => {
    projectLoading.value = true
    try {
      const res: any = await searchRegisterProjects(keyword?.trim() || undefined)
      if (seq !== searchSeq) return
      const list: RegisterProjectOption[] = Array.isArray(res) ? res : []
      list.forEach((p) => {
        knownProjects.value[p.id] = p
      })
      projectOptions.value = list
    } catch (error) {
      if (seq === searchSeq) projectOptions.value = []
    } finally {
      if (seq === searchSeq) projectLoading.value = false
    }
  }, 300)
}

// 下拉展示 = 当前搜索结果 + 已选但不在结果中的项目（保证已选项有名称）
const projectDisplayOptions = computed<RegisterProjectOption[]>(() => {
  const list = [...projectOptions.value]
  const ids = new Set(list.map((p) => p.id))
  registerForm.projectIds.forEach((id) => {
    if (!ids.has(id) && knownProjects.value[id]) list.push(knownProjects.value[id])
  })
  return list
})

const openRegisterDialog = () => {
  registerForm.username = ''
  registerForm.password = ''
  registerForm.confirmPassword = ''
  registerForm.projectIds = []
  projectOptions.value = []
  knownProjects.value = {}
  showRegisterDialog.value = true
  searchProjects('')
}

const handleRegister = async () => {
  if (!registerFormRef.value) return
  await registerFormRef.value.validate(async (valid: boolean) => {
    if (!valid) return
    registering.value = true
    try {
      await registerUser({
        username: registerForm.username.trim(),
        password: registerForm.password,
        confirmPassword: registerForm.confirmPassword,
        projectIds: registerForm.projectIds
      })
      ElMessage.success('创建成功，请使用新账号登录')
      formData.username = registerForm.username.trim()
      formData.password = ''
      showRegisterDialog.value = false
    } catch (error) {
      // 错误提示由 axios 拦截器统一展示（400/409 显示后端文案）
      console.error('注册失败:', error)
    } finally {
      registering.value = false
    }
  })
}
</script>

<style lang="scss" scoped>
.login-wrapper {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  // 浅色纯底 + 顶部一点品牌色晕染，不做大面积渐变
  background:
    radial-gradient(70% 55% at 50% 0%, var(--el-color-primary-light-9) 0%, transparent 72%),
    var(--color-bg-page);

  .login-card {
    width: 400px;
    max-width: 100%;
    background: var(--color-bg-card);
    border: 1px solid var(--color-border-lighter);
    border-radius: var(--border-radius-large);
    padding: 40px;
    box-shadow: var(--shadow-light);

    .login-header {
      display: flex;
      flex-direction: column;
      align-items: center;
      text-align: center;
      margin-bottom: 32px;

      .brand-mark {
        width: 40px;
        height: 40px;
        margin-bottom: 16px;
        border-radius: 10px;
        background: var(--color-primary);
        color: #fff;
        font-size: 15px;
        font-weight: 600;
        letter-spacing: 0.5px;
        display: grid;
        place-items: center;
      }

      .login-title {
        font-size: 22px;
        font-weight: 600;
        line-height: 1.4;
        color: var(--color-text-primary);
        margin: 0 0 6px;
      }

      .login-desc {
        font-size: 14px;
        color: var(--color-text-secondary);
        margin: 0;
      }
    }

    .login-form {
      .el-form-item {
        margin-bottom: 20px;
      }

      .login-btn {
        width: 100%;
        height: 44px;
        font-size: 15px;
        border-radius: var(--border-radius-base);
      }
    }

    .login-footer {
      display: flex;
      align-items: center;
      justify-content: center;
      gap: 2px;
      margin-top: 12px;

      .hint {
        font-size: 13px;
        color: var(--color-text-secondary);
        margin: 0;
      }
    }
  }

  .register-form {
    .register-project-select {
      width: 100%;
    }
  }
}

.option-name {
  margin-right: 8px;
}

.option-desc {
  color: var(--color-text-secondary);
  font-size: 12px;
}
</style>
