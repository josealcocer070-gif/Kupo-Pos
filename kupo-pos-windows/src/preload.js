// Puente seguro entre la página KUPO POS y la app de Windows.
// Solo expone imprimir ticket/corte en silencio; nada más.
const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('kupoWindows', {
  esAppWindows: true,
  imprimirHTML: (titulo, htmlCuerpo, papel) =>
    ipcRenderer.invoke('kupo:imprimir-html', { titulo, htmlCuerpo, papel }),
  impresoras: () => ipcRenderer.invoke('kupo:impresoras')
});
