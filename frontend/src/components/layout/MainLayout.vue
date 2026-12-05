<template>
  <el-container class="main-layout">
    <!-- 侧边栏 -->
    <el-aside :width="isCollapsed ? 'var(--sidebar-collapsed-width)' : 'var(--sidebar-width)'" class="sidebar">
      <div class="brand">
        <span class="brand-mark" aria-hidden="true">ST</span>
        <transition name="fade">
          <span v-if="!isCollapsed" class="brand-name">智能测试平台</span>
        </transition>
      </div>
      <el-scrollbar class="sidebar-scroll">
        <el-menu
          :default-active="route.path"
          :collapse="isCollapsed"
          :collapse-transition="false"
          class="sidebar-menu"
        >
          <template v-for="group in SIDEBAR_GROUPS" :key="group.key">
            <!-- 分组标题：点击 / 回车 / 空格展开收起（el-menu 渲染为 ul，标题用 li 保证嵌套合法） -->
            <li
              v-if="!isCollapsed"
              class="menu-group-title"
              :class="{ 'is-open': isGroupOpen(group.key) }"
              role="button"
              tabindex="0"
              :aria-expanded="isGroupOpen(group.key)"
              :title="isGroupOpen(group.key) ? `收起${group.title}` : `展开${group.title}`"
              @click="toggleGroup(group.key)"
              @keydown.enter.prevent="toggleGroup(group.key)"
              @keydown.space.prevent="toggleGroup(group.key)"
            >
              <span>{{ group.title }}</span>
              <el-icon class="group-caret" :class="{ 'is-open': isGroupOpen(group.key) }">
                <ArrowRight />
              </el-icon>
            </li>
            <!-- 分组内容：高度过渡展开 / 收起；整体收起为图标栏时不再按分组隐藏 -->
            <el-collapse-transition>
              <div v-show="isCollapsed || isGroupOpen(group.key)" class="menu-group-items">
                <template v-for="item in groupItems(group)" :key="item.path">
                  <el-menu-item :index="item.path" @click="navigate(item.path)">
                    <el-icon><component :is="item.icon" /></el-icon>
                    <template #title>{{ item.title }}</template>
                  </el-menu-item>
                </template>
              </div>
            </el-collapse-transition>
          </template>
        </el-menu>
      </el-scrollbar>
      <div class="sidebar-footer">
        <transition name="fade">
          <span v-if="!isCollapsed" key="full" class="footer-text">如有疑问请联系中台负责人<br/>唐天野、田少聪、李玮</span>
          <span v-else key="short" class="footer-text-short" title="如有疑问请联系中台负责人">联系<br/>负责人</span>
        </transition>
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
        <!-- 路由切换过渡。key 用 path 而非 fullPath：查询参数变化不整页重挂载，避免闪烁 -->
        <router-view v-slot="{ Component }">
          <transition name="page" mode="out-in">
            <component :is="Component" :key="route.path" class="page-view" />
          </transition>
        </router-view>
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup lang="ts">
import { ref, computed, watch, onMounted, onBeforeUnmount } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  User, SwitchButton, Fold, Expand, ArrowRight
} from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import { useProjectStore } from '@/stores/project'
import {
  SIDEBAR_COLLAPSE_STORAGE_KEY,
  NARROW_SCREEN_QUERY,
  readStoredCollapse,
  resolveSidebarCollapsed,
} from '@/utils/sidebarCollapse'
import {
  SIDEBAR_GROUPS,
  SIDEBAR_GROUPS_STORAGE_KEY,
  DEFAULT_OPEN_GROUPS,
  readStoredOpenGroups,
  toggleOpenGroup,
  autoOpenForPath,
  visibleSidebarItems as visibleSidebarItemsOf,
  type SidebarGroup,
} from '@/utils/sidebarGroups'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()
const projectStore = useProjectStore()

// ── 分组展开 / 收起：默认只展开工作台，用户的选择记在本地存储 ──
const openGroups = ref<string[]>(
  readStoredOpenGroups(typeof localStorage !== 'undefined' ? localStorage : null, SIDEBAR_GROUPS) ?? [...DEFAULT_OPEN_GROUPS])
const isGroupOpen = (key: string) => openGroups.value.includes(key)
const toggleGroup = (key: string) => {
  openGroups.value = toggleOpenGroup(openGroups.value, key)
  if (typeof localStorage !== 'undefined') {
    // 本地存储被禁用时写入会抛错：展开状态只在本次会话内生效
    try {
      localStorage.setItem(SIDEBAR_GROUPS_STORAGE_KEY, JSON.stringify(openGroups.value))
    } catch {
      // ignore
    }
  }
}
// 分组里的菜单项：整体收起为图标栏时全部显示（按角色过滤），否则由展开状态决定显隐（带高度过渡）
const groupItems = (group: SidebarGroup) =>
  visibleSidebarItemsOf(group, true, isCollapsed.value, authStore.isSysadmin)
// 进入已收起分组里的页面时（如从列表点进再返回）自动展开，避免当前页在菜单里看不到
watch(() => route.path, (path) => {
  const next = autoOpenForPath(openGroups.value, SIDEBAR_GROUPS, path)
  if (next !== openGroups.value) openGroups.value = next
}, { immediate: true })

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
  transition: width var(--duration-slow) var(--ease-standard);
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
    display: flex;
    list-style: none;
    align-items: center;
    justify-content: space-between;
    margin: 4px 0 2px;
    padding: 8px 10px 6px;
    border-radius: var(--border-radius-base);
    font-size: 14px;
    font-weight: 600;
    line-height: 22px;
    color: var(--color-text-primary);
    cursor: pointer;
    user-select: none;
    transition: background-color var(--duration-fast) var(--ease-standard);

    &:hover,
    &:focus-visible {
      background: var(--color-bg-hover);
      outline: none;
    }

    .group-caret {
      font-size: 12px;
      color: var(--color-text-secondary);
      transition: transform var(--duration-slow) var(--ease-standard);

      // 展开时箭头转 90° 指向下，用旋转代替换图标
      &.is-open {
        transform: rotate(90deg);
      }
    }
  }

  .menu-group-items {
    padding: 0 0 4px;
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

    // 分组内容外多了一层容器，Element 的「直接子元素」折叠样式匹配不到，这里补上同款
    .el-menu-item {
      padding: 0 !important;
      justify-content: center;

      [class^='el-icon'] {
        margin: 0;
        width: 24px;
        text-align: center;
      }

      > span {
        display: none;
      }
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
    transition: background-color var(--duration-fast) var(--ease-standard), color var(--duration-fast) var(--ease-standard);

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
    transition: background-color var(--duration-fast) var(--ease-standard);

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
