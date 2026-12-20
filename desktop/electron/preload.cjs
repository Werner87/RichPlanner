const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('richplanner', {
  getBackendInfo: () => ipcRenderer.invoke('backend:info'),
  pickFile: (kind) => ipcRenderer.invoke('dialog:pickFile', kind),
  saveBackupPath: () => ipcRenderer.invoke('dialog:saveBackup'),
  restartBackend: () => ipcRenderer.invoke('backend:restart'),
  getAppVersion: () => ipcRenderer.invoke('app:version'),
  checkForUpdate: () => ipcRenderer.invoke('update:check'),
  downloadUpdate: () => ipcRenderer.invoke('update:download'),
  installUpdate: () => ipcRenderer.invoke('update:install'),
  // Download progress in percent; returns a function that stops listening.
  onUpdateProgress: (listener) => {
    const handler = (_event, percent) => listener(percent);
    ipcRenderer.on('update:progress', handler);
    return () => ipcRenderer.removeListener('update:progress', handler);
  },
});
