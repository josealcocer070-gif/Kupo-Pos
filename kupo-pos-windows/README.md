# KUPO POS para Windows

App instalable de Windows (Electron) que reemplaza el lanzador
`--kiosk-printing`. **Sin publicar**: falta revisión de Lalo y prueba
en PC real antes de subirla a kupopos.com.

## Cómo funciona

- Abre `https://kupopos.com/app.html` en ventana propia, sin
  Chrome/Edge. Las actualizaciones del POS llegan solas al abrir,
  porque siempre carga la versión de kupopos.com.
- Activar/recuperar licencia: mismo flujo web (`kupopos.com/activar`)
  dentro de la app, sistema nuevo con sincronizador integrado. La
  sesión de la licencia queda guardada en la app
  (partición `persist:kupo-pos`), no se borra al cerrar.
- Impresión silenciosa: `imprimirHTMLSilencioso()` de app.html se
  redirige al puente nativo (`src/preload.js` → `src/main.js`), que
  imprime el mismo HTML del ticket/corte directo en la impresora
  predeterminada de Windows, sin ventana de imprimir. La térmica USB
  debe estar como impresora predeterminada (58 o 80 mm según
  `ticketConfig.papel`).
- Una sola instancia, icono KUPO POS original, acceso directo en
  escritorio y menú inicio (instalador NSIS en español).

## Generar el instalador .exe

Este entorno es Linux sin Wine/NSIS: aquí no se compila el .exe.
Se genera en GitHub Actions con Windows real:

1. Copiar esta carpeta al repo (conservando
   `.github/workflows/build-windows.yml` en la raíz del repo).
2. Correr el workflow **Build Windows (KUPO POS)** a mano
   (workflow_dispatch).
3. Descargar el instalador del release `windows-latest`.

En una PC Windows con Node 20: `npm install && npm run dist`
deja el instalador en `dist/`.

## Prueba en PC real (pendiente)

1. Instalar en la Dell de Oxxito o la NCR de Palizada, sin quitar
   el lanzador actual (conviven).
2. Abrir, recuperar la licencia ya activa con PIN del dueño
   (sin crear dueño nuevo), confirmar productos y ventas.
3. Venta de prueba: ticket directo sin ventana, corte desglosado,
   abrir cajón.
4. Cerrar y reabrir: sesión viva, sin pedir activar otra vez.
5. Solo con el visto bueno de Lalo se sube el botón de descarga
   a kupopos.com.

## Límites conocidos

- El botón «Abrir cajón» por WebUSB y la etiquetadora TSPL siguen
  como hoy; no se tocaron en esta primera versión.
- «Probar impresión» de app.html abre ventana nueva; en la app
  queda dentro de la misma ventana. El ticket real de venta y el
  corte sí van por impresión silenciosa.
- El instalador no lleva firma digital: Windows puede mostrar
  «Windows protegió tu PC» la primera vez (Más información →
  Ejecutar de todas formas).
