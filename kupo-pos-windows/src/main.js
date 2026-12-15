// KUPO POS para Windows (Electron)
// - Abre el POS de kupopos.com en ventana propia, sin Chrome/Edge.
//   Al cargar siempre de kupopos.com, las actualizaciones del POS
//   llegan solas al abrir (igual que hoy en el navegador).
// - Activar/recuperar licencia: el mismo flujo web (kupopos.com/activar)
//   dentro de la app; la sesión de la licencia queda guardada en la
//   app (misma partición), con el sincronizador integrado.
// - Impresión silenciosa: la página manda el HTML del ticket/corte por
//   el puente (preload) y aquí se imprime directo en la impresora
//   predeterminada de Windows, SIN ventana de imprimir y sin depender
//   de --kiosk-printing ni de que Edge/Chrome estén cerrados.
const { app, BrowserWindow, ipcMain, shell, dialog } = require('electron');
const path = require('path');

const URL_POS = 'https://kupopos.com/app.html';
const ORIGENES_PERMITIDOS = ['https://kupopos.com'];

let ventana = null;

// Una sola instancia: doble clic en el icono trae la ventana al frente.
if (!app.requestSingleInstanceLock()) {
  app.quit();
} else {
  app.on('second-instance', () => {
    if (ventana) {
      if (ventana.isMinimized()) ventana.restore();
      ventana.focus();
    }
  });
  app.whenReady().then(crearVentana);
}

function crearVentana() {
  ventana = new BrowserWindow({
    width: 1280,
    height: 800,
    minWidth: 900,
    minHeight: 600,
    title: 'KUPO POS',
    icon: path.join(__dirname, '..', 'build', 'icon.png'),
    autoHideMenuBar: true,
    backgroundColor: '#0b4a6e',
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      // La sesión de la licencia (activar/recuperar) vive en esta
      // partición persistente: no se borra al cerrar la app.
      partition: 'persist:kupo-pos'
    }
  });
  ventana.maximize();
  ventana.loadURL(URL_POS);

  // Enlaces externos (WhatsApp, manuales fuera del dominio) van al
  // navegador del sistema; el POS y /activar quedan dentro de la app.
  ventana.webContents.setWindowOpenHandler(({ url }) => {
    if (ORIGENES_PERMITIDOS.some((o) => url.startsWith(o))) {
      ventana.loadURL(url);
    } else {
      shell.openExternal(url);
    }
    return { action: 'deny' };
  });
  ventana.webContents.on('will-navigate', (evento, url) => {
    if (!ORIGENES_PERMITIDOS.some((o) => url.startsWith(o))) {
      evento.preventDefault();
      shell.openExternal(url);
    }
  });

  // Sin internet al abrir: pantalla clara con reintento, sin perder
  // la sesión guardada.
  ventana.webContents.on('did-fail-load', (_e, codigo, _desc, url) => {
    if (codigo === -3) return; // navegación cancelada, no es error
    if (url && url.startsWith('data:')) return;
    ventana.loadURL('data:text/html;charset=utf-8,' + encodeURIComponent(paginaSinInternet()));
  });

  // Redirige la impresión de la página a la impresión silenciosa:
  // imprimirHTMLSilencioso() de app.html usa un iframe + print(), que
  // en Windows abre la ventana de imprimir. Aquí se reemplaza por el
  // puente nativo: mismo HTML del ticket, impresora predeterminada,
  // sin ventana. Se reinyecta en cada carga (app.html y /activar).
  ventana.webContents.on('did-finish-load', () => {
    ventana.webContents.executeJavaScript(SCRIPT_PUENTE_IMPRESION).catch(() => {});
  });

  ventana.on('closed', () => { ventana = null; });
}

const SCRIPT_PUENTE_IMPRESION = `
(function () {
  if (!window.kupoWindows || window.__kupoPuenteWindows) return;
  window.__kupoPuenteWindows = true;
  window.imprimirHTMLSilencioso = function (titulo, htmlCuerpo) {
    var papel = '80 mm';
    try { if (typeof ticketConfig !== 'undefined' && ticketConfig.papel) papel = ticketConfig.papel; } catch (e) {}
    window.kupoWindows.imprimirHTML(titulo, htmlCuerpo, papel).then(function (r) {
      if (!r || !r.ok) {
        try { toast('No salió el ticket: revisa que la impresora esté encendida y como predeterminada. El ticket quedó en Reimprimir.'); } catch (e) {}
      }
    }).catch(function () {});
    return true;
  };
})();
`;

function paginaSinInternet() {
  return `<!DOCTYPE html><html lang="es"><head><meta charset="UTF-8">
  <title>KUPO POS</title><style>body{font-family:Segoe UI,Arial,sans-serif;background:#0b4a6e;color:#fff;
  display:flex;flex-direction:column;align-items:center;justify-content:center;height:100vh;margin:0;text-align:center}
  button{background:#F5B800;border:0;border-radius:12px;padding:14px 28px;font-size:17px;font-weight:700;cursor:pointer}</style></head>
  <body><h1>KUPO POS</h1><p>No hay conexión a internet.<br>Tus ventas y tu licencia están guardadas en esta computadora.</p>
  <button onclick="location.href='${URL_POS}'">Reintentar</button></body></html>`;
}

// Impresión silenciosa del HTML del ticket/corte en la impresora
// predeterminada de Windows (la térmica USB debe estar como
// predeterminada, igual que hoy con el lanzador).
ipcMain.handle('kupo:imprimir-html', async (_evento, { titulo, htmlCuerpo, papel }) => {
  const es58 = papel === '58 mm';
  const html = '<!DOCTYPE html><html lang="es"><head><meta charset="UTF-8"><title>' +
    String(titulo || 'Ticket') + '</title><style>@page{size:' +
    (es58 ? '58mm 297mm' : '80mm 297mm') + ';margin:0}' +
    'body{font-family:monospace;text-align:center;width:' + (es58 ? '48mm' : '72mm') +
    ';margin:0;font-size:' + (es58 ? '12px' : '13px') + ';color:#111}' +
    '.t-line{display:flex;justify-content:space-between}.t-centro{text-align:center}' +
    '.t-total{font-weight:700;font-size:' + (es58 ? '14px' : '15px') + '}' +
    '.t-titulo{font-weight:700;font-size:' + (es58 ? '14px' : '16px') + '}' +
    'hr{border-top:1px dashed #999}</style></head><body>' + htmlCuerpo + '</body></html>';

  const oculta = new BrowserWindow({
    show: false,
    webPreferences: { partition: 'persist:kupo-pos' }
  });
  try {
    await oculta.loadURL('data:text/html;charset=utf-8,' + encodeURIComponent(html));
    const resultado = await new Promise((resolve) => {
      oculta.webContents.print({
        silent: true,               // sin ventana de imprimir
        printBackground: true,
        deviceName: '',             // impresora predeterminada de Windows
        pageSize: { width: es58 ? 58000 : 80000, height: 297000 }, // micras
        margins: { marginType: 'none' }
      }, (ok, motivo) => resolve({ ok, motivo: motivo || '' }));
    });
    return resultado;
  } catch (e) {
    return { ok: false, motivo: String(e && e.message || e) };
  } finally {
    if (!oculta.isDestroyed()) oculta.close();
  }
});

ipcMain.handle('kupo:impresoras', async () => {
  if (!ventana) return [];
  const lista = await ventana.webContents.getPrintersAsync();
  return lista.map((p) => ({ nombre: p.name, predeterminada: !!p.isDefault }));
});

app.on('window-all-closed', () => app.quit());
