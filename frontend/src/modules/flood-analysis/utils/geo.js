// 轻量几何工具：经纬度与米制换算、包围盒、网格双线性插值
const DEG = Math.PI / 180
export const EARTH_RADIUS = 6378137

export function metersPerDegLat() {
  return 111320
}

export function metersPerDegLon(lat) {
  return 111320 * Math.cos(lat * DEG)
}

// 以 (lon, lat) 为原点，向东西/南北偏移指定米数，返回 [lon, lat]
export function offsetLonLat(lon, lat, dxMeters, dyMeters) {
  const mLon = metersPerDegLon(lat) || 1
  const mLat = metersPerDegLat()
  return [lon + dxMeters / mLon, lat + dyMeters / mLat]
}

export function haversineMeters(lon1, lat1, lon2, lat2) {
  const dLat = (lat2 - lat1) * DEG
  const dLon = (lon2 - lon1) * DEG
  const a =
    Math.sin(dLat / 2) ** 2 +
    Math.cos(lat1 * DEG) * Math.cos(lat2 * DEG) * Math.sin(dLon / 2) ** 2
  return 2 * EARTH_RADIUS * Math.asin(Math.min(1, Math.sqrt(a)))
}

// 以中心点生成正方形研究范围（经纬度包围盒）
export function buildBbox(center, halfExtentMeters) {
  const [west, south] = offsetLonLat(center.lon, center.lat, -halfExtentMeters, -halfExtentMeters)
  const [east, north] = offsetLonLat(center.lon, center.lat, halfExtentMeters, halfExtentMeters)
  return { west, south, east, north }
}

// 网格索引 -> 单元中心经纬度（row 0 = 南，col 0 = 西）
export function cellCenterLonLat(bbox, size, r, c) {
  const cellLon = (bbox.east - bbox.west) / size
  const cellLat = (bbox.north - bbox.south) / size
  return [bbox.west + (c + 0.5) * cellLon, bbox.south + (r + 0.5) * cellLat]
}

// 在 size×size 网格上按归一化坐标 (u,v) 做双线性插值
export function bilinear(grid, size, u, v) {
  const cf = Math.min(size - 1, Math.max(0, u * (size - 1)))
  const rf = Math.min(size - 1, Math.max(0, v * (size - 1)))
  const c0 = Math.floor(cf)
  const r0 = Math.floor(rf)
  const c1 = Math.min(size - 1, c0 + 1)
  const r1 = Math.min(size - 1, r0 + 1)
  const tx = cf - c0
  const ty = rf - r0
  const g00 = grid[r0 * size + c0]
  const g10 = grid[r0 * size + c1]
  const g01 = grid[r1 * size + c0]
  const g11 = grid[r1 * size + c1]
  return (g00 * (1 - tx) + g10 * tx) * (1 - ty) + (g01 * (1 - tx) + g11 * tx) * ty
}

// 经纬度 -> 网格归一化坐标
export function lonLatToUnit(bbox, lon, lat) {
  return [(lon - bbox.west) / (bbox.east - bbox.west), (lat - bbox.south) / (bbox.north - bbox.south)]
}
