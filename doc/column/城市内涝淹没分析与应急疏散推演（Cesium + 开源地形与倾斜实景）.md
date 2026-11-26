# 城市内涝淹没分析与应急疏散路径推演：基于 Cesium 与开源地形/倾斜实景的三维实现

本文以 GIS Gallery 项目中的「城市内涝淹没分析与应急疏散推演」为例，完整拆解一个可运行的三维内涝 Demo：以**开源高程地形**构建真实地貌，用**开源影像 + 倾斜实景 3D Tiles** 还原城市底景，在 Cesium 里完成**淹没范围/水深推演**、**易涝点提取**、**水面流场/雨幕雷电/泛光**等渲染特效，并通过路网图上的 **Dijkstra** 规划出「最短 / 最安全 / 最快」三类**应急疏散路径**。

整套实现**前端零后端**：地形、影像、倾斜数据全部由 Cesium 直连开源服务消费，推演与规划算法在浏览器端完成，克隆仓库即可运行。

本专栏对应工程仓库：

- <a href="https://github.com/clpz299/gis-gallery.git" target="_blank" rel="noopener noreferrer">https://github.com/clpz299/gis-gallery.git</a> ⭐

关键代码参考（模块目录 `frontend/src/modules/flood-analysis/`）：

- 页面装配：`pages/FloodAnalysisDemo.vue`
- 三维主视图（渲染全在这里）：`components/FloodViewer.vue`
- 控制面板：`components/ControlPanel.vue`
- 态势/疏散侧栏：`components/InfoPanel.vue`
- 状态编排（数据流中枢）：`state/floodStore.js`
- 淹没推演引擎：`engine/floodModel.js`
- 疏散路径规划引擎：`engine/routePlanner.js`
- 示意场景数据：`data/scenario.js`
- 几何工具 / 配色：`utils/geo.js`、`utils/palette.js`

> 阅读本文建议具备：Cesium 基础用法（Viewer / 地形 / 图元 / 材质）、Vue 3 组合式 API（`<script setup>` / `reactive`）的基本概念。为便于讲解，文中代码有节选（多处用 `// ...` 省略），**完整可运行代码以上述仓库文件为准**。

***

## 项目效果展示

下面用几张关键截图把整体效果串起来：进入页面后视角自动对准场景中心，96×96 网格的开源地形加载完成，随后自动完成一次淹没推演——积水区以「瓷蓝→深靛」的按水深分级配色铺在水位上，疏散路网按积水分级变色，易涝点以脉冲点位标注；开启特效后叠加雨幕与偶发雷电闪光、水面流向流场与扩散波纹，以及后处理泛光；右侧侧栏同步给出指标卡、易涝点列表、疏散路径卡、三种备选方案与重现期对比表。

![页面整体效果](../images/flood-overview.png)

![全特效合成（淹没水面 + 疏散分区 + 流场 + 泛光 + 雨幕雷电）](../images/flood-all-effects.png)

![备选疏散方案对比](../images/flood-alt-route.png)

## 第 1 章 项目背景、需求与整体架构

### 1.1 业务背景

城市内涝是典型的「地形 + 降雨 + 路网 + 人口」耦合问题。一次强降雨后，低洼地带首先积水，积水深度超过阈值后道路中断，进而影响应急疏散。传统的处理方式依赖专业水利/水文模型，出图慢、交互弱、难以直观支撑现场决策。而在三维 GIS 场景中，我们可以把「水位 → 淹没范围 → 阻断路段 → 疏散路径」这条链做成**可交互、可回放、可对比**的推演，这正是本 Demo 的目标。

### 1.2 需求拆解

围绕「推演易涝点的淹没范围与深度，辅助应急疏散路线规划」，本 Demo 拆成四组能力：

- **淹没推演**：给定降雨（或水位），算出淹没范围、水深分布、易涝点（按水深排序）。
- **三维渲染**：真实地形 + 实景底景之上，渲染淹没水面、疏散分区、水面流场、雨幕雷电、泛光、路径流光等。
- **疏散规划**：把路网连同积水代价建成图，规划「易涝点 → 最近可达避难场所」的路径，并给出多种备选策略。
- **情景与交互**：重现期（5/10/20/50/100 年一遇）情景对比、时间轴水位上涨动画、三维点选拾取查询。

### 1.3 整体架构与技术选型

本模块沿用项目「前端一体化」的工程约定，采用分层结构：`state` 作为唯一数据中枢，`engine` 负责纯计算，`components` 负责渲染与交互。

```mermaid
flowchart LR
  subgraph Data["数据与素材"]
    TER["开源地形<br/>ArcGIS WorldElevation3D"]
    IMG["开源影像<br/>ArcGIS World Imagery"]
    TILT["倾斜实景<br/>3D Tiles"]
    SCN["示意场景<br/>路网+避难场所"]
  end

  subgraph Store["状态中枢 (Vue reactive store)"]
    CFG["config 降雨/水位/阈值"]
    RENDER["render 图层开关"]
    TL["timeline 水位演进"]
    DATA["data 地形/淹没/图/路径/对比"]
  end

  subgraph Engine["计算引擎"]
    FM["floodModel<br/>采样/水位/淹没推演"]
    RP["routePlanner<br/>路网图/Dijkstra"]
  end

  subgraph View["Cesium 渲染 + UI"]
    VW["FloodViewer<br/>Primitive/材质/特效"]
    CP["ControlPanel"]
    IP["InfoPanel"]
  end

  TER --> VW
  IMG --> VW
  TILT --> VW
  SCN --> Engine
  CFG --> FM
  FM --> DATA
  DATA --> RP
  RP --> DATA
  DATA --> VW
  RENDER --> VW
  TL --> FM
  CP --> Store
  Store --> IP
```

技术栈与选型原因：

- **Cesium 1.140**：三维地球、地形服务、贴地图元、后处理、自定义材质一应俱全，是「地形 + 淹没 + 实景」一体化的最优解。
- **Vue 3 + Vite**：组件化拆分控制面板/侧栏/视图，`reactive` store 统一数据流；Vite 负责开发体验与打包（`vite-plugin-cesium` 处理 Cesium 静态资源）。
- **零后端依赖**：所有地理数据走开源在线服务，算法全部在浏览器端，避免了「先搭服务、再入库、再联调」的重流程，便于演示与二次开发。

***

## 第 2 章 数据与素材准备（先备料，再施工）

三维内涝 Demo 的成败，一半取决于数据。本模块坚持「**开源优先、按需加载、缺失兜底**」三条原则，需要准备的素材如下。

### 2.1 高程地形数据（核心）

淹没推演的物理基础是**数字高程模型（DEM）**。这里直接消费 ArcGIS 提供的开源全球地形服务 **WorldElevation3D / Terrain3D**（LERC 编码的量化网格高程瓦片），无需自行下载、拼接、切片：

```
https://elevation3d.arcgis.com/arcgis/rest/services/WorldElevation3D/Terrain3D/ImageServer
```

在 Cesium 中通过 `ArcGISTiledElevationTerrainProvider.fromUrl(...)` 挂到 `viewer.terrainProvider` 即可，之后既可用于地球表面起伏渲染，也可用 `sampleTerrainMostDetailed` 采样任意经纬度的高程。

- 优点：免下载、免切片、全球覆盖、直接支持「按最细层级采样」。
- 代价：采样依赖网络，需要做**质量门控与兜底**（见 2.5）。

### 2.2 影像底图数据

用 ArcGIS **World Imagery** 作为底图，`UrlTemplateImageryProvider` 按 `{z}/{y}/{x}` 标准 XYZ 模板消费：

```
https://services.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}
```

在 `new Viewer(...)` 时通过 `baseLayer: new ImageryLayer(imageryProvider)` 注入，避免后续图层管理混乱（见第 5.1 节）。

### 2.3 倾斜实景数据（3D Tiles）

为增强城市真实感，接入一个开源倾斜实景 3D Tiles 作为「城市底景」，用 Cesium 的 `Cesium3DTileset.fromUrl(...)` 加载：

```js
tileset = await Cesium3DTileset.fromUrl(floodStore.scene.tiltUrl)
tileset.show = floodStore.render.showTilt
tileset.maximumScreenSpaceError = 20
```

倾斜源属于第三方演示服务，**可用性不保证**，因此必须做健壮性处理：监听 `tileFailed` 事件，累计失败超过阈值（本 Demo 为 8 次）即自动移除图层、关闭开关并给出一次提示，避免反复请求刷屏报错。

### 2.4 演示场景数据（示意路网 + 避难场所）

真实的城市路网与避难场所数据获取成本高，且会让 Demo 依赖特定后台。因此本模块采用**程序化生成的示意数据**（`data/scenario.js`）：

- 以场景中心为原点，按米制偏移生成 5 条纵向通道 + 5 条横向通道，交点处**共享同一节点坐标**，天然连通。
- 额外生成一条「对角快速通道」，为绕行提供选择。
- 在四个对角方向的高处布置 4 个「应急避难场所」。

生成的关键是「坐标一致性」：纵横通道在交点处必须算出**完全相同**的经纬度，否则图会断裂、无法连通。实现上沿轴构造同一组米制坐标 `values`，再用 `offsetLonLat` 统一换算，保证交点严格相等（见第 6.1 节）。

### 2.5 数据接入方式与缺失兜底

整个模块**不依赖任何后端接口**：地形、影像、倾斜由 Cesium 直连开源服务；示意场景数据在前端即时生成。这样一来，「数据准备」的边界就收敛为两件事：

1. **在线服务地址**：写死在 `floodStore.js` 的 `SCENE` 里（场景中心、范围、地形 URL、倾斜 URL）。
2. **缺失兜底**：地形采样若失败（网络异常、服务不可达、采样质量不足），自动回退到**解析式合成地形** `buildSyntheticTerrain`，用两处高斯洼地生成一张「合成 DEM」，保证演示不至于空白。UI 上通过 `terrainSource` 标签区分「开源地形服务」与「解析式兜底」。

场景基础设定（`floodStore.js`）：

| 设定项 | 取值 | 说明 |
| --- | --- | --- |
| 场景 | 西安 · 大雁塔片区 | 中心 `(108.9594, 34.2196)` |
| 研究范围 | 半边长 1600 m（约 3.2 km × 3.2 km） | 决定 bbox |
| 推演网格 | 96 × 96 | 格网约 33 m |
| 重现期降雨 | 26 / 40 / 52 / 68 / 86 mm | 对应 5/10/20/50/100 年一遇 |

> 小结：**地形来自开源高程服务，影像是开源影像，实景为开源倾斜 3D Tiles，路网与避难场所为演示数据**。这套组合既保证了「真实地貌 + 真实底景」，又让 Demo 零后端即可运行。

***

## 第 3 章 开发环境与工程初始化

### 3.1 工程目录结构

模块遵循项目「一个示例一个模块目录」的约定，淹没分析的全部代码集中在 `frontend/src/modules/flood-analysis/`：

```
gis-gallery/
├── frontend/
│   ├── package.json
│   ├── vite.config.js                          # Vite 配置（含 vite-plugin-cesium）
│   └── src/
│       ├── main.js                             # 应用入口
│       ├── App.vue                             # 顶部导航 + 标签页切换（含 flood）
│       └── modules/
│           └── flood-analysis/
│               ├── pages/
│               │   └── FloodAnalysisDemo.vue       # 页面装配、首次推演
│               ├── components/
│               │   ├── FloodViewer.vue             # Cesium 三维视图 + 全部渲染
│               │   ├── ControlPanel.vue            # 左侧控制面板
│               │   └── InfoPanel.vue               # 右侧态势 / 疏散侧栏
│               ├── state/
│               │   └── floodStore.js               # 状态中枢 + 推演编排
│               ├── engine/
│               │   ├── floodModel.js               # 采样 / 水位 / 淹没推演
│               │   └── routePlanner.js             # 路网图 + Dijkstra
│               ├── data/
│               │   └── scenario.js                 # 示意路网 + 避难场所
│               └── utils/
│                   ├── geo.js                      # 几何工具
│                   └── palette.js                  # 配色分级
└── doc/
    ├── column/                                     # 本专栏文章
    └── images/                                     # 文章配图
```

分层职责很清晰：`state` 是唯一数据中枢，`engine` 只做纯计算（不碰 Cesium 渲染），`components` 负责渲染与交互，`utils` 提供无副作用的几何 / 配色工具。

### 3.2 依赖与版本

`frontend/package.json` 中的关键依赖与版本：

| 依赖 | 版本 | 作用 |
| --- | --- | --- |
| `cesium` | ^1.140.0 | 三维地球、地形、图元、后处理、自定义材质 |
| `vue` | ^3.4.19 | 组件化页面与响应式状态 |
| `vite` | ^8.0.16 | 开发服务器与打包 |
| `vite-plugin-cesium` | ^1.2.23 | 处理 Cesium 静态资源（Worker / Assets / Widgets）与引用路径 |
| `@vitejs/plugin-vue` | ^5.0.4 | 编译 `.vue` 单文件组件 |

> Cesium 体积较大，`vite-plugin-cesium` 会在开发 / 构建时自动拷贝静态资源并改写引用路径，**无需**手动配置 `CESIUM_BASE_URL`。

### 3.3 启动与访问入口

先安装依赖并启动开发服务器：

```bash
cd frontend
npm i
npm run dev
```

启动后通过**顶部导航栏**进入本模块：点击 **Flood Evacuation** 标签，或在地址后附加查询参数 `?tab=flood`。模块由 `App.vue` 的 `TABS` 列表 + `v-if` 分支注册，默认标签为 `dem`。

### 3.4 模块如何挂进主应用

新增一个 GIS 示例模块，只需在 `App.vue` 里两步注册：导入页面组件，并把标签名加进 `TABS`、补一个 `v-if` 分支。

```js
import FloodAnalysisDemo from './modules/flood-analysis/pages/FloodAnalysisDemo.vue'

const TABS = ['map', 'download', 'dem', 'sanchalake', 'fence', 'flood']
```

```html
<div v-if="currentTab === 'flood'" class="tab-content">
  <FloodAnalysisDemo />
</div>
```

### 3.5 构建与预览

```bash
npm run build     # 产物输出到 dist/
npm run preview   # 本地预览构建产物
```

### 3.6 页面装配与首次推演

入口页面 `FloodAnalysisDemo.vue` 负责整体布局与首次推演：三栏 + 上下两行的 Grid 布局（左控制面板 / 中三维视图 / 右侧态势栏 / 顶部标题 / 底部状态与时间轴）。三维视图 `FloodViewer` 挂载完成后抛出 `ready` 事件，页面据此触发一次完整推演：

```js
async function onViewerReady() {
  viewerReady.value = true
  await runAnalysis()
}
```

### 3.7 换成你自己的区域

想跑通「其他城市 / 其他片区」，只需改 `floodStore.js` 里的 `SCENE` 配置，其余全部以此为基准自动适配（地形采样、推演网格、路网、避难场所都基于它生成）：

```js
export const SCENE = Object.freeze({
  name: '西安 · 大雁塔片区',
  center: { lon: 108.9594, lat: 34.2196 }, // 场景中心（经纬度）
  halfExtent: 1600,   // 研究范围半边长（米）
  gridSize: 96,       // 推演网格分辨率
  tiltUrl: '...',     // 倾斜实景 3D Tiles（可留空，留空则不加载）
  terrainUrl: '...'   // 开源地形服务
})
```

把 `center` 改到目标区域、按需放大 / 缩小 `halfExtent`、提高 `gridSize`（更精细，但更耗采样与算力）即可；`tiltUrl` 留空时会自动跳过倾斜图层。**若目标区域地形采样失败，会自动回退到解析式合成地形**，界面上的「地形来源」标签会同步提示。

***

## 第 4 章 淹没推演算法：从高程到易涝点

渲染之前，先要有「淹没结果」。本模块的推演引擎 `floodModel.js` 分为三步：**采样 DEM → 估算水位 → 连通域推演**。

### 4.1 规则网格 DEM 采样

把研究范围离散成 96×96 的规则网格，取每个网格中心点做「最细层级地形采样」：

```js
export async function sampleTerrainGrid({ terrainProvider, bbox, size }) {
  const cellLon = (bbox.east - bbox.west) / size
  const cellLat = (bbox.north - bbox.south) / size
  const positions = []
  for (let r = 0; r < size; r += 1)
    for (let c = 0; c < size; c += 1)
      positions.push(Cartographic.fromDegrees(
        bbox.west + (c + 0.5) * cellLon,
        bbox.south + (r + 0.5) * cellLat))

  const sampled = await sampleTerrainMostDetailed(terrainProvider, positions)
  // ... 统计 min / max / 有效点数
  if (valid < sampled.length * 0.6 || !Number.isFinite(min)) {
    throw new Error('地形采样质量不足')   // 交由上层回退到合成地形
  }
  // 少量缺失点用周边双线性插值填补
  return { heights, min, max }
}
```

要点：

- `sampleTerrainMostDetailed` 会自动请求地形服务的最细可用层级，精度最高，但也最依赖网络。
- **质量门控**：有效点数必须达到 60%，否则视为失败——这条规则后来成了排查「地形渲染崩溃」的关键证据（见第 8 章）。

### 4.2 由降雨量估算水位

用一个「饱和增长」的解析式把降雨量映射为水位抬升：对高程做排序，取 2% 分位作为基准 `base`，最高点为 `max`，`relief = max - base`；水位随降雨量按指数饱和增长：

```js
export function estimateWaterLevel({ heights, rainfallMm, p0 = 140, maxRiseRatio = 0.6 }) {
  // 抽样后排序，取 2% 分位作基准、最高点作上限
  const step = Math.max(1, Math.floor(heights.length / 4096))
  const sample = []
  for (let i = 0; i < heights.length; i += step) sample.push(heights[i])
  sample.sort((a, b) => a - b)

  const base = sample[Math.floor(sample.length * 0.02)]
  const max  = sample[sample.length - 1]
  const relief = Math.max(0.001, max - base)
  const ratio = 1 - Math.exp(-Math.max(0, rainfallMm) / p0)  // 饱和增长
  const waterLevel = base + ratio * maxRiseRatio * relief
  return { base, max, relief, waterLevel }
}
```

这样「雨越大 → 水位越高」，且增长会自然收敛，符合直觉。store 中实际以 `maxRiseRatio = 0.4` 调用。

### 4.3 连通域淹没推演（核心算法）

有了水位，判定「哪里被淹、淹多深」并不是简单地「低于水位」就完事——还要保证是**连通的洼地**。算法分两步（`simulateFlood`）：

1. **洼地种子**：遍历网格，凡高程低于水位、且在 8 邻域内「不比自己更低」的点（含相等时的确定性打破规则）标记为种子。
2. **连通域填充**：以种子为起点做 BFS，只向高程低于水位、4 邻域连通的格子扩散，形成一个「积水连通域」。每格的水深为 `waterLevel - height`。

```js
const d = waterLevel - heights[cur]
depth[cur] = d
// 连通域统计：count / maxDepth / 按水深加权的质心 / 面积
```

推演完成后输出：

- `depth`（每格水深）、`label`（每格所属连通域编号，-1 表示未淹没）。
- `points`：按最大水深排序、过滤掉过小洼地（`count >= 3` 且 `maxDepth >= 0.05m`）、取前 12 个作为**易涝点**，含最大水深、平均水深、面积、体积、加权质心。
- `stats`：易涝点数量、淹没面积（Ha）、最大/平均水深、推演水位等指标。

> 之所以要「连通域」而不是逐格判断，是因为逐格会把「水面上方的孤岛高地」误判成淹没区，也会让零散噪点变成假易涝点。连通域 + 最小面积过滤能显著提升结果的可信度。

### 4.4 水位与降雨的「纯计算」刷新

一个重要的工程取舍：**地形只采样一次，之后的调参只重算水位与淹没**。`refreshSimulation()` 复用已采样的 `terrain.heights`，不重复请求地形服务，因此拖动「设计降雨量」滑杆或切换重现期时，推演是**毫秒级**的，交互非常顺滑。

***

## 第 5 章 三维渲染技术方案（逐步展开）

这是本 Demo 的重头戏。下面按「**渲染思路 → 运用技术 → 实现难点 → 最终效果**」的固定结构，逐项拆解 8 类渲染内容。所有渲染逻辑集中在 `components/FloodViewer.vue`。

### 5.1 三维场景搭建与相机取景

**渲染思路**：用最「干净」的 Viewer 承载业务渲染——关掉一切与业务无关的默认小部件（时间轴、图层选择器、导航帮助、信息框等），只保留 Cesium 画布，把三维视图完全交给业务控制。同时通过「场景初始视角」和「易涝点中心视角」两次取景，让用户开箱即看。

**运用技术**：

- `new Viewer(...)` 时关闭 `animation/timeline/baseLayerPicker/geocoder/homeButton/sceneModePicker/navigationHelpButton/infoBox/selectionIndicator/fullscreenButton`，并用 `baseLayer` 注入影像底图。
- 关键场景参数：`globe.depthTestAgainstTerrain = true`（地形遮挡深度测试，让贴地要素不穿模）、`highDynamicRange = true`（配合泛光）、`globe.tileCacheSize = 512`（提升地形瓦片缓存）、`screenSpaceCameraController.minimumZoomDistance = 80`。

```js
const viewer = new Viewer(containerRef.value, {
  animation: false, timeline: false, baseLayerPicker: false, geocoder: false,
  homeButton: false, sceneModePicker: false, navigationHelpButton: false,
  infoBox: false, selectionIndicator: false, fullscreenButton: false,
  baseLayer: new ImageryLayer(imageryProvider)
})
viewer.scene.globe.depthTestAgainstTerrain = true
viewer.scene.highDynamicRange = true
```

**实现难点**：

- **取景把目标甩出画面**：早期用固定 `flyTo` 参数，经常把研究范围或易涝点甩到画面边缘。解决办法是**以「最大水深加权质心」为中心**、并**按易涝点分布范围自适应视高**，再把相机退到目标「南侧」并俯视，保证中心点落在视野中央。

```js
// 易涝点几何中心（以最大水深加权）
const c = floodCenter()
let span = 0
for (const p of points) span = Math.max(span, haversineMeters(p.lon, p.lat, c.lon, c.lat))
const height = Math.max(scene.halfExtent * 0.9, span * 2.4)
const dist = height * 1.18
viewer.camera.flyTo({
  destination: Cartesian3.fromDegrees(c.lon, c.lat - dist / 111320, height),
  orientation: { heading: 0, pitch: -Math.atan2(height, dist), roll: 0 },
  duration: 1.4
})
```

- **倾斜不可用时的相机兜底**：倾斜数据加载失败时，若还依赖它来定中心就会卡住，因此中心坐标默认取场景配置，倾斜仅在其加载成功且尚未确定中心时作为补充。

**最终效果**：进入页面即自动对准场景，地形起伏清晰可见；推演完成后视角再平滑飞到易涝点中心。下图为仅加载地形与影像、关闭所有业务叠加层时的底景，可见真实地貌起伏。

![地形与影像底景（关闭业务叠加层）](../images/flood-no-overlay.png)

### 5.2 淹没水面渲染

**渲染思路**：把「低于水位且连通的网格」变成**贴在水位高度上的半透明矩形面**，并按该处水深做分级配色，形成一张「水面」。水面不是贴地的，而是铺在统一的 `waterLevel` 高度上——这样才像一片完整的水面，而不是跟随地形起伏的「水膜」。

**运用技术**：

- **逐行游程扫描（run-length）合并**：对每一行，把连续的淹没格（`label !== -1`）合并成一段，段内水深取平均。这一步把上百个格子压成少数几段，大幅减少图元数量。
- **实例化几何**：每段生成一个 `GeometryInstance`，几何用 `RectangleGeometry`（`height: waterLevel`），颜色用 `depthRgb(depth)` 分级结果。
- **一次 Primitive 提交**：所有实例打包进一个 `Primitive`，外观用 `PerInstanceColorAppearance({ translucent: true, flat: true })`，GPU 批量绘制。
- **分级配色**：`utils/palette.js` 用 7 档 `DEPTH_STOPS` 做线性插值，从「浅瓷蓝」到「深靛蓝」，直观表达水深：

| 水深档位 | 颜色 | 说明 |
| --- | --- | --- |
| 0.05–0.15 m | `#ADDCFF` | 浅瓷蓝（积水初现） |
| 0.15–0.3 m | `#7EC4FF` | 浅蓝 |
| 0.3–0.5 m | `#4A9EFF` | 亮蓝 |
| 0.5–1.0 m | `#2478F0` | 蓝 |
| 1.0–2.0 m | `#1C4ED0` | 深蓝 |
| 2.0–4.0 m | `#0F2C9E` | 靛蓝 |
| > 4.0 m | `#18126E` | 深靛蓝（严重） |

易涝点严重程度另按最大水深分三级：**≥ 1.0 m 严重、≥ 0.4 m 较重、其余一般**（对应红 / 橙 / 黄）。

```js
const runs = collectFloodRuns(flood, size)          // 逐行合并
const instances = runs.map((run, i) => new GeometryInstance({
  id: `flood-run-${i}`,
  geometry: new RectangleGeometry({
    rectangle: Rectangle.fromDegrees(west, south, east, north),
    height: waterLevel,
    vertexFormat: PerInstanceColorAppearance.VERTEX_FORMAT
  }),
  attributes: { color: ColorGeometryInstanceAttribute.fromColor(
    new Color(...depthRgb(run.depth).map(v => v / 255), 0.78)) }
}))
floodPrimitive = new Primitive({
  geometryInstances: instances,
  appearance: new PerInstanceColorAppearance({ translucent: true, flat: true }),
  asynchronous: true, allowPicking: false
})
```

**实现难点**：

- **图元数量与性能**：96×96=9216 格，若逐格一个实例，draw call 与内存都吃不消。游程合并后实例数通常降到几百级，且 `asynchronous: true` 让几何构造不阻塞主线程。
- **穿模与深度**：水面是「浮」在地形之上的平面，必须打开 `depthTestAgainstTerrain` 并让水面略高于地表，否则会被地形裁切或闪烁。
- **配色一致性**：配色函数 `depthRgb` 不依赖 Cesium，返回 0–255 的 RGB，UI 侧图例与三维水面共用同一套 stops，保证「图上颜色 = 面板颜色」。

**最终效果**：积水区以分级蓝色铺开，深浅一目了然，且不随相机缩放闪烁（见 `flood-effect-surface.png`）。

![淹没水面（按水深分级配色）](../images/flood-effect-surface.png)

### 5.3 疏散分区渲染

**渲染思路**：除了「哪里被淹」，用户还关心「这片区域该往哪个避难场所跑」。我们把研究范围按「最近可达的避难场所」划分为若干**责任区**，并以半透明色块贴在**地面**上展示。

**运用技术**：

- 分区计算在 `routePlanner.computeEvacuationZones`：以各避难场所为**多源起点**，在路网上做多源 Dijkstra，得到每个路网节点「最省代价可达」的场所编号；再把每个网格单元归属到最近的路网节点，从而**栅格化**为 `zoneGrid`。
- 渲染用 `GroundPrimitive`（**贴地图元**）+ `PerInstanceColorAppearance`，逐行把同编号的连续格合并成一个矩形，颜色按场所序号在 `ZONE_COLORS` 中循环。

**实现难点**：

- **必须用 GroundPrimitive 而非 Primitive**：普通 `Primitive` 的 `RectangleGeometry` 不贴地、会悬空；`GroundPrimitive` 才能随地形起伏贴合地表。
- **按分区分色而非按水深分色**：分区色块是「责任归属」，与淹没水面色是两套语义，需分别用各自的实例属性着色。
- **阻断路段的影响**：分区计算中 `if (e.blocked) continue`，被阻断的路段不参与扩张，使「被水隔断」的区域归属更合理。

**最终效果**：四种半透明色块把研究范围分成四块责任区，一眼看出每片区域该向哪个方向疏散（见 `flood-effect-zones.png`）。

![疏散分区（多源 Dijkstra 责任区）](../images/flood-effect-zones.png)

### 5.4 水面流向流场

**渲染思路**：真实水面是有流向的。我们让一批「发光粒子」沿**地形下降方向**（即水的去向）缓缓漂移，并在水面随机布设**扩散波纹**光环，让静止的水面「活」起来。

**运用技术**：

- **方向场**：对每个淹没格，用中心差分估计地形梯度，水流方向取「由高到低」，即 `dirE = hLeft - hRight`、`dirN = hDown - hUp`，归一化后存入 `flowCells`。
- **粒子系统**：用 `CustomDataSource` + `billboard` 渲染粒子，纹理是 canvas 程序生成的柔和光点；位置用 `CallbackProperty` 每帧按当前水位定位。
- **自定义步进**：用 `requestAnimationFrame` 手动推进粒子（而非 Cesium Clock），按 `FLOW_MPS` 速度积分位移，粒子越界或进入浅水区即**重生**到随机淹没格。
- **扩散波纹**：在淹没区随机布设若干 `pulsingRing` 光环，周期放大并淡出。

```js
function stepFlow(ts) {
  const dt = flowLastTs ? Math.min(0.06, (ts - flowLastTs) / 1000) : 0.016
  for (const p of flowParticles) {
    p.life -= dt
    const step = FLOW_MPS * dt
    p.lon += (p.dirE * step) / mLon
    p.lat += (p.dirN * step) / mLat
    const d = gridDepth(p.lon, p.lat)
    if (p.life <= 0 || d <= 0.02) respawnParticle(p)  // 越界/浅水重生
  }
  flowRaf = requestAnimationFrame(stepFlow)
}
```

**实现难点**：

- **方向退化的处理**：平坦区域地形梯度接近 0，粒子会原地打转，此时回退为随机方向。
- **帧率无关**：位移必须按 `dt`（并做上限截断）积分，否则高刷屏与低刷屏速度不一致。
- **数量自适应**：粒子数按淹没格数量自适应（`min(320, max(60, cells/2.5))`），区域大时粒子多、区域小时不浪费。

**最终效果**：水面上漂浮的淡蓝光点沿坡向缓缓流动，配合扩散波纹，水体的「动感」明显。

![水面流向流场（粒子 + 扩散波纹）](../images/flood-effect-flow.png)

### 5.5 雨幕与雷电特效

**渲染思路**：内涝的气象氛围靠「雨」来营造。雨幕是典型的**全屏 2D 特效**，用 Cesium 三维去做性价比很低，因此采用一个**覆盖在三维视图之上的 canvas 2D 图层**：持续绘制斜向雨丝，并周期性叠加一次全屏闪光来模拟雷电。

**运用技术**：

- 一个 `<canvas class="rain-layer">` 绝对定位覆盖在 Cesium 画布上，`pointer-events: none` 不拦截交互，`mix-blend-mode: screen` 让雨丝「发光」地叠在地景上。
- 雨滴对象数组保存位置、长度、速度、透明度；每帧按速度下落、按固定倾角 `slant` 斜向漂移，出界后回到顶部重生。
- 雷电：随机间隔（5–14 s）把 `rainFlash` 置为一个较大的透明度，随后每帧衰减，形成「闪一下」的效果。

```js
function stepRain(ts) {
  ctx.clearRect(0, 0, w, h)
  if (ts > rainNextStrike) { rainNextStrike = ts + 5000 + Math.random() * 9000; rainFlash = 0.5 + Math.random() * 0.3 }
  if (rainFlash > 0) { ctx.fillStyle = `rgba(214,236,255,${rainFlash})`; ctx.fillRect(0, 0, w, h); rainFlash = Math.max(0, rainFlash - dt * 2.6) }
  for (const d of rainDrops) { /* 更新并 moveTo/lineTo 绘制斜线 */ }
  rainRaf = requestAnimationFrame(stepRain)
}
```

**实现难点**：

- **canvas 尺寸为 1×1**：图层用 `v-show` 控制显隐，首次启动时元素可能还没参与布局，`getBoundingClientRect()` 拿到 0 尺寸，导致 canvas 卡在 1×1、什么都画不出来。解决办法是**等下一帧再读尺寸**：

```js
rainRaf = requestAnimationFrame((ts) => {
  rainRaf = null
  resizeRain()   // 此时 v-show 已应用，尺寸正常
  seedRain()
  stepRain(ts)
})
```

- **高 DPI 适配**：按 `devicePixelRatio`（并截断到 2）放大画布分辨率，避免雨丝在高分屏上发虚。
- **与三维渲染解耦**：雨幕是独立的 2D 循环，不参与 Cesium 的重绘判断；但要注意在 `requestRenderMode` 下三维本身仍需触发重绘（见第 7 章）。

**最终效果**：斜向雨丝连绵落下，间或整屏一闪，氛围拉满（见 `flood-effect-rain.png`）。

![雨幕与雷电特效](../images/flood-effect-rain.png)

### 5.6 后处理泛光（Bloom）

**渲染思路**：让高亮元素（路径流光、点位、水面高光）带上一圈柔和的光晕，增强科幻感。这类效果属于**全屏后处理**，不必自己手写，直接复用 Cesium 内置的泛光复合阶段。

**运用技术**：

- `viewer.scene.postProcessStages.bloom` 是 Cesium 场景**内置**的泛光阶段（默认关闭），直接开启并调参即可。
- 关键参数：`contrast`、`brightness`、`delta`、`sigma`、`stepSize`。

```js
function setupBloom() {
  bloomStage = viewer.scene.postProcessStages.bloom
  if (!bloomStage) return
  bloomStage.enabled = floodStore.render.bloom
  bloomStage.uniforms.contrast = 128
  bloomStage.uniforms.brightness = -0.3
  bloomStage.uniforms.delta = 1.0
  bloomStage.uniforms.sigma = 2.5
  bloomStage.uniforms.stepSize = 1.5
}
```

**实现难点**：

- **不要重复创建 Bloom 阶段**：早期尝试用 `scene.postProcessStages.add(new PostProcessStageLibrary.createBloomStage())` 新建一个名为 `czm_bloom` 的阶段，结果与内置阶段**重名**，触发 `DeveloperError`。**正确做法是直接复用场景内置的 `postProcessStages.bloom`**，改 `enabled` 与 uniforms 即可，零冲突。
- **参数容错**：不同 Cesium 版本对 composite uniforms 的可写性不一，因此对参数写入做 `try/catch` 保护，失败也不影响整体渲染。

**最终效果**：路径流光、易涝点、水面高光都带上了柔和光晕，画面「夜景感」更强。

![后处理泛光（Bloom）](../images/flood-effect-bloom.png)

### 5.7 疏散路径流光与方向箭头（自定义材质）

**渲染思路**：疏散路径不能只是一条静态线，而应能**表达方向**——即「从易涝点流向避难场所」。我们用一条**沿线循环滚动的箭头纹理**来实现「流光箭头」。

**运用技术**：

- **自定义 `MaterialProperty`**：实现 `PolylineTrailMaterialProperty`（`isConstant`、`definitionChanged`、`getType`、`getValue`、`equals`），其中 `getValue` 每帧返回随 `time` 变化的 uniforms。
- **GLSL fabric 材质**：注册一个名为 `PolylineTrail` 的材质，片元里用 `fract(st.s * repeat - time)` 采样箭头纹理，实现「沿 `s` 方向滚动」。

```js
source: `
  czm_material czm_getMaterial(czm_materialInput materialInput) {
    czm_material material = czm_getDefaultMaterial(materialInput);
    vec2 st = materialInput.st;
    vec4 colorImage = texture(image, vec2(fract(st.s * repeat - time), st.t));
    material.alpha = colorImage.a * color.a;
    material.diffuse = colorImage.rgb * color.rgb;
    return material;
  }`
```

- **纹理程序化生成**：箭头（雪佛龙）纹理用 canvas 现画，无需任何外部图片资源。
- **高度计算**：路径既要贴地又要高于水面，因此逐顶点取 `max(地形高程, 水位) + 偏移`：

```js
function routeHeightArray(coords, offset) {
  return coords.map(([lon, lat]) => {
    let h = Number(floodStore.data.waterLevel) || 0
    const th = bilinear(terrain.heights, size, ...lonLatToUnit(bbox, lon, lat))
    if (Number.isFinite(th)) h = Math.max(h, th)
    return h + offset
  })
}
```

**实现难点**：

- **材质注册的时机**：必须在创建使用该材质类型的属性**之前**调用 `Material._materialCache.addMaterial('PolylineTrail', { fabric, translucent })`，否则 Cesium 找不到材质类型会报错。
- **两条线的层叠**：路径由「半透明廊道底衬（`PolylineGlowMaterialProperty`）+ 流光箭头（`PolylineTrailMaterialProperty`）」叠加而成，颜色/透明度按是否选中动态调整，避免互相遮挡。
- **不可达的视觉区分**：当某易涝点在当前阈值下无法到达任何避难场所时，改用红色**虚线**（`PolylineDashMaterialProperty`），与实线流光形成明确对照。

**最终效果**：选中一条路径后，箭头沿线不断「跑向」避难场所，方向清晰；不可达路径为红色虚线（见 `flood-alt-route.png`）。

### 5.8 脉冲光环（点位/波纹）

**渲染思路**：起点、终点、水面波纹都需要「呼吸感」。用一个**不断放大并淡出**的光环 billboard 来统一表达。

**运用技术**：

- `billboard` + canvas 程序生成的圆环纹理。
- 尺寸与透明度用 `CallbackProperty` 动态返回，由 Cesium 渲染循环每帧求值；`disableDepthTestDistance: Infinity` 保证永远可见（不被地形遮挡）。

```js
function pulsingRing(image, cssColor, period = 2200) {
  const phase = () => ((performance.now() - start) % period) / period
  return {
    image,
    scale: new CallbackProperty(() => 0.55 + phase() * 1.2, false),
    color: new CallbackProperty(() => Color.fromCssColorString(cssColor).withAlpha((1 - phase()) * 0.85), false),
    verticalOrigin: VerticalOrigin.CENTER,
    disableDepthTestDistance: Number.POSITIVE_INFINITY
  }
}
```

**实现难点**：用 `CallbackProperty` 而非自己起定时器，是为了把「动画」交给 Cesium 的渲染循环统一步调，避免多套定时器各自为政、导致画面不同步或漏帧。

**最终效果**：易涝点起点、避难场所终点均带脉冲光环，水面有扩散波纹。

***

## 第 6 章 应急疏散路径规划

渲染之外，「推演什么」同样关键。疏散规划的入口是 `engine/routePlanner.js`。

### 6.1 路网图构建：交叉口共享节点

把示意路网离散成图。关键在**节点去重**：用「经纬度保留 7 位小数的字符串」作为节点 key，纵横通道在交点处坐标严格一致，因此会命中同一个节点，图天然连通。

```js
function nodeKey(lon, lat) {
  return `${lon.toFixed(7)},${lat.toFixed(7)}`
}
```

每条边的代价计算时，取两端点与中点的**最大水深**作为该路段的水深，并根据 `blockDepth` 标记是否阻断。

### 6.2 通行代价：三种策略

默认阈值参数：**风险水深 `riskDepth = 0.5 m`**、**阻断水深 `blockDepth = 0.8 m`**。三种策略都以「路段长度」为基础代价，再按水深调整：

- **风险评估（默认）**：`代价 = 长度 × (1 + (水深 / 风险水深)² × 2.5)`——水深越大代价越高。
- **最安全**：对水深施以更高次幂惩罚，`代价 = 长度 × (1 + (水深 / 风险水深)⁴ × 14 + 水深 / 0.5)`，重度规避积水。
- **最快通行**：按「涉水降速」建模，`速度 = max(0.12, 1 - 水深 / 阻断水深)`，`代价 = 长度 / 速度`。

任一策略下，**阻断路段（水深 > `blockDepth`）代价为 `Infinity`，不可通行**。

### 6.3 Dijkstra 搜索与路径回溯

起点（易涝点）先「吸附」到最近的路网节点——吸附打分里加入 `node.depth * 400` 与 `blocked` 巨额惩罚，避免吸附到深水或阻断节点。随后跑 Dijkstra，**遇到任一避难场所节点即收敛**，再回溯 `prev` 链得到可渲染的坐标链、距离、沿途最大水深与目标场所。

```js
const score = haversineMeters(startLon, startLat, node.lon, node.lat)
            + node.depth * 400 + (node.blocked ? 1e7 : 0)
```

### 6.4 三种备选方案

`planRouteAlternatives` 对同一个易涝点分别用三种代价各跑一次 Dijkstra，产出「最短距离 / 最安全 / 最快通行」三套方案，供 UI 对比（见 `flood-alt-route.png`）。这也是本 Demo 里「多路径对比」能力的来源。

***

## 第 7 章 交互与多视图联动

### 7.1 时间轴水位演进

「水位上涨」动画并不需要逐帧重算全流程：把水位从 `terrain.min`（不淹没）线性演进到峰值，用 `requestAnimationFrame` 驱动 `progress`，并以 **90ms 节流**触发 `refreshSimulation`。由于地形已采样，重算只是「水位 → 淹没 → 路径」的纯计算，因此能边播边算、丝滑演进。

```js
function applyTimelineFrame(force) {
  const now = performance.now()
  if (force || now - timelineLastRefresh >= 90) {  // 节流重算
    timelineLastRefresh = now
    refreshSimulation()
  }
}
```

时间轴还支持播放/暂停、拖动进度、倍速（0.5×–3×）。

![时间轴水位演进](../images/flood-timeline.png)

### 7.2 三维点选拾取

用 `ScreenSpaceEventHandler` 监听 `LEFT_CLICK`：先 `scene.pick` 尝试命中易涝点实体（id 以 `fp-` 开头），命中则选中该点；否则用 `camera.getPickRay` + `globe.pick` 求交得到地表经纬度，再用**双线性插值**在该点读取地形高程与积水深度，右侧侧栏即时显示「经度 / 纬度 / 地形高程 / 积水深度」与严重程度。

![三维点选拾取查询](../images/flood-point-pick.png)

### 7.3 重现期情景对比

`refreshComparison` 用**同一份地形**，把 5 档重现期降雨量各自快速推演一遍，输出「情景 / 降雨 / 水位 / 淹没面积 / 最大水深」对比表。切换左侧「重现期情景」下拉即可加载对应工况，当前工况在表中高亮。

实测对比（同一地形、不同重现期）：

| 情景 | 降雨 | 淹没面积 | 最大水深 |
| --- | --- | --- | --- |
| 10 年一遇 | 40 mm | 约 162 Ha | — |
| 100 年一遇 | 86 mm | 约 312 Ha | — |

即降雨量翻倍量级，淹没面积接近翻倍，符合「大重现期 → 大范围淹没」的预期。

![重现期情景对比（100 年一遇）](../images/flood-return-period.png)

### 7.4 图层开关联动

10 个图层开关（倾斜实景、淹没水面、疏散路网、避难场所、易涝点、疏散路径、疏散分区、雨幕雷电、水面流场、泛光）通过 `watch` 监听 `floodStore.render.*`，直接切换对应数据源/图元的 `show`，并联动启动/停止流场与雨幕的动画循环。

***

## 第 8 章 工程难点复盘（踩坑记录）

这一章记录几个真实踩过的坑，供同样在做「Vue + Cesium」的读者参考。

### 8.1 最隐蔽的坑：Vue 响应式代理让 Cesium 渲染崩溃

**现象**：页面运行后控制台反复报错，且一旦出现就「Rendering has stopped」——三维场景彻底停止渲染：

```
TypeError: Cannot read properties of undefined (reading 'rectangles')
    at findMaxLevelFromNode (...)
    at TileAvailability.computeMaximumLevelAtPosition (...)
    at ArcGISTiledElevationTerrainProvider.getTileDataAvailable (...)
```

**根因**：为了统一管理状态，曾把 Cesium 的 `Viewer` 和 `TerrainProvider` 放进了 Vue 的 `reactive(...)` store。但 `reactive` 会对对象做**深层 Proxy**，而 Cesium 的地形可用性遍历（`TileAvailability.findMaxLevelFromNode`）内部依赖**引用相等**来判断是否到达父节点（`node !== stopNode`）。对象被 Proxy 包装后引用比较失效，遍历一路向上走到 `undefined`，于是读 `undefined.rectangles` 抛错。

**为什么难发现**：它并非必然崩溃——只有当地形瓦片加载触发该遍历路径时才复现，且错误发生在 Cesium 内部，堆栈里完全没有业务代码。

**解决方案**：**Cesium 对象绝不进入 Vue 响应式代理**，用 `markRaw` 标记后存入 store：

```js
import { markRaw, reactive } from 'vue'

export function setViewer(viewer) {
  floodStore.viewer = viewer ? markRaw(viewer) : null
  floodStore.runtime.viewerReady = Boolean(viewer)
}
export function setTerrainProvider(terrainProvider) {
  floodStore.data.terrainProvider = terrainProvider ? markRaw(terrainProvider) : null
}
```

**一个隐藏副作用**：被代理的地形 provider 不仅会让渲染崩溃，还会让 `sampleTerrainMostDetailed` 采样失败，从而**静默回退到合成地形**——也就是说，不修这个 bug，Demo 表面上「能跑」，但用的是假的兜底地形。修复后，地形来源标签才稳定显示为「开源地形服务」。

### 8.2 雨幕 canvas 卡在 1×1

`v-show` 控制的 canvas 在首次启动动画时可能尚未布局，尺寸读到 0。解决：把 `resizeRain()` 放到**下一帧**执行（见 5.5）。这是一个「看起来能过、实则什么都画不出来」的典型坑。

### 8.3 泛光阶段重名导致 DeveloperError

自己 `createBloomStage()` 新建的泛光阶段与场景内置阶段**同名** `czm_bloom`，冲突报错。解决：**直接复用** `scene.postProcessStages.bloom`，只改 `enabled` 与 uniforms（见 5.6）。

### 8.4 贴地要素穿模

淹没水面、疏散路网、分区色块都涉及「贴地」。解决：路网/水面用 `clampToGround` 或抬高到水位之上、分区用 `GroundPrimitive`，并全局开启 `globe.depthTestAgainstTerrain = true`。

***

## 附：常见问题排查（FAQ）

上手过程中最常遇到的几个问题及排查方向：

- **页面进入后地形没起伏 / 一片空白**：多为网络无法访问开源地形服务。看控制栏的「地形来源」标签即可判断——显示「开源地形服务」表示采样成功；显示「解析式兜底」表示已自动回退到合成地形（功能仍可用，但地貌非真实）。
- **倾斜实景 3D Tiles 加载不出来**：该源为第三方演示服务，可用性不保证。失败累计达阈值会自动关闭该图层并在界面提示，属预期行为，不影响淹没 / 疏散功能。
- **看不到雨幕 / 泛光没效果**：确认左侧对应图层开关（「雨幕雷电」「泛光」）已打开；雨幕是独立 canvas 图层，首次启动需等一帧完成布局。
- **三维场景突然停止渲染（Rendering has stopped）**：几乎都是 Cesium 对象被放进了 Vue 响应式代理，见 8.1 的 `markRaw` 修复。
- **想换个区域演示**：改 `floodStore.js` 的 `SCENE.center / halfExtent / gridSize` 即可，见 3.7。
