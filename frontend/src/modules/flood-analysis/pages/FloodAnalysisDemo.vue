<script setup>
import { computed, ref } from 'vue'
import 'cesium/Build/Cesium/Widgets/widgets.css'
import FloodViewer from '../components/FloodViewer.vue'
import ControlPanel from '../components/ControlPanel.vue'
import InfoPanel from '../components/InfoPanel.vue'
import {
  floodStore,
  runAnalysis,
  setTimelineActive,
  setTimelineProgress,
  setTimelineSpeed,
  toggleTimelinePlay
} from '../state/floodStore.js'

const viewerReady = ref(false)

const statusText = computed(() => {
  if (floodStore.runtime.loading) return floodStore.runtime.status
  if (floodStore.runtime.error) return floodStore.runtime.error
  return floodStore.runtime.status
})

const timeline = computed(() => floodStore.timeline)
const waterLevelText = computed(() => {
  const wl = floodStore.data.waterLevel
  return Number.isFinite(wl) ? `${wl.toFixed(1)} m` : '--'
})
const speedOptions = [0.5, 1, 2, 3]

function onTimelineToggle(e) {
  setTimelineActive(e.target.checked)
}
function onTimelineSeek(e) {
  setTimelineProgress(e.target.value)
}
function onTimelineSpeed(e) {
  setTimelineSpeed(Number(e.target.value))
}

async function onViewerReady() {
  viewerReady.value = true
  await runAnalysis()
}
</script>

<template>
  <div class="fa-layout">
    <div class="fa-atmosphere" aria-hidden="true"></div>

    <div class="fa-top">
      <div class="brand">
        <span class="brand-dot"></span>
        <div class="brand-text">
          <h1>城市内涝淹没分析与应急疏散推演</h1>
          <p>开源倾斜实景 + 开源地形｜Cesium 三维淹没推演</p>
        </div>
      </div>
      <div class="top-meta">
        <span class="chip">实景 3D Tiles</span>
        <span class="chip">World Elevation Terrain</span>
        <span class="chip" :class="{ live: viewerReady }">
          {{ viewerReady ? '视角已就绪' : '初始化中' }}
        </span>
      </div>
    </div>

    <div class="fa-left">
      <ControlPanel />
    </div>

    <div class="fa-main">
      <FloodViewer @ready="onViewerReady" />
      <div class="fa-legend">
        <div class="legend-title">图例</div>
        <div class="legend-row"><span class="sw depth-low"></span>一般积水 ≤0.4 m</div>
        <div class="legend-row"><span class="sw depth-mid"></span>较重积水 0.4-1.0 m</div>
        <div class="legend-row"><span class="sw depth-high"></span>严重积水 >1.0 m</div>
        <div class="legend-row"><span class="sw road-block"></span>阻断路段 / 不可达路径</div>
        <div class="legend-row"><span class="sw route-ok"></span>可行疏散路径</div>
        <div class="legend-row"><span class="sw shelter"></span>应急避难场所</div>
      </div>
    </div>

    <div class="fa-right">
      <InfoPanel />
    </div>

    <div class="fa-bottom">
      <div class="status">
        <span class="status-dot" :class="{ busy: floodStore.runtime.loading }"></span>
        <span>{{ statusText }}</span>
      </div>

      <div class="timeline" :class="{ active: timeline.active }">
        <label class="tl-toggle">
          <input type="checkbox" :checked="timeline.active" @change="onTimelineToggle" />
          <span>水位演进</span>
        </label>
        <button
          class="tl-play"
          :disabled="!timeline.active"
          :title="timeline.playing ? '暂停' : '播放'"
          @click="toggleTimelinePlay"
        >
          {{ timeline.playing ? '❚❚' : '▶' }}
        </button>
        <input
          class="tl-range"
          type="range"
          min="0"
          max="1"
          step="0.01"
          :value="timeline.progress"
          :disabled="!timeline.active"
          @input="onTimelineSeek"
        />
        <span class="tl-level">{{ waterLevelText }}</span>
        <select
          class="tl-speed"
          :value="timeline.speed"
          :disabled="!timeline.active"
          @change="onTimelineSpeed"
        >
          <option v-for="s in speedOptions" :key="s" :value="s">{{ s }}×</option>
        </select>
      </div>

      <div class="bottom-meta">
        <span>地形来源：{{ floodStore.runtime.terrainSource === 'synthetic' ? '解析式兜底' : '开源地形服务' }}</span>
        <span>推演网格：{{ floodStore.scene.gridSize }}×{{ floodStore.scene.gridSize }}</span>
        <span>路网来源：示意路网（演示数据）</span>
      </div>
    </div>
  </div>
</template>

<style scoped>
.fa-layout {
  position: relative;
  overflow: hidden;
  width: 100%;
  height: 100%;
  min-height: 0;
  display: grid;
  grid-template-columns: 340px minmax(0, 1fr) 380px;
  grid-template-rows: 60px minmax(0, 1fr) 60px;
  grid-template-areas:
    'top top top'
    'left main right'
    'bottom bottom bottom';
  gap: 10px;
  padding: 10px;
  box-sizing: border-box;
  background:
    radial-gradient(circle at 18% 0%, rgba(14, 165, 233, 0.16), transparent 30%),
    radial-gradient(circle at 100% 0%, rgba(59, 130, 246, 0.14), transparent 26%),
    linear-gradient(180deg, #020617, #081227 42%, #06111f 100%);
  color: #e2e8f0;
}

.fa-layout,
.fa-layout * {
  box-sizing: border-box;
}

.fa-atmosphere {
  position: absolute;
  inset: 0;
  pointer-events: none;
  background: repeating-linear-gradient(
    90deg,
    rgba(125, 211, 252, 0.035) 0,
    rgba(125, 211, 252, 0.035) 1px,
    transparent 1px,
    transparent 72px
  );
  opacity: 0.8;
}

.fa-top {
  grid-area: top;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 16px;
  border-radius: 12px;
  border: 1px solid rgba(56, 189, 248, 0.22);
  background: rgba(4, 10, 22, 0.82);
  box-shadow: inset 0 0 30px rgba(14, 165, 233, 0.08);
}

.brand {
  display: flex;
  align-items: center;
  gap: 12px;
}

.brand-dot {
  width: 10px;
  height: 10px;
  border-radius: 999px;
  background: #22d3ee;
  box-shadow: 0 0 14px #22d3ee;
}

.brand-text h1 {
  margin: 0;
  font-size: 16px;
  letter-spacing: 0.06em;
  color: #e0f2fe;
}

.brand-text p {
  margin: 2px 0 0;
  font-size: 11px;
  color: rgba(148, 163, 184, 0.9);
}

.top-meta {
  display: flex;
  gap: 8px;
}

.chip {
  font-size: 11px;
  padding: 4px 10px;
  border-radius: 999px;
  border: 1px solid rgba(56, 189, 248, 0.28);
  color: rgba(186, 230, 253, 0.9);
  background: rgba(2, 6, 23, 0.5);
}

.chip.live {
  border-color: rgba(52, 211, 153, 0.5);
  color: #a7f3d0;
}

.fa-left {
  grid-area: left;
  min-height: 0;
}

.fa-main {
  grid-area: main;
  position: relative;
  min-height: 0;
  border-radius: 12px;
  overflow: hidden;
  border: 1px solid rgba(56, 189, 248, 0.22);
  background: #020617;
}

.fa-right {
  grid-area: right;
  min-height: 0;
}

.fa-legend {
  position: absolute;
  left: 14px;
  bottom: 14px;
  z-index: 20;
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px 14px;
  border-radius: 10px;
  border: 1px solid rgba(56, 189, 248, 0.24);
  background: rgba(2, 6, 23, 0.72);
  backdrop-filter: blur(10px);
  font-size: 11px;
  color: rgba(203, 213, 225, 0.92);
}

.legend-title {
  font-size: 12px;
  font-weight: 600;
  color: #7dd3fc;
  margin-bottom: 2px;
}

.legend-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

.sw {
  width: 14px;
  height: 10px;
  border-radius: 2px;
}

.depth-low {
  background: #fbbf24;
}

.depth-mid {
  background: #f59e0b;
}

.depth-high {
  background: #ef4444;
}

.road-block {
  background: #ef4444;
  height: 3px;
  border-radius: 999px;
}

.route-ok {
  background: #a3e635;
  height: 3px;
  border-radius: 999px;
}

.shelter {
  background: #22c55e;
  border-radius: 999px;
  height: 10px;
  width: 10px;
}

.fa-bottom {
  grid-area: bottom;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 16px;
  border-radius: 12px;
  border: 1px solid rgba(56, 189, 248, 0.22);
  background: rgba(4, 10, 22, 0.82);
  box-shadow: inset 0 0 30px rgba(14, 165, 233, 0.08);
}

.status {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 13px;
  color: #bae6fd;
  white-space: nowrap;
}

.timeline {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: 1;
  max-width: 560px;
  margin: 0 18px;
  padding: 5px 12px;
  border-radius: 999px;
  border: 1px solid rgba(56, 189, 248, 0.18);
  background: rgba(2, 6, 23, 0.55);
  opacity: 0.72;
  transition: opacity 0.2s, border-color 0.2s;
}

.timeline.active {
  opacity: 1;
  border-color: rgba(56, 189, 248, 0.45);
}

.tl-toggle {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 11px;
  color: rgba(203, 213, 225, 0.92);
  white-space: nowrap;
  cursor: pointer;
}

.tl-toggle input {
  width: 13px;
  height: 13px;
  accent-color: #0ea5e9;
  cursor: pointer;
}

.tl-play {
  width: 26px;
  height: 26px;
  flex: none;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 999px;
  border: 1px solid rgba(56, 189, 248, 0.5);
  background: rgba(14, 165, 233, 0.28);
  color: #e0f2fe;
  font-size: 10px;
  line-height: 1;
  cursor: pointer;
  transition: background 0.15s;
}

.tl-play:hover:not(:disabled) {
  background: rgba(14, 165, 233, 0.55);
}

.tl-play:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.tl-range {
  flex: 1;
  min-width: 80px;
  height: 4px;
  border-radius: 999px;
  appearance: none;
  background: linear-gradient(90deg, #0ea5e9, #22d3ee);
  outline: none;
  cursor: pointer;
}

.tl-range::-webkit-slider-thumb {
  appearance: none;
  width: 13px;
  height: 13px;
  border-radius: 999px;
  background: #e0f2fe;
  border: 2px solid #0ea5e9;
  box-shadow: 0 0 8px rgba(56, 189, 248, 0.7);
}

.tl-range:disabled {
  background: rgba(100, 116, 139, 0.5);
  cursor: not-allowed;
}

.tl-level {
  min-width: 56px;
  text-align: right;
  font-size: 12px;
  font-weight: 600;
  color: #7dd3fc;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.tl-speed {
  padding: 3px 6px;
  border-radius: 6px;
  border: 1px solid rgba(56, 189, 248, 0.35);
  background: rgba(2, 6, 23, 0.72);
  color: #e0f2fe;
  font-size: 11px;
  outline: none;
  cursor: pointer;
}

.tl-speed:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.tl-speed option {
  background: #0b1729;
  color: #e0f2fe;
}

.status-dot {
  width: 9px;
  height: 9px;
  border-radius: 999px;
  background: #34d399;
  box-shadow: 0 0 10px #34d399;
}

.status-dot.busy {
  background: #38bdf8;
  box-shadow: 0 0 10px #38bdf8;
  animation: pulse 1s ease-in-out infinite;
}

@keyframes pulse {
  0%,
  100% {
    opacity: 1;
  }
  50% {
    opacity: 0.3;
  }
}

.bottom-meta {
  display: flex;
  gap: 18px;
  font-size: 11px;
  color: rgba(148, 163, 184, 0.9);
}
</style>
