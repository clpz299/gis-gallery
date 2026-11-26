<script setup>
import { computed } from 'vue'
import {
  floodStore,
  selectPoint,
  selectedPoint,
  selectedRoute,
  setAlternativeMode
} from '../state/floodStore.js'
import { DEPTH_STOPS, severityOf } from '../utils/palette.js'

const stats = computed(() => floodStore.data.flood?.stats || null)
const points = computed(() => floodStore.data.flood?.points || [])
const route = computed(() => selectedRoute())
const point = computed(() => selectedPoint())
const alternatives = computed(() => floodStore.data.routeAlternatives || [])
const comparison = computed(() => floodStore.data.comparison || [])
const picked = computed(() => floodStore.picked)
const currentReturnPeriod = computed(() => floodStore.config.returnPeriod)

const depthLegend = computed(() =>
  DEPTH_STOPS.map((stop, i) => {
    const next = DEPTH_STOPS[i + 1]
    return {
      label: next ? `${stop.depth} - ${next.depth} m` : `> ${stop.depth} m`,
      color: `rgb(${stop.rgb[0]}, ${stop.rgb[1]}, ${stop.rgb[2]})`
    }
  })
)

function sev(depth) {
  return severityOf(depth)
}
</script>

<template>
  <section class="panel">
    <header class="panel-head">
      <h3>淹没态势与疏散</h3>
      <span class="tag">实时推演</span>
    </header>

    <div v-if="stats" class="metrics">
      <div class="metric">
        <span class="m-label">易涝点</span>
        <span class="m-value">{{ stats.pondCount }}</span>
        <span class="m-unit">处</span>
      </div>
      <div class="metric">
        <span class="m-label">淹没面积</span>
        <span class="m-value">{{ stats.inundationAreaHa }}</span>
        <span class="m-unit">Ha</span>
      </div>
      <div class="metric">
        <span class="m-label">最大水深</span>
        <span class="m-value">{{ stats.maxDepth }}</span>
        <span class="m-unit">m</span>
      </div>
      <div class="metric">
        <span class="m-label">平均水深</span>
        <span class="m-value">{{ stats.meanDepth }}</span>
        <span class="m-unit">m</span>
      </div>
      <div class="metric wide">
        <span class="m-label">推演水位（高程基准）</span>
        <span class="m-value">{{ stats.waterLevel }}</span>
        <span class="m-unit">m</span>
      </div>
    </div>
    <div v-else class="empty">尚未推演，请点击左侧「开始淹没推演」。</div>

    <div v-if="points.length" class="block">
      <div class="group-title">易涝点列表（按水深排序）</div>
      <ul class="point-list">
        <li
          v-for="p in points"
          :key="p.id"
          class="point-item"
          :class="{ active: p.id === floodStore.selectedPointId }"
          @click="selectPoint(p.id)"
        >
          <span class="dot" :style="{ background: sev(p.maxDepth).color }"></span>
          <span class="p-name">{{ p.name }}</span>
          <span class="p-depth" :style="{ color: sev(p.maxDepth).color }">{{ p.maxDepth }} m</span>
          <span class="p-area">{{ p.areaHa }} Ha</span>
        </li>
      </ul>
    </div>

    <div v-if="point" class="block">
      <div class="group-title">选中易涝点 · {{ point.name }}</div>
      <div class="kv-grid">
        <div class="kv"><span>最大水深</span><b>{{ point.maxDepth }} m</b></div>
        <div class="kv"><span>平均水深</span><b>{{ point.meanDepth }} m</b></div>
        <div class="kv"><span>积水面积</span><b>{{ point.areaHa }} Ha</b></div>
        <div class="kv"><span>严重程度</span><b :style="{ color: sev(point.maxDepth).color }">{{ sev(point.maxDepth).label }}</b></div>
      </div>
    </div>

    <div v-if="point" class="block">
      <div class="group-title">疏散路径规划</div>
      <div v-if="route && route.reachable" class="route-card reachable">
        <div class="route-row">
          <span>疏散距离</span>
          <b>{{ (route.distanceMeters / 1000).toFixed(2) }} km</b>
        </div>
        <div class="route-row">
          <span>沿途最大水深</span>
          <b>{{ route.maxDepth }} m</b>
        </div>
        <div class="route-row">
          <span>目标避难场所</span>
          <b>{{ route.shelter?.name || '--' }}</b>
        </div>
        <div class="route-status">可通行 · 已避开阻断水深路段</div>
      </div>
      <div v-else class="route-card blocked">
        <div class="route-row">
          <span>沿途最大水深</span>
          <b>{{ route ? route.maxDepth : point.maxDepth }} m</b>
        </div>
        <div class="route-status">当前阈值下最短路网被阻断，需提高阻断水深或启用备用通道</div>
      </div>

      <div v-if="alternatives.length" class="alt-grid">
        <button
          v-for="alt in alternatives"
          :key="alt.mode"
          class="alt-item"
          :class="{ active: alt.mode === floodStore.selectedAlternativeMode, reached: alt.reachable }"
          @click="setAlternativeMode(alt.mode)"
        >
          <span class="alt-name">{{ alt.label }}</span>
          <span class="alt-dist" v-if="alt.reachable">{{ (alt.distanceMeters / 1000).toFixed(2) }} km</span>
          <span class="alt-dist blocked" v-else>不可达</span>
          <span class="alt-meta">最大水深 {{ alt.reachable ? alt.maxDepth : '--' }} m</span>
        </button>
      </div>
      <p v-if="alternatives.length" class="alt-hint">
        点击方案可在三维场景中对比路径（{{ alternatives.find((a) => a.mode === floodStore.selectedAlternativeMode)?.hint || '最短距离 / 最安全 / 最快通行' }}）。
      </p>
    </div>

    <div v-if="comparison.length" class="block">
      <div class="group-title">重现期情景对比</div>
      <table class="cmp-table">
        <thead>
          <tr>
            <th>情景</th>
            <th>降雨</th>
            <th>水位</th>
            <th>淹没面积</th>
            <th>最大水深</th>
          </tr>
        </thead>
        <tbody>
          <tr
            v-for="row in comparison"
            :key="row.key"
            :class="{ active: row.key === currentReturnPeriod }"
          >
            <td class="cmp-scene">{{ row.label }}</td>
            <td>{{ row.rainfallMm }} mm</td>
            <td>{{ row.waterLevel }} m</td>
            <td>{{ row.areaHa }} Ha</td>
            <td>{{ row.maxDepth }} m</td>
          </tr>
        </tbody>
      </table>
      <p class="cmp-hint">切换左侧「重现期情景」可加载对应工况并对比淹没指标。</p>
    </div>

    <div v-if="picked" class="block">
      <div class="group-title">三维点选拾取</div>
      <div class="pick-card">
        <div class="kv-grid">
          <div class="kv"><span>经度</span><b>{{ picked.lon.toFixed(5) }}</b></div>
          <div class="kv"><span>纬度</span><b>{{ picked.lat.toFixed(5) }}</b></div>
          <div class="kv">
            <span>地形高程</span><b>{{ picked.terrain != null ? `${picked.terrain.toFixed(2)} m` : '--' }}</b>
          </div>
          <div class="kv">
            <span>积水深度</span>
            <b :style="{ color: sev(picked.depth).color }">{{ picked.depth != null ? `${picked.depth.toFixed(2)} m` : '--' }}</b>
          </div>
        </div>
        <div class="route-status">
          {{ picked.depth > 0.05 ? `该点处于淹没区（${sev(picked.depth).label}）` : '该点当前无积水' }}
        </div>
      </div>
    </div>

    <div class="block legend-block">
      <div class="group-title">水深图例</div>
      <div class="legend-bar">
        <span
          v-for="item in depthLegend"
          :key="item.label"
          class="legend-cell"
          :style="{ background: item.color }"
        ></span>
      </div>
      <div class="legend-labels">
        <span v-for="item in depthLegend" :key="item.label">{{ item.label }}</span>
      </div>
    </div>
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

.metrics {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.metric {
  display: flex;
  align-items: baseline;
  gap: 6px;
  padding: 8px 10px;
  border-radius: 8px;
  border: 1px solid rgba(56, 189, 248, 0.16);
  background: rgba(2, 6, 23, 0.55);
}

.metric.wide {
  grid-column: 1 / -1;
}

.m-label {
  font-size: 11px;
  color: rgba(148, 163, 184, 0.9);
  margin-right: auto;
}

.m-value {
  font-size: 18px;
  font-weight: 700;
  color: #7dd3fc;
  font-variant-numeric: tabular-nums;
}

.m-unit {
  font-size: 11px;
  color: rgba(148, 163, 184, 0.8);
}

.empty {
  padding: 16px;
  border-radius: 8px;
  border: 1px dashed rgba(56, 189, 248, 0.25);
  color: rgba(148, 163, 184, 0.85);
  font-size: 12px;
  text-align: center;
}

.block {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.group-title {
  font-size: 12px;
  letter-spacing: 0.06em;
  color: #38bdf8;
  padding-bottom: 6px;
  border-bottom: 1px solid rgba(56, 189, 248, 0.18);
}

.point-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
  max-height: 220px;
  overflow-y: auto;
}

.point-item {
  display: grid;
  grid-template-columns: 12px minmax(0, 1fr) auto auto;
  align-items: center;
  gap: 8px;
  padding: 7px 9px;
  border-radius: 7px;
  border: 1px solid transparent;
  background: rgba(2, 6, 23, 0.45);
  font-size: 12px;
  color: rgba(203, 213, 225, 0.92);
  cursor: pointer;
  transition: all 0.15s;
}

.point-item:hover {
  border-color: rgba(56, 189, 248, 0.35);
  background: rgba(8, 47, 73, 0.5);
}

.point-item.active {
  border-color: #22d3ee;
  background: rgba(8, 47, 73, 0.72);
  box-shadow: 0 0 12px rgba(34, 211, 238, 0.24);
}

.dot {
  width: 8px;
  height: 8px;
  border-radius: 999px;
}

.p-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.p-depth {
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.p-area {
  font-size: 11px;
  color: rgba(148, 163, 184, 0.85);
  font-variant-numeric: tabular-nums;
}

.kv-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.kv {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: 8px 10px;
  border-radius: 8px;
  background: rgba(2, 6, 23, 0.5);
  border: 1px solid rgba(56, 189, 248, 0.12);
}

.kv span {
  font-size: 11px;
  color: rgba(148, 163, 184, 0.85);
}

.kv b {
  font-size: 15px;
  color: #e0f2fe;
  font-variant-numeric: tabular-nums;
}

.route-card {
  display: flex;
  flex-direction: column;
  gap: 7px;
  padding: 11px 12px;
  border-radius: 9px;
  border: 1px solid rgba(56, 189, 248, 0.2);
  background: rgba(2, 6, 23, 0.5);
}

.route-card.reachable {
  border-color: rgba(163, 230, 53, 0.4);
}

.route-card.blocked {
  border-color: rgba(248, 113, 113, 0.4);
}

.route-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  font-size: 12px;
  color: rgba(203, 213, 225, 0.92);
}

.route-row b {
  font-size: 14px;
  color: #a3e635;
  font-variant-numeric: tabular-nums;
}

.route-card.blocked .route-row b {
  color: #fca5a5;
}

.route-status {
  font-size: 11px;
  line-height: 1.5;
  color: rgba(148, 163, 184, 0.88);
}

.alt-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 7px;
}

.alt-item {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: 8px;
  border-radius: 8px;
  border: 1px solid rgba(56, 189, 248, 0.22);
  background: rgba(2, 6, 23, 0.5);
  color: rgba(203, 213, 225, 0.92);
  text-align: left;
  cursor: pointer;
  transition: all 0.15s;
}

.alt-item:hover {
  border-color: rgba(56, 189, 248, 0.5);
  background: rgba(8, 47, 73, 0.5);
}

.alt-item.active {
  border-color: #f472b6;
  background: rgba(80, 7, 36, 0.45);
  box-shadow: 0 0 12px rgba(244, 114, 182, 0.3);
}

.alt-name {
  font-size: 11px;
  color: #bae6fd;
  white-space: nowrap;
}

.alt-dist {
  font-size: 14px;
  font-weight: 700;
  color: #a3e635;
  font-variant-numeric: tabular-nums;
}

.alt-dist.blocked {
  color: #fca5a5;
}

.alt-meta {
  font-size: 10px;
  color: rgba(148, 163, 184, 0.85);
  font-variant-numeric: tabular-nums;
}

.alt-hint {
  margin: 0;
  font-size: 11px;
  line-height: 1.5;
  color: rgba(148, 163, 184, 0.85);
}

.cmp-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}

.cmp-table th {
  padding: 5px 4px;
  text-align: right;
  font-weight: 500;
  color: rgba(148, 163, 184, 0.9);
  border-bottom: 1px solid rgba(56, 189, 248, 0.22);
  white-space: nowrap;
}

.cmp-table th:first-child,
.cmp-table td:first-child {
  text-align: left;
}

.cmp-table td {
  padding: 5px 4px;
  text-align: right;
  color: rgba(203, 213, 225, 0.92);
  border-bottom: 1px solid rgba(56, 189, 248, 0.08);
  white-space: nowrap;
}

.cmp-table tr.active td {
  color: #7dd3fc;
  background: rgba(8, 47, 73, 0.5);
}

.cmp-table tr.active .cmp-scene {
  font-weight: 700;
}

.cmp-hint {
  margin: 0;
  font-size: 10px;
  line-height: 1.5;
  color: rgba(148, 163, 184, 0.75);
}

.pick-card {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 11px 12px;
  border-radius: 9px;
  border: 1px solid rgba(244, 114, 182, 0.35);
  background: rgba(2, 6, 23, 0.5);
}

.legend-block {
  margin-top: auto;
}

.legend-bar {
  display: flex;
  height: 12px;
  border-radius: 4px;
  overflow: hidden;
  border: 1px solid rgba(56, 189, 248, 0.2);
}

.legend-cell {
  flex: 1;
}

.legend-labels {
  display: flex;
  justify-content: space-between;
  font-size: 9px;
  color: rgba(148, 163, 184, 0.75);
}

.legend-labels span {
  flex: 1;
  text-align: center;
}
</style>
