<template>
  <el-container class="layout-shell">
    <el-aside width="232px" class="sidebar">
      <div class="brand">
        <div class="brand-logo">档</div>
        <div>
          <div class="brand-name">学生档案中心</div>
          <div class="brand-en">Academic Records</div>
        </div>
      </div>

      <nav class="nav-list">
        <template v-if="auth.isAdmin">
          <div class="nav-group-label">数据概览</div>
          <router-link to="/dashboard" class="nav-item" active-class="is-active">
            <el-icon><DataAnalysis /></el-icon>
            <span>档案总览</span>
          </router-link>

          <div class="nav-group-label">档案管理</div>
          <router-link to="/student/records" class="nav-item" active-class="is-active">
            <el-icon><FolderOpened /></el-icon>
            <span>成绩档案</span>
          </router-link>
          <router-link to="/file/upload" class="nav-item" active-class="is-active">
            <el-icon><UploadFilled /></el-icon>
            <span>上传文档</span>
          </router-link>
          <router-link to="/document/list" class="nav-item" active-class="is-active">
            <el-icon><Document /></el-icon>
            <span>文档列表</span>
          </router-link>

          <div class="nav-group-label">安全审计</div>
          <router-link to="/audit/logs" class="nav-item" active-class="is-active">
            <el-icon><List /></el-icon>
            <span>操作日志</span>
          </router-link>
        </template>

        <template v-else>
          <div class="nav-group-label">档案管理</div>
          <router-link to="/document/list" class="nav-item" active-class="is-active">
            <el-icon><Document /></el-icon>
            <span>我的档案</span>
          </router-link>
        </template>
      </nav>

      <div class="sidebar-footer">
        <span class="status-dot" />
        <span>档案服务与 OCR 就绪</span>
      </div>
    </el-aside>

    <el-container class="main-area">
      <el-header class="topbar" height="60px">
        <div class="breadcrumb">
          <span class="crumb-group">{{ auth.isAdmin ? '管理员工作台' : '学生档案' }}</span>
          <span class="crumb-sep">/</span>
          <span class="crumb-curr">{{ pageTitle }}</span>
        </div>

        <div class="topbar-right">
          <el-button text @click="pwdDialog = true">
            <el-icon><Key /></el-icon>
            <span>修改密码</span>
          </el-button>
          <div class="user-chip">
            <span class="user-avatar">{{ avatarChar }}</span>
            <span class="user-name">{{ auth.user?.realName || auth.user?.username }}</span>
            <el-tag size="small" :type="auth.isAdmin ? 'danger' : 'primary'" effect="light">
              {{ auth.isAdmin ? '管理员' : '学生' }}
            </el-tag>
          </div>
          <el-button text type="danger" @click="handleLogout">
            <el-icon><SwitchButton /></el-icon>
            <span>退出</span>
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

    <el-dialog v-model="pwdDialog" title="修改登录密码" width="420px" destroy-on-close>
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
import { computed, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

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
    ElMessage.success('密码修改成功')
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
  overflow: hidden;
}

.sidebar {
  background: var(--sidebar-bg);
  color: #cbd5e1;
  display: flex;
  flex-direction: column;
  padding: 18px 14px;
}

.brand {
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 6px 8px 20px;
  border-bottom: 1px solid rgba(148, 163, 184, 0.14);
}

.brand-logo {
  width: 38px;
  height: 38px;
  border-radius: 11px;
  background: linear-gradient(135deg, #6366f1, #8b5cf6);
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  font-weight: 700;
  font-size: 18px;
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

.nav-list {
  flex: 1;
  padding-top: 14px;
  overflow-y: auto;
}

.nav-group-label {
  font-size: 11px;
  letter-spacing: 0.06em;
  color: #64748b;
  padding: 12px 12px 6px;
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
  transition: all 0.18s ease;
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
}

.status-dot {
  width: 8px;
  height: 8px;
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
  padding: 0 24px;
}

.breadcrumb {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
}

.crumb-group { color: #64748b; }
.crumb-sep { color: #cbd5e1; }
.crumb-curr { color: #0f172a; font-weight: 600; }

.topbar-right {
  display: flex;
  align-items: center;
  gap: 10px;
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
}

.user-name {
  font-size: 13px;
  color: #0f172a;
}

.content {
  padding: 22px 24px;
  overflow-y: auto;
}

.pwd-alert {
  margin-bottom: 16px;
}
</style>
