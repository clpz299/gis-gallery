<script setup>
import { computed } from 'vue'
import { fenceStore, flyHome } from '../state/fenceStore'

const fenceText = computed(() => (fenceStore.render.showFence ? '隐藏围栏' : '显示围栏'))
const bufferText = computed(() => (fenceStore.render.showBuffer ? '隐藏缓冲' : '显示缓冲'))
const alarmText = computed(() => (fenceStore.render.showAlarms ? '隐藏告警' : '显示告警'))

function toggleFence() {
  fenceStore.render.showFence = !fenceStore.render.showFence
}

function toggleBuffer() {
  fenceStore.render.showBuffer = !fenceStore.render.showBuffer
}

function toggleAlarms() {
  fenceStore.render.showAlarms = !fenceStore.render.showAlarms
}
</script>

<template>
  <div class="float">
    <button class="btn" @click="flyHome">视角重置</button>
    <button class="btn" @click="toggleFence">{{ fenceText }}</button>
    <button class="btn" @click="toggleBuffer">{{ bufferText }}</button>
    <button class="btn" @click="toggleAlarms">{{ alarmText }}</button>
  </div>
</template>

<style scoped>
.float {
  position: absolute;
  right: 14px;
  top: 14px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  z-index: 20;
}

.btn {
  padding: 10px 12px;
  border-radius: 12px;
  border: 1px solid rgba(148, 163, 184, 0.25);
  background: rgba(2, 6, 23, 0.55);
  color: #e2e8f0;
  cursor: pointer;
  backdrop-filter: blur(10px);
}

.btn:hover {
  background: rgba(2, 6, 23, 0.7);
}
</style>

