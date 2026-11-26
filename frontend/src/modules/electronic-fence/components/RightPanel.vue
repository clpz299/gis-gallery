<script setup>
import { computed } from 'vue'
import { fenceStore, flyToLonLat } from '../state/fenceStore'

const alarms = computed(() => fenceStore.alarms)
const unhandledCount = computed(() => fenceStore.alarms.filter((a) => !a.handled).length)

function handleFocus(a) {
  flyToLonLat(a.lon, a.lat)
}

function toggleHandled(a) {
  a.handled = !a.handled
}

function exportJson() {
  const payload = JSON.stringify(fenceStore.alarms, null, 2)
  const blob = new Blob([payload], { type: 'application/json;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = `alarms_${Date.now()}.json`
  a.click()
  URL.revokeObjectURL(url)
}
</script>

<template>
  <div class="panel">
    <div class="head">
      <div>
        <div class="title">告警列表</div>
        <div class="subtitle">未处理 {{ unhandledCount }} / 总计 {{ alarms.length }}</div>
      </div>
      <button class="btn" @click="exportJson">导出</button>
    </div>

    <div class="list">
      <div v-if="!alarms.length" class="empty">暂无告警</div>

      <div v-for="a in alarms" :key="a.id" class="item" :class="{ handled: a.handled }">
        <div class="row1">
          <div class="badge" :class="a.type === 'TIME' ? 'time' : 'space'">{{ a.type }}</div>
          <div class="meta">
            {{ a.timeText }} · {{ a.personName }}
            <span v-if="a.motion" class="motion">· {{ a.motion === 'IN' ? '进' : a.motion === 'OUT' ? '出' : a.motion }}</span>
          </div>
        </div>
        <div class="row2">{{ a.reason }}</div>
        <div class="row3">
          <div class="coord">{{ a.lon.toFixed(6) }}, {{ a.lat.toFixed(6) }}</div>
          <div v-if="a.type === 'SPACE'" class="dist">距围栏 {{ a.distanceMeters.toFixed(1) }}m</div>
        </div>
        <div class="actions">
          <button class="btn small" @click="handleFocus(a)">定位</button>
          <button class="btn small" @click="toggleHandled(a)">{{ a.handled ? '标为未处理' : '标为已处理' }}</button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.panel {
  height: 100%;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  background: linear-gradient(180deg, rgba(15, 23, 42, 0.92), rgba(2, 6, 23, 0.86));
}

.panel,
.panel * {
  box-sizing: border-box;
}

.head {
  flex: 0 0 54px;
  padding: 9px 12px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  border-bottom: 1px solid rgba(148, 163, 184, 0.18);
  background: rgba(2, 6, 23, 0.36);
}

.title {
  font-weight: 700;
  font-size: 13px;
  line-height: 1.2;
  color: #e2e8f0;
}

.subtitle {
  margin-top: 2px;
  font-size: 11px;
  line-height: 1.2;
  color: rgba(186, 230, 253, 0.62);
}

.btn {
  padding: 8px 10px;
  border-radius: 8px;
  border: 1px solid rgba(148, 163, 184, 0.25);
  background: rgba(30, 41, 59, 0.6);
  color: #e2e8f0;
  cursor: pointer;
  white-space: nowrap;
}

.btn:hover {
  background: rgba(30, 41, 59, 0.8);
}

.small {
  padding: 6px 8px;
  font-size: 12px;
}

.list {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 12px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.empty {
  font-size: 12px;
  color: rgba(226, 232, 240, 0.7);
  padding: 10px 6px;
}

.item {
  border: 1px solid rgba(148, 163, 184, 0.2);
  border-radius: 8px;
  padding: 10px;
  background: rgba(2, 6, 23, 0.35);
}

.handled {
  opacity: 0.55;
}

.row1 {
  display: flex;
  gap: 10px;
  align-items: center;
  margin-bottom: 6px;
}

.badge {
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 999px;
  border: 1px solid rgba(148, 163, 184, 0.2);
}

.time {
  color: #fdba74;
  border-color: rgba(251, 146, 60, 0.35);
  background: rgba(251, 146, 60, 0.12);
}

.space {
  color: #fda4af;
  border-color: rgba(244, 63, 94, 0.35);
  background: rgba(244, 63, 94, 0.12);
}

.meta {
  min-width: 0;
  font-size: 12px;
  color: rgba(226, 232, 240, 0.75);
}

.motion {
  color: rgba(226, 232, 240, 0.85);
}

.row2 {
  font-size: 13px;
  margin-bottom: 6px;
}

.row3 {
  display: flex;
  justify-content: space-between;
  gap: 10px;
  font-size: 12px;
  color: rgba(226, 232, 240, 0.7);
  margin-bottom: 8px;
}

.coord {
  min-width: 0;
  overflow-wrap: anywhere;
}

.actions {
  display: flex;
  gap: 8px;
}
</style>
