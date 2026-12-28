import axios from 'axios'
import { ElMessage } from 'element-plus'

const basePrefix = import.meta.env.BASE_URL

const request = axios.create({
  baseURL: `${basePrefix}api`,
  timeout: 120000
})

request.interceptors.request.use((config) => {
  const token = localStorage.getItem('archives_token')
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

request.interceptors.response.use(
  (response) => {
    if (response.config.responseType === 'blob') {
      return response
    }
    const res = response.data
    if (res && typeof res.code === 'number' && res.code !== 200) {
      ElMessage.error(res.message || '操作失败')
      return Promise.reject(new Error(res.message || '操作失败'))
    }
    return res
  },
  (error) => {
    const status = error.response?.status
    const msg = error.response?.data?.message || error.message || '网络请求失败'
    if (status === 401 && !window.location.pathname.endsWith('/login')) {
      localStorage.removeItem('archives_token')
      localStorage.removeItem('archives_user')
      ElMessage.warning('登录已过期，请重新登录')
      window.location.href = `${basePrefix}login`
    } else if (!(error.config?.silentError)) {
      ElMessage.error(msg)
    }
    return Promise.reject(error)
  }
)

export default request
