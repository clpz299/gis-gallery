const { contextBridge, ipcRenderer } = require('electron')

contextBridge.exposeInMainWorld('eFenceApi', {
  isElectron: true,

  getPaths: () => ipcRenderer.invoke('app:getPaths'),

  saveFence: (geojson) => ipcRenderer.invoke('fence:save', { geojson }),
  loadFence: () => ipcRenderer.invoke('fence:load'),
  exportAlarms: (alarms) => ipcRenderer.invoke('alarms:export', { alarms }),

  setFence: (payload) => ipcRenderer.invoke('engine:setFence', payload),
  evaluateBatch: (payload) => ipcRenderer.invoke('engine:evaluateBatch', payload)
})

