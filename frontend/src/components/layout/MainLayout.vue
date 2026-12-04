<template>
  <el-container class="main-layout">
    <!-- 侧边栏 -->
    <el-aside :width="isCollapsed ? 'var(--sidebar-collapsed-width)' : 'var(--sidebar-width)'" class="sidebar">
      <div class="brand">
        <span class="brand-mark" aria-hidden="true">ST</span>
        <span v-if="!isCollapsed" class="brand-name">智能测试平台</span>
      </div>
      <el-scrollbar class="sidebar-scroll">
        <el-menu
          :default-active="route.path"
          :collapse="isCollapsed"
          :collapse-transition="false"
          class="sidebar-menu"
        >
          <div v-if="!isCollapsed" class="menu-group-title">工作台</div>
          <el-menu-item index="/home" @click="navigate('/home')">
            <el-icon><House /></el-icon>
            <template #title>首页</template>
          </el-menu-item>
          <el-menu-item index="/create" @click="navigate('/create')">
            <el-icon><Plus /></el-icon>
            <template #title>创建测试</template>
          </el-menu-item>
          <div v-if="!isCollapsed" class="menu-group-title">测试资产</div>
          <el-menu-item index="/cases" @click="navigate('/cases')">
            <el-icon><Document /></el-icon>
            <template #title>用例管理</template>
          </el-menu-item>
          <el-menu-item index="/plans" @click="navigate('/plans')">
            <el-icon><List /></el-icon>
            <template #title>测试计划</template>
          </el-menu-item>
          <el-menu-item index="/schedule-tasks" @click="navigate('/schedule-tasks')">
            <el-icon><Timer /></el-icon>
            <template #title>定时任务</template>
          </el-menu-item>
          <div v-if="!isCollapsed" class="menu-group-title">结果与分析</div>
          <el-menu-item index="/reports" @click="navigate('/reports')">
            <el-icon><Tickets /></el-icon>
            <template #title>报告中心</template>
          </el-menu-item>
          <div v-if="!isCollapsed" class="menu-group-title">工具</div>
          <el-menu-item index="/fault-simulation" @click="navigate('/fault-simulation')">
            <el-icon><Warning /></el-icon>
            <template #title>故障模拟</template>
          </el-menu-item>
          <el-menu-item index="/plugins" @click="navigate('/plugins')">
            <el-icon><Download /></el-icon>
            <template #title>插件中心</template>
          </el-menu-item>
          <div v-if="!isCollapsed" class="menu-group-title">设置</div>
          <el-menu-item index="/project-settings" @click="navigate('/project-settings')">
            <el-icon><Setting /></el-icon>
            <template #title>项目设置</template>
          </el-menu-item>
          <el-menu-item index="/profile" @click="navigate('/profile')">
            <el-icon><User /></el-icon>
            <template #title>个人设置</template>
          </el-menu-item>
          <el-menu-item v-if="authStore.isSysadmin" index="/users" @click="navigate('/users')">
            <el-icon><Avatar /></el-icon>
            <template #title>用户管理</template>
          </el-menu-item>
          <el-menu-item v-if="authStore.isSysadmin" index="/config" @click="navigate('/config')">
            <el-icon><Tools /></el-icon>
            <template #title>参数配置</template>
          </el-menu-item>
        </el-menu>
      </el-scrollbar>
      <div class="sidebar-footer">
        <span v-if="!isCollapsed" class="footer-text">如有疑问请联系中台负责人<br/>唐天野、田少聪、李玮</span>
        <span v-else class="footer-text-short" title="如有疑问请联系中台负责人">联系<br/>负责人</span>
      </div>
    </el-aside>

    <el-container>
      <el-header class="header">
        <div class="header-left">
          <button
            type="button"
            class="collapse-btn"
            :title="isCollapsed ? '展开侧边栏' : '收起侧边栏'"
            :aria-label="isCollapsed ? '展开侧边栏' : '收起侧边栏'"
            @click="toggleCollapse"
          >
            <el-icon>
              <Expand v-if="isCollapsed" />
              <Fold v-else />
            </el-icon>
          </button>
          <h1 class="header-title">{{ currentRouteTitle }}</h1>
        </div>
        <div class="header-right">
          <el-select v-model="currentProjectId" class="current-project" placeholder="选择当前项目" @change="changeProject">
            <el-option v-for="project in projectStore.projects" :key="project.id" :label="project.name" :value="project.id" />
          </el-select>
          <el-dropdown v-if="authStore.isAuthenticated" class="user-dropdown" @command="handleCommand">
            <span class="user-info">
              <span class="user-avatar">{{ avatarText }}</span>
              <span class="user-name">{{ authStore.user?.displayName || authStore.user?.username }}</span>
              <el-tag v-if="authStore.isSysadmin" size="small" type="warning" effect="plain">管理员</el-tag>
              <el-tag v-else size="small" type="info" effect="plain">用户</el-tag>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="profile">
                  <el-icon><User /></el-icon>个人设置
                </el-dropdown-item>
                <el-dropdown-item command="logout">
                  <el-icon><SwitchButton /></el-icon>退出登录
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>

      <el-main class="main-content">
        <router-view :key="route.fullPath" class="page-view" />
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup lang="ts">
import { ref, computed, watch, onMounted, onBeforeUnmount } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  House, Plus, Document, List, Setting, Tickets, User, SwitchButton, Fold, Expand, Download, Timer,
  Warning, Avatar, Tools
} from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import { useProjectStore } from '@/stores/project'
import {
  SIDEBAR_COLLAPSE_STORAGE_KEY,
  NARROW_SCREEN_QUERY,
  readStoredCollapse,
  resolveSidebarCollapsed,
} from '@/utils/sidebarCollapse'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()
const projectStore = useProjectStore()

// 侧边栏折叠：未手动操作过时跟随窗口宽度（< 1440 自动收起），手动操作后以用户选择为准并记住
const manualCollapsed = ref<boolean | null>(readStoredCollapse(
  typeof localStorage !== 'undefined' ? localStorage : null))
const narrowScreen = ref(typeof window !== 'undefined' && !!window.matchMedia && window.matchMedia(NARROW_SCREEN_QUERY).matches)
const isCollapsed = computed(() => resolveSidebarCollapsed(manualCollapsed.value, narrowScreen.value))
let narrowScreenListener: ((event: MediaQueryListEvent) => void) | null = null

const currentProjectId = computed({
  get: () => projectStore.currentProject?.id || '',
  set: (id: string) => projectStore.selectProject(projectStore.projects.find(p => p.id === id) || null)
})

const currentRouteTitle = computed(() => {
  return (route.meta?.title as string) || ''
})

const avatarText = computed(() => {
  const name = authStore.user?.displayName || authStore.user?.username || ''
  return name ? name.charAt(0).toUpperCase() : '?'
})

const navigate = (path: string) => {
  if (route.path !== path) {
    router.push(path)
  }
}

const toggleCollapse = () => {
  manualCollapsed.value = !isCollapsed.value
  if (typeof localStorage !== 'undefined') {
    localStorage.setItem(SIDEBAR_COLLAPSE_STORAGE_KEY, String(manualCollapsed.value))
  }
}
const changeProject = (id: string) => projectStore.selectProject(projectStore.projects.find(p => p.id === id) || null)
// 项目列表：App.vue 首屏可能在登录态恢复前就挂载布局（直接刷新页面时），所以不能只在 onMounted 里按当时的登录态加载一次；
// 这里在登录态就绪后再拉取，列表已有数据时不重复请求
watch(() => authStore.isAuthenticated, (authenticated) => {
  if (authenticated && !projectStore.projects.length) projectStore.fetchProjects()
}, { immediate: true })

onMounted(() => {
  if (typeof window !== 'undefined' && window.matchMedia) {
    const mql = window.matchMedia(NARROW_SCREEN_QUERY)
    narrowScreenListener = (event: MediaQueryListEvent) => { narrowScreen.value = event.matches }
    mql.addEventListener('change', narrowScreenListener)
  }
})

onBeforeUnmount(() => {
  if (narrowScreenListener && typeof window !== 'undefined' && window.matchMedia) {
    window.matchMedia(NARROW_SCREEN_QUERY).removeEventListener('change', narrowScreenListener)
  }
})

const handleCommand = async (command: string) => {
  if (command === 'profile') {
    router.push('/profile')
    return
  }
  if (command === 'logout') {
    try {
      await ElMessageBox.confirm('确定要退出登录吗？', '退出确认', { type: 'info' })
      authStore.logout()
      ElMessage.success('已退出登录')
    } catch { /* 取消 */ }
  }
}
</script>

<style lang="scss" scoped>
.main-layout {
  height: 100vh;
}

.sidebar {
  display: flex;
  flex-direction: column;
  background: var(--color-bg-card);
  border-right: 1px solid var(--color-border-lighter);
  transition: width 0.2s ease;
  overflow: hidden;

  .brand {
    flex: none;
    height: var(--header-height);
    display: flex;
    align-items: center;
    gap: 10px;
    padding: 0 18px;
    white-space: nowrap;
  }

  .brand-mark {
    flex: none;
    width: 28px;
    height: 28px;
    border-radius: var(--border-radius-base);
    background: var(--color-primary);
    color: #fff;
    font-size: 12px;
    font-weight: 600;
    letter-spacing: 0.5px;
    display: grid;
    place-items: center;
  }

  .brand-name {
    font-size: 15px;
    font-weight: 600;
    letter-spacing: 0.5px;
    color: var(--color-text-primary);
  }

  .sidebar-scroll {
    flex: 1;
    min-height: 0;
  }

  .sidebar-menu {
    border-right: none;
    padding: 4px 8px 8px;
  }

  .menu-group-title {
    padding: 12px 12px 4px;
    font-size: 12px;
    line-height: 20px;
    color: var(--color-text-secondary);
  }

  :deep(.el-menu-item) {
    height: var(--el-menu-item-height);
    line-height: var(--el-menu-item-height);
    margin: 2px 0;
    border-radius: var(--border-radius-base);
    color: var(--el-menu-text-color);

    .el-icon {
      font-size: 18px;
      color: var(--color-text-secondary);
    }

    &:hover,
    &:focus {
      background: var(--el-menu-hover-bg-color);
      color: var(--el-menu-hover-text-color);

      .el-icon {
        color: var(--color-text-regular);
      }
    }

    &.is-active {
      background: var(--el-color-primary-light-9);
      color: var(--el-color-primary);
      font-weight: 500;

      .el-icon {
        color: var(--el-color-primary);
      }
    }
  }

  :deep(.el-menu--collapse) {
    padding: 4px;

    .el-menu-item {
      padding: 0 !important;
      justify-content: center;
    }
  }

  .sidebar-footer {
    flex: none;
    padding: 12px 16px;
    border-top: 1px solid var(--color-border-lighter);
    font-size: 12px;
    line-height: 1.6;
    color: var(--color-text-secondary);
    text-align: center;
    white-space: nowrap;

    .footer-text-short {
      line-height: 1.4;
    }
  }
}

.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 var(--content-padding);
  background: var(--color-bg-card);
  border-bottom: 1px solid var(--color-border-lighter);
  z-index: 10;

  .header-left {
    display: flex;
    align-items: center;
    gap: 12px;
    min-width: 0;
  }

  .collapse-btn {
    flex: none;
    width: 32px;
    height: 32px;
    display: grid;
    place-items: center;
    border: none;
    border-radius: var(--border-radius-base);
    background: transparent;
    color: var(--color-text-regular);
    font-size: 18px;
    cursor: pointer;
    transition: background-color 0.2s, color 0.2s;

    &:hover {
      background: var(--color-bg-hover);
      color: var(--color-text-primary);
    }
  }

  .header-title {
    margin: 0;
    font-size: 15px;
    font-weight: 600;
    color: var(--color-text-primary);
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  .header-right {
    display: flex;
    align-items: center;
    gap: 12px;
  }

  .current-project {
    width: clamp(180px, 15vw, 240px);
  }

  .user-info {
    display: flex;
    align-items: center;
    gap: 8px;
    padding: 4px 10px 4px 4px;
    border-radius: 999px;
    cursor: pointer;
    outline: none;
    transition: background-color 0.2s;

    &:hover,
    &:focus-visible {
      background: var(--color-bg-hover);
    }
  }

  .user-avatar {
    flex: none;
    width: 28px;
    height: 28px;
    border-radius: 50%;
    background: var(--el-color-primary-light-9);
    color: var(--color-primary);
    font-size: 13px;
    font-weight: 600;
    display: grid;
    place-items: center;
  }

  .user-name {
    max-width: 140px;
    font-size: 14px;
    color: var(--color-text-regular);
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }
}

.main-content {
  background: var(--color-bg-page);
  padding: var(--content-padding);
  overflow-y: auto;
  min-height: calc(100vh - var(--header-height));

  // 2560 及以上限制内容宽度，避免无限拉伸
  .page-view {
    max-width: var(--content-max-width);
    margin-left: auto;
    margin-right: auto;
  }
}
</style>
