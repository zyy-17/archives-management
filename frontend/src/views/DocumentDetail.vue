<template>
  <div v-loading="loading">
    <div class="page-header">
      <div>
        <h2 class="page-title">{{ detail?.title || '档案详情' }}</h2>
        <p class="page-subtitle">
          <span class="mono">{{ detail?.archiveCode || '待归档' }}</span>
          <span v-if="detail"> · {{ DOC_TYPE_LABEL[detail.docType] || detail.docType }}</span>
        </p>
      </div>
      <div class="header-actions">
        <el-button
          v-if="firstFile"
          type="primary"
          @click="downloadAuthorizedFile(firstFile.id, firstFile.displayName)"
        >
          <el-icon><Download /></el-icon>下载档案
        </el-button>
        <el-button @click="goBack">返回列表</el-button>
      </div>
    </div>

    <div v-if="detail" class="detail-grid">
      <!-- 左侧：原件预览（叠加防泄露水印） -->
      <div class="page-card">
        <div class="card-head">
          <h3>原件预览（共 {{ detail.files.length }} 个文件）</h3>
          <el-tag size="small" :type="STATUS_META[detail.status]?.type || 'info'" effect="light">
            {{ STATUS_META[detail.status]?.label || detail.status }}
          </el-tag>
        </div>

        <div v-if="detail.files.length > 1" class="file-tabs">
          <el-radio-group v-model="activeFileId" size="small">
            <el-radio-button v-for="f in detail.files" :key="f.id" :value="f.id">
              {{ f.displayName }}
            </el-radio-button>
          </el-radio-group>
        </div>

        <SecureFilePreview v-if="activeFile" :file="activeFile" :watermark-text="watermarkText" />

        <div v-if="activeFile" class="file-meta mono">
          <span>展示名：{{ activeFile.displayName }}</span>
          <span>原文件：{{ activeFile.originalName }}</span>
          <span>大小：{{ formatBytes(activeFile.fileSize) }}</span>
          <span v-if="activeFile.sha256">SHA-256：{{ activeFile.sha256.slice(0, 16) }}…</span>
          <el-button size="small" type="primary" plain :loading="verifying" @click="verifyIntegrity">
            <el-icon><CircleCheck /></el-icon>完整性核验
          </el-button>
        </div>

        <el-alert
          v-if="verifyResult"
          :type="verifyResult.verified ? 'success' : 'error'"
          show-icon
          :closable="true"
          style="margin-top: 10px"
          @close="verifyResult = null"
        >
          <template #title>{{ verifyResult.message }}</template>
          <div class="mono" style="font-size: 11.5px; word-break: break-all; margin-top: 4px">
            <div>入库哈希：{{ verifyResult.storedSha256 || '-' }}</div>
            <div>实时哈希：{{ verifyResult.actualSha256 || '-' }}</div>
            <div>核验时间：{{ formatDateTime(verifyResult.checkedAt) }}</div>
          </div>
        </el-alert>
      </div>

      <!-- 右侧：结构化元数据 + OCR 校对 -->
      <div class="side-col">
        <div class="page-card">
          <div class="card-head">
            <h3>识别信息与元数据</h3>
            <el-tag v-if="detail.ocrConfidence != null" size="small" :type="Number(detail.ocrConfidence) >= 0.9 ? 'success' : 'warning'">
              置信度 {{ (Number(detail.ocrConfidence) * 100).toFixed(1) }}%
            </el-tag>
          </div>

          <el-form v-if="auth.isAdmin" :model="form" label-width="88px" size="small">
            <div class="two-col">
              <el-form-item label="学号"><el-input v-model="form.studentNo" /></el-form-item>
              <el-form-item label="姓名"><el-input v-model="form.name" /></el-form-item>
              <el-form-item label="性别">
                <el-select v-model="form.gender" clearable style="width: 100%">
                  <el-option label="男" value="男" />
                  <el-option label="女" value="女" />
                </el-select>
              </el-form-item>
              <el-form-item label="学制"><el-input v-model="form.duration" /></el-form-item>
              <el-form-item label="学院"><el-input v-model="form.college" /></el-form-item>
              <el-form-item label="专业"><el-input v-model="form.major" /></el-form-item>
              <el-form-item label="班级"><el-input v-model="form.className" /></el-form-item>
              <el-form-item label="入学日期">
                <el-date-picker v-model="form.enrollmentDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
              </el-form-item>
              <el-form-item label="总学分"><el-input-number v-model="form.totalCredits" :precision="2" :min="0" style="width: 100%" /></el-form-item>
              <el-form-item label="平均学分绩"><el-input-number v-model="form.avgScore" :precision="2" :min="0" :max="100" style="width: 100%" /></el-form-item>
              <el-form-item label="GPA"><el-input-number v-model="form.gpa" :precision="2" :step="0.1" :min="0" :max="5" style="width: 100%" /></el-form-item>
              <el-form-item label="体测"><el-input-number v-model="form.peScore" :precision="1" :min="0" :max="120" style="width: 100%" /></el-form-item>
              <el-form-item label="CET4"><el-input-number v-model="form.cet4Score" :min="0" :max="710" style="width: 100%" /></el-form-item>
              <el-form-item label="CET6"><el-input-number v-model="form.cet6Score" :min="0" :max="710" style="width: 100%" /></el-form-item>
            </div>
            <el-form-item label="说明"><span class="muted">{{ detail.remark || '-' }}</span></el-form-item>
            <div style="text-align: right">
              <el-button type="primary" :loading="saving" @click="saveProofread">保存校对并归档</el-button>
            </div>
          </el-form>

          <el-descriptions v-else :column="isNarrow ? 1 : 2" border size="small">
            <el-descriptions-item label="学号">{{ detail.student?.studentNo || '-' }}</el-descriptions-item>
            <el-descriptions-item label="姓名">{{ detail.student?.name || '-' }}</el-descriptions-item>
            <el-descriptions-item label="性别">{{ detail.student?.gender || '-' }}</el-descriptions-item>
            <el-descriptions-item label="学制">{{ detail.student?.duration || '-' }}</el-descriptions-item>
            <el-descriptions-item label="学院" :span="2">{{ detail.student?.college || '-' }}</el-descriptions-item>
            <el-descriptions-item label="专业">{{ detail.student?.major || '-' }}</el-descriptions-item>
            <el-descriptions-item label="班级">{{ detail.student?.className || '-' }}</el-descriptions-item>
            <el-descriptions-item label="入学日期">{{ detail.student?.enrollmentDate || '-' }}</el-descriptions-item>
            <el-descriptions-item label="总学分">{{ detail.student?.totalCredits ?? '-' }}</el-descriptions-item>
            <el-descriptions-item label="平均学分绩">{{ detail.student?.avgScore ?? '-' }}</el-descriptions-item>
            <el-descriptions-item label="GPA">{{ detail.student?.gpa ?? '-' }}</el-descriptions-item>
            <el-descriptions-item label="CET4 / CET6">{{ detail.student?.cet4Score ?? '-' }} / {{ detail.student?.cet6Score ?? '-' }}</el-descriptions-item>
            <el-descriptions-item label="体测">{{ detail.student?.peScore ?? '-' }}</el-descriptions-item>
          </el-descriptions>
        </div>

        <div v-if="detail.versions && detail.versions.length > 1" class="page-card">
          <div class="card-head">
            <h3>该学生其他档案（{{ detail.versions.length }}）</h3>
          </div>
          <div class="ver-list">
            <div
              v-for="v in detail.versions"
              :key="v.docId"
              :class="['ver-item', { 'is-curr': v.docId === detail.docId }]"
              @click="$router.push(`/document/detail/${v.docId}`)"
            >
              <div>
                {{ DOC_TYPE_LABEL[v.docType] || v.docType }} · {{ v.title }}
              </div>
              <span class="mono muted">{{ formatDateTime(v.createdAt) }}</span>
            </div>
          </div>
        </div>

        <el-collapse v-if="auth.isAdmin && parsedOcrRaw" class="page-card ocr-raw-box">
          <el-collapse-item title="查看 OCR 原始识别行（排错用）" name="raw">
            <div class="raw-section">
              <div class="raw-title">头部行（策略：{{ parsedOcrRaw.strategy }}，耗时：{{ parsedOcrRaw.elapsedMs }} ms）</div>
              <p v-for="(l, i) in parsedOcrRaw.rawHeaderLines || []" :key="'h' + i" class="raw-line mono">{{ l }}</p>
              <div class="raw-title" style="margin-top: 8px">汇总行</div>
              <p v-for="(l, i) in parsedOcrRaw.rawSummaryLines || []" :key="'s' + i" class="raw-line mono">{{ l }}</p>
              <div v-if="parsedOcrRaw.warnings?.length" class="raw-warn">
                告警：{{ parsedOcrRaw.warnings.join('；') }}
              </div>
            </div>
          </el-collapse-item>
        </el-collapse>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import request from '@/utils/request'
import { useAuthStore } from '@/stores/auth'
import SecureFilePreview from '@/components/SecureFilePreview.vue'
import { DOC_TYPE_LABEL, STATUS_META, downloadAuthorizedFile, formatBytes, formatDateTime } from '@/utils/fileHelper'

const isNarrow = ref(false)
let mql = null
function syncViewport() {
  isNarrow.value = mql ? mql.matches : window.innerWidth <= 640
}
onMounted(() => {
  mql = window.matchMedia('(max-width: 640px)')
  syncViewport()
  mql.addEventListener?.('change', syncViewport)
  window.addEventListener('resize', syncViewport)
})
onBeforeUnmount(() => {
  mql?.removeEventListener?.('change', syncViewport)
  window.removeEventListener('resize', syncViewport)
})

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const loading = ref(false)
const saving = ref(false)
const verifying = ref(false)
const verifyResult = ref(null)
const detail = ref(null)
const activeFileId = ref(null)
const form = reactive({})

const firstFile = computed(() => detail.value?.files?.[0] || null)
const activeFile = computed(() => detail.value?.files?.find((f) => f.id === activeFileId.value) || firstFile.value)

const watermarkText = computed(() => {
  const u = auth.user
  if (!u) return ''
  const now = new Date()
  const ts = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')} ${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')}`
  return `${u.username} ${u.realName || ''} ${ts}`
})

const parsedOcrRaw = computed(() => {
  if (!detail.value?.ocrRawJson) return null
  try {
    return JSON.parse(detail.value.ocrRawJson)
  } catch {
    return null
  }
})

function syncForm(d) {
  const s = d.student || {}
  const parsed = parsedOcrRaw.value?.parsed || {}
  Object.assign(form, {
    studentNo: s.studentNo || parsed.studentNo || '',
    name: s.name || parsed.name || '',
    gender: s.gender || parsed.gender || '',
    college: s.college || parsed.college || '',
    major: s.major || parsed.major || '',
    className: s.className || parsed.className || '',
    enrollmentDate: s.enrollmentDate || parsed.enrollmentDate || '',
    duration: s.duration || parsed.duration || '',
    totalCredits: s.totalCredits ?? parsed.totalCredits ?? undefined,
    avgScore: s.avgScore ?? parsed.avgScore ?? undefined,
    gpa: s.gpa ?? parsed.gpa ?? undefined,
    cet4Score: s.cet4Score ?? parsed.cet4Score ?? undefined,
    cet6Score: s.cet6Score ?? parsed.cet6Score ?? undefined,
    peScore: s.peScore ?? parsed.peScore ?? undefined,
    docType: d.docType,
    title: d.title
  })
}

async function loadDetail() {
  loading.value = true
  try {
    const res = await request.get(`/document/detail/${route.params.id}`)
    detail.value = res.data
    activeFileId.value = res.data.files?.[0]?.id || null
    syncForm(res.data)
  } finally {
    loading.value = false
  }
}

async function saveProofread() {
  if (!form.studentNo?.trim() || !form.name?.trim()) {
    ElMessage.warning('学号与姓名不能为空')
    return
  }
  saving.value = true
  try {
    const res = await request.put(`/document/${detail.value.docId}/proofread`, form)
    detail.value = res.data
    syncForm(res.data)
    ElMessage.success('校对已保存')
  } finally {
    saving.value = false
  }
}

function goBack() {
  if (window.history.length > 1) router.back()
  else router.push(auth.isAdmin ? '/student/records' : '/document/list')
}

async function verifyIntegrity() {
  if (!activeFile.value?.id) return
  verifying.value = true
  try {
    const res = await request.get(`/file/${activeFile.value.id}/verify`)
    verifyResult.value = res.data
    if (res.data.verified) ElMessage.success('防篡改完整性核验通过')
    else ElMessage.error('警告：文件哈希与入库记录不一致！')
  } finally {
    verifying.value = false
  }
}

watch(() => activeFileId.value, () => { verifyResult.value = null })
watch(() => route.params.id, loadDetail, { immediate: true })
</script>

<style scoped>
.detail-grid {
  display: grid;
  grid-template-columns: 1.25fr 1fr;
  gap: 18px;
  align-items: start;
}

.side-col {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}

.card-head h3 {
  margin: 0;
  font-size: 15px;
  font-weight: 600;
}

.file-tabs {
  margin-bottom: 12px;
  overflow-x: auto;
}

.file-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px 16px;
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px solid #f1f5f9;
  color: #64748b;
  word-break: break-all;
}

.two-col {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 0 12px;
}

.ver-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.ver-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 6px 12px;
  padding: 10px 12px;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  font-size: 13px;
  cursor: pointer;
  transition: all 0.15s;
}

.ver-item:hover { background: #f8fafc; }
.ver-item.is-curr {
  border-color: #6366f1;
  background: #eef2ff;
}

.ocr-raw-box :deep(.el-collapse-item__header) {
  border-bottom: none;
  font-weight: 600;
}
.ocr-raw-box :deep(.el-collapse-item__wrap) { border-bottom: none; }

.raw-title { font-size: 12px; font-weight: 600; color: #334155; margin-bottom: 4px; }
.raw-line { margin: 2px 0; font-size: 11.5px; color: #475569; word-break: break-all; }
.raw-warn { margin-top: 8px; font-size: 12px; color: #d97706; }
.muted { color: #64748b; font-size: 12px; }

@media (max-width: 1100px) {
  .detail-grid { grid-template-columns: 1fr; }
}

@media (max-width: 640px) {
  .two-col { grid-template-columns: 1fr; }
}
</style>
