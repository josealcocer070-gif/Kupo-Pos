#!/usr/bin/env bash
# Arma www/ para el APK KUPO Inventario (Lalo 2026-11-30): la app arranca
# directo en el Inventario (inventario.html), sin pasar por el POS.
# No modifica index.html, movil.html, admin.html, kiosco.html ni inventario.html del repo.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
rm -rf "$ROOT/www"
mkdir -p "$ROOT/www"

# Entrada de la app: el Inventario, copiado como index.html.
cp "$ROOT/inventario.html" "$ROOT/www/index.html"
cp "$ROOT/inventario.html" "$ROOT/www/inventario.html"
# inventario.html carga Supabase con <script src="supabase.min.js"> (relativo, sin
# respaldo por CDN): sin este archivo en www/ el Inventario no leería ni
# guardaría productos. En CI el archivo está en la raíz del checkout.
cp "$ROOT/supabase.min.js" "$ROOT/www/supabase.min.js"
# Escáner de códigos (html5-qrcode 2.3.8): inventario.html lo carga con
# <script src="html5-qrcode.min.js"> (relativo, sin CDN): sin este archivo en
# www/ la cámara no escanearía en el APK aunque hubiera internet.
cp "$ROOT/html5-qrcode.min.js" "$ROOT/www/html5-qrcode.min.js"
cp "$ROOT/manifest.json" "$ROOT/www/manifest.json"
cp "$ROOT/manifest-movil.json" "$ROOT/www/manifest-movil.json"
cp "$ROOT/sw.js" "$ROOT/www/sw.js"

# inventario.html no tiene enlaces href="index.html", así que no lleva el parche
# que el script de Admin aplica a admin.html (no hay nada que redirigir).

echo "www/ listo: $(ls "$ROOT/www")"
