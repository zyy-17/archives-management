import request from './request'

export async function fetchAuthorizedBlobUrl(url) {
  const res = await request.get(url, { responseType: 'blob' })
  const blobUrl = URL.createObjectURL(res.data)
  return { blobUrl, mimeType: res.data.type || res.headers['content-type'] || '' }
}

export async function downloadAuthorizedFile(fileId, fallbackName = 'archive-file') {
  const res = await request.get(`/file/download/${fileId}`, { responseType: 'blob' })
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
  FAILED: { label: '识别失败', type: 'danger' }
}
