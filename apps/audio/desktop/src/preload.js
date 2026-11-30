/* Bridge between the main process and the renderer.
 *
 * contextIsolation is on, node integration and the sandbox are not relaxed, so
 * this is the renderer's entire reach. It is ALSO the contract self-updated
 * renderers depend on: add functions freely, never change or remove one.
 */
'use strict';

const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('pintland', {
  version: process.env.PINTLAND_VERSION || null,
  platform: process.platform,

  getConfig: () => ipcRenderer.invoke('pintland:getConfig'),
  setConfig: (patch) => ipcRenderer.invoke('pintland:setConfig', patch),
  openExternal: (url) => ipcRenderer.send('pintland:openExternal', url),
  playbackStarted: () => ipcRenderer.send('pintland:playbackStarted'),

  // pairing
  startClipboardWatch: () => ipcRenderer.send('pintland:startClipboardWatch'),
  stopClipboardWatch: () => ipcRenderer.send('pintland:stopClipboardWatch'),
  submitPairingCode: (raw) => ipcRenderer.invoke('pintland:submitPairingCode', raw),

  // media: always played from the local cache
  ensureMedia: (track, priority) => ipcRenderer.invoke('pintland:ensureMedia', track, priority),
  evictMedia: (track) => ipcRenderer.invoke('pintland:evictMedia', track),
  cacheStats: () => ipcRenderer.invoke('pintland:cacheStats'),
  setCacheLimitMb: (mb) => ipcRenderer.send('pintland:setCacheLimitMb', mb),

  // self-update
  appInfo: () => ipcRenderer.invoke('pintland:appInfo'),
  offerUpdate: (desc) => ipcRenderer.invoke('pintland:offerUpdate', desc),
  applyUpdate: () => ipcRenderer.invoke('pintland:applyUpdate'),
  rendererReady: () => ipcRenderer.send('pintland:rendererReady'),
  onUpdateStaged: (cb) => ipcRenderer.on('pintland:updateStaged', (_e, v) => cb(v)),

  onConfig: (cb) => ipcRenderer.on('pintland:config', (_e, cfg) => cb(cfg)),
  onReconnect: (cb) => ipcRenderer.on('pintland:reconnect', () => cb()),
});
