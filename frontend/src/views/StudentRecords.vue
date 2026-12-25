<template>
  <div>
    <div class="page-header">
      <div>
        <h2 class="page-title">成绩档案</h2>
        <p class="page-subtitle">按最新更新/上传倒序展示，支持多条件检索与批量导出（当前共 {{ total }} 名学生）</p>
      </div>
      <div class="header-actions">
        <el-button :loading="exportingExcel" @click="handleExportExcel">
          <el-icon><Document /></el-icon>
          {{ selectedIds.length ? `导出 Excel (${selectedIds.length})` : '导出 Excel' }}
        </el-button>
        <el-button :loading="exportingZip" @click="handleExportZip">
          <el-icon><FolderOpened /></el-icon>
          {{ selectedIds.length ? `导出 ZIP (${selectedIds.length})` : '批量导出 ZIP' }}
        </el-button>
        <el-button type="primary" @click="$router.push('/file/upload')">
          <el-icon><UploadFilled /></el-icon>批量上传识别
        </el-button>
      </div>
    </div>

    <div class="page-card">
      <div class="filter-bar">
        <el-select v-model="query.college" placeholder="全部学院" clearable class="f-college" @change="onCollegeChange">
          <el-option v-for="c in options.colleges" :key="c" :label="c" :value="c" />
        </el-select>
        <el-select v-model="query.major" placeholder="全部专业" clearable class="f-major" @change="search">
          <el-option v-for="m in options.majors" :key="m" :label="m" :value="m" />
        </el-select>
        <el-select v-model="query.className" placeholder="全部班级" clearable class="f-class" @change="search">
          <el-option v-for="c in availableClasses" :key="c" :label="c" :value="c" />
        </el-select>
        <el-input
          v-model="query.keyword"
          placeholder="搜索姓名、学号或档案编号"
          clearable
          class="f-keyword"
          @keyup.enter="search"
          @clear="search"
        />
        <div class="f-btns">
          <el-button type="primary" @click="search">查询</el-button>
          <el-button @click="reset">重置</el-button>
          <el-button text type="primary" @click="showAdv = !showAdv">
            {{ showAdv ? '收起筛选' : '高级筛选' }}
            <el-icon style="margin-left: 2px"><ArrowUp v-if="showAdv" /><ArrowDown v-else /></el-icon>
          </el-button>
        </div>
      </div>

      <div v-show="showAdv" class="extra-filter-panel">
        <el-select v-model="query.enrollYear" placeholder="入学年份" clearable class="f-sm" @change="search">
          <el-option v-for="y in options.enrollYears" :key="y" :label="`${y} 年`" :value="y" />
        </el-select>
        <el-select v-model="query.complete" placeholder="档案完整度" clearable class="f-sm" @change="search">
          <el-option label="完整档案" :value="1" />
          <el-option label="缺项档案" :value="0" />
        </el-select>
        <div class="gpa-range">
          <span class="range-label">GPA 区间</span>
          <el-input-number v-model="query.minGpa" :min="0" :max="5" :step="0.1" :precision="2" placeholder="最低" controls-position="right" class="f-num" @change="search" @keyup.enter="search" />
          <span class="range-sep">~</span>
          <el-input-number v-model="query.maxGpa" :min="0" :max="5" :step="0.1" :precision="2" placeholder="最高" controls-position="right" class="f-num" @change="search" @keyup.enter="search" />
        </div>
        <el-select v-model="query.cet4Status" placeholder="CET4 状态" clearable class="f-sm" @change="search">
          <el-option label="已通过 (≥425)" value="PASSED" />
          <el-option label="未通过/未考" value="NOT_PASSED" />
        </el-select>
        <el-select v-model="query.cet6Status" placeholder="CET6 状态" clearable class="f-sm" @change="search">
          <el-option label="已通过 (≥425)" value="PASSED" />
          <el-option label="未通过/未考" value="NOT_PASSED" />
        </el-select>
      </div>

      <el-table
        :data="records"
        v-loading="loading"
        stripe
        style="width: 100%; margin-top: 14px"
        @selection-change="onSelectionChange"
      >
        <el-table-column type="selection" width="42" />
        <el-table-column label="学生" min-width="135">
          <template #default="{ row }">
            <div class="student-cell">
              <span class="surname-badge">{{ (row.name || '学').slice(0, 1) }}</span>
              <div>
                <div class="stu-name">{{ row.name }} <span class="stu-gender">{{ row.gender || '' }}</span></div>
                <div class="stu-no mono">{{ row.studentNo }}</div>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="college" label="学院" min-width="130" show-overflow-tooltip />
        <el-table-column label="专业 / 班级" min-width="155" show-overflow-tooltip>
          <template #default="{ row }">
            <div>{{ row.major || '-' }}</div>
            <div class="sub-line">{{ row.className || '-' }} <span v-if="row.enrollmentDate">· {{ row.enrollmentDate }}</span></div>
          </template>
        </el-table-column>
        <el-table-column label="学业摘要" min-width="145">
          <template #default="{ row }">
            <div class="score-line">GPA: <b>{{ row.gpa ?? '-' }}</b> · 均分: {{ row.avgScore ?? '-' }}</div>
            <div class="sub-line">CET4: {{ row.cet4Score ?? '-' }} · CET6: {{ row.cet6Score ?? '-' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="文件" width="64" align="center">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ row.docCount }} 份</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="66" align="center">
          <template #default="{ row }">
            <el-tag :type="row.archiveComplete ? 'success' : 'warning'" size="small" effect="light">
              {{ row.archiveComplete ? '完整' : '缺项' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="archiveCode" label="编号" width="122">
          <template #default="{ row }"><span class="mono">{{ row.archiveCode }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="150">
          <template #default="{ row }">
            <div class="row-actions">
              <el-button link type="primary" :disabled="!row.latestDocId" @click="$router.push(`/document/detail/${row.latestDocId}`)">查看</el-button>
              <el-button link type="primary" :disabled="!row.latestFileId" @click="handleDownload(row)">下载</el-button>
              <el-dropdown trigger="click" @command="(cmd) => handleRowCommand(cmd, row)">
                <el-button link type="info">
                  更多<el-icon style="margin-left: 2px"><ArrowDown /></el-icon>
                </el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item command="supplement">补充上传</el-dropdown-item>
                    <el-dropdown-item command="edit">校对档案</el-dropdown-item>
                    <el-dropdown-item command="resetPwd">重置密码</el-dropdown-item>
                    <el-dropdown-item command="delete" divided style="color: #ef4444">删除档案</el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </div>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <span class="sel-hint" v-if="selectedIds.length">已勾选 {{ selectedIds.length }} 名学生（导出将仅针对勾选结果）</span>
        <el-pagination
          v-model:current-page="query.pageNum"
          v-model:page-size="query.pageSize"
          :page-sizes="[10, 20, 50, 100]"
          :size="isNarrow ? 'small' : 'default'"
          :layout="isNarrow ? 'total, prev, pager, next' : 'total, sizes, prev, pager, next'"
          :total="total"
          @size-change="loadList"
          @current-change="loadList"
        />
      </div>
    </div>

    <!-- 校对/编辑学生信息弹窗 -->
    <el-dialog v-model="editDialog" title="人工校对学生档案信息" width="min(600px, 92vw)" destroy-on-close>
      <el-form :model="editForm" label-width="96px">
        <div class="form-grid">
          <el-form-item label="学号"><el-input :model-value="editTarget?.studentNo" disabled /></el-form-item>
          <el-form-item label="姓名"><el-input v-model="editForm.name" /></el-form-item>
          <el-form-item label="性别">
            <el-select v-model="editForm.gender" clearable style="width: 100%">
              <el-option label="男" value="男" />
              <el-option label="女" value="女" />
            </el-select>
          </el-form-item>
          <el-form-item label="学制"><el-input v-model="editForm.duration" placeholder="如 4年" /></el-form-item>
          <el-form-item label="学院"><el-input v-model="editForm.college" /></el-form-item>
          <el-form-item label="专业"><el-input v-model="editForm.major" /></el-form-item>
          <el-form-item label="班级"><el-input v-model="editForm.className" /></el-form-item>
          <el-form-item label="入学日期">
            <el-date-picker v-model="editForm.enrollmentDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
          </el-form-item>
          <el-form-item label="总学分"><el-input-number v-model="editForm.totalCredits" :precision="2" :min="0" style="width: 100%" /></el-form-item>
          <el-form-item label="平均学分绩"><el-input-number v-model="editForm.avgScore" :precision="2" :min="0" :max="100" style="width: 100%" /></el-form-item>
          <el-form-item label="GPA"><el-input-number v-model="editForm.gpa" :precision="2" :step="0.1" :min="0" :max="5" style="width: 100%" /></el-form-item>
          <el-form-item label="体测成绩"><el-input-number v-model="editForm.peScore" :precision="1" :min="0" :max="120" style="width: 100%" /></el-form-item>
          <el-form-item label="CET4"><el-input-number v-model="editForm.cet4Score" :min="0" :max="710" style="width: 100%" /></el-form-item>
          <el-form-item label="CET6"><el-input-number v-model="editForm.cet6Score" :min="0" :max="710" style="width: 100%" /></el-form-item>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="editDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitEdit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 补充上传弹窗 -->
    <el-dialog v-model="supDialog" :title="`补充上传 · ${supTarget?.name} (${supTarget?.studentNo})`" width="min(480px, 92vw)" destroy-on-close>
      <el-form label-position="top">
        <el-form-item label="材料类型">
          <el-select v-model="supType" style="width: 100%">
            <el-option label="学生成绩单" value="TRANSCRIPT" />
            <el-option label="补充证明材料" value="SUPPLEMENT" />
            <el-option label="其他档案材料" value="OTHER" />
          </el-select>
        </el-form-item>
        <el-form-item label="自定义标题（可选）">
          <el-input v-model="supTitle" placeholder="留空则使用默认标题" />
        </el-form-item>
        <el-form-item label="选择文件（JPG/PNG/WEBP/PDF/ZIP，单文件 ≤ 50MB）">
          <el-upload
            ref="supUploadRef"
            :auto-upload="false"
            multiple
            drag
            :file-list="supFiles"
            :on-change="(_, fl) => (supFiles = fl)"
            :on-remove="(_, fl) => (supFiles = fl)"
            accept=".jpg,.jpeg,.png,.webp,.pdf,.zip"
            style="width: 100%"
          >
            <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
            <div class="el-upload__text">拖拽文件到此处，或 <em>点击选取</em></div>
          </el-upload>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="supDialog = false">取消</el-button>
        <el-button type="primary" :loading="supUploading" @click="submitSupplement">上传并归档</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '@/utils/request'
import { downloadAuthorizedFile, downloadAuthorizedUrl } from '@/utils/fileHelper'

const isNarrow = ref(false)
let mql = null
function syncViewport() {
  isNarrow.value = mql ? mql.matches : window.innerWidth <= 768
}

const loading = ref(false)
const showAdv = ref(false)
const exportingExcel = ref(false)
const exportingZip = ref(false)
const records = ref([])
const total = ref(0)
const selectedIds = ref([])
const options = reactive({ colleges: [], majors: [], enrollYears: [], classes: [], classesByCollege: {} })
const query = reactive({
  pageNum: 1,
  pageSize: 20,
  college: '',
  major: '',
  className: '',
  enrollYear: undefined,
  minGpa: undefined,
  maxGpa: undefined,
  cet4Status: '',
  cet6Status: '',
  keyword: '',
  complete: undefined
})

const availableClasses = computed(() => {
  if (query.college && options.classesByCollege[query.college]) {
    return options.classesByCollege[query.college]
  }
  return options.classes
})

function buildFilterParams() {
  const params = {}
  if (selectedIds.value.length) {
    params.studentIds = selectedIds.value.join(',')
    return params
  }
  if (query.college) params.college = query.college
  if (query.major) params.major = query.major
  if (query.className) params.className = query.className
  if (query.enrollYear != null) params.enrollYear = query.enrollYear
  if (query.minGpa != null) params.minGpa = query.minGpa
  if (query.maxGpa != null) params.maxGpa = query.maxGpa
  if (query.cet4Status) params.cet4Status = query.cet4Status
  if (query.cet6Status) params.cet6Status = query.cet6Status
  if (query.keyword) params.keyword = query.keyword
  if (query.complete != null) params.complete = query.complete
  return params
}

async function loadOptions() {
  const res = await request.get('/student/options')
  Object.assign(options, res.data)
}

async function loadList() {
  loading.value = true
  try {
    const res = await request.get('/student/records', { params: { ...query } })
    records.value = res.data.records
    total.value = res.data.total
  } finally {
    loading.value = false
  }
}

function onSelectionChange(rows) {
  selectedIds.value = rows.map((r) => r.studentId)
}

function onCollegeChange() {
  query.className = ''
  search()
}

function search() {
  query.pageNum = 1
  loadList()
}

function reset() {
  Object.assign(query, {
    college: '',
    major: '',
    className: '',
    enrollYear: undefined,
    minGpa: undefined,
    maxGpa: undefined,
    cet4Status: '',
    cet6Status: '',
    keyword: '',
    complete: undefined
  })
  search()
}

async function handleExportExcel() {
  exportingExcel.value = true
  try {
    await downloadAuthorizedUrl('/student/export/excel', buildFilterParams(), '学生档案汇总.xlsx')
    ElMessage.success('Excel 汇总表导出成功')
  } finally {
    exportingExcel.value = false
  }
}

async function handleExportZip() {
  exportingZip.value = true
  try {
    await downloadAuthorizedUrl('/student/export/zip', buildFilterParams(), '学生成绩单档案.zip')
    ElMessage.success('ZIP 档案包导出成功')
  } finally {
    exportingZip.value = false
  }
}

async function handleDownload(row) {
  await downloadAuthorizedFile(row.latestFileId, `${row.studentNo}-${row.name}.jpg`)
}

const editDialog = ref(false)
const editTarget = ref(null)
const saving = ref(false)
const editForm = reactive({})

function openEdit(row) {
  editTarget.value = row
  Object.assign(editForm, {
    name: row.name,
    gender: row.gender,
    college: row.college,
    major: row.major,
    className: row.className,
    enrollmentDate: row.enrollmentDate,
    duration: row.duration,
    totalCredits: row.totalCredits,
    avgScore: row.avgScore,
    gpa: row.gpa,
    cet4Score: row.cet4Score,
    cet6Score: row.cet6Score,
    peScore: row.peScore
  })
  editDialog.value = true
}

async function submitEdit() {
  saving.value = true
  try {
    await request.put(`/student/${editTarget.value.studentId}`, editForm)
    ElMessage.success('档案信息已更新')
    editDialog.value = false
    await Promise.all([loadOptions(), loadList()])
  } finally {
    saving.value = false
  }
}

const supDialog = ref(false)
const supTarget = ref(null)
const supType = ref('TRANSCRIPT')
const supTitle = ref('')
const supFiles = ref([])
const supUploading = ref(false)

function openSupplement(row) {
  supTarget.value = row
  supType.value = 'TRANSCRIPT'
  supTitle.value = ''
  supFiles.value = []
  supDialog.value = true
}

async function submitSupplement() {
  if (!supFiles.value.length) {
    ElMessage.warning('请选择至少一个文件')
    return
  }
  const fd = new FormData()
  supFiles.value.forEach((f) => fd.append('files', f.raw))
  fd.append('mode', 'MANUAL')
  fd.append('docType', supType.value)
  fd.append('studentId', supTarget.value.studentId)
  if (supTitle.value.trim()) fd.append('title', supTitle.value.trim())

  supUploading.value = true
  try {
    const res = await request.post('/file/upload', fd)
    const ok = res.data.filter((i) => i.status === 'ARCHIVED').length
    const dup = res.data.filter((i) => i.status === 'DUPLICATE').length
    if (dup > 0 && ok === 0) {
      ElMessage.warning(res.data[0].remark || '检测到重复文件，已拦截')
    } else {
      ElMessage.success(`已归档 ${ok} 份文件${dup ? `（拦截重复 ${dup} 份）` : ''}`)
    }
    supDialog.value = false
    loadList()
  } finally {
    supUploading.value = false
  }
}

async function handleResetPassword(row) {
  await ElMessageBox.confirm(
    `确定将学生“${row.name}（${row.studentNo}）”的登录密码重置为学号吗？重置后该账号在所有设备上的登录状态将立即失效。`,
    '重置密码确认',
    { type: 'warning', confirmButtonText: '确定重置', cancelButtonText: '取消' }
  )
  await request.post(`/student/${row.studentId}/reset-password`)
  ElMessage.success('已重置密码为学号，旧设备登录态已失效')
}

function handleRowCommand(cmd, row) {
  if (cmd === 'supplement') openSupplement(row)
  else if (cmd === 'edit') openEdit(row)
  else if (cmd === 'resetPwd') handleResetPassword(row)
  else if (cmd === 'delete') handleDelete(row)
}

async function handleDelete(row) {
  await ElMessageBox.confirm(
    `确定删除学生“${row.name}（${row.studentNo}）”及其全部 ${row.docCount} 份档案文件吗？此操作不可恢复。`,
    '删除确认',
    { type: 'warning', confirmButtonText: '确定删除', cancelButtonText: '取消' }
  )
  await request.delete(`/student/${row.studentId}`)
  ElMessage.success('已删除')
  await Promise.all([loadOptions(), loadList()])
}

onMounted(() => {
  mql = window.matchMedia('(max-width: 768px)')
  syncViewport()
  mql.addEventListener?.('change', syncViewport)
  window.addEventListener('resize', syncViewport)
  loadOptions()
  loadList()
})

onBeforeUnmount(() => {
  mql?.removeEventListener?.('change', syncViewport)
  window.removeEventListener('resize', syncViewport)
})
</script>

<style scoped>
.filter-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
}

.f-college { width: 195px; }
.f-major { width: 185px; }
.f-class { width: 120px; }
.f-keyword { width: 220px; }
.f-sm { width: 130px; }
.f-num { width: 100px; }
.f-btns {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.row-actions {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.row-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}

.extra-filter-panel {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  margin-top: 10px;
  padding: 12px 14px;
  background: #f8fafc;
  border: 1px dashed #cbd5e1;
  border-radius: 10px;
}

.gpa-range {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.range-label {
  font-size: 13px;
  color: #475569;
}

.range-sep { color: #94a3b8; }

.student-cell {
  display: flex;
  align-items: center;
  gap: 10px;
}

.stu-name { font-weight: 600; color: #0f172a; }
.stu-gender { font-size: 12px; color: #64748b; font-weight: 400; margin-left: 4px; }
.stu-no { color: #64748b; margin-top: 1px; }
.sub-line { font-size: 12px; color: #64748b; margin-top: 2px; }
.score-line { font-size: 13px; color: #0f172a; }

.pager {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 16px;
}

.sel-hint {
  font-size: 12.5px;
  color: #4f46e5;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 0 14px;
}

@media (max-width: 768px) {
  .f-college,
  .f-major,
  .f-class,
  .f-keyword,
  .f-sm {
    flex: 1 1 140px;
    width: auto;
  }

  .pager {
    justify-content: center;
  }
}

@media (max-width: 640px) {
  .f-college,
  .f-major,
  .f-class,
  .f-keyword,
  .f-sm {
    flex: 1 1 100%;
    width: 100%;
  }

  .gpa-range {
    width: 100%;
  }

  .f-num {
    flex: 1;
    width: auto;
  }

  .form-grid {
    grid-template-columns: 1fr;
  }
}
</style>
