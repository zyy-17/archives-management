import request from './request'

export async function fetchAuthorizedBlobUrl(url) {
  const res = await request.get(url, { responseType: 'blob' })
  const blobUrl = URL.createObjectURL(res.data)
  return { blobUrl, mimeType: res.data.type || res.headers['content-type'] || '' }
}

export async function downloadAuthorizedUrl(url, params = {}, fallbackName = 'export') {
  const res = await request.get(url, { params, responseType: 'blob' })
  triggerBlobDownload(res, fallbackName)
}

function triggerBlobDownload(res, fallbackName) {
  const cd = res.headers['content-disposition'] || ''
  let filename = fallbackName
  const utf8Match = cd.match(/filename\*=UTF-8''([^;]+)/i)
  const plainMatch = cd.match(/filename="?([^";]+)"?/i)
  if (utf8Match?.[1]) {
    filename = decodeURIComponent(utf8Match[1])
  } else if (plainMatch?.[1]) {
    filename = plainMatch[1]
  }
  const url = URL.createObjectURL(res.data)
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  document.body.appendChild(a)
  a.click()
  a.remove()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}

export async function downloadAuthorizedFile(fileId, fallbackName = 'archive-file') {
  const res = await request.get(`/file/download/${fileId}`, { responseType: 'blob' })
  triggerBlobDownload(res, fallbackName)
}

export function formatBytes(bytes) {
  if (!bytes) return '0 B'
  const units = ['B', 'KB', 'MB', 'GB']
  let i = 0
  let v = bytes
  while (v >= 1024 && i < units.length - 1) {
    v /= 1024
    i++
  }
  return `${v.toFixed(i === 0 ? 0 : 1)} ${units[i]}`
}

export function formatDateTime(val) {
  if (!val) return '-'
  return String(val).replace('T', ' ').slice(0, 19)
}

export const DOC_TYPE_LABEL = {
  TRANSCRIPT: '成绩单',
  SUPPLEMENT: '补充证明',
  OTHER: '其他材料'
}

export const STATUS_META = {
  ARCHIVED: { label: '已归档', type: 'success' },
  PENDING: { label: '待识别', type: 'info' },
  RECOGNIZING: { label: '识别中', type: 'warning' },
  UNRECOGNIZED: { label: '未识别', type: 'warning' },
  FAILED: { label: '识别失败', type: 'danger' },
  DUPLICATE: { label: '重复已拦截', type: 'warning' }
}

export const AUDIT_ACTION_LABEL = {
  LOGIN: '登录',
  LOGIN_LOCKED: '登录锁定',
  CHANGE_PWD: '修改密码',
  RESET_PWD: '重置密码',
  UPLOAD: '上传识别',
  UPLOAD_DUPLICATE: '查重拦截',
  OCR_RETRY: '重新识别',
  ASSIGN: '指定归档',
  PROOFREAD: '人工校对',
  UPDATE_STUDENT: '编辑学生',
  VIEW_DETAIL: '查看详情',
  DOWNLOAD: '下载原件',
  EXPORT_EXCEL: '导出 Excel',
  EXPORT_ZIP: '批量导出 ZIP',
  VERIFY_HASH: '防篡改核验',
  DELETE_DOC: '删除文档',
  DELETE_STUDENT: '删除学生'
}
