<template>
  <el-container class="layout-shell">
    <!-- 桌面端可折叠侧边栏 -->
    <el-aside
      v-if="!isMobile"
      :width="isCollapsed ? '64px' : '232px'"
      class="sidebar"
      :class="{ 'is-collapsed': isCollapsed }"
    >
      <div class="brand">
        <div class="brand-logo">档</div>
        <div v-show="!isCollapsed" class="brand-text">
          <div class="brand-name">学生档案中心</div>
          <div class="brand-en">Academic Records</div>
        </div>
      </div>

      <nav class="nav-list">
        <template v-for="group in navGroups" :key="group.label">
          <div v-show="!isCollapsed" class="nav-group-label">{{ group.label }}</div>
          <div v-show="isCollapsed" class="nav-group-divider" />
          <el-tooltip
            v-for="item in group.items"
            :key="item.to"
            :content="item.label"
            placement="right"
            :disabled="!isCollapsed"
          >
            <router-link :to="item.to" class="nav-item" active-class="is-active">
              <el-icon><component :is="item.icon" /></el-icon>
              <span v-show="!isCollapsed" class="nav-label">{{ item.label }}</span>
            </router-link>
          </el-tooltip>
        </template>
      </nav>

      <el-tooltip content="档案服务与 OCR 就绪" placement="right" :disabled="!isCollapsed">
        <div class="sidebar-footer">
          <span class="status-dot" />
          <span v-show="!isCollapsed" class="footer-text">档案服务与 OCR 就绪</span>
        </div>
      </el-tooltip>
    </el-aside>

    <!-- 手机/平板端抽屉导航 -->
    <el-drawer
      v-if="isMobile"
      v-model="drawerVisible"
      direction="ltr"
      :size="248"
      :with-header="false"
      class="mobile-nav-drawer"
    >
      <div class="sidebar drawer-sidebar">
        <div class="brand">
          <div class="brand-logo">档</div>
          <div class="brand-text">
            <div class="brand-name">学生档案中心</div>
            <div class="brand-en">Academic Records</div>
          </div>
          <el-button text class="drawer-close" @click="drawerVisible = false" aria-label="关闭菜单">
            <el-icon :size="18"><Close /></el-icon>
          </el-button>
        </div>

        <nav class="nav-list">
          <template v-for="group in navGroups" :key="group.label">
            <div class="nav-group-label">{{ group.label }}</div>
            <router-link
              v-for="item in group.items"
              :key="item.to"
              :to="item.to"
              class="nav-item"
              active-class="is-active"
              @click="drawerVisible = false"
            >
              <el-icon><component :is="item.icon" /></el-icon>
              <span class="nav-label">{{ item.label }}</span>
            </router-link>
          </template>
        </nav>

        <div class="sidebar-footer">
          <span class="status-dot" />
          <span class="footer-text">档案服务与 OCR 就绪</span>
        </div>
      </div>
    </el-drawer>

    <el-container class="main-area">
      <el-header class="topbar" :height="isMobile ? '54px' : '60px'">
        <div class="topbar-left">
          <el-button
            text
            class="collapse-btn"
            :title="isMobile ? '打开导航菜单' : isCollapsed ? '展开侧边栏' : '收起侧边栏'"
            @click="toggleSidebar"
          >
            <el-icon :size="19">
              <MenuIcon v-if="isMobile" />
              <Expand v-else-if="isCollapsed" />
              <Fold v-else />
            </el-icon>
          </el-button>

          <div class="breadcrumb">
            <span class="crumb-group">{{ auth.isAdmin ? '管理员工作台' : '学生档案' }}</span>
            <span class="crumb-sep">/</span>
            <span class="crumb-curr">{{ pageTitle }}</span>
          </div>
        </div>

        <div class="topbar-right">
          <el-button text class="action-btn" title="修改密码" @click="pwdDialog = true">
            <el-icon><Key /></el-icon>
            <span class="action-label">修改密码</span>
          </el-button>
          <div class="user-chip" :title="auth.user?.realName || auth.user?.username">
            <span class="user-avatar">{{ avatarChar }}</span>
            <span class="user-name">{{ auth.user?.realName || auth.user?.username }}</span>
            <el-tag size="small" class="role-tag" :type="auth.isAdmin ? 'danger' : 'primary'" effect="light">
              {{ auth.isAdmin ? '管理员' : '学生' }}
            </el-tag>
          </div>
          <el-button text type="danger" class="action-btn" title="退出登录" @click="handleLogout">
            <el-icon><SwitchButton /></el-icon>
            <span class="action-label">退出</span>
          </el-button>
        </div>
      </el-header>

      <el-main class="content">
        <el-alert
          v-if="auth.user?.mustChangePwd"
          type="warning"
          show-icon
          :closable="false"
          class="pwd-alert"
        >
          <template #title>
            您当前仍在使用初始密码（学号），为保障档案隐私安全，请尽快
            <el-link type="primary" @click="pwdDialog = true">修改密码</el-link>。
          </template>
        </el-alert>

        <router-view />
      </el-main>
    </el-container>

    <el-dialog v-model="pwdDialog" title="修改登录密码" width="min(420px, 92vw)" destroy-on-close>
      <el-form ref="pwdFormRef" :model="pwdForm" :rules="pwdRules" label-position="top">
        <el-form-item label="原密码" prop="oldPassword">
          <el-input v-model="pwdForm.oldPassword" type="password" show-password placeholder="请输入原密码" />
        </el-form-item>
        <el-form-item label="新密码" prop="newPassword">
          <el-input v-model="pwdForm.newPassword" type="password" show-password placeholder="至少 6 位" />
        </el-form-item>
        <el-form-item label="确认新密码" prop="confirmPassword">
          <el-input v-model="pwdForm.confirmPassword" type="password" show-password placeholder="再次输入新密码" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="pwdDialog = false">取消</el-button>
        <el-button type="primary" :loading="pwdLoading" @click="submitPwd">保存修改</el-button>
      </template>
    </el-dialog>
  </el-container>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Menu as MenuIcon } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'

const COLLAPSE_KEY = 'archives_sidebar_collapsed'
const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

const isCollapsed = ref(localStorage.getItem(COLLAPSE_KEY) === '1')
const isMobile = ref(false)
const drawerVisible = ref(false)

let mql = null
function syncViewport() {
  isMobile.value = mql ? mql.matches : window.innerWidth <= 992
  if (!isMobile.value) drawerVisible.value = false
}

onMounted(() => {
  mql = window.matchMedia('(max-width: 992px)')
  syncViewport()
  mql.addEventListener?.('change', syncViewport)
  window.addEventListener('resize', syncViewport)
})

onBeforeUnmount(() => {
  mql?.removeEventListener?.('change', syncViewport)
  window.removeEventListener('resize', syncViewport)
})

watch(() => route.fullPath, () => {
  drawerVisible.value = false
})

function toggleSidebar() {
  if (isMobile.value) {
    drawerVisible.value = !drawerVisible.value
  } else {
    isCollapsed.value = !isCollapsed.value
    localStorage.setItem(COLLAPSE_KEY, isCollapsed.value ? '1' : '0')
    // 通知图表等组件重新适配宽度
    setTimeout(() => window.dispatchEvent(new Event('resize')), 240)
  }
}

const navGroups = computed(() => {
  if (auth.isAdmin) {
    return [
      {
        label: '数据概览',
        items: [{ to: '/dashboard', label: '档案总览', icon: 'DataAnalysis' }]
      },
      {
        label: '档案管理',
        items: [
          { to: '/student/records', label: '成绩档案', icon: 'FolderOpened' },
          { to: '/file/upload', label: '上传文档', icon: 'UploadFilled' },
          { to: '/roster/check', label: '花名册核对', icon: 'Checked' },
          { to: '/corrections', label: '纠错审核', icon: 'EditPen' },
          { to: '/document/list', label: '文档列表', icon: 'Document' }
        ]
      },
      {
        label: '安全审计',
        items: [{ to: '/audit/logs', label: '操作日志', icon: 'List' }]
      }
    ]
  }
  return [
    {
      label: '档案管理',
      items: [
        { to: '/document/list', label: '我的档案', icon: 'Document' },
        { to: '/corrections', label: '纠错申请', icon: 'EditPen' }
      ]
    }
  ]
})

const pageTitle = computed(() => {
  if (!auth.isAdmin && route.path === '/document/list') return '我的档案'
  return route.meta.title || '工作台'
})

const avatarChar = computed(() => {
  const s = auth.user?.realName || auth.user?.username || '用'
  return s.slice(0, 1)
})

const pwdDialog = ref(false)
const pwdLoading = ref(false)
const pwdFormRef = ref()
const pwdForm = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })
const pwdRules = {
  oldPassword: [{ required: true, message: '请输入原密码', trigger: 'blur' }],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, message: '长度至少 6 位', trigger: 'blur' }
  ],
  confirmPassword: [
    { required: true, message: '请确认新密码', trigger: 'blur' },
    {
      validator: (_, val, cb) => {
        if (val !== pwdForm.newPassword) cb(new Error('两次输入的密码不一致'))
        else cb()
      },
      trigger: 'blur'
    }
  ]
}

async function submitPwd() {
  await pwdFormRef.value?.validate()
  pwdLoading.value = true
  try {
    await auth.changePassword(pwdForm.oldPassword, pwdForm.newPassword)
    ElMessage.success('密码修改成功，其他设备已自动下线')
    pwdDialog.value = false
    pwdForm.oldPassword = ''
    pwdForm.newPassword = ''
    pwdForm.confirmPassword = ''
  } finally {
    pwdLoading.value = false
  }
}

function handleLogout() {
  auth.logout()
  router.replace('/login')
}
</script>

<style scoped>
.layout-shell {
  height: 100vh;
  height: 100dvh;
  overflow: hidden;
}

.sidebar {
  background: var(--sidebar-bg);
  color: #cbd5e1;
  display: flex;
  flex-direction: column;
  padding: 18px 14px;
  transition: width 0.22s ease, padding 0.22s ease;
  overflow: hidden;
  flex-shrink: 0;
}

.sidebar.is-collapsed {
  padding: 18px 10px;
}

.drawer-sidebar {
  width: 100%;
  height: 100%;
  padding: 18px 14px;
}

.brand {
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 6px 8px 20px;
  border-bottom: 1px solid rgba(148, 163, 184, 0.14);
  white-space: nowrap;
}

.sidebar.is-collapsed .brand {
  justify-content: center;
  padding: 6px 0 18px;
}

.brand-logo {
  width: 38px;
  height: 38px;
  flex-shrink: 0;
  border-radius: 11px;
  background: linear-gradient(135deg, #6366f1, #8b5cf6);
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  font-weight: 700;
  font-size: 18px;
}

.brand-text {
  min-width: 0;
  flex: 1;
}

.brand-name {
  font-size: 15px;
  font-weight: 600;
  color: #f8fafc;
}

.brand-en {
  font-size: 11px;
  color: #94a3b8;
  margin-top: 2px;
}

.drawer-close {
  color: #94a3b8;
  padding: 4px;
}

.drawer-close:hover {
  color: #fff;
}

.nav-list {
  flex: 1;
  padding-top: 14px;
  overflow-y: auto;
  overflow-x: hidden;
}

.nav-group-label {
  font-size: 11px;
  letter-spacing: 0.06em;
  color: #64748b;
  padding: 12px 12px 6px;
  white-space: nowrap;
}

.nav-group-divider {
  height: 1px;
  margin: 10px 8px;
  background: rgba(148, 163, 184, 0.14);
}

.nav-group-divider:first-of-type {
  display: none;
}

.nav-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  border-radius: 10px;
  color: #cbd5e1;
  text-decoration: none;
  font-size: 14px;
  margin-bottom: 4px;
  white-space: nowrap;
  transition: all 0.18s ease;
}

.sidebar.is-collapsed .nav-item {
  justify-content: center;
  padding: 11px 0;
}

.nav-label {
  overflow: hidden;
  text-overflow: ellipsis;
}

.nav-item:hover {
  background: var(--sidebar-hover);
  color: #f8fafc;
}

.nav-item.is-active {
  background: var(--sidebar-active);
  color: #fff;
  font-weight: 500;
  box-shadow: 0 4px 12px rgba(79, 70, 229, 0.35);
}

.sidebar-footer {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: #94a3b8;
  padding: 12px 10px 2px;
  border-top: 1px solid rgba(148, 163, 184, 0.14);
  white-space: nowrap;
}

.sidebar.is-collapsed .sidebar-footer {
  justify-content: center;
  padding: 12px 0 2px;
}

.status-dot {
  width: 8px;
  height: 8px;
  flex-shrink: 0;
  border-radius: 50%;
  background: #10b981;
  box-shadow: 0 0 8px rgba(16, 185, 129, 0.8);
}

.main-area {
  min-width: 0;
  background: var(--page-bg);
}

.topbar {
  background: #fff;
  border-bottom: 1px solid var(--border-color);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 0 20px 0 12px;
}

.topbar-left {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.collapse-btn {
  padding: 6px 8px;
  color: #334155;
  flex-shrink: 0;
}

.collapse-btn:hover {
  color: var(--brand);
  background: #f1f5f9;
}

.breadcrumb {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  min-width: 0;
}

.crumb-group { color: #64748b; white-space: nowrap; }
.crumb-sep { color: #cbd5e1; }
.crumb-curr {
  color: #0f172a;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.topbar-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}

.action-btn {
  padding: 6px 8px;
}

.user-chip {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 4px 10px 4px 5px;
  border-radius: 999px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
}

.user-avatar {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  background: linear-gradient(135deg, #4f46e5, #7c3aed);
  color: #fff;
  font-size: 12px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.user-name {
  font-size: 13px;
  color: #0f172a;
  white-space: nowrap;
}

.content {
  padding: 22px 24px;
  overflow-y: auto;
  overflow-x: hidden;
}

.pwd-alert {
  margin-bottom: 16px;
}

@media (max-width: 992px) {
  .topbar {
    padding: 0 12px 0 8px;
  }

  .crumb-group,
  .crumb-sep,
  .role-tag {
    display: none;
  }

  .user-chip {
    padding: 4px 8px 4px 4px;
  }

  .content {
    padding: 14px 12px;
  }
}

@media (max-width: 640px) {
  .action-label,
  .user-name {
    display: none;
  }

  .user-chip {
    padding: 3px;
    border: none;
    background: transparent;
  }

  .topbar-right {
    gap: 2px;
  }
}
</style>
