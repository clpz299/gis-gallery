<script setup>
import { computed, onMounted } from 'vue'
import 'cesium/Build/Cesium/Widgets/widgets.css'
import TopBar from '../components/TopBar.vue'
import LeftPanel from '../components/LeftPanel.vue'
import Main3DView from '../components/Main3DView.vue'
import RightPanel from '../components/RightPanel.vue'
import BottomTimeline from '../components/BottomTimeline.vue'
import FloatingWidgets from '../components/FloatingWidgets.vue'
import {
  fenceStore,
  ensureEngine,
  refreshFence,
  refreshTrajectory,
  setCurrentTimeMs,
  setPlaybackSpeed,
  setPlaying
} from '../state/fenceStore'

const onlineCount = computed(() => fenceStore.data.people.length)
const unhandledCount = computed(() => fenceStore.alarms.filter((a) => !a.handled).length)

onMounted(async () => {
  ensureEngine()
  setPlaybackSpeed(5)
  setPlaying(true)
  await refreshFence()
  await refreshTrajectory()
  if (fenceStore.runtime.startTimeMs) setCurrentTimeMs(fenceStore.runtime.startTimeMs)
  setPlaybackSpeed(5)
  setPlaying(true)
})
</script>

<template>
  <div class="ef-layout">
    <div class="ef-atmosphere" aria-hidden="true"></div>

    <div class="ef-top">
      <TopBar :online-count="onlineCount" :unhandled-count="unhandledCount" />
    </div>

    <div class="ef-left">
      <LeftPanel />
    </div>

    <div class="ef-main">
      <Main3DView />
      <FloatingWidgets />
      <div class="ef-legend">
        <div class="ef-legend-title">围栏态势</div>
        <div class="ef-legend-item">
          <span class="ef-dot ef-dot-safe"></span>
          <span>绿色：安全巡检</span>
        </div>
        <div class="ef-legend-item">
          <span class="ef-dot ef-dot-warn"></span>
          <span>黄色：临近边界</span>
        </div>
        <div class="ef-legend-item">
          <span class="ef-dot ef-dot-alert"></span>
          <span>红色：违规告警</span>
        </div>
        <div class="ef-legend-tip">边界黄色流光随人员状态点位同步闪烁，蓝色护盾持续抬升与沿边界扫描。</div>
      </div>
    </div>

    <div class="ef-right">
      <RightPanel />
    </div>

    <div class="ef-bottom">
      <BottomTimeline />
    </div>
  </div>
</template>

<style scoped>
.ef-layout {
  position: relative;
  overflow: hidden;
  width: 100%;
  height: 100%;
  min-height: 0;
  display: grid;
  grid-template-columns: 340px minmax(0, 1fr) 380px;
  grid-template-rows: 56px minmax(0, 1fr) 84px;
  grid-template-areas:
    "top top top"
    "left main right"
    "bottom bottom bottom";
  gap: 10px;
  padding: 10px;
  box-sizing: border-box;
  background:
    radial-gradient(circle at 20% 0%, rgba(14, 165, 233, 0.16), transparent 30%),
    radial-gradient(circle at 100% 0%, rgba(59, 130, 246, 0.14), transparent 26%),
    linear-gradient(180deg, #020617, #081227 42%, #06111f 100%);
  color: #e2e8f0;
}

.ef-layout,
.ef-layout * {
  box-sizing: border-box;
}

.ef-atmosphere {
  position: absolute;
  inset: 0;
  pointer-events: none;
  background:
    linear-gradient(90deg, rgba(56, 189, 248, 0.03), transparent 30%, transparent 70%, rgba(56, 189, 248, 0.04)),
    repeating-linear-gradient(
      90deg,
      rgba(125, 211, 252, 0.035) 0,
      rgba(125, 211, 252, 0.035) 1px,
      transparent 1px,
      transparent 72px
    );
  opacity: 0.8;
}

.ef-top {
  grid-area: top;
  position: relative;
  z-index: 30;
  overflow: hidden;
  border: 1px solid rgba(148, 163, 184, 0.18);
  border-radius: 8px;
  border-bottom: 1px solid rgba(148, 163, 184, 0.2);
  background: rgba(2, 6, 23, 0.76);
  box-shadow: 0 14px 34px rgba(2, 6, 23, 0.26);
}

.ef-left {
  grid-area: left;
  position: relative;
  z-index: 20;
  min-height: 0;
  overflow: hidden;
  border: 1px solid rgba(148, 163, 184, 0.18);
  border-radius: 8px;
  background: rgba(15, 23, 42, 0.9);
  box-shadow: 0 18px 40px rgba(2, 6, 23, 0.3);
}

.ef-main {
  grid-area: main;
  position: relative;
  z-index: 10;
  min-height: 0;
  overflow: hidden;
  border: 1px solid rgba(148, 163, 184, 0.14);
  border-radius: 8px;
  background: rgba(2, 6, 23, 0.54);
}

.ef-right {
  grid-area: right;
  position: relative;
  z-index: 20;
  min-height: 0;
  overflow: hidden;
  border: 1px solid rgba(148, 163, 184, 0.18);
  border-radius: 8px;
  background: rgba(15, 23, 42, 0.9);
  box-shadow: 0 18px 40px rgba(2, 6, 23, 0.3);
}

.ef-bottom {
  grid-area: bottom;
  position: relative;
  z-index: 30;
  overflow: hidden;
  border: 1px solid rgba(148, 163, 184, 0.18);
  border-radius: 8px;
  border-top: 1px solid rgba(148, 163, 184, 0.2);
  background: rgba(2, 6, 23, 0.76);
  box-shadow: 0 -14px 34px rgba(2, 6, 23, 0.22);
}

.ef-legend {
  position: absolute;
  left: 14px;
  bottom: 14px;
  z-index: 15;
  width: min(280px, calc(100% - 28px));
  padding: 12px 14px;
  border: 1px solid rgba(125, 211, 252, 0.24);
  border-radius: 8px;
  background: linear-gradient(180deg, rgba(2, 6, 23, 0.7), rgba(8, 19, 38, 0.86));
  box-shadow: 0 0 0 1px rgba(14, 165, 233, 0.08), 0 18px 42px rgba(2, 6, 23, 0.38);
  backdrop-filter: blur(16px);
}

.ef-legend-title {
  margin-bottom: 10px;
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.08em;
  color: #bae6fd;
}

.ef-legend-item {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 12px;
  color: rgba(226, 232, 240, 0.86);
}

.ef-legend-item + .ef-legend-item {
  margin-top: 8px;
}

.ef-dot {
  width: 10px;
  height: 10px;
  border-radius: 999px;
  box-shadow: 0 0 12px currentColor;
}

.ef-dot-safe {
  color: #22c55e;
  background: #22c55e;
}

.ef-dot-warn {
  color: #facc15;
  background: #facc15;
}

.ef-dot-alert {
  color: #ef4444;
  background: #ef4444;
}

.ef-legend-tip {
  margin-top: 10px;
  font-size: 11px;
  line-height: 1.5;
  color: rgba(186, 230, 253, 0.72);
}

@media (max-width: 1200px) {
  .ef-layout {
    grid-template-columns: 300px minmax(0, 1fr) 320px;
  }
}
</style>
