const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('miniSWG', {
  getOS: () => ipcRenderer.invoke('get-os'),
  checkDocker: () => ipcRenderer.invoke('check-docker'),
  checkGit: () => ipcRenderer.invoke('check-git'),
  installDocker: () => ipcRenderer.invoke('install-docker'),
  downloadRelease: (data) => ipcRenderer.invoke('download-release', data),
  generateCA: (data) => ipcRenderer.invoke('generate-ca', data),
  writeEnv: (data) => ipcRenderer.invoke('write-env', data),
  startStack: (data) => ipcRenderer.invoke('start-stack', data),
  openURL: (url) => ipcRenderer.invoke('open-url', url),
  showSaveDialog: () => ipcRenderer.invoke('show-save-dialog'),
  onInstallProgress: (callback) => {
    ipcRenderer.on('install-progress', (event, data) => callback(data));
  },
  removeInstallProgressListener: () => {
    ipcRenderer.removeAllListeners('install-progress');
  },
});
