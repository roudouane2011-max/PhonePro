const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('electronAPI', {
  platform: process.platform,
  printThermalReceipt: (options) => ipcRenderer.invoke('print-thermal', options)
});
