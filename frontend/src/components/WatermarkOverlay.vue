<template>
  <div class="wm-wrapper">
    <slot />
    <div v-if="text" class="wm-layer" :style="overlayStyle" aria-hidden="true" />
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  text: { type: String, default: '' }
})

const overlayStyle = computed(() => {
  if (!props.text) return {}
  const canvas = document.createElement('canvas')
  canvas.width = 340
  canvas.height = 190
  const ctx = canvas.getContext('2d')
  ctx.clearRect(0, 0, canvas.width, canvas.height)
  ctx.rotate((-22 * Math.PI) / 180)
  ctx.font = '600 13px "Microsoft YaHei", sans-serif'
  ctx.fillStyle = 'rgba(79, 70, 229, 0.14)'
  ctx.textAlign = 'center'
  ctx.fillText(props.text, 120, 145)
  const dataUrl = canvas.toDataURL('image/png')
  return {
    backgroundImage: `url(${dataUrl})`,
    backgroundRepeat: 'repeat'
  }
})
</script>

<style scoped>
.wm-wrapper {
  position: relative;
  overflow: hidden;
  border-radius: 10px;
}

.wm-layer {
  position: absolute;
  inset: 0;
  pointer-events: none;
  z-index: 5;
}
</style>
