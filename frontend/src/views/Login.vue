<template>
  <div class="login-page">
    <div class="orb orb-1" />
    <div class="orb orb-2" />
    <div class="orb orb-3" />

    <div class="login-card">
      <div class="logo-wrap">
        <el-icon :size="28"><Document /></el-icon>
      </div>
      <h1 class="title">档案管理系统</h1>
      <p class="subtitle">欢迎回来，请登录您的账户</p>

      <el-form ref="formRef" :model="form" :rules="rules" @submit.prevent="handleLogin" class="login-form">
        <el-form-item prop="username">
          <el-input
            v-model="form.username"
            size="large"
            placeholder="请输入用户名（管理员或学号）"
            prefix-icon="User"
            clearable
          />
        </el-form-item>
        <el-form-item prop="password">
          <el-input
            v-model="form.password"
            size="large"
            type="password"
            show-password
            placeholder="请输入密码"
            prefix-icon="Lock"
            @keyup.enter="handleLogin"
          />
        </el-form-item>
        <el-button
          type="primary"
          size="large"
          class="submit-btn"
          :loading="loading"
          :disabled="!form.username.trim() || !form.password"
          @click="handleLogin"
        >
          登 录
        </el-button>
      </el-form>

      <div class="demo-tip">
        <span>已建档学生：</span><code>学号 / 学号</code>
      </div>
      <div class="card-bar" />
    </div>
  </div>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'

const router = useRouter()
const auth = useAuthStore()
const formRef = ref()
const loading = ref(false)
const form = reactive({ username: '', password: '' })
const rules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

async function handleLogin() {
  if (!form.username.trim() || !form.password) return
  await formRef.value?.validate()
  loading.value = true
  try {
    const user = await auth.login(form.username.trim(), form.password)
    ElMessage.success(`欢迎回来，${user.realName || user.username}`)
    router.replace(user.role === 'ADMIN' ? '/dashboard' : '/document/list')
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-page {
  position: relative;
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  background: linear-gradient(135deg, #0f172a 0%, #312e81 48%, #0f172a 100%);
  padding: 24px;
}

.orb {
  position: absolute;
  border-radius: 50%;
  filter: blur(78px);
  opacity: 0.42;
  pointer-events: none;
  animation: float 9s ease-in-out infinite;
}

.orb-1 { width: 380px; height: 380px; background: #7c3aed; top: -80px; left: -60px; }
.orb-2 { width: 340px; height: 340px; background: #2563eb; bottom: -90px; right: -40px; animation-delay: -3s; }
.orb-3 { width: 260px; height: 260px; background: #6366f1; top: 45%; left: 55%; animation-delay: -5s; }

@keyframes float {
  0%, 100% { transform: translateY(0) scale(1); }
  50% { transform: translateY(-22px) scale(1.06); }
}

.login-card {
  position: relative;
  width: 100%;
  max-width: 420px;
  padding: 38px 34px 28px;
  border-radius: 22px;
  background: rgba(15, 23, 42, 0.56);
  border: 1px solid rgba(255, 255, 255, 0.14);
  backdrop-filter: blur(18px);
  box-shadow: 0 24px 64px rgba(0, 0, 0, 0.45);
  color: #f8fafc;
  text-align: center;
  z-index: 2;
}

.logo-wrap {
  width: 58px;
  height: 58px;
  margin: 0 auto 16px;
  border-radius: 16px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #6366f1, #8b5cf6);
  box-shadow: 0 10px 28px rgba(99, 102, 241, 0.45);
  color: #fff;
}

.title {
  margin: 0;
  font-size: 24px;
  font-weight: 700;
  letter-spacing: 0.02em;
}

.subtitle {
  margin: 8px 0 26px;
  font-size: 14px;
  color: #cbd5e1;
}

.login-form :deep(.el-input__wrapper) {
  background: rgba(255, 255, 255, 0.08);
  box-shadow: 0 0 0 1px rgba(255, 255, 255, 0.16) inset;
  border-radius: 11px;
}

.login-form :deep(.el-input__inner) {
  color: #f8fafc;
}

.login-form :deep(.el-input__inner::placeholder) {
  color: #94a3b8;
}

.login-form :deep(.el-input__prefix-inner),
.login-form :deep(.el-input__suffix-inner) {
  color: #cbd5e1;
}

.submit-btn {
  width: 100%;
  height: 44px;
  border: none;
  border-radius: 11px;
  font-size: 15px;
  font-weight: 600;
  letter-spacing: 0.16em;
  background: linear-gradient(90deg, #4f46e5, #7c3aed);
  box-shadow: 0 10px 24px rgba(79, 70, 229, 0.4);
  margin-top: 4px;
}

.submit-btn.is-disabled {
  opacity: 0.55;
}

.demo-tip {
  margin-top: 22px;
  padding: 10px 12px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.07);
  border: 1px solid rgba(255, 255, 255, 0.1);
  font-size: 12px;
  color: #cbd5e1;
}

.demo-tip code {
  color: #c4b5fd;
  font-family: Consolas, monospace;
}

.sep {
  margin: 0 8px;
  opacity: 0.4;
}

.card-bar {
  height: 3px;
  margin-top: 22px;
  border-radius: 999px;
  background: linear-gradient(90deg, transparent, #6366f1, #a855f7, transparent);
}

@media (max-width: 480px) {
  .login-page {
    padding: 16px;
  }

  .login-card {
    padding: 30px 22px 24px;
    border-radius: 18px;
  }

  .title {
    font-size: 22px;
  }

  .subtitle {
    margin: 6px 0 22px;
    font-size: 13px;
  }
}
</style>
