<script setup>
import { computed } from 'vue'
import {
  fenceStore,
  clearAlarms,
  refreshFence,
  refreshTrajectory,
  regenerateTracks,
  setAccessTime,
  setAlarmEnabled,
  setBufferMeters,
  setOffsetMeters
} from '../state/fenceStore'

const accessStart = computed({
  get: () => fenceStore.config.accessTime.start,
  set: (v) => setAccessTime(v, fenceStore.config.accessTime.end)
})

const accessEnd = computed({
  get: () => fenceStore.config.accessTime.end,
  set: (v) => setAccessTime(fenceStore.config.accessTime.start, v)
})

const offsetMeters = computed({
  get: () => fenceStore.config.offsetMeters,
  set: (v) => setOffsetMeters(Number(v))
})

const bufferMeters = computed({
  get: () => fenceStore.config.bufferMeters,
  set: (v) => setBufferMeters(Number(v))
})

const alarmEnabled = computed({
  get: () => fenceStore.config.alarmEnabled,
  set: (v) => setAlarmEnabled(Boolean(v))
})

function handleRegenerateTracks() {
  clearAlarms()
  regenerateTracks()
}
</script>

<template>
  <div class="panel">
    <div class="head">
      <div>
        <div class="title">规则配置</div>
        <div class="subtitle">数据、时间与空间阈值</div>
      </div>
    </div>

    <div class="body">
      <div class="section">
        <div class="section-title">数据源</div>
        <div class="kv">
          <div class="k">围栏</div>
          <div class="v">{{ fenceStore.dataSource.fenceUrl }}</div>
        </div>
        <div class="kv">
          <div class="k">轨迹</div>
          <div class="v">{{ fenceStore.dataSource.trajectoryUrl }}</div>
        </div>
        <div class="btn-row">
          <button class="btn" @click="refreshFence">刷新围栏</button>
          <button class="btn" @click="refreshTrajectory">刷新轨迹</button>
        </div>
        <div class="btn-row">
          <button class="btn" @click="handleRegenerateTracks">重新生成轨迹时间</button>
          <button class="btn danger" @click="clearAlarms">清空告警</button>
        </div>
        <div v-if="fenceStore.runtime.error" class="error">{{ fenceStore.runtime.error }}</div>
      </div>

      <div class="section">
        <div class="section-title">时间规则</div>
        <div class="field">
          <label>准入开始</label>
          <input v-model="accessStart" type="time" class="input" />
        </div>
        <div class="field">
          <label>准入结束</label>
          <input v-model="accessEnd" type="time" class="input" />
        </div>
      </div>

      <div class="section">
        <div class="section-title">空间规则</div>
        <div class="field">
          <label>偏移误差阈值 {{ offsetMeters }}m</label>
          <input v-model="offsetMeters" class="range" type="range" min="0" max="50" step="1" />
        </div>
        <div class="field">
          <label>围栏缓冲区 {{ bufferMeters }}m</label>
          <input v-model="bufferMeters" class="range" type="range" min="0" max="100" step="1" />
        </div>
      </div>

      <div class="section">
        <div class="section-title">告警控制</div>
        <div class="toggle">
          <input id="alarmEnabled" v-model="alarmEnabled" type="checkbox" />
          <label for="alarmEnabled">告警总开关</label>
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
  align-items: center;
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

.body {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 12px;
}

.section {
  border: 1px solid rgba(148, 163, 184, 0.2);
  border-radius: 8px;
  padding: 12px;
  margin-bottom: 10px;
  background: rgba(2, 6, 23, 0.35);
}

.section-title {
  font-weight: 700;
  font-size: 13px;
  margin-bottom: 10px;
}

.kv {
  display: grid;
  grid-template-columns: 56px 1fr;
  gap: 8px;
  margin-bottom: 6px;
}

.k {
  font-size: 12px;
  color: rgba(226, 232, 240, 0.7);
}

.v {
  font-size: 12px;
  word-break: break-all;
}

.btn-row {
  display: flex;
  gap: 8px;
  margin-top: 8px;
}

.btn {
  flex: 1;
  padding: 8px 10px;
  border-radius: 8px;
  border: 1px solid rgba(148, 163, 184, 0.25);
  background: rgba(30, 41, 59, 0.6);
  color: #e2e8f0;
  cursor: pointer;
}

.btn:hover {
  background: rgba(30, 41, 59, 0.8);
}

.danger {
  border-color: rgba(244, 63, 94, 0.4);
  background: rgba(244, 63, 94, 0.12);
}

.field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-bottom: 10px;
}

label {
  font-size: 12px;
  color: rgba(226, 232, 240, 0.8);
}

.input {
  height: 34px;
  padding: 0 10px;
  border-radius: 8px;
  border: 1px solid rgba(148, 163, 184, 0.25);
  background: rgba(15, 23, 42, 0.9);
  color: #e2e8f0;
}

.range {
  width: 100%;
}

.toggle {
  display: flex;
  align-items: center;
  gap: 10px;
}

.error {
  margin-top: 8px;
  font-size: 12px;
  color: #fb7185;
}
</style>
