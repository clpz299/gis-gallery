const path = require('node:path')
const fs = require('node:fs/promises')

const { app, BrowserWindow, ipcMain, dialog } = require('electron')

const userDataDirName = 'electronic-fence-demo'

function getUserDataBaseDir() {
  return path.join(app.getPath('userData'), userDataDirName)
}

async function ensureDir(dir) {
  await fs.mkdir(dir, { recursive: true })
}

function createWindow() {
  const preloadPath = path.join(__dirname, '..', 'preload', 'index.cjs')

  const win = new BrowserWindow({
    width: 1440,
    height: 900,
    backgroundColor: '#0b1220',
    webPreferences: {
      contextIsolation: true,
      nodeIntegration: false,
      preload: preloadPath
    }
  })

  const devServerUrl = process.env.VITE_DEV_SERVER_URL
  if (devServerUrl) {
    win.loadURL(devServerUrl)
    if (process.env.ELECTRON_OPEN_DEVTOOLS === '1') {
      win.webContents.openDevTools({ mode: 'detach' })
    }
  } else {
    const indexHtml = path.join(__dirname, '..', '..', 'dist', 'index.html')
    win.loadFile(indexHtml)
  }

  return win
}

let engineService = null

async function getEngineService() {
  if (engineService) return engineService

  const { createEngineService } = await import('./service.mjs')
  engineService = createEngineService()
  return engineService
}

async function saveJsonToFile(defaultFileName, content) {
  const baseDir = getUserDataBaseDir()
  await ensureDir(baseDir)

  const { canceled, filePath } = await dialog.showSaveDialog({
    title: '保存',
    defaultPath: path.join(baseDir, defaultFileName),
    filters: [{ name: 'GeoJSON / JSON', extensions: ['geojson', 'json'] }]
  })

  if (canceled || !filePath) {
    return { ok: false, message: '用户取消保存' }
  }

  await fs.writeFile(filePath, JSON.stringify(content, null, 2), 'utf-8')
  return { ok: true, path: filePath }
}

async function readJsonFromFile() {
  const baseDir = getUserDataBaseDir()
  await ensureDir(baseDir)

  const { canceled, filePaths } = await dialog.showOpenDialog({
    title: '打开',
    defaultPath: baseDir,
    properties: ['openFile'],
    filters: [{ name: 'GeoJSON / JSON', extensions: ['geojson', 'json'] }]
  })

  if (canceled || !filePaths?.length) {
    return { ok: false, message: '用户取消打开' }
  }

  const filePath = filePaths[0]
  const raw = await fs.readFile(filePath, 'utf-8')
  const json = JSON.parse(raw)
  return { ok: true, path: filePath, json }
}

function registerIpc() {
  ipcMain.handle('app:getPaths', async () => {
    const baseDir = getUserDataBaseDir()
    await ensureDir(baseDir)
    return { userData: baseDir }
  })

  ipcMain.handle('fence:save', async (_evt, payload) => {
    return saveJsonToFile('fence.geojson', payload?.geojson ?? null)
  })

  ipcMain.handle('fence:load', async () => {
    return readJsonFromFile()
  })

  ipcMain.handle('alarms:export', async (_evt, payload) => {
    return saveJsonToFile('alarms.json', payload?.alarms ?? [])
  })

  ipcMain.handle('engine:setFence', async (_evt, payload) => {
    const svc = await getEngineService()
    return svc.setFence(payload)
  })

  ipcMain.handle('engine:evaluateBatch', async (_evt, payload) => {
    const svc = await getEngineService()
    return svc.evaluateBatch(payload)
  })
}

app.whenReady().then(() => {
  registerIpc()
  createWindow()

  app.on('activate', function () {
    if (BrowserWindow.getAllWindows().length === 0) createWindow()
  })
})

app.on('window-all-closed', function () {
  if (process.platform !== 'darwin') app.quit()
})
