<template>
  <div>
    <div class="page-header">
      <div>
        <h2 class="page-title">{{ auth.isAdmin ? '文档列表' : '我的档案' }}</h2>
        <p class="page-subtitle">
          {{ auth.isAdmin ? '查看您本人上传的档案记录（全部学生请前往“成绩档案”）' : '仅展示已归档至您本人学号名下的电子档案' }}
        </p>
      </div>
    </div>

    <div class="page-card">
      <div class="filter-bar">
        <el-input
          v-model="keyword"
          placeholder="搜索档案编号或文档标题"
          clearable
          class="f-kw"
          @keyup.enter="search"
          @clear="search"
        />
        <div class="f-btns">
          <el-button type="primary" @click="search">搜索</el-button>
          <el-button @click="reset">重置</el-button>
        </div>
      </div>

      <el-table :data="records" v-loading="loading" stripe style="width: 100%; margin-top: 14px">
        <el-table-column prop="archiveCode" label="档案编号" width="160">
          <template #default="{ row }"><span class="mono">{{ row.archiveCode || '-' }}</span></template>
        </el-table-column>
        <el-table-column label="文档标题" min-width="220">
          <template #default="{ row }">
            <span>{{ row.title }}</span>
            <el-tag size="small" style="margin-left: 8px" effect="plain">
              {{ DOC_TYPE_LABEL[row.docType] || row.docType }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="STATUS_META[row.status]?.type || 'info'" effect="light">
              {{ STATUS_META[row.status]?.label || row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="归档/上传时间" width="180">
          <template #default="{ row }"><span class="mono">{{ formatDateTime(row.uploadedAt) }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="130" :fixed="isNarrow ? false : 'right'">
          <template #default="{ row }">
            <el-button link type="primary" @click="$router.push(`/document/detail/${row.docId}`)">查看</el-button>
            <el-button
              link
              type="primary"
              :disabled="!row.firstFileId"
              @click="downloadAuthorizedFile(row.firstFileId, row.firstFileName)"
            >下载</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="pageNum"
          v-model:page-size="pageSize"
          :page-sizes="[10, 20, 50]"
          :size="isNarrow ? 'small' : 'default'"
          :layout="isNarrow ? 'total, prev, pager, next' : 'total, sizes, prev, pager, next'"
          :total="total"
          @size-change="loadList"
          @current-change="loadList"
        />
      </div>
    </div>
  </div>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import request from '@/utils/request'
import { useAuthStore } from '@/stores/auth'
import { DOC_TYPE_LABEL, STATUS_META, downloadAuthorizedFile, formatDateTime } from '@/utils/fileHelper'

const isNarrow = ref(false)
let mql = null
function syncViewport() {
  isNarrow.value = mql ? mql.matches : window.innerWidth <= 768
}

const auth = useAuthStore()
const loading = ref(false)
const keyword = ref('')
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const records = ref([])

async function loadList() {
  loading.value = true
  try {
    const res = await request.get('/document/user/list', {
      params: { pageNum: pageNum.value, pageSize: pageSize.value, keyword: keyword.value || undefined }
    })
    records.value = res.data.records
    total.value = res.data.total
  } finally {
    loading.value = false
  }
}

function search() {
  pageNum.value = 1
  loadList()
}

function reset() {
  keyword.value = ''
  search()
}

onMounted(() => {
  mql = window.matchMedia('(max-width: 768px)')
  syncViewport()
  mql.addEventListener?.('change', syncViewport)
  window.addEventListener('resize', syncViewport)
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

.f-kw { width: 280px; }
.f-btns {
  display: inline-flex;
  gap: 8px;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}

@media (max-width: 640px) {
  .f-kw {
    width: 100%;
  }

  .pager {
    justify-content: center;
  }
}
</style>
