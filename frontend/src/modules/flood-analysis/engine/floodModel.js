// 地形采样与淹没推演引擎
// 1) 从开源地形服务采样规则网格高程（DEM）
// 2) 由降雨量估算积水水位
// 3) 以“地形低于水位 + 洼地连通”为约束推演淹没范围与深度
import { Cartographic, Math as CesiumMath, sampleTerrainMostDetailed } from 'cesium'
import { bilinear, cellCenterLonLat } from '../utils/geo.js'

// —— 地形采样 ——
export async function sampleTerrainGrid({ terrainProvider, bbox, size }) {
  const cellLon = (bbox.east - bbox.west) / size
  const cellLat = (bbox.north - bbox.south) / size
  const positions = []
  for (let r = 0; r < size; r += 1) {
    for (let c = 0; c < size; c += 1) {
      positions.push(
        Cartographic.fromDegrees(bbox.west + (c + 0.5) * cellLon, bbox.south + (r + 0.5) * cellLat)
      )
    }
  }
  const sampled = await sampleTerrainMostDetailed(terrainProvider, positions)
  const heights = new Float32Array(size * size)
  let min = Number.POSITIVE_INFINITY
  let max = Number.NEGATIVE_INFINITY
  let valid = 0
  for (let i = 0; i < sampled.length; i += 1) {
    const h = sampled[i] && Number.isFinite(sampled[i].height) ? sampled[i].height : null
    if (h === null) continue
    heights[i] = h
    valid += 1
    if (h < min) min = h
    if (h > max) max = h
  }
  // 采样质量过低时视为失败，交由上层回退
  if (valid < sampled.length * 0.6 || !Number.isFinite(min)) {
    throw new Error('地形采样质量不足')
  }
  // 少量缺失点用邻近有效值填补
  for (let i = 0; i < heights.length; i += 1) {
    if (heights[i] === 0 && valid < heights.length) {
      const r = Math.floor(i / size)
      const c = i % size
      const d = bilinear(heights, size, (c + 0.5) / size, (r + 0.5) / size)
      if (Number.isFinite(d)) heights[i] = d
    }
  }
  return { heights, min, max }
}

// 地形服务不可用时的兜底：解析式生成两个低洼汇水区，保证演示可用
export function buildSyntheticTerrain({ size }) {
  const heights = new Float32Array(size * size)
  let min = Number.POSITIVE_INFINITY
  let max = Number.NEGATIVE_INFINITY
  for (let r = 0; r < size; r += 1) {
    for (let c = 0; c < size; c += 1) {
      const x = c / (size - 1) - 0.5
      const y = r / (size - 1) - 0.5
      let h = 20 + 9 * Math.sin(x * 3.1) * Math.cos(y * 2.7) + 5 * Math.cos(x * 5.3 + y * 1.7)
      h -= 24 * Math.exp(-(((x + 0.26) ** 2 + (y + 0.18) ** 2) / 0.012))
      h -= 20 * Math.exp(-(((x - 0.3) ** 2 + (y - 0.26) ** 2) / 0.014))
      heights[r * size + c] = h
      if (h < min) min = h
      if (h > max) max = h
    }
  }
  return { heights, min, max }
}

// —— 由降雨量估算水位 ——
export function estimateWaterLevel({ heights, rainfallMm, p0 = 140, maxRiseRatio = 0.6 }) {
  const n = heights.length
  const step = Math.max(1, Math.floor(n / 4096))
  const sample = []
  for (let i = 0; i < n; i += step) sample.push(heights[i])
  sample.sort((a, b) => a - b)
  const base = sample[Math.floor(sample.length * 0.02)]
  const max = sample[sample.length - 1]
  const relief = Math.max(0.001, max - base)
  const ratio = 1 - Math.exp(-Math.max(0, rainfallMm) / p0)
  const waterLevel = base + ratio * maxRiseRatio * relief
  return { base, max, relief, waterLevel }
}

// —— 淹没推演 ——
export function simulateFlood({ heights, size, bbox, waterLevel, threshold = 0.05, minCells = 3 }) {
  const n = size * size
  const depth = new Float32Array(n)
  const label = new Int16Array(n).fill(-1)

  // 1) 标记洼地种子（低于水位的局部最低点，8 邻域）
  const isSeed = new Uint8Array(n)
  for (let r = 0; r < size; r += 1) {
    for (let c = 0; c < size; c += 1) {
      const i = r * size + c
      if (heights[i] > waterLevel) continue
      let ok = true
      for (let dr = -1; dr <= 1 && ok; dr += 1) {
        for (let dc = -1; dc <= 1; dc += 1) {
          if (!dr && !dc) continue
          const rr = r + dr
          const cc = c + dc
          if (rr < 0 || rr >= size || cc < 0 || cc >= size) continue
          const ni = rr * size + cc
          if (heights[ni] < heights[i] || (heights[ni] === heights[i] && ni < i)) {
            ok = false
            break
          }
        }
      }
      if (ok) isSeed[i] = 1
    }
  }

  // 2) 连通域填充：每个连通洼地 = 一处积水
  const queue = new Int32Array(n)
  const comps = []
  for (let s = 0; s < n; s += 1) {
    if (!isSeed[s] || label[s] !== -1) continue
    const id = comps.length
    const comp = { id, count: 0, sumDepth: 0, maxDepth: 0, deepest: s, sumLon: 0, sumLat: 0, wsum: 0 }
    let head = 0
    let tail = 0
    queue[tail] = s
    tail += 1
    label[s] = id
    while (head < tail) {
      const cur = queue[head]
      head += 1
      const r = Math.floor(cur / size)
      const c = cur % size
      const d = waterLevel - heights[cur]
      depth[cur] = d
      comp.count += 1
      comp.sumDepth += d
      if (d > comp.maxDepth) {
        comp.maxDepth = d
        comp.deepest = cur
      }
      const [lon, lat] = cellCenterLonLat(bbox, size, r, c)
      comp.sumLon += lon * d
      comp.sumLat += lat * d
      comp.wsum += d
      const neighbours = [
        [r - 1, c],
        [r + 1, c],
        [r, c - 1],
        [r, c + 1]
      ]
      for (let k = 0; k < 4; k += 1) {
        const rr = neighbours[k][0]
        const cc = neighbours[k][1]
        if (rr < 0 || rr >= size || cc < 0 || cc >= size) continue
        const ni = rr * size + cc
        if (label[ni] !== -1) continue
        if (heights[ni] > waterLevel) continue
        label[ni] = id
        queue[tail] = ni
        tail += 1
      }
    }
    comps.push(comp)
  }

  // 3) 生成易涝点（按最大水深排序，过滤过小洼地）
  const cellLonMeters = ((bbox.east - bbox.west) / size) * 111320 * Math.cos(CesiumMath.toRadians((bbox.north + bbox.south) / 2))
  const cellLatMeters = ((bbox.north - bbox.south) / size) * 111320
  const cellArea = Math.abs(cellLonMeters * cellLatMeters)
  const qualified = comps.filter((cp) => cp.count >= minCells && cp.maxDepth >= threshold)
  qualified.sort((a, b) => b.maxDepth - a.maxDepth)

  const points = qualified.slice(0, 12).map((cp, i) => {
    const [dlon, dlat] = cellCenterLonLat(bbox, size, Math.floor(cp.deepest / size), cp.deepest % size)
    const cx = cp.wsum > 0 ? cp.sumLon / cp.wsum : dlon
    const cy = cp.wsum > 0 ? cp.sumLat / cp.wsum : dlat
    return {
      id: `fp-${i + 1}`,
      name: `易涝点 ${String(i + 1).padStart(2, '0')}`,
      lon: dlon,
      lat: dlat,
      centroidLon: cx,
      centroidLat: cy,
      maxDepth: Number(cp.maxDepth.toFixed(2)),
      meanDepth: Number((cp.sumDepth / cp.count).toFixed(2)),
      areaHa: Number(((cp.count * cellArea) / 10000).toFixed(3)),
      volume: Number(((cp.sumDepth * cellArea) / 1).toFixed(0))
    }
  })

  let totalDepth = 0
  let inundationCells = 0
  let maxDepth = 0
  for (let i = 0; i < n; i += 1) {
    if (label[i] === -1) continue
    inundationCells += 1
    totalDepth += depth[i]
    if (depth[i] > maxDepth) maxDepth = depth[i]
  }

  return {
    depth,
    label,
    points,
    stats: {
      pondCount: comps.length,
      inundationCells,
      totalCells: n,
      cellArea,
      inundationAreaHa: Number(((inundationCells * cellArea) / 10000).toFixed(2)),
      maxDepth: Number(maxDepth.toFixed(2)),
      meanDepth: inundationCells ? Number((totalDepth / inundationCells).toFixed(2)) : 0,
      waterLevel: Number(waterLevel.toFixed(2))
    }
  }
}
