<script setup lang="ts">
import { computed } from 'vue'
import type { FenceConfig } from '@/efence/types'

const props = defineProps<{
  config: FenceConfig
  isElectron: boolean
  hasFence: boolean
  tracksReady: boolean
  isPlaying: boolean
}>()

const emit = defineEmits<{
  (e: 'update:config', v: FenceConfig): void
  (e: 'drawPolygon'): void
  (e: 'stopDraw'): void
  (e: 'clearFence'): void
  (e: 'importFence'): void
  (e: 'exportFence'): void
  (e: 'saveFence'): void
  (e: 'loadSample'): void
  (e: 'resetView'): void
}>()

const configProxy = computed({
  get: () => props.config,
  set: (v) => emit('update:config', v)
})

function patchConfig(p: Partial<FenceConfig>) {
  emit('update:config', { ...props.config, ...p })
}
</script>

<template>
  <div class="h-full w-[340px] shrink-0 border-r border-white/10 bg-[#0b1220] text-white">
    <div class="flex h-full flex-col">
      <div class="border-b border-white/10 px-4 py-3">
        <div class="text-sm font-semibold tracking-wide">电子围栏</div>
      </div>

      <div class="flex-1 space-y-4 overflow-auto px-4 py-4">
        <section class="rounded-xl border border-white/10 bg-white/5 p-3">
          <div class="text-xs font-semibold text-white/80">围栏编辑</div>
          <div class="mt-3 grid grid-cols-2 gap-2">
            <button class="btn" @click="emit('drawPolygon')">绘制围栏</button>
            <button class="btn" @click="emit('stopDraw')">退出绘制</button>
            <button class="btn" :disabled="!hasFence" @click="emit('clearFence')">清空围栏</button>
            <button class="btn" @click="emit('resetView')">重置视角</button>
          </div>
          <div class="mt-3 grid grid-cols-2 gap-2">
            <button class="btn" @click="emit('importFence')">导入围栏</button>
            <button class="btn" :disabled="!hasFence" @click="emit('exportFence')">导出围栏</button>
            <button class="btn" :disabled="!hasFence || !isElectron" @click="emit('saveFence')">保存到本地</button>
            <button class="btn" @click="emit('loadSample')">加载示例</button>
          </div>
          <div class="mt-2 text-[11px] text-white/55">
            <div>Web 端：导入/导出为下载文件；Electron：可选择路径保存到本地。</div>
          </div>
        </section>

        <section class="rounded-xl border border-white/10 bg-white/5 p-3">
          <div class="text-xs font-semibold text-white/80">规则配置</div>

          <div class="mt-3 space-y-3">
            <label class="flex items-center justify-between gap-3 text-xs">
              <span class="text-white/70">告警开关</span>
              <input
                type="checkbox"
                class="h-4 w-4 accent-cyan-400"
                :checked="configProxy.alarmEnabled"
                @change="patchConfig({ alarmEnabled: ($event.target as HTMLInputElement).checked })"
              />
            </label>

            <div class="grid grid-cols-2 gap-2">
              <div class="space-y-1">
                <div class="text-[11px] text-white/60">准入开始</div>
                <input
                  type="time"
                  class="input"
                  :value="configProxy.accessTime.start"
                  @input="patchConfig({ accessTime: { ...configProxy.accessTime, start: ($event.target as HTMLInputElement).value } })"
                />
              </div>
              <div class="space-y-1">
                <div class="text-[11px] text-white/60">准入结束</div>
                <input
                  type="time"
                  class="input"
                  :value="configProxy.accessTime.end"
                  @input="patchConfig({ accessTime: { ...configProxy.accessTime, end: ($event.target as HTMLInputElement).value } })"
                />
              </div>
            </div>

            <div class="grid grid-cols-2 gap-2">
              <div class="space-y-1">
                <div class="text-[11px] text-white/60">buffer（m）</div>
                <input
                  type="number"
                  class="input"
                  :value="configProxy.bufferMeters"
                  min="0"
                  step="1"
                  @input="patchConfig({ bufferMeters: Number(($event.target as HTMLInputElement).value) })"
                />
              </div>
              <div class="space-y-1">
                <div class="text-[11px] text-white/60">offset（m）</div>
                <input
                  type="number"
                  class="input"
                  :value="configProxy.offsetMeters"
                  min="0"
                  step="1"
                  @input="patchConfig({ offsetMeters: Number(($event.target as HTMLInputElement).value) })"
                />
              </div>
            </div>

            <div class="grid grid-cols-2 gap-2">
              <div class="space-y-1">
                <div class="text-[11px] text-white/60">去重窗口（ms）</div>
                <input
                  type="number"
                  class="input"
                  :value="configProxy.dedupeWindowMs"
                  min="0"
                  step="50"
                  @input="patchConfig({ dedupeWindowMs: Number(($event.target as HTMLInputElement).value) })"
                />
              </div>
              <div class="space-y-1">
                <div class="text-[11px] text-white/60">高亮段长（m）</div>
                <input
                  type="number"
                  class="input"
                  :value="configProxy.highlightSegmentMeters"
                  min="10"
                  step="10"
                  @input="patchConfig({ highlightSegmentMeters: Number(($event.target as HTMLInputElement).value) })"
                />
              </div>
            </div>
          </div>
        </section>

        <section class="rounded-xl border border-white/10 bg-white/5 p-3">
          <div class="text-xs font-semibold text-white/80">运行状态</div>
          <div class="mt-2 space-y-1 text-[11px] text-white/65">
            <div>围栏：{{ hasFence ? '已加载' : '未加载' }}</div>
            <div>轨迹：{{ tracksReady ? '已加载' : '未加载' }}</div>
            <div>播放：{{ isPlaying ? '播放中' : '暂停' }}</div>
          </div>
        </section>
      </div>

      <div class="border-t border-white/10 px-4 py-3 text-[11px] text-white/50">
        <div>规则引擎：状态机（上一帧 vs 当前帧）+ 去重窗口</div>
        <div>空间计算：Turf booleanPointInPolygon / pointToLineDistance / buffer</div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.btn {
  @apply rounded-lg border border-white/10 bg-white/5 px-3 py-2 text-xs text-white/85 transition hover:bg-white/10 disabled:cursor-not-allowed disabled:opacity-40;
}
.input {
  @apply w-full rounded-lg border border-white/10 bg-black/20 px-2 py-1.5 text-xs text-white outline-none ring-0 transition focus:border-cyan-400/70;
}
</style>

