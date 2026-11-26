<script setup>
import { computed } from 'vue'
import {
  RETURN_PERIODS,
  floodStore,
  runAnalysis,
  setAutoWaterLevel,
  setBlockDepth,
  setManualWaterLevel,
  setRainfallMm,
  setRender,
  setReturnPeriod,
  setRiskDepth
} from '../state/floodStore.js'

const busy = computed(() => floodStore.runtime.loading)
const auto = computed(() => floodStore.config.autoWaterLevel)

const layerOptions = [
  { key: 'showTilt', label: '倾斜实景' },
  { key: 'showFlood', label: '淹没水面' },
  { key: 'showRoads', label: '疏散路网' },
  { key: 'showShelters', label: '避难场所' },
  { key: 'showPoints', label: '易涝点' },
  { key: 'showRoutes', label: '疏散路径' },
  { key: 'showZones', label: '疏散分区' },
  { key: 'showRain', label: '雨幕雷电' },
  { key: 'flow', label: '水面流场' },
  { key: 'bloom', label: '泛光' }
]

function onRainfall(e) {
  setRainfallMm(e.target.value)
}
function onReturnPeriod(e) {
  setReturnPeriod(e.target.value)
}
function onManualWaterLevel(e) {
  setManualWaterLevel(e.target.value)
}
function onRiskDepth(e) {
  setRiskDepth(e.target.value)
}
function onBlockDepth(e) {
  setBlockDepth(e.target.value)
}
function toggleAuto() {
  setAutoWaterLevel(!auto.value)
}
function onLayer(key, e) {
  setRender(key, e.target.checked)
}
</script>

<template>
  <section class="panel">
    <header class="panel-head">
      <h3>淹没推演控制</h3>
      <span class="tag">开源数据 · Cesium</span>
    </header>

    <div class="scene-box">
      <div class="scene-name">{{ floodStore.scene.name }}</div>
      <div class="scene-meta">
        <span>研究范围 ±{{ floodStore.scene.halfExtent }} m</span>
        <span>网格 {{ floodStore.scene.gridSize }}²</span>
        <span>格网 {{ Math.round(floodStore.scene.halfExtent * 2 / floodStore.scene.gridSize) }} m</span>
      </div>
    </div>

    <div class="group">
      <div class="group-title">降雨与水位</div>
      <label class="field">
        <span class="label-row">
          <span>重现期情景</span>
          <b>{{ RETURN_PERIODS.find((r) => r.key === floodStore.config.returnPeriod)?.rainfallMm ?? floodStore.config.rainfallMm }} mm</b>
        </span>
        <select
          class="select"
          :value="floodStore.config.returnPeriod"
          :disabled="busy"
          @change="onReturnPeriod"
        >
          <option v-for="rp in RETURN_PERIODS" :key="rp.key" :value="rp.key">
            {{ rp.label }} · {{ rp.rainfallMm }} mm
          </option>
        </select>
      </label>

      <label class="field">
        <span class="label-row">
          <span>设计降雨量</span>
          <b>{{ floodStore.config.rainfallMm }} mm</b>
        </span>
        <input
          type="range"
          min="5"
          max="120"
          step="1"
          :value="floodStore.config.rainfallMm"
          :disabled="busy"
          @input="onRainfall"
        />
      </label>

      <label class="toggle">
        <input type="checkbox" :checked="auto" @change="toggleAuto" />
        <span>由降雨量自动推演水位</span>
      </label>

      <label class="field" :class="{ disabled: auto }">
        <span class="label-row">
          <span>手动水位（高程基准）</span>
          <b>{{ Number(floodStore.config.manualWaterLevel).toFixed(0) }} m</b>
        </span>
        <input
          type="range"
          min="380"
          max="460"
          step="1"
          :value="floodStore.config.manualWaterLevel"
          :disabled="auto || busy"
          @input="onManualWaterLevel"
        />
      </label>
    </div>

    <div class="group">
      <div class="group-title">疏散通行阈值</div>
      <label class="field">
        <span class="label-row">
          <span>风险评估水深</span>
          <b>{{ Number(floodStore.config.riskDepth).toFixed(2) }} m</b>
        </span>
        <input
          type="range"
          min="0.1"
          max="1.5"
          step="0.05"
          :value="floodStore.config.riskDepth"
          @input="onRiskDepth"
        />
      </label>
      <label class="field">
        <span class="label-row">
          <span>通行阻断水深</span>
          <b>{{ Number(floodStore.config.blockDepth).toFixed(2) }} m</b>
        </span>
        <input
          type="range"
          min="0.3"
          max="2"
          step="0.05"
          :value="floodStore.config.blockDepth"
          @input="onBlockDepth"
        />
      </label>
    </div>

    <div class="group">
      <div class="group-title">图层开关</div>
      <div class="layer-grid">
        <label v-for="opt in layerOptions" :key="opt.key" class="layer-item">
          <input
            type="checkbox"
            :checked="floodStore.render[opt.key]"
            @change="onLayer(opt.key, $event)"
          />
          <span>{{ opt.label }}</span>
        </label>
      </div>
    </div>

    <button class="run-btn" :disabled="busy" @click="runAnalysis">
      <span class="run-dot" :class="{ pulsing: busy }"></span>
      {{ busy ? floodStore.runtime.status : '开始淹没推演' }}
    </button>

    <p v-if="floodStore.runtime.error" class="error-box">{{ floodStore.runtime.error }}</p>
    <p v-else class="hint">
      地形来自开源高程服务，实景为开源倾斜 3D Tiles；调参后自动快速重推演。
    </p>
  </section>
</template>

<style scoped>
.panel {
  display: flex;
  flex-direction: column;
  gap: 14px;
  height: 100%;
  padding: 16px;
  border-radius: 12px;
  border: 1px solid rgba(56, 189, 248, 0.22);
  background: linear-gradient(180deg, rgba(8, 18, 36, 0.94), rgba(4, 10, 22, 0.92));
  box-shadow: inset 0 0 30px rgba(14, 165, 233, 0.08);
  overflow-y: auto;
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.panel-head h3 {
  margin: 0;
  font-size: 15px;
  letter-spacing: 0.06em;
  color: #e0f2fe;
}

.tag {
  font-size: 10px;
  padding: 3px 8px;
  border-radius: 999px;
  border: 1px solid rgba(56, 189, 248, 0.35);
  color: #7dd3fc;
}

.scene-box {
  padding: 10px 12px;
  border-radius: 10px;
  border: 1px solid rgba(56, 189, 248, 0.16);
  background: rgba(2, 6, 23, 0.6);
}

.scene-name {
  font-size: 14px;
  font-weight: 600;
  color: #bae6fd;
}

.scene-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 12px;
  margin-top: 6px;
  font-size: 11px;
  color: rgba(148, 163, 184, 0.9);
}

.group {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.group-title {
  font-size: 12px;
  letter-spacing: 0.08em;
  color: #38bdf8;
  padding-bottom: 6px;
  border-bottom: 1px solid rgba(56, 189, 248, 0.18);
}

.field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  transition: opacity 0.2s;
}

.field.disabled {
  opacity: 0.45;
}

.label-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  font-size: 12px;
  color: rgba(203, 213, 225, 0.92);
}

.label-row b {
  font-size: 13px;
  color: #7dd3fc;
}

input[type='range'] {
  width: 100%;
  height: 4px;
  border-radius: 999px;
  appearance: none;
  background: linear-gradient(90deg, #0ea5e9, #22d3ee);
  outline: none;
  cursor: pointer;
}

input[type='range']::-webkit-slider-thumb {
  appearance: none;
  width: 14px;
  height: 14px;
  border-radius: 999px;
  background: #e0f2fe;
  border: 2px solid #0ea5e9;
  box-shadow: 0 0 8px rgba(56, 189, 248, 0.7);
}

input[type='range']:disabled {
  background: rgba(100, 116, 139, 0.5);
  cursor: not-allowed;
}

.select {
  width: 100%;
  padding: 7px 10px;
  border-radius: 8px;
  border: 1px solid rgba(56, 189, 248, 0.35);
  background: rgba(2, 6, 23, 0.72);
  color: #e0f2fe;
  font-size: 12px;
  outline: none;
  cursor: pointer;
}

.select:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.select option {
  background: #0b1729;
  color: #e0f2fe;
}

.toggle,
.layer-item {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: rgba(203, 213, 225, 0.92);
  cursor: pointer;
}

.toggle input,
.layer-item input {
  width: 14px;
  height: 14px;
  accent-color: #0ea5e9;
  cursor: pointer;
}

.layer-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px 10px;
}

.run-btn {
  margin-top: auto;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 12px 16px;
  border-radius: 10px;
  border: 1px solid rgba(56, 189, 248, 0.5);
  background: linear-gradient(90deg, rgba(14, 165, 233, 0.9), rgba(6, 182, 212, 0.85));
  color: #f0f9ff;
  font-size: 14px;
  font-weight: 600;
  letter-spacing: 0.06em;
  cursor: pointer;
  transition: transform 0.15s, box-shadow 0.15s;
}

.run-btn:hover:not(:disabled) {
  transform: translateY(-1px);
  box-shadow: 0 10px 26px rgba(14, 165, 233, 0.4);
}

.run-btn:disabled {
  opacity: 0.72;
  cursor: progress;
}

.run-dot {
  width: 9px;
  height: 9px;
  border-radius: 999px;
  background: #f0f9ff;
  box-shadow: 0 0 10px #f0f9ff;
}

.run-dot.pulsing {
  animation: pulse 1s ease-in-out infinite;
}

@keyframes pulse {
  0%,
  100% {
    opacity: 1;
    transform: scale(1);
  }
  50% {
    opacity: 0.4;
    transform: scale(0.7);
  }
}

.hint {
  margin: 0;
  font-size: 11px;
  line-height: 1.6;
  color: rgba(148, 163, 184, 0.85);
}

.error-box {
  margin: 0;
  padding: 8px 10px;
  border-radius: 8px;
  border: 1px solid rgba(248, 113, 113, 0.45);
  background: rgba(127, 29, 29, 0.25);
  color: #fca5a5;
  font-size: 12px;
}
</style>
