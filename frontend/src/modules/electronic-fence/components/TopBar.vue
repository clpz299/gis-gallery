<script setup>
import { computed } from 'vue'
import { fenceStore } from '../state/fenceStore'

const props = defineProps({
  onlineCount: { type: Number, required: true },
  unhandledCount: { type: Number, required: true }
})

const timeText = computed(() => {
  const ms = fenceStore.runtime.currentTimeMs || fenceStore.runtime.startTimeMs
  if (!ms) return '--:--:--'
  const d = new Date(ms)
  const hh = String(d.getHours()).padStart(2, '0')
  const mm = String(d.getMinutes()).padStart(2, '0')
  const ss = String(d.getSeconds()).padStart(2, '0')
  return `${hh}:${mm}:${ss}`
})

const syncText = computed(() => (fenceStore.playback.playing ? '播放中' : '已暂停'))
const nameText = computed(() => 'Cesium + Turf + 规则引擎 电子围栏')
</script>

<template>
  <div class="topbar">
    <div class="brand">
      <div class="title">{{ nameText }}</div>
      <div class="sub">时间 {{ timeText }} · {{ syncText }}</div>
    </div>
    <div class="stats">
      <div class="stat">
        <div class="label">在线人员</div>
        <div class="value">{{ props.onlineCount }}</div>
      </div>
      <div class="stat">
        <div class="label">未处理告警</div>
        <div class="value warn">{{ props.unhandledCount }}</div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.topbar {
  height: 56px;
  padding: 10px 16px;
  box-sizing: border-box;
  display: flex;
  justify-content: space-between;
  align-items: center;
  background: rgba(2, 6, 23, 0.7);
  backdrop-filter: blur(10px);
}

.brand {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.title {
  font-size: 14px;
  font-weight: 700;
  letter-spacing: 0.2px;
}

.sub {
  font-size: 12px;
  color: rgba(226, 232, 240, 0.7);
}

.stats {
  display: flex;
  gap: 12px;
}

.stat {
  padding: 6px 10px;
  box-sizing: border-box;
  border: 1px solid rgba(148, 163, 184, 0.2);
  border-radius: 8px;
  display: flex;
  gap: 10px;
  align-items: baseline;
}

.label {
  font-size: 12px;
  color: rgba(226, 232, 240, 0.7);
}

.value {
  font-size: 18px;
  font-weight: 700;
}

.warn {
  color: #fb7185;
}
</style>
