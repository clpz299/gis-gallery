<script setup>
import { computed } from 'vue'
import { fenceStore, setCurrentTimeMs, setPlaybackSpeed, togglePlaying } from '../state/fenceStore'

function fmt(ms) {
  if (!ms) return '--:--:--'
  const d = new Date(ms)
  const hh = String(d.getHours()).padStart(2, '0')
  const mm = String(d.getMinutes()).padStart(2, '0')
  const ss = String(d.getSeconds()).padStart(2, '0')
  return `${hh}:${mm}:${ss}`
}

const minMs = computed(() => fenceStore.runtime.startTimeMs || 0)
const maxMs = computed(() => fenceStore.runtime.endTimeMs || 0)
const curMs = computed({
  get: () => fenceStore.runtime.currentTimeMs || fenceStore.runtime.startTimeMs || 0,
  set: (v) => setCurrentTimeMs(Number(v))
})

const playingText = computed(() => (fenceStore.playback.playing ? '暂停' : '播放'))
const speed = computed({
  get: () => fenceStore.playback.speed,
  set: (v) => setPlaybackSpeed(Number(v))
})
</script>

<template>
  <div class="timeline">
    <div class="left">
      <button class="btn" @click="togglePlaying">{{ playingText }}</button>
      <div class="speed">
        <span>速度</span>
        <select v-model="speed" class="select">
          <option :value="1">1x</option>
          <option :value="5">5x</option>
          <option :value="20">20x</option>
          <option :value="60">60x</option>
        </select>
      </div>
    </div>

    <div class="center">
      <div class="time">{{ fmt(minMs) }}</div>
      <input
        v-model="curMs"
        class="range"
        type="range"
        :min="minMs"
        :max="maxMs"
        :step="200"
        :disabled="!maxMs || maxMs <= minMs"
      />
      <div class="time">{{ fmt(maxMs) }}</div>
    </div>

    <div class="right">
      <div class="now">当前 {{ fmt(curMs) }}</div>
    </div>
  </div>
</template>

<style scoped>
.timeline {
  height: 84px;
  padding: 12px 14px;
  box-sizing: border-box;
  display: grid;
  grid-template-columns: 260px 1fr 200px;
  align-items: center;
  gap: 12px;
  background: rgba(2, 6, 23, 0.7);
  backdrop-filter: blur(10px);
}

.left {
  display: flex;
  gap: 12px;
  align-items: center;
}

.btn {
  padding: 10px 14px;
  border-radius: 8px;
  border: 1px solid rgba(148, 163, 184, 0.25);
  background: rgba(30, 41, 59, 0.6);
  color: #e2e8f0;
  cursor: pointer;
}

.btn:hover {
  background: rgba(30, 41, 59, 0.8);
}

.speed {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: rgba(226, 232, 240, 0.75);
}

.select {
  height: 34px;
  border-radius: 8px;
  border: 1px solid rgba(148, 163, 184, 0.25);
  background: rgba(15, 23, 42, 0.9);
  color: #e2e8f0;
  padding: 0 10px;
}

.center {
  display: grid;
  grid-template-columns: 80px 1fr 80px;
  align-items: center;
  gap: 10px;
}

.range {
  width: 100%;
}

.time {
  font-size: 12px;
  color: rgba(226, 232, 240, 0.75);
  text-align: center;
}

.right {
  display: flex;
  justify-content: flex-end;
}

.now {
  font-size: 12px;
  color: rgba(226, 232, 240, 0.8);
  border: 1px solid rgba(148, 163, 184, 0.2);
  border-radius: 8px;
  padding: 8px 10px;
  background: rgba(15, 23, 42, 0.6);
}
</style>
