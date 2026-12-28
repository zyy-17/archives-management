import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const routes = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/Login.vue'),
    meta: { public: true, title: '登录' }
  },
  {
    path: '/',
    component: () => import('@/layouts/MainLayout.vue'),
    children: [
      {
        path: '',
        redirect: () => {
          const auth = useAuthStore()
          return auth.isAdmin ? '/dashboard' : '/document/list'
        }
      },
      {
        path: 'dashboard',
        name: 'Dashboard',
        component: () => import('@/views/Dashboard.vue'),
        meta: { role: 'ADMIN', title: '档案总览', group: '管理员工作台' }
      },
      {
        path: 'student/records',
        name: 'StudentRecords',
        component: () => import('@/views/StudentRecords.vue'),
        meta: { role: 'ADMIN', title: '成绩档案', group: '管理员工作台' }
      },
      {
        path: 'file/upload',
        name: 'FileUpload',
        component: () => import('@/views/FileUpload.vue'),
        meta: { role: 'ADMIN', title: '上传文档', group: '管理员工作台' }
      },
      {
        path: 'document/list',
        name: 'DocumentList',
        component: () => import('@/views/DocumentList.vue'),
        meta: { title: '文档列表', group: '档案管理' }
      },
      {
        path: 'document/detail/:id',
        name: 'DocumentDetail',
        component: () => import('@/views/DocumentDetail.vue'),
        meta: { title: '档案详情', group: '档案管理' }
      },
      {
        path: 'audit/logs',
        name: 'AuditLogs',
        component: () => import('@/views/AuditLogs.vue'),
        meta: { role: 'ADMIN', title: '操作日志', group: '系统审计' }
      },
      {
        path: 'roster/check',
        name: 'RosterCheck',
        component: () => import('@/views/RosterCheck.vue'),
        meta: { role: 'ADMIN', title: '花名册核对', group: '管理员工作台' }
      },
      {
        path: 'corrections',
        name: 'CorrectionRequests',
        component: () => import('@/views/CorrectionRequests.vue'),
        meta: { title: '纠错申请', group: '档案管理' }
      }
    ]
  },
  { path: '/:pathMatch(.*)*', redirect: '/' }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

router.beforeEach((to) => {
  const auth = useAuthStore()
  if (to.meta.public) {
    if (auth.isLoggedIn) {
      return auth.isAdmin ? '/dashboard' : '/document/list'
    }
    return true
  }
  if (!auth.isLoggedIn) {
    return '/login'
  }
  if (to.meta.role === 'ADMIN' && !auth.isAdmin) {
    return '/document/list'
  }
  return true
})

export default router
