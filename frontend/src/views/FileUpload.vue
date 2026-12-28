<template>
  <div>
    <div class="page-header">
      <div>
        <h2 class="page-title">上传文档</h2>
        <p class="page-subtitle">本地离线 RapidOCR 自动识别学号、姓名、学院与学业汇总；支持图片、PDF、ZIP 批量上传</p>
      </div>
      <div class="header-actions">
        <el-button
          v-if="pendingRetryCount > 0"
          type="warning"
          plain
          :loading="uploading"
          @click="retryAllPending"
        >
          <el-icon><RefreshRight /></el-icon>识别待处理文件 ({{ pendingRetryCount }})
        </el-button>
        <el-select v-model="statusFilter" placeholder="全部状态" clearable style="width: 126px" @change="loadUploads">
          <el-option label="已归档" value="ARCHIVED" />
          <el-option label="未识别" value="UNRECOGNIZED" />
          <el-option label="识别失败" value="FAILED" />
          <el-option label="待识别" value="PENDING" />
        </el-select>
        <el-button @click="loadUploads"><el-icon><Refresh /></el-icon>刷新列表</el-button>
      </div>
    </div>

    <div class="page-card">
      <div class="mode-row">
        <el-radio-group v-model="mode">
          <el-radio-button value="AUTO_OCR">自动识别归档</el-radio-button>
          <el-radio-button value="MANUAL">给指定学生上传</el-radio-button>
        </el-radio-group>

        <el-select v-model="docType" class="m-type">
          <el-option label="成绩单" value="TRANSCRIPT" />
          <el-option label="补充证明" value="SUPPLEMENT" />
          <el-option label="其他材料" value="OTHER" />
        </el-select>

        <el-select
          v-if="mode === 'MANUAL'"
          v-model="selectedStudentId"
          filterable
          placeholder="搜索并选择归档学生"
          class="m-student"
        >
          <el-option
            v-for="s in studentOptions"
            :key="s.id"
            :label="`${s.studentNo} · ${s.name}`"
            :value="s.id"
          />
        </el-select>

        <el-input v-model="customTitle" placeholder="自定义标题（可选）" class="m-title" clearable />
      </div>

      <p class="mode-tip">
        {{
          mode === 'AUTO_OCR'
            ? '上传后调用本地离线 RapidOCR 自动提取头部元数据与右下学业汇总，自动创建学生档案和账号（学号/学号）。未识别的可在下方手动指定。'
            : '所选文件将直接归档到指定学生名下。'
        }}
      </p>

      <el-upload
        drag
        multiple
        :auto-upload="false"
        :file-list="pendingFiles"
        :on-change="(_, fl) => (pendingFiles = fl)"
        :on-remove="(_, fl) => (pendingFiles = fl)"
        accept=".jpg,.jpeg,.png,.webp,.pdf,.zip"
        class="uploader"
      >
        <el-icon class="el-icon--upload" :size="44"><UploadFilled /></el-icon>
        <div class="el-upload__text">将 JPG / PNG / WEBP / PDF / ZIP 文件拖到此处，或 <em>点击选择</em></div>
        <template #tip>
          <div class="el-upload__tip">单文件不超过 50MB；ZIP 压缩包将自动解压并逐个识别归档（全程离线，不上传公网）。</div>
        </template>
      </el-upload>

      <div class="upload-actions">
        <span class="selected-count">已选择 {{ pendingFiles.length }} 个文件</span>
        <div>
          <el-button :disabled="!pendingFiles.length" @click="pendingFiles = []">清空</el-button>
          <el-button type="primary" :loading="uploading" :disabled="!pendingFiles.length" @click="startUpload">
            开始上传{{ mode === 'AUTO_OCR' ? '并识别归档' : '并归档' }}
          </el-button>
        </div>
      </div>

      <div v-if="batchJob" class="batch-panel">
        <div class="batch-head">
          <span>
            <b>{{ batchJob.status === 'RUNNING' ? '正在异步批量识别…' : batchJob.status === 'COMPLETED' ? '本批次处理完成' : '批次异常中断' }}</b>
            <span v-if="batchJob.currentFile" class="mono muted" style="margin-left: 8px">当前：{{ batchJob.currentFile }}</span>
          </span>
          <span class="mono">
            {{ batchJob.processed }} / {{ batchJob.total }}
            （归档 <b style="color:#059669">{{ batchJob.archived }}</b> · 重复 <b style="color:#d97706">{{ batchJob.duplicate }}</b> · 异常 <b style="color:#dc2626">{{ batchJob.failed }}</b>）
          </span>
        </div>
        <el-progress
          :percentage="batchPercent"
          :status="batchJob.status === 'COMPLETED' ? 'success' : batchJob.status === 'FAILED' ? 'exception' : undefined"
          :stroke-width="10"
        />
      </div>
    </div>

    <div class="page-card" style="margin-top: 18px">
      <div class="card-head">
        <h3>上传与识别记录（最近 120 条）</h3>
      </div>

      <el-table :data="uploads" v-loading="loading" stripe>
        <el-table-column prop="originalName" label="原文件" min-width="190" show-overflow-tooltip>
          <template #default="{ row }"><span class="mono">{{ row.originalName }}</span></template>
        </el-table-column>
        <el-table-column label="状态" width="105" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="STATUS_META[row.status]?.type || 'info'" effect="light">
              {{ STATUS_META[row.status]?.label || row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="置信度" width="95" align="center">
          <template #default="{ row }">
            <span v-if="row.ocrConfidence != null" :class="Number(row.ocrConfidence) >= 0.9 ? 'conf-hi' : 'conf-low'">
              {{ (Number(row.ocrConfidence) * 100).toFixed(1) }}%
            </span>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="归档学生" min-width="170">
          <template #default="{ row }">
            <div v-if="row.studentNo">
              <b>{{ row.studentName }}</b>
              <span class="mono muted"> {{ row.studentNo }}</span>
            </div>
            <span v-else class="muted">未关联</span>
          </template>
        </el-table-column>
        <el-table-column prop="remark" label="处理说明" min-width="240" show-overflow-tooltip />
        <el-table-column label="时间" width="160">
          <template #default="{ row }"><span class="mono muted">{{ formatDateTime(row.createdAt) }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="215" :fixed="isNarrow ? false : 'right'">
          <template #default="{ row }">
            <el-button link type="primary" @click="$router.push(`/document/detail/${row.docId}`)">查看</el-button>
            <el-button
              v-if="row.status !== 'ARCHIVED'"
              link
              type="warning"
              @click="retryRecognize(row)"
            >重新识别</el-button>
            <el-button
              v-if="row.status !== 'ARCHIVED'"
              link
              type="success"
              @click="openAssign(row)"
            >指定学生</el-button>
            <el-button link type="danger" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog v-model="assignDialog" title="手动指定归档学生" width="min(520px, 92vw)" destroy-on-close>
      <el-radio-group v-model="assignMode" style="margin-bottom: 16px">
        <el-radio value="existing">选择已有学生</el-radio>
        <el-radio value="new">新建学生档案并归档</el-radio>
      </el-radio-group>

      <el-form label-width="84px">
        <template v-if="assignMode === 'existing'">
          <el-form-item label="目标学生">
            <el-select v-model="assignForm.studentId" filterable placeholder="请选择学生" style="width: 100%">
              <el-option
                v-for="s in studentOptions"
                :key="s.id"
                :label="`${s.studentNo} · ${s.name}（${s.className || ''}）`"
                :value="s.id"
              />
            </el-select>
          </el-form-item>
        </template>
        <template v-else>
          <el-form-item label="学号"><el-input v-model="assignForm.studentNo" placeholder="必填" /></el-form-item>
          <el-form-item label="姓名"><el-input v-model="assignForm.name" placeholder="必填" /></el-form-item>
          <el-form-item label="学院"><el-input v-model="assignForm.college" /></el-form-item>
          <el-form-item label="专业"><el-input v-model="assignForm.major" /></el-form-item>
          <el-form-item label="班级"><el-input v-model="assignForm.className" /></el-form-item>
        </template>
      </el-form>

      <template #footer>
        <el-button @click="assignDialog = false">取消</el-button>
        <el-button type="primary" :loading="assigning" @click="submitAssign">确认归档</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '@/utils/request'
import { STATUS_META, formatDateTime } from '@/utils/fileHelper'

const isNarrow = ref(false)
let mql = null
function syncViewport() {
  isNarrow.value = mql ? mql.matches : window.innerWidth <= 768
}

const mode = ref('AUTO_OCR')
const docType = ref('TRANSCRIPT')
const selectedStudentId = ref(null)
const customTitle = ref('')
const pendingFiles = ref([])
const uploading = ref(false)
const loading = ref(false)
const statusFilter = ref('')
const uploads = ref([])
const studentOptions = ref([])

async function loadOptions() {
  const res = await request.get('/student/options')
  studentOptions.value = res.data.students || []
}

async function loadUploads() {
  loading.value = true
  try {
    const res = await request.get('/file/uploads', { params: { status: statusFilter.value || undefined } })
    uploads.value = res.data
  } finally {
    loading.value = false
  }
}

const pendingRetryCount = computed(() =>
  uploads.value.filter((i) => ['PENDING', 'UNRECOGNIZED', 'FAILED'].includes(i.status)).length
)

const batchJob = ref(null)
let batchTimer = null
const batchPercent = computed(() => {
  if (!batchJob.value || !batchJob.value.total) return 0
  return Math.min(100, Math.round((batchJob.value.processed / batchJob.value.total) * 100))
})

function stopBatchPoll() {
  if (batchTimer) {
    clearInterval(batchTimer)
    batchTimer = null
  }
}

function startPollingBatch(job) {
  batchJob.value = job
  batchTimer = setInterval(async () => {
    try {
      const st = await request.get(`/file/upload/batch/${batchJob.value.batchId}`)
      batchJob.value = st.data
      if (st.data.status !== 'RUNNING') {
        stopBatchPoll()
        uploading.value = false
        const d = st.data
        ElMessage.success(`处理完成：已归档 ${d.archived} 份，重复 ${d.duplicate} 份，异常 ${d.failed} 份`)
        await Promise.all([loadUploads(), loadOptions()])
      } else {
        loadUploads()
      }
    } catch {
      stopBatchPoll()
      uploading.value = false
    }
  }, 1200)
}

async function retryAllPending() {
  uploading.value = true
  stopBatchPoll()
  try {
    const res = await request.post('/file/uploads/recognize-pending')
    ElMessage.info(`已开始批量重识 ${res.data.total} 份待处理文件…`)
    startPollingBatch(res.data)
  } catch (e) {
    uploading.value = false
    throw e
  }
}

async function startUpload() {
  if (mode.value === 'MANUAL' && !selectedStudentId.value) {
    ElMessage.warning('请先选择归档目标学生')
    return
  }
  const fd = new FormData()
  pendingFiles.value.forEach((f) => fd.append('files', f.raw))
  fd.append('mode', mode.value)
  fd.append('docType', docType.value)
  if (mode.value === 'MANUAL') fd.append('studentId', selectedStudentId.value)
  if (customTitle.value.trim()) fd.append('title', customTitle.value.trim())

  uploading.value = true
  stopBatchPoll()
  try {
    const res = await request.post('/file/upload/async', fd)
    pendingFiles.value = []
    ElMessage.info(`已加入异步队列，共 ${res.data.total} 个文件，正在实时识别…`)
    startPollingBatch(res.data)
  } catch (e) {
    uploading.value = false
    throw e
  }
}

async function retryRecognize(row) {
  const res = await request.post(`/file/uploads/${row.docId}/recognize`)
  ElMessage.info(`重新识别状态：${STATUS_META[res.data.status]?.label || res.data.status}`)
  await Promise.all([loadUploads(), loadOptions()])
}

const assignDialog = ref(false)
const assignTarget = ref(null)
const assignMode = ref('existing')
const assigning = ref(false)
const assignForm = reactive({ studentId: null, studentNo: '', name: '', college: '', major: '', className: '' })

function openAssign(row) {
  assignTarget.value = row
  assignMode.value = studentOptions.value.length ? 'existing' : 'new'
  Object.assign(assignForm, { studentId: null, studentNo: '', name: '', college: '', major: '', className: '' })
  assignDialog.value = true
}

async function submitAssign() {
  const payload = assignMode.value === 'existing'
    ? { studentId: assignForm.studentId }
    : {
        studentNo: assignForm.studentNo,
        name: assignForm.name,
        college: assignForm.college,
        major: assignForm.major,
        className: assignForm.className
      }
  assigning.value = true
  try {
    await request.post(`/file/uploads/${assignTarget.value.docId}/assign`, payload)
    ElMessage.success('已手动归档')
    assignDialog.value = false
    await Promise.all([loadUploads(), loadOptions()])
  } finally {
    assigning.value = false
  }
}

async function handleDelete(row) {
  await ElMessageBox.confirm(`确定删除文件“${row.originalName}”吗？`, '删除确认', { type: 'warning' })
  await request.delete(`/document/${row.docId}`)
  ElMessage.success('已删除')
  loadUploads()
}

onMounted(() => {
  mql = window.matchMedia('(max-width: 768px)')
  syncViewport()
  mql.addEventListener?.('change', syncViewport)
  window.addEventListener('resize', syncViewport)
  loadOptions()
  loadUploads()
})

onBeforeUnmount(() => {
  stopBatchPoll()
  mql?.removeEventListener?.('change', syncViewport)
  window.removeEventListener('resize', syncViewport)
})
</script>

<style scoped>
.mode-row {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  align-items: center;
}

.m-type { width: 140px; }
.m-student { width: 260px; }
.m-title { width: 200px; }

.mode-tip {
  margin: 10px 0 14px;
  font-size: 13px;
  color: #64748b;
}

.uploader :deep(.el-upload-dragger) {
  border-radius: 12px;
  padding: 28px 16px;
}

.upload-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 14px;
}

.selected-count {
  font-size: 13px;
  color: #64748b;
}

.card-head h3 {
  margin: 0 0 12px;
  font-size: 15px;
  font-weight: 600;
}

.conf-hi { color: #059669; font-weight: 600; }
.conf-low { color: #d97706; font-weight: 600; }
.muted { color: #64748b; font-size: 12px; }

.batch-panel {
  margin-top: 14px;
  padding: 12px 14px;
  border-radius: 10px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
}

.batch-head {
  display: flex;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  font-size: 13px;
  margin-bottom: 8px;
}

@media (max-width: 640px) {
  .m-type,
  .m-student,
  .m-title {
    width: 100%;
  }

  .upload-actions {
    flex-direction: column;
    align-items: stretch;
  }

  .upload-actions > div {
    display: flex;
    gap: 8px;
    justify-content: flex-end;
  }
}
</style>
