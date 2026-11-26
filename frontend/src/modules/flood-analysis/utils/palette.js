// 淹没水深分级配色（不依赖 cesium，返回 0-255 的 RGB）
export const DEPTH_STOPS = [
  { depth: 0.05, rgb: [173, 220, 252], label: '0.05 - 0.15 m' },
  { depth: 0.15, rgb: [126, 196, 255], label: '0.15 - 0.3 m' },
  { depth: 0.3, rgb: [74, 158, 255], label: '0.3 - 0.5 m' },
  { depth: 0.5, rgb: [36, 120, 240], label: '0.5 - 1.0 m' },
  { depth: 1.0, rgb: [28, 78, 208], label: '1.0 - 2.0 m' },
  { depth: 2.0, rgb: [15, 44, 158], label: '2.0 - 4.0 m' },
  { depth: 4.0, rgb: [24, 18, 110], label: '> 4.0 m' }
]

function lerp(a, b, t) {
  return a + (b - a) * t
}

// 依据水深返回插值后的 RGB
export function depthRgb(depth) {
  const stops = DEPTH_STOPS
  if (!Number.isFinite(depth) || depth <= stops[0].depth) return stops[0].rgb
  const last = stops[stops.length - 1]
  if (depth >= last.depth) return last.rgb
  for (let i = 0; i < stops.length - 1; i += 1) {
    const lo = stops[i]
    const hi = stops[i + 1]
    if (depth >= lo.depth && depth <= hi.depth) {
      const t = hi.depth === lo.depth ? 0 : (depth - lo.depth) / (hi.depth - lo.depth)
      return [
        Math.round(lerp(lo.rgb[0], hi.rgb[0], t)),
        Math.round(lerp(lo.rgb[1], hi.rgb[1], t)),
        Math.round(lerp(lo.rgb[2], hi.rgb[2], t))
      ]
    }
  }
  return last.rgb
}

export function depthCssColor(depth, alpha = 1) {
  const [r, g, b] = depthRgb(depth)
  return `rgba(${r}, ${g}, ${b}, ${alpha})`
}

// 易涝点严重程度分级
export function severityOf(depth) {
  if (depth >= 1.0) return { level: 'high', label: '严重', color: '#ef4444' }
  if (depth >= 0.4) return { level: 'mid', label: '较重', color: '#f59e0b' }
  return { level: 'low', label: '一般', color: '#eab308' }
}
