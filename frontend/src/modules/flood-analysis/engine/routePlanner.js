// 应急疏散路径规划引擎
// 1) 将示意路网离散为图：交叉口共享同一节点，天然连通
// 2) 依据淹没水深为路段赋通行代价，超过阻断水深的路段不可通行
// 3) 以 Dijkstra 搜索「易涝点 → 最近可达避难场所」的最优疏散路径
import { bilinear, cellCenterLonLat, haversineMeters, lonLatToUnit } from '../utils/geo.js'

function nodeKey(lon, lat) {
  return `${lon.toFixed(7)},${lat.toFixed(7)}`
}

// 采样某经纬度处的淹没水深
function depthAt(depth, size, bbox, lon, lat) {
  const [u, v] = lonLatToUnit(bbox, lon, lat)
  const d = bilinear(depth, size, u, v)
  return Number.isFinite(d) && d > 0 ? d : 0
}

// 构建路网图
export function buildRoadGraph({ roads, shelters, depth, size, bbox, blockDepth = 0.8 }) {
  const nodes = []
  const indexByKey = new Map()

  const getNodeId = (lon, lat) => {
    const key = nodeKey(lon, lat)
    const existed = indexByKey.get(key)
    if (existed !== undefined) return existed
    const id = nodes.length
    const d = depthAt(depth, size, bbox, lon, lat)
    nodes.push({ id, lon, lat, depth: d, blocked: d > blockDepth })
    indexByKey.set(key, id)
    return id
  }

  const edges = []
  for (const road of roads) {
    const ids = road.coords.map(([lon, lat]) => getNodeId(lon, lat))
    for (let i = 0; i < ids.length - 1; i += 1) {
      const a = ids[i]
      const b = ids[i + 1]
      if (a === b) continue
      const na = nodes[a]
      const nb = nodes[b]
      const midLon = (na.lon + nb.lon) / 2
      const midLat = (na.lat + nb.lat) / 2
      const edgeDepth = Math.max(na.depth, nb.depth, depthAt(depth, size, bbox, midLon, midLat))
      edges.push({
        a,
        b,
        roadId: road.id,
        name: road.name,
        length: haversineMeters(na.lon, na.lat, nb.lon, nb.lat),
        depth: edgeDepth,
        blocked: na.blocked || nb.blocked || edgeDepth > blockDepth
      })
    }
  }

  // 避难场所吸附到最近的路网节点
  const shelterNodes = shelters.map((s) => {
    let bestId = -1
    let bestDist = Number.POSITIVE_INFINITY
    for (const node of nodes) {
      const d = haversineMeters(s.lon, s.lat, node.lon, node.lat)
      if (d < bestDist) {
        bestDist = d
        bestId = node.id
      }
    }
    return { ...s, nodeId: bestId, connectDistance: Number.isFinite(bestDist) ? bestDist : 0 }
  })

  const adjacency = Array.from({ length: nodes.length }, () => [])
  for (const e of edges) {
    adjacency[e.a].push({ to: e.b, length: e.length, depth: e.depth, blocked: e.blocked })
    adjacency[e.b].push({ to: e.a, length: e.length, depth: e.depth, blocked: e.blocked })
  }

  return { nodes, edges, adjacency, shelters: shelterNodes }
}

// 通行代价（默认模式）：以风险评估水深为基准，水深越大代价越高；阻断边代价为无穷
export function edgeCost(edge, riskDepth) {
  if (edge.blocked) return Number.POSITIVE_INFINITY
  const ratio = edge.depth / Math.max(0.05, riskDepth)
  return edge.length * (1 + ratio * ratio * 2.5)
}

// 多目标通行代价：
//  shortest 最近（纯距离） / safest 最安全（重度惩罚水深） / fastest 最快（涉水降速）
export function edgeCostForMode(edge, mode, riskDepth = 0.5, blockDepth = 0.8) {
  if (edge.blocked) return Number.POSITIVE_INFINITY
  if (mode === 'safest') {
    const risk = Math.max(0.05, riskDepth)
    const ratio = edge.depth / risk
    return edge.length * (1 + ratio ** 4 * 14 + edge.depth / 0.5)
  }
  if (mode === 'fastest') {
    // 涉水行进速度随水深衰减，越浅越快
    const speed = Math.max(0.12, 1 - edge.depth / Math.max(0.1, blockDepth))
    return edge.length / speed
  }
  return edge.length
}

// Dijkstra：起点吸附到最近路网节点，遇到任一避难场所节点即收敛
function dijkstraToShelter(graph, startLon, startLat, riskDepth, mode = 'risk', blockDepth = 0.8) {
  const { nodes, adjacency } = graph
  const n = nodes.length
  if (!n) return null

  const shelterByNode = new Map()
  for (const s of graph.shelters) {
    if (s.nodeId >= 0 && !shelterByNode.has(s.nodeId)) shelterByNode.set(s.nodeId, s)
  }

  let startId = -1
  let bestScore = Number.POSITIVE_INFINITY
  for (const node of nodes) {
    const score =
      haversineMeters(startLon, startLat, node.lon, node.lat) + node.depth * 400 + (node.blocked ? 1e7 : 0)
    if (score < bestScore) {
      bestScore = score
      startId = node.id
    }
  }

  const dist = new Float64Array(n).fill(Number.POSITIVE_INFINITY)
  const prev = new Int32Array(n).fill(-1)
  const visited = new Uint8Array(n)
  dist[startId] = 0
  let targetId = -1

  for (let iter = 0; iter < n; iter += 1) {
    let u = -1
    let min = Number.POSITIVE_INFINITY
    for (let i = 0; i < n; i += 1) {
      if (!visited[i] && dist[i] < min) {
        min = dist[i]
        u = i
      }
    }
    if (u === -1) break
    visited[u] = 1
    if (shelterByNode.has(u)) {
      targetId = u
      break
    }
    for (const e of adjacency[u]) {
      const cost = mode === 'risk' ? edgeCost(e, riskDepth) : edgeCostForMode(e, mode, riskDepth, blockDepth)
      if (!Number.isFinite(cost)) continue
      const nd = dist[u] + cost
      if (nd < dist[e.to]) {
        dist[e.to] = nd
        prev[e.to] = u
      }
    }
  }

  return { startId, targetId, prev, shelterByNode, cost: targetId === -1 ? Infinity : dist[targetId] }
}

// 从一次 Dijkstra 结果回溯出可渲染的路径（坐标链、距离、沿途最大水深、避难场所）
function traceRoute({ graph, search, point }) {
  if (!search || search.targetId === -1) {
    return {
      coordinates: [[point.lon, point.lat]],
      shelter: null,
      distanceMeters: 0,
      maxDepth: Number(point.maxDepth) || 0,
      reachable: false
    }
  }

  // 回溯节点链（startId → targetId）
  const chain = []
  let cur = search.targetId
  while (cur !== -1) {
    chain.push(cur)
    if (cur === search.startId) break
    cur = search.prev[cur]
  }
  chain.reverse()

  const coordinates = [[point.lon, point.lat]]
  let maxDepth = Number(point.maxDepth) || 0
  for (const id of chain) {
    const node = graph.nodes[id]
    coordinates.push([node.lon, node.lat])
    if (node.depth > maxDepth) maxDepth = node.depth
  }
  const shelter = search.shelterByNode.get(search.targetId)
  if (shelter) coordinates.push([shelter.lon, shelter.lat])

  let distance = 0
  for (let i = 1; i < coordinates.length; i += 1) {
    distance += haversineMeters(
      coordinates[i - 1][0],
      coordinates[i - 1][1],
      coordinates[i][0],
      coordinates[i][1]
    )
  }

  return {
    coordinates,
    shelter: shelter ? { id: shelter.id, name: shelter.name, lon: shelter.lon, lat: shelter.lat } : null,
    distanceMeters: Math.round(distance),
    maxDepth: Number(maxDepth.toFixed(2)),
    reachable: true
  }
}

// 三种疏散策略的元信息（供对比展示）
export const ROUTE_MODES = [
  { mode: 'shortest', label: '最短距离', hint: '只求路径最短，可能穿越积水' },
  { mode: 'safest', label: '最安全', hint: '重度规避积水路段' },
  { mode: 'fastest', label: '最快通行', hint: '按涉水降速估算通行代价' }
]

// 为单个易涝点计算三种备选疏散方案（最近 / 最安全 / 最快）
export function planRouteAlternatives({ graph, point, riskDepth = 0.5, blockDepth = 0.8 }) {
  return ROUTE_MODES.map((m) => {
    const search = dijkstraToShelter(graph, point.lon, point.lat, riskDepth, m.mode, blockDepth)
    const traced = traceRoute({ graph, search, point })
    return { mode: m.mode, label: m.label, hint: m.hint, ...traced }
  })
}

// 为若干易涝点规划主疏散路径（风险评估模式）
export function planEvacuationRoutes({ graph, points, riskDepth = 0.5, blockDepth = 0.8, limit = 8 }) {
  const routes = []
  for (const point of points.slice(0, limit)) {
    const search = dijkstraToShelter(graph, point.lon, point.lat, riskDepth, 'risk', blockDepth)
    const traced = traceRoute({ graph, search, point })
    routes.push({
      pointId: point.id,
      pointName: point.name,
      severity: point.maxDepth,
      start: [point.lon, point.lat],
      ...traced
    })
  }
  return routes
}

// 疏散分区：以避难场所为多源起点在路网上做多源 Dijkstra，
// 每个路网节点归属「最省代价可达」的避难场所，再栅格化为责任区网格。
export function computeEvacuationZones({ graph, bbox, size }) {
  const { nodes, adjacency, shelters } = graph
  const n = nodes.length
  const zoneGrid = new Int16Array(size * size).fill(-1)
  const shelterList = shelters.map((s, i) => ({ ...s, index: i }))
  if (!n) return { zoneGrid, shelters: shelterList, zones: [] }

  const zoneIndex = new Int16Array(n).fill(-1)
  const dist = new Float64Array(n).fill(Number.POSITIVE_INFINITY)
  const visited = new Uint8Array(n)
  let hasSource = false
  for (const s of shelterList) {
    if (s.nodeId >= 0 && s.nodeId < n) {
      dist[s.nodeId] = 0
      zoneIndex[s.nodeId] = s.index
      hasSource = true
    }
  }
  if (!hasSource) return { zoneGrid, shelters: shelterList, zones: [] }

  for (let iter = 0; iter < n; iter += 1) {
    let u = -1
    let min = Number.POSITIVE_INFINITY
    for (let i = 0; i < n; i += 1) {
      if (!visited[i] && dist[i] < min) {
        min = dist[i]
        u = i
      }
    }
    if (u === -1) break
    visited[u] = 1
    for (const e of adjacency[u]) {
      if (e.blocked) continue
      const nd = dist[u] + e.length
      if (nd < dist[e.to]) {
        dist[e.to] = nd
        zoneIndex[e.to] = zoneIndex[u]
      }
    }
  }

  // 栅格化：每个网格单元归属最近路网节点的责任区（经纬度近似平面距离）
  for (let r = 0; r < size; r += 1) {
    for (let c = 0; c < size; c += 1) {
      const [lon, lat] = cellCenterLonLat(bbox, size, r, c)
      let best = -1
      let bestDist = Number.POSITIVE_INFINITY
      for (let i = 0; i < n; i += 1) {
        const nd = nodes[i]
        const d = (lon - nd.lon) ** 2 + (lat - nd.lat) ** 2
        if (d < bestDist) {
          bestDist = d
          best = i
        }
      }
      zoneGrid[r * size + c] = best >= 0 ? zoneIndex[best] : -1
    }
  }

  const counts = new Array(shelterList.length).fill(0)
  for (let i = 0; i < zoneGrid.length; i += 1) {
    const z = zoneGrid[i]
    if (z >= 0) counts[z] += 1
  }
  const zones = shelterList.map((s, i) => ({ ...s, cells: counts[i] }))

  return { zoneGrid, shelters: shelterList, zones }
}
