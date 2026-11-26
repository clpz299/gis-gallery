# 电子围栏 Demo（Electron + Vue3 + Cesium + Turf.js）

这是一个独立可运行的电子围栏演示项目，基于 Electron + Vue 3 + Cesium + Turf.js 实现三维围栏展示、轨迹回放、空间规则判断与告警输出，既可作为桌面端 Demo，也可构建为 Web 静态站点。

## 技术栈

- Electron：桌面应用壳、文件读写、主进程规则服务
- Vue 3 + TypeScript：界面与交互逻辑
- Cesium：三维地图、围栏护盾、人员与告警可视化
- Turf.js：围栏缓冲区、允许区、距离与空间关系计算
- Vite + vite-plugin-cesium：开发与构建

## 功能介绍

- 支持绘制、导入、导出电子围栏 GeoJSON
- 支持多人轨迹回放、时间轴拖拽、倍速播放
- 支持围栏区、缓冲区、允许区三层空间判定
- 支持基于上一帧/当前帧的进出围栏事件识别
- 支持准入时间、距离阈值、告警去重等规则计算
- 支持三维围栏护盾、边界流光、人员状态与告警点联动展示
- 支持 Electron 导出围栏与告警数据，也支持 Web 端本地导入导出

## 运行方式

环境要求：

- Node.js >= 18
- npm >= 9

安装依赖：

```bash
cd single-demos/electronic-fence-electron-maplibre
npm install
```

启动桌面开发模式：

```bash
npm run dev
```

仅启动 Web 开发环境：

```bash
npm run dev:web
```

说明：

- 开发脚本会自动清理 Vite 缓存并释放 `5173` 端口，避免 Electron 继续加载旧产物
- 开发服务固定使用 `http://127.0.0.1:5173`

## 打包方式

构建渲染层：

```bash
npm run build
```

构建 Web 静态包：

```bash
npm run build:web
```

输出目录：`dist-web/`

构建 Electron 安装包：

```bash
npm run build:electron
```

输出目录：`release/`

当前已配置的目标格式：

- macOS: `dmg`
- Windows: `nsis`
- Linux: `AppImage`

## 示例数据

- 围栏：`public/data/fence.demo.geojson`
- 轨迹：`public/data/trajectory.demo.geojson`

## 在数字孪生中的价值

这个项目可以作为数字孪生场景中的“时空监管组件”原型，用来承接人员、车辆、设备等对象的实时位置监测与规则联动。它的核心价值不在于单纯画一个围栏，而在于把三维场景展示、轨迹回放、空间计算和事件告警串成一个完整闭环，适合用于园区安防、厂区作业监管、重点区域准入控制、应急演练复盘等场景验证。
