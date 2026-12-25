<template>
  <div v-loading="loading">
    <div class="page-header">
      <div>
        <h2 class="page-title">档案总览</h2>
        <p class="page-subtitle">实时聚合自 MySQL 数据库的学生成绩单归档统计与动态</p>
      </div>
      <div class="header-actions">
        <el-button @click="loadStats">
          <el-icon><Refresh /></el-icon>刷新
        </el-button>
        <el-button type="primary" @click="$router.push('/student/records')">
          查看学生档案
        </el-button>
      </div>
    </div>

    <div class="kpi-grid">
      <div class="kpi-card">
        <div class="kpi-label">在籍建档学生</div>
        <div class="kpi-value">{{ stats.totalStudents }}</div>
        <div class="kpi-hint">已归档文档 {{ stats.archivedDocCount }} 份</div>
      </div>
      <div class="kpi-card">
        <div class="kpi-label">学院数量</div>
        <div class="kpi-value">{{ stats.collegeCount }}</div>
        <div class="kpi-hint">覆盖 {{ stats.majorCount }} 个专业</div>
      </div>
      <div class="kpi-card">
        <div class="kpi-label">完整档案</div>
        <div class="kpi-value accent">{{ stats.completeStudents }}</div>
        <div class="kpi-hint">完整率 {{ stats.completeRate }}%</div>
      </div>
      <div class="kpi-card">
        <div class="kpi-label">待处理事项</div>
        <div class="kpi-value warn">{{ todoTotal }}</div>
        <div class="kpi-hint">
          待识别 {{ stats.pendingCount }} · 未识别 {{ stats.unrecognizedCount }} · 失败 {{ stats.failedCount }}
        </div>
      </div>
    </div>

    <div class="charts-grid">
      <div class="page-card">
        <div class="card-head">
          <h3>{{ chartDim === 'major' ? '各专业学生规模' : '各学院学生规模' }}</h3>
          <div class="card-head-tools">
            <el-radio-group v-model="chartDim" size="small" @change="renderCharts">
              <el-radio-button value="major">专业</el-radio-button>
              <el-radio-button value="college">学院</el-radio-button>
            </el-radio-group>
            <el-link type="primary" @click="$router.push('/student/records')">查看明细</el-link>
          </div>
        </div>
        <div ref="collegeChartEl" class="chart-box" />
      </div>

      <div class="page-card">
        <div class="card-head">
          <h3>档案完整度与状态</h3>
          <el-tag :type="stats.completeRate >= 90 ? 'success' : 'warning'" effect="light">
            {{ stats.totalStudents === 0 ? '暂无数据' : stats.completeRate >= 90 ? '总体良好' : '待完善' }}
          </el-tag>
        </div>
        <div ref="statusChartEl" class="chart-box" />
      </div>
    </div>

    <div class="page-card" style="margin-top: 18px">
      <div class="card-head">
        <h3>最近归档记录</h3>
        <el-link type="primary" @click="$router.push('/file/upload')">上传任务表</el-link>
      </div>
      <el-empty v-if="!stats.recentRecords.length" description="暂无归档记录，请先前往“上传文档”导入成绩单" />
      <div v-else class="recent-list">
        <div
          v-for="item in stats.recentRecords"
          :key="item.docId"
          class="recent-item"
          @click="$router.push(`/document/detail/${item.docId}`)"
        >
          <span class="surname-badge">{{ (item.studentName || '档').slice(0, 1) }}</span>
          <div class="recent-main">
            <div class="recent-name">
              {{ item.studentName }}
              <span class="recent-no mono">{{ item.studentNo }}</span>
            </div>
            <div class="recent-meta">{{ item.college }} · {{ item.className }} · {{ DOC_TYPE_LABEL[item.docType] || item.docType }}</div>
          </div>
          <el-tag size="small" :type="STATUS_META[item.status]?.type || 'info'" effect="light">
            {{ STATUS_META[item.status]?.label || item.status }}
          </el-tag>
          <span class="recent-time mono">{{ formatDateTime(item.time) }}</span>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import * as echarts from 'echarts'
import request from '@/utils/request'
import { DOC_TYPE_LABEL, STATUS_META, formatDateTime } from '@/utils/fileHelper'

const loading = ref(false)
const chartDim = ref('major')
const collegeChartEl = ref()
const statusChartEl = ref()
let collegeChart = null
let statusChart = null

const PALETTE = [
  ['#6366f1', '#4f46e5'],
  ['#0ea5e9', '#0284c7'],
  ['#10b981', '#059669'],
  ['#8b5cf6', '#7c3aed'],
  ['#f59e0b', '#d97706'],
  ['#ec4899', '#db2777'],
  ['#14b8a6', '#0d9488']
]

const stats = reactive({
  totalStudents: 0,
  collegeCount: 0,
  majorCount: 0,
  completeStudents: 0,
  completeRate: 0,
  pendingCount: 0,
  unrecognizedCount: 0,
  failedCount: 0,
  archivedDocCount: 0,
  collegeDistribution: [],
  majorDistribution: [],
  recentRecords: []
})

const todoTotal = computed(() => stats.pendingCount + stats.unrecognizedCount + stats.failedCount)

function renderCharts() {
  if (collegeChartEl.value) {
    if (!collegeChart) collegeChart = echarts.init(collegeChartEl.value)
    const source = chartDim.value === 'major' ? stats.majorDistribution : stats.collegeDistribution
    const names = source.map((i) => chartDim.value === 'major' ? i.name : i.name.replace('学院', ''))
    const values = source.map((i, idx) => ({
      value: i.count,
      itemStyle: {
        borderRadius: [8, 8, 0, 0],
        color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
          { offset: 0, color: PALETTE[idx % PALETTE.length][0] },
          { offset: 1, color: PALETTE[idx % PALETTE.length][1] }
        ])
      }
    }))
    collegeChart.setOption({
      tooltip: { trigger: 'axis' },
      grid: { left: 42, right: 20, top: 24, bottom: names.length > 4 ? 58 : 42 },
      xAxis: {
        type: 'category',
        data: names.length ? names : ['暂无数据'],
        axisLabel: {
          color: '#475569',
          interval: 0,
          rotate: names.length > 4 ? 18 : 0,
          formatter: (val) => (val.length > 8 ? val.slice(0, 7) + '…' : val)
        }
      },
      yAxis: { type: 'value', minInterval: 1, splitLine: { lineStyle: { color: '#f1f5f9' } } },
      series: [
        {
          name: '学生数',
          type: 'bar',
          barMaxWidth: 46,
          data: values.length ? values : [0],
          label: { show: true, position: 'top', color: '#334155', fontWeight: 600 }
        }
      ]
    }, true)
  }

  if (statusChartEl.value) {
    if (!statusChart) statusChart = echarts.init(statusChartEl.value)
    const incomplete = Math.max(0, stats.totalStudents - stats.completeStudents)
    const pieData = [
      { value: stats.completeStudents, name: '完整档案', itemStyle: { color: '#10b981' } },
      { value: incomplete, name: '缺项档案', itemStyle: { color: '#f59e0b' } },
      { value: stats.unrecognizedCount, name: '未识别文件', itemStyle: { color: '#fb923c' } },
      { value: stats.failedCount, name: '识别失败', itemStyle: { color: '#ef4444' } }
    ].filter((d) => d.value > 0)

    statusChart.setOption({
      tooltip: { trigger: 'item' },
      legend: { bottom: 0, icon: 'circle' },
      series: [
        {
          type: 'pie',
          radius: ['50%', '72%'],
          center: ['50%', '45%'],
          avoidLabelOverlap: true,
          label: { show: true, formatter: '{b}: {c}' },
          data: pieData.length ? pieData : [{ value: 1, name: '暂无数据', itemStyle: { color: '#e2e8f0' } }]
        }
      ]
    })
  }
}

async function loadStats() {
  loading.value = true
  try {
    const res = await request.get('/dashboard/stats')
    Object.assign(stats, res.data)
    await nextTick()
    renderCharts()
  } finally {
    loading.value = false
  }
}

function handleResize() {
  collegeChart?.resize()
  statusChart?.resize()
}

onMounted(() => {
  loadStats()
  window.addEventListener('resize', handleResize)
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', handleResize)
  collegeChart?.dispose()
  statusChart?.dispose()
})
</script>

<style scoped>
.kpi-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 16px;
  margin-bottom: 18px;
}

.kpi-card {
  background: #fff;
  border: 1px solid var(--border-color);
  border-radius: 14px;
  padding: 18px 20px;
}

.kpi-label {
  font-size: 13px;
  color: var(--text-muted);
}

.kpi-value {
  margin: 8px 0 6px;
  font-size: 28px;
  font-weight: 700;
  color: var(--text-main);
}

.kpi-value.accent { color: #059669; }
.kpi-value.warn { color: #d97706; }

.kpi-hint {
  font-size: 12px;
  color: #64748b;
}

.charts-grid {
  display: grid;
  grid-template-columns: 1.45fr 1fr;
  gap: 18px;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px 12px;
  margin-bottom: 12px;
}

.card-head-tools {
  display: flex;
  align-items: center;
  gap: 10px;
}

.card-head h3 {
  margin: 0;
  font-size: 15px;
  font-weight: 600;
}

.chart-box {
  width: 100%;
  height: 290px;
}

.recent-list {
  display: flex;
  flex-direction: column;
}

.recent-item {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px 14px;
  padding: 12px 10px;
  border-bottom: 1px solid #f1f5f9;
  border-radius: 8px;
  cursor: pointer;
  transition: background 0.15s;
}

.recent-item:hover { background: #f8fafc; }
.recent-item:last-child { border-bottom: none; }

.recent-main { flex: 1; min-width: 160px; }
.recent-name { font-size: 14px; font-weight: 600; color: #0f172a; }
.recent-no { margin-left: 8px; color: #64748b; font-weight: 400; }
.recent-meta { font-size: 12px; color: #64748b; margin-top: 2px; word-break: break-word; }
.recent-time { color: #94a3b8; }

@media (max-width: 1100px) {
  .kpi-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .charts-grid { grid-template-columns: 1fr; }
}

@media (max-width: 640px) {
  .kpi-grid {
    gap: 10px;
    margin-bottom: 14px;
  }

  .kpi-card {
    padding: 13px 14px;
    border-radius: 12px;
  }

  .kpi-value {
    font-size: 22px;
    margin: 6px 0 4px;
  }

  .kpi-hint {
    font-size: 11px;
    line-height: 1.4;
  }

  .chart-box {
    height: 240px;
  }

  .recent-time {
    width: 100%;
    padding-left: 48px;
    font-size: 11.5px;
  }
}
</style>
