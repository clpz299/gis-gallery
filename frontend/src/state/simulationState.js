import { reactive } from 'vue'

export const simulationState = reactive({
  bbox: {
    applied: [104.1833, 30.0667, 104.8833, 30.65]
  },
  scenarioId: '',
  data: {
    localGeoTiffPath: '',
    flowModel: 'D8',
    imageryZoom: 16,
    imageryFormat: 'png',
    imageryTileUrl: ''
  },
  hydro: {
    waterLevelM: 0,
    flowSpeedMS: 0.03,
    dtSeconds: 30
  },
  pollution: {
    steps: 240,
    diffusion: 0.35,
    decay: 0.0,
    frameStride: 4,
    resolution: 1024,
    sigmaMeters: 350,
    peak: 1.0,
    clampMax: 1.0,
    mapMode: 'log',
    mapParam: 8.0,
    noiseStrength: 0.35,
    sourcesText:
      '104.28023673737653,30.303062238920944,1.0\n' +
      '104.288553256341,30.2898224792943,1.0\n' +
      '104.288553256341,30.2898224792943,1.0'
  },
  render: {
    waterPipelineMode: 'auto',
    showTerrain: true,
    showImagery: true,
    showWater: true,
    useWaterMask: true,
    showFlowEffect: true,
    showPollutionOverlay: true,
    waveAmpM: 30,
    waveLenM: 90,
    waveSpeed: 0.3,
    pollutionStrength: 1.0
  },
  debug: {
    inletsText: '104.40,30.56',
    outletsText: '104.29,30.40',
    logs: [],
    showPerf: true
  }
})
