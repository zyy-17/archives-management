<template>
  <div>
    <div class="page-header">
      <div>
        <h2 class="page-title">{{ auth.isAdmin ? '纠错审核' : '我的纠错申请' }}</h2>
        <p class="page-subtitle">
          {{ auth.isAdmin ? '审核学生提交的档案元数据纠错申请，通过后可一键自动更新至学生档案' : '查看您发起的档案纠错申请与处理进度' }}
        </p>
      </div>
      <div class="header-actions">
        <el-select v-if="auth.isAdmin" v-model="statusFilter" clearable placeholder="全部状态" style="width: 126px" @change="loadList">
          <el-option label="待审核" value="PENDING" />
          <el-option label="已通过" value="APPROVED" />
          <el-option label="已驳回" value="REJECTED" />
        </el-select>
        <el-button @click="loadList"><el-icon><Refresh /></el-icon>刷新</el-button>
      </div>
    </div>

    <div class="page-card">
      <el-table :data="rows" v-loading="loading" stripe>
        <el-table-column prop="studentNo" label="学号" width="120" />
        <el-table-column prop="requesterName" label="申请人" width="100" />
        <el-table-column prop="fieldLabel" label="字段" width="100" />
        <el-table-column label="修改内容" min-width="220">
          <template #default="{ row }">
            <span class="muted">{{ row.currentValue || '空' }}</span>
            <span style="margin: 0 6px; color: #64748b">→</span>
            <b style="color: #4f46e5">{{ row.suggestedValue }}</b>
          </template>
        </el-table-column>
        <el-table-column prop="reason" label="原因说明" min-width="180" show-overflow-tooltip />
        <el-table-column label="状态" width="95" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="statusType(row.status)" effect="light">
              {{ statusLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="reviewReply" label="审核回复" min-width="160" show-overflow-tooltip />
        <el-table-column label="时间" width="155">
          <template #default="{ row }"><span class="mono muted">{{ formatDateTime(row.createdAt) }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="$router.push(`/document/detail/${row.documentId}`)">查看档案</el-button>
            <template v-if="auth.isAdmin && row.status === 'PENDING'">
              <el-button link type="success" @click="openReview(row, true)">通过</el-button>
              <el-button link type="danger" @click="openReview(row, false)">驳回</el-button>
            </template>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog v-model="reviewDialog" :title="reviewApprove ? '通过纠错申请' : '驳回纠错申请'" width="min(460px, 92vw)" destroy-on-close>
      <div v-if="targetRow" style="margin-bottom: 12px; font-size: 13px">
        字段 <b>{{ targetRow.fieldLabel }}</b>：{{ targetRow.currentValue || '空' }} → <b style="color: #4f46e5">{{ targetRow.suggestedValue }}</b>
      </div>
      <el-form label-position="top">
        <el-form-item v-if="reviewApprove">
          <el-checkbox v-model="applyChange">审核通过后立即自动更新到学生档案</el-checkbox>
        </el-form-item>
        <el-form-item label="审核回复（可选）">
          <el-input v-model="reviewReply" type="textarea" :rows="3" placeholder="填写审核意见..." />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="reviewDialog = false">取消</el-button>
        <el-button :type="reviewApprove ? 'primary' : 'danger'" :loading="submitting" @click="submitReview">
          确认{{ reviewApprove ? '通过' : '驳回' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import request from '@/utils/request'
import { useAuthStore } from '@/stores/auth'
import { formatDateTime } from '@/utils/fileHelper'

const auth = useAuthStore()
const loading = ref(false)
const statusFilter = ref('')
const rows = ref([])

const reviewDialog = ref(false)
const targetRow = ref(null)
const reviewApprove = ref(true)
const applyChange = ref(true)
const reviewReply = ref('')
const submitting = ref(false)

function statusLabel(s) {
  return { PENDING: '待审核', APPROVED: '已通过', REJECTED: '已驳回' }[s] || s
}
function statusType(s) {
  return { PENDING: 'warning', APPROVED: 'success', REJECTED: 'danger' }[s] || 'info'
}

async function loadList() {
  loading.value = true
  try {
    const url = auth.isAdmin ? '/correction/list' : '/correction/my'
    const res = await request.get(url, { params: auth.isAdmin && statusFilter.value ? { status: statusFilter.value } : undefined })
    rows.value = res.data || []
  } finally {
    loading.value = false
  }
}

function openReview(row, approve) {
  targetRow.value = row
  reviewApprove.value = approve
  applyChange.value = true
  reviewReply.value = ''
  reviewDialog.value = true
}

async function submitReview() {
  submitting.value = true
  try {
    await request.post(`/correction/${targetRow.value.id}/review`, {
      approve: reviewApprove.value,
      reply: reviewReply.value,
      applyChange: applyChange.value
    })
    ElMessage.success(reviewApprove.value ? '已通过并更新档案' : '已驳回该申请')
    reviewDialog.value = false
    loadList()
  } finally {
    submitting.value = false
  }
}

onMounted(loadList)
</script>

<style scoped>
.muted { color: #64748b; font-size: 12px; }
</style>
