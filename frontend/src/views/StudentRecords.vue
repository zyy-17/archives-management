<template>
  <div>
    <div class="page-header">
      <div>
        <h2 class="page-title">成绩档案</h2>
        <p class="page-subtitle">按学生聚合展示，支持多文件归档与检索（当前共 {{ total }} 名学生）</p>
      </div>
      <el-button type="primary" @click="$router.push('/file/upload')">
        <el-icon><UploadFilled /></el-icon>批量上传识别
      </el-button>
    </div>

    <div class="page-card">
      <div class="filter-bar">
        <el-select v-model="query.college" placeholder="全部学院" clearable style="width: 210px" @change="onCollegeChange">
          <el-option v-for="c in options.colleges" :key="c" :label="c" :value="c" />
        </el-select>
        <el-select v-model="query.className" placeholder="全部班级" clearable style="width: 150px" @change="search">
          <el-option v-for="c in availableClasses" :key="c" :label="c" :value="c" />
        </el-select>
        <el-select v-model="query.complete" placeholder="完整度" clearable style="width: 130px" @change="search">
          <el-option label="完整档案" :value="1" />
          <el-option label="缺项档案" :value="0" />
        </el-select>
        <el-input
          v-model="query.keyword"
          placeholder="搜索学生姓名、学号或档案编号"
          clearable
          style="width: 250px"
          @keyup.enter="search"
          @clear="search"
        />
        <el-button type="primary" @click="search">查询</el-button>
        <el-button @click="reset">重置筛选</el-button>
      </div>

      <el-table :data="records" v-loading="loading" stripe style="width: 100%; margin-top: 14px">
        <el-table-column label="学生" min-width="180">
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
        <el-table-column prop="college" label="学院" min-width="175" show-overflow-tooltip />
        <el-table-column label="专业 / 班级" min-width="190" show-overflow-tooltip>
          <template #default="{ row }">
            <div>{{ row.major || '-' }}</div>
            <div class="sub-line">{{ row.className || '-' }} <span v-if="row.enrollmentDate">· {{ row.enrollmentDate }}</span></div>
          </template>
        </el-table-column>
        <el-table-column label="学业摘要" min-width="155">
          <template #default="{ row }">
            <div class="score-line">GPA: <b>{{ row.gpa ?? '-' }}</b> · 均分: {{ row.avgScore ?? '-' }}</div>
            <div class="sub-line">CET4: {{ row.cet4Score ?? '-' }} · CET6: {{ row.cet6Score ?? '-' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="档案文件" width="110" align="center">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ row.docCount }} 份</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="档案状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="row.archiveComplete ? 'success' : 'warning'" size="small" effect="light">
              {{ row.archiveComplete ? '完整' : '缺项' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="archiveCode" label="档案编号" width="145">
          <template #default="{ row }"><span class="mono">{{ row.archiveCode }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="235" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" :disabled="!row.latestDocId" @click="$router.push(`/document/detail/${row.latestDocId}`)">查看</el-button>
            <el-button link type="primary" :disabled="!row.latestFileId" @click="handleDownload(row)">下载</el-button>
            <el-button link type="success" @click="openSupplement(row)">补充上传</el-button>
            <el-button link type="warning" @click="openEdit(row)">校对</el-button>
            <el-button link type="danger" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="query.pageNum"
          v-model:page-size="query.pageSize"
          :page-sizes="[10, 20, 50, 100]"
          layout="total, sizes, prev, pager, next"
          :total="total"
          @size-change="loadList"
          @current-change="loadList"
        />
      </div>
    </div>

    <!-- 校对/编辑学生信息弹窗 -->
    <el-dialog v-model="editDialog" title="人工校对学生档案信息" width="600px" destroy-on-close>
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
    <el-dialog v-model="supDialog" :title="`补充上传 · ${supTarget?.name} (${supTarget?.studentNo})`" width="480px" destroy-on-close>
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
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '@/utils/request'
import { downloadAuthorizedFile } from '@/utils/fileHelper'

const loading = ref(false)
const records = ref([])
const total = ref(0)
const options = reactive({ colleges: [], classes: [], classesByCollege: {} })
const query = reactive({ pageNum: 1, pageSize: 20, college: '', className: '', keyword: '', complete: undefined })

const availableClasses = computed(() => {
  if (query.college && options.classesByCollege[query.college]) {
    return options.classesByCollege[query.college]
  }
  return options.classes
})

async function loadOptions() {
  const res = await request.get('/student/options')
  Object.assign(options, res.data)
}

async function loadList() {
  loading.value = true
  try {
    const res = await request.get('/student/records', { params: query })
    records.value = res.data.records
    total.value = res.data.total
  } finally {
    loading.value = false
  }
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
  query.college = ''
  query.className = ''
  query.keyword = ''
  query.complete = undefined
  search()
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
    ElMessage.success(`已归档 ${res.data.length} 份文件`)
    supDialog.value = false
    loadList()
  } finally {
    supUploading.value = false
  }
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
  loadOptions()
  loadList()
})
</script>

<style scoped>
.filter-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
}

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
  justify-content: flex-end;
  margin-top: 16px;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 0 14px;
}
</style>
