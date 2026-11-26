<script setup lang="ts">
import type { AlarmEvent } from '@/efence/types'
import { formatDateTime } from '@/efence/time'

const props = defineProps<{
  alarms: AlarmEvent[]
  isElectron: boolean
}>()

const emit = defineEmits<{
  (e: 'clear'): void
  (e: 'export'): void
}>()
</script>

<template>
  <div class="h-full w-[360px] shrink-0 border-l border-white/10 bg-[#0b1220] text-white">
    <div class="flex h-full flex-col">
      <div class="flex items-center justify-between gap-3 border-b border-white/10 px-4 py-3">
        <div>
          <div class="text-sm font-semibold tracking-wide">告警中心</div>
          <div class="mt-1 text-xs text-white/60">实时列表（倒序）</div>
        </div>
        <div class="flex gap-2">
          <button class="btn" :disabled="!alarms.length" @click="emit('export')">导出</button>
          <button class="btn" :disabled="!alarms.length" @click="emit('clear')">清空</button>
        </div>
      </div>

      <div class="flex-1 overflow-auto p-3">
        <div v-if="!alarms.length" class="rounded-xl border border-white/10 bg-white/5 p-4 text-center text-xs text-white/55">
          暂无告警
        </div>

        <div v-else class="space-y-2">
          <div
            v-for="a in alarms"
            :key="a.id"
            class="rounded-xl border border-white/10 bg-white/5 p-3 transition hover:bg-white/10"
          >
            <div class="flex items-start justify-between gap-3">
              <div class="min-w-0">
                <div class="truncate text-xs font-semibold">
                  {{ a.personName }}
                  <span class="ml-2 rounded-md bg-red-500/15 px-1.5 py-0.5 text-[11px] text-red-200">{{ a.type }}</span>
                  <span v-if="a.motion" class="ml-1 rounded-md bg-amber-500/15 px-1.5 py-0.5 text-[11px] text-amber-200">{{ a.motion }}</span>
                </div>
                <div class="mt-1 text-[11px] text-white/70">{{ a.reason }}</div>
              </div>
              <div class="shrink-0 text-[11px] text-white/50">{{ formatDateTime(a.nowMs) }}</div>
            </div>

            <div class="mt-2 grid grid-cols-2 gap-2 text-[11px] text-white/60">
              <div>lon: {{ a.lon.toFixed(6) }}</div>
              <div>lat: {{ a.lat.toFixed(6) }}</div>
              <div v-if="typeof a.distanceMeters === 'number'">dist: {{ a.distanceMeters.toFixed(1) }}m</div>
              <div v-else class="text-white/40">dist: -</div>
              <div class="col-span-2 text-white/45">id: {{ a.personId }}</div>
            </div>
          </div>
        </div>
      </div>

      <div class="border-t border-white/10 px-4 py-3 text-[11px] text-white/50">
        <div>导出：{{ isElectron ? '保存到本地文件' : '下载 JSON 文件' }}</div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.btn {
  @apply rounded-lg border border-white/10 bg-white/5 px-3 py-2 text-xs text-white/85 transition hover:bg-white/10 disabled:cursor-not-allowed disabled:opacity-40;
}
</style>

