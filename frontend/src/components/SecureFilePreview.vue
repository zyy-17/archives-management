<template>
  <div class="preview-box" v-loading="loading">
    <div v-if="errorMsg" class="preview-error">
      <el-icon :size="28"><WarningFilled /></el-icon>
      <span>{{ errorMsg }}</span>
      <el-button size="small" @click="loadFile">重新加载</el-button>
    </div>

    <template v-else-if="blobUrl">
      <WatermarkOverlay v-if="isPdf" :text="watermarkText">
        <iframe :src="blobUrl" class="pdf-frame" title="PDF 预览" />
      </WatermarkOverlay>

      <WatermarkOverlay v-else :text="watermarkText">
        <div class="img-stage" @click="showViewer = true" title="点击放大查看">
          <img :src="blobUrl" :alt="file.displayName" class="preview-img" />
          <span class="zoom-tip"><el-icon><ZoomIn /></el-icon> 点击灯箱查看（支持缩放/旋转）</span>
        </div>
      </WatermarkOverlay>

      <el-image-viewer
        v-if="showViewer"
        :url-list="[blobUrl]"
        teleported
        @close="showViewer = false"
      />
    </template>
  </div>
</template>

<script setup>
import { ref, computed, watch, onBeforeUnmount } from 'vue'
import WatermarkOverlay from './WatermarkOverlay.vue'
import { fetchAuthorizedBlobUrl } from '@/utils/fileHelper'

const props = defineProps({
  file: { type: Object, required: true },
  watermarkText: { type: String, default: '' }
})

const loading = ref(false)
const errorMsg = ref('')
const blobUrl = ref('')
const mimeType = ref('')
const showViewer = ref(false)

const isPdf = computed(() => {
  return (props.file?.ext || '').toLowerCase() === 'pdf' || mimeType.value.includes('pdf')
})

function revoke() {
  if (blobUrl.value) {
    URL.revokeObjectURL(blobUrl.value)
    blobUrl.value = ''
  }
}

async function loadFile() {
  if (!props.file?.id) return
  revoke()
  loading.value = true
  errorMsg.value = ''
  try {
    const res = await fetchAuthorizedBlobUrl(`/file/preview/${props.file.id}`)
    blobUrl.value = res.blobUrl
    mimeType.value = res.mimeType
  } catch (e) {
    errorMsg.value = e.message || '预览加载失败'
  } finally {
    loading.value = false
  }
}

watch(() => props.file?.id, loadFile, { immediate: true })
onBeforeUnmount(revoke)
</script>

<style scoped>
.preview-box {
  min-height: 260px;
}

.preview-error {
  height: 260px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  color: #64748b;
  background: #f8fafc;
  border: 1px dashed #cbd5e1;
  border-radius: 10px;
}

.img-stage {
  position: relative;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  padding: 10px;
  cursor: zoom-in;
  display: flex;
  justify-content: center;
}

.preview-img {
  width: 100%;
  max-height: 620px;
  object-fit: contain;
  display: block;
  border-radius: 6px;
}

.zoom-tip {
  position: absolute;
  right: 16px;
  bottom: 16px;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 5px 10px;
  border-radius: 999px;
  font-size: 12px;
  color: #fff;
  background: rgba(15, 23, 42, 0.72);
  backdrop-filter: blur(4px);
  z-index: 6;
}

.pdf-frame {
  width: 100%;
  height: 640px;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  background: #fff;
}
</style>
