<template>
  <div>
    <div class="page-header">
      <div>
        <h2 class="page-title">操作日志</h2>
        <p class="page-subtitle">记录登录、上传、查重拦截、人工校对、防篡改核验、下载导出及删除等关键审计留痕</p>
      </div>
      <el-button @click="loadList"><el-icon><Refresh /></el-icon>刷新</el-button>
    </div>

    <div class="page-card">
      <div class="filter-bar">
        <el-select v-model="query.action" placeholder="全部动作" clearable class="f-sel" @change="search">
          <el-option v-for="(label, key) in AUDIT_ACTION_LABEL" :key="key" :label="label" :value="key" />
        </el-select>
        <el-select v-model="query.role" placeholder="全部角色" clearable class="f-sm" @change="search">
          <el-option label="管理员" value="ADMIN" />
          <el-option label="学生" value="STUDENT" />
          <el-option label="未登录" value="ANONYMOUS" />
        </el-select>
        <el-select v-model="query.result" placeholder="全部结果" clearable class="f-sm" @change="search">
          <el-option label="成功" value="SUCCESS" />
          <el-option label="失败" value="FAIL" />
          <el-option label="已拦截" value="BLOCKED" />
        </el-select>
        <el-date-picker
          v-model="dateRange"
          type="daterange"
          value-format="YYYY-MM-DD"
          range-separator="至"
          start-placeholder="开始日期"
          end-placeholder="结束日期"
          class="f-date"
          @change="search"
        />
        <el-input
          v-model="query.keyword"
          placeholder="搜索账号、姓名、IP 或摘要"
          clearable
          class="f-kw"
          @keyup.enter="search"
          @clear="search"
        />
        <div class="f-btns">
          <el-button type="primary" @click="search">查询</el-button>
          <el-button @click="reset">重置</el-button>
        </div>
      </div>

      <el-table :data="records" v-loading="loading" stripe style="width: 100%; margin-top: 14px">
        <el-table-column label="时间" width="170">
          <template #default="{ row }"><span class="mono muted">{{ formatDateTime(row.createdAt) }}</span></template>
        </el-table-column>
        <el-table-column label="操作人" min-width="150">
          <template #default="{ row }">
            <span class="op-name">{{ row.realName || row.username || '-' }}</span>
            <span v-if="row.username" class="mono muted"> ({{ row.username }})</span>
          </template>
        </el-table-column>
        <el-table-column label="角色" width="88" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.role === 'ADMIN' ? 'danger' : row.role === 'STUDENT' ? 'primary' : 'info'" effect="light">
              {{ row.role === 'ADMIN' ? '管理员' : row.role === 'STUDENT' ? '学生' : '匿名' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="动作" width="120" align="center">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ AUDIT_ACTION_LABEL[row.action] || row.action }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="结果" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.result === 'SUCCESS' ? 'success' : row.result === 'BLOCKED' ? 'warning' : 'danger'" effect="light">
              {{ row.result === 'SUCCESS' ? '成功' : row.result === 'BLOCKED' ? '已拦截' : '失败' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="detail" label="操作摘要" min-width="260" show-overflow-tooltip />
        <el-table-column label="来源 IP / 归属地" min-width="180">
          <template #default="{ row }">
            <div class="mono ip-addr">{{ row.ipAddr || '-' }}</div>
            <div v-if="row.ipRegion" class="ip-region">{{ row.ipRegion }}</div>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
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
  </div>
</template>

<script setup>
import { onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import request from '@/utils/request'
import { AUDIT_ACTION_LABEL, formatDateTime } from '@/utils/fileHelper'

const isNarrow = ref(false)
let mql = null
function syncViewport() {
  isNarrow.value = mql ? mql.matches : window.innerWidth <= 768
}

const loading = ref(false)
const records = ref([])
const total = ref(0)
const dateRange = ref(null)
const query = reactive({ pageNum: 1, pageSize: 20, action: '', role: '', result: '', keyword: '' })

async function loadList() {
  loading.value = true
  try {
    const params = { ...query }
    if (dateRange.value?.length === 2) {
      params.startDate = dateRange.value[0]
      params.endDate = dateRange.value[1]
    }
    const res = await request.get('/audit/logs', { params })
    records.value = res.data.records
    total.value = res.data.total
  } finally {
    loading.value = false
  }
}

function search() {
  query.pageNum = 1
  loadList()
}

function reset() {
  Object.assign(query, { action: '', role: '', result: '', keyword: '' })
  dateRange.value = null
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

.f-sel { width: 150px; }
.f-sm { width: 120px; }
.f-date { width: 240px; }
.f-kw { width: 220px; }
.f-btns {
  display: inline-flex;
  gap: 8px;
}

.op-name { font-weight: 500; color: #0f172a; }
.muted { color: #64748b; font-size: 12px; }
.ip-addr { color: #334155; font-size: 12.5px; }
.ip-region { color: #64748b; font-size: 12px; margin-top: 2px; }

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}

@media (max-width: 768px) {
  .f-sel,
  .f-sm,
  .f-kw {
    flex: 1 1 140px;
    width: auto;
  }

  .f-date {
    width: 100%;
    max-width: 100%;
  }

  .pager {
    justify-content: center;
  }
}

@media (max-width: 640px) {
  .f-sel,
  .f-sm,
  .f-kw {
    flex: 1 1 100%;
    width: 100%;
  }
}
</style>
