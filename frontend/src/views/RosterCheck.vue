<template>
  <div>
    <div class="page-header">
      <div>
        <h2 class="page-title">花名册核对与查缺</h2>
        <p class="page-subtitle">导入班级花名册 CSV（如 _本班名单.csv），自动比对已归档档案，一键生成缺交与姓名不匹配清单</p>
      </div>
      <div class="header-actions">
        <el-button
          v-if="result"
          @click="clearSaved"
        >
          清除记录
        </el-button>
        <el-button
          v-if="canExport"
          type="success"
          :loading="exporting"
          @click="exportExcel"
        >
          <el-icon><Download /></el-icon>导出缺交与异常 Excel
        </el-button>
      </div>
    </div>

    <div class="page-card">
      <el-upload
        drag
        :auto-upload="false"
        :limit="1"
        accept=".csv"
        :on-change="handleFileChange"
        :on-remove="handleRemove"
        :show-file-list="true"
      >
        <el-icon class="el-icon--upload" :size="40"><UploadFilled /></el-icon>
        <div class="el-upload__text">将班级花名册 CSV 文件拖到此处，或 <em>点击选择</em></div>
        <template #tip>
          <div class="el-upload__tip">自动兼容 UTF-8 / GBK 编码，支持含「学号」「姓名」「班级」「学院」「专业」列的标准 CSV。</div>
        </template>
      </el-upload>
      <div style="margin-top: 12px; display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 8px">
        <span v-if="savedFileName" class="muted">
          当前核对名单：<b>{{ savedFileName }}</b><span v-if="savedTime"> · {{ savedTime }}</span>
        </span>
        <span v-else />
        <div style="display: flex; gap: 8px">
          <el-button v-if="savedCsvBase64" :loading="checking" @click="recheckSaved">
            重新核对最新档案
          </el-button>
          <el-button type="primary" :disabled="!lastFile" :loading="checking" @click="runCheck">
            开始核对
          </el-button>
        </div>
      </div>
    </div>

    <template v-if="result">
      <div class="kpi-grid">
        <div class="kpi-card">
          <div class="kpi-label">花名册总人数</div>
          <div class="kpi-val">{{ result.total }}</div>
        </div>
        <div class="kpi-card is-ok">
          <div class="kpi-label">学号+姓名双匹配</div>
          <div class="kpi-val">{{ result.matchedCount }}</div>
        </div>
        <div class="kpi-card is-warn">
          <div class="kpi-label">缺交 / 待归档</div>
          <div class="kpi-val">{{ result.missingCount }}</div>
        </div>
        <div class="kpi-card is-err">
          <div class="kpi-label">姓名不一致（学号同但姓名不同）</div>
          <div class="kpi-val">{{ result.mismatchCount }}</div>
        </div>
      </div>

      <div class="page-card" style="margin-top: 16px">
        <el-tabs v-model="activeTab">
          <el-tab-pane :label="`缺交待催交 (${result.missingCount})`" name="missing">
            <el-table :data="result.missing" stripe size="small">
              <el-table-column prop="studentNo" label="学号" width="140" />
              <el-table-column prop="name" label="姓名" width="110" />
              <el-table-column prop="college" label="学院" min-width="160" />
              <el-table-column prop="note" label="说明" min-width="200" />
            </el-table>
          </el-tab-pane>

          <el-tab-pane :label="`姓名不一致 (${result.mismatchCount})`" name="mismatch">
            <el-table :data="result.mismatch" stripe size="small">
              <el-table-column prop="studentNo" label="学号" width="140" />
              <el-table-column prop="name" label="名单姓名" width="110" />
              <el-table-column prop="dbName" label="系统识别姓名" width="130" />
              <el-table-column prop="note" label="差异说明" min-width="240" />
              <el-table-column label="操作" width="90">
                <template #default="{ row }">
                  <el-button v-if="row.latestDocId" link type="primary" @click="$router.push(`/document/detail/${row.latestDocId}`)">查看</el-button>
                </template>
              </el-table-column>
            </el-table>
          </el-tab-pane>

          <el-tab-pane :label="`已归档双匹配 (${result.matchedCount})`" name="matched">
            <el-table :data="result.matched" stripe size="small">
              <el-table-column prop="studentNo" label="学号" width="140" />
              <el-table-column prop="name" label="姓名" width="110" />
              <el-table-column prop="note" label="核对结果" min-width="220" />
              <el-table-column label="操作" width="90">
                <template #default="{ row }">
                  <el-button v-if="row.latestDocId" link type="primary" @click="$router.push(`/document/detail/${row.latestDocId}`)">查看</el-button>
                </template>
              </el-table-column>
            </el-table>
          </el-tab-pane>
        </el-tabs>
      </div>
    </template>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import request from '@/utils/request'

const STORAGE_KEY = 'archives_last_roster_check'

const lastFile = ref(null)
const savedFileName = ref('')
const savedTime = ref('')
const savedCsvBase64 = ref('')
const checking = ref(false)
const exporting = ref(false)
const result = ref(null)
const activeTab = ref('missing')

const canExport = computed(() => Boolean(lastFile.value || savedCsvBase64.value))

function handleFileChange(uploadFile) {
  lastFile.value = uploadFile.raw
}

function handleRemove() {
  lastFile.value = null
}

function arrayBufferToBase64(buf) {
  const bytes = new Uint8Array(buf)
  let binary = ''
  for (let i = 0; i < bytes.byteLength; i++) binary += String.fromCharCode(bytes[i])
  return btoa(binary)
}

function base64ToFile(b64, name) {
  const binary = atob(b64)
  const bytes = new Uint8Array(binary.length)
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i)
  return new File([bytes], name || 'roster.csv', { type: 'text/csv' })
}

function persistState(fileName, csvB64, data) {
  const ts = new Date().toLocaleString('zh-CN', { hour12: false })
  savedFileName.value = fileName
  savedTime.value = ts
  savedCsvBase64.value = csvB64
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify({ fileName, time: ts, csvB64, result: data }))
  } catch {
    // 忽略本地存储配额限制
  }
}

function clearSaved() {
  lastFile.value = null
  savedFileName.value = ''
  savedTime.value = ''
  savedCsvBase64.value = ''
  result.value = null
  localStorage.removeItem(STORAGE_KEY)
  ElMessage.info('已清除核对记录')
}

async function submitRosterFile(fileObj, b64Override = '') {
  checking.value = true
  try {
    const fd = new FormData()
    fd.append('file', fileObj)
    const res = await request.post('/roster/check', fd)
    result.value = res.data
    const csvB64 = b64Override || arrayBufferToBase64(await fileObj.arrayBuffer())
    persistState(fileObj.name || '花名册.csv', csvB64, res.data)
    if (res.data.missingCount > 0) activeTab.value = 'missing'
    else if (res.data.mismatchCount > 0) activeTab.value = 'mismatch'
    else activeTab.value = 'matched'
    ElMessage.success(`核对完成：双匹配 ${res.data.matchedCount}/${res.data.total}`)
  } finally {
    checking.value = false
  }
}

async function runCheck() {
  if (!lastFile.value) return
  await submitRosterFile(lastFile.value)
}

async function recheckSaved() {
  if (!savedCsvBase64.value) return
  const f = base64ToFile(savedCsvBase64.value, savedFileName.value)
  await submitRosterFile(f, savedCsvBase64.value)
}

async function exportExcel() {
  const fileObj = lastFile.value || (savedCsvBase64.value ? base64ToFile(savedCsvBase64.value, savedFileName.value) : null)
  if (!fileObj) return
  exporting.value = true
  try {
    const fd = new FormData()
    fd.append('file', fileObj)
    const blob = await request.post('/roster/export-missing', fd, { responseType: 'blob' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = '花名册核对与缺交清单.xlsx'
    a.click()
    URL.revokeObjectURL(url)
  } finally {
    exporting.value = false
  }
}

onMounted(() => {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (!raw) return
    const saved = JSON.parse(raw)
    if (saved?.result) {
      savedFileName.value = saved.fileName || ''
      savedTime.value = saved.time || ''
      savedCsvBase64.value = saved.csvB64 || ''
      result.value = saved.result
      if (saved.result.missingCount > 0) activeTab.value = 'missing'
      else if (saved.result.mismatchCount > 0) activeTab.value = 'mismatch'
      else activeTab.value = 'matched'
    }
  } catch {
    localStorage.removeItem(STORAGE_KEY)
  }
})
</script>

<style scoped>
.kpi-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 14px;
  margin-top: 16px;
}

.kpi-card {
  background: #fff;
  border: 1px solid #e2e8f0;
  border-radius: 12px;
  padding: 16px 18px;
}

.kpi-label { font-size: 12.5px; color: #64748b; }
.kpi-val { font-size: 26px; font-weight: 700; color: #0f172a; margin-top: 6px; }
.kpi-card.is-ok .kpi-val { color: #059669; }
.kpi-card.is-warn .kpi-val { color: #d97706; }
.kpi-card.is-err .kpi-val { color: #dc2626; }
.muted { font-size: 12px; color: #64748b; }

@media (max-width: 900px) {
  .kpi-grid { grid-template-columns: repeat(2, 1fr); }
}
</style>
