<script setup lang="ts">
import { computed } from 'vue'
import { formatClock } from '@/efence/time'

const props = defineProps<{
  startMs: number
  endMs: number
  nowMs: number
  isPlaying: boolean
  speed: number
}>()

const emit = defineEmits<{
  (e: 'togglePlay'): void
  (e: 'reset'): void
  (e: 'setNowMs', v: number): void
  (e: 'setSpeed', v: number): void
}>()

const progress = computed(() => {
  const span = Math.max(1, props.endMs - props.startMs)
  return (props.nowMs - props.startMs) / span
})
</script>

<template>
  <div class="h-[72px] border-t border-white/10 bg-[#0b1220] text-white">
    <div class="flex h-full items-center gap-3 px-4">
      <button class="btn w-[88px]" :disabled="endMs <= startMs" @click="emit('togglePlay')">
        {{ isPlaying ? '暂停' : '播放' }}
      </button>
      <button class="btn w-[88px]" :disabled="endMs <= startMs" @click="emit('reset')">重置</button>

      <div class="flex min-w-0 flex-1 flex-col gap-2">
        <div class="flex items-center justify-between text-[11px] text-white/65">
          <div>当前：{{ formatClock(nowMs) }}</div>
          <div>进度：{{ Math.round(progress * 100) }}%</div>
        </div>
        <input
          type="range"
          class="w-full accent-cyan-400"
          :min="startMs"
          :max="endMs"
          :step="50"
          :value="nowMs"
          :disabled="endMs <= startMs"
          @input="emit('setNowMs', Number(($event.target as HTMLInputElement).value))"
        />
      </div>

      <div class="flex items-center gap-2">
        <div class="text-[11px] text-white/60">倍速</div>
        <select class="select" :value="speed" @change="emit('setSpeed', Number(($event.target as HTMLSelectElement).value))">
          <option :value="0.5">0.5x</option>
          <option :value="1">1x</option>
          <option :value="2">2x</option>
          <option :value="4">4x</option>
          <option :value="5">5x</option>
        </select>
      </div>
    </div>
  </div>
</template>

<style scoped>
.btn {
  @apply rounded-lg border border-white/10 bg-white/5 px-3 py-2 text-xs text-white/85 transition hover:bg-white/10 disabled:cursor-not-allowed disabled:opacity-40;
}
.select {
  @apply rounded-lg border border-white/10 bg-black/20 px-2 py-1.5 text-xs text-white outline-none transition focus:border-cyan-400/70;
}
</style>
