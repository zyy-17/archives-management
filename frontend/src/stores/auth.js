import { defineStore } from 'pinia'
import request from '@/utils/request'

export const useAuthStore = defineStore('auth', {
  state: () => ({
    token: localStorage.getItem('archives_token') || '',
    user: (() => {
      try {
        return JSON.parse(localStorage.getItem('archives_user') || 'null')
      } catch {
        return null
      }
    })()
  }),
  getters: {
    isLoggedIn: (state) => Boolean(state.token && state.user),
    isAdmin: (state) => state.user?.role === 'ADMIN',
    isStudent: (state) => state.user?.role === 'STUDENT'
  },
  actions: {
    async login(username, password) {
      const res = await request.post('/auth/login', { username, password })
      this.token = res.data.token
      this.user = res.data.user
      localStorage.setItem('archives_token', this.token)
      localStorage.setItem('archives_user', JSON.stringify(this.user))
      return this.user
    },
    async fetchMe() {
      const res = await request.get('/auth/me')
      this.user = res.data
      localStorage.setItem('archives_user', JSON.stringify(this.user))
      return this.user
    },
    async changePassword(oldPassword, newPassword) {
      const res = await request.post('/auth/change-password', { oldPassword, newPassword })
      if (res.data?.token) {
        this.token = res.data.token
        localStorage.setItem('archives_token', this.token)
      }
      if (res.data?.user) {
        this.user = res.data.user
      } else if (this.user) {
        this.user.mustChangePwd = false
      }
      if (this.user) {
        localStorage.setItem('archives_user', JSON.stringify(this.user))
      }
    },
    logout() {
      this.token = ''
      this.user = null
      localStorage.removeItem('archives_token')
      localStorage.removeItem('archives_user')
    }
  }
})
