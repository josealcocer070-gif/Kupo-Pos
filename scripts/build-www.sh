#!/usr/bin/env bash
# Arma www/ (la carpeta que Capacitor empaqueta en el APK) a partir de los
# archivos web del repo. La app Android arranca en la versión móvil
# (movil.html), que es la que usan los clientes en el celular.
# No modifica index.html, movil.html ni admin.html del repo.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
rm -rf "$ROOT/www"
mkdir -p "$ROOT/www"

# Entrada de la app: la versión móvil, copiada como index.html.
cp "$ROOT/movil.html" "$ROOT/www/index.html"
cp "$ROOT/movil.html" "$ROOT/www/movil.html"
cp "$ROOT/admin.html" "$ROOT/www/admin.html"
# La versión de PC queda disponible dentro de la app como escritorio.html.
cp "$ROOT/app.html" "$ROOT/www/escritorio.html"
cp "$ROOT/manifest.json" "$ROOT/www/manifest.json"
cp "$ROOT/manifest-movil.json" "$ROOT/www/manifest-movil.json"
cp "$ROOT/sw.js" "$ROOT/www/sw.js"
cp "$ROOT/publicidad.html" "$ROOT/www/publicidad.html"
cp "$ROOT/activar.html" "$ROOT/www/activar.html"
# index.html y movil.html cargan Supabase con <script src="supabase.min.js"> (relativo): sin este archivo en www/ la app depende del respaldo por CDN para crear el cliente (v214). En CI el archivo está en la raíz del checkout.
cp "$ROOT/supabase.min.js" "$ROOT/www/supabase.min.js"

# "Ver versión PC" debe abrir la copia de escritorio, no volver a la entrada móvil.
python3 - "$ROOT/www/index.html" <<'PY'
import sys
p = sys.argv[1]
s = open(p, encoding='utf-8').read()
s = s.replace('href="app.html"', 'href="escritorio.html"')
open(p, 'w', encoding='utf-8').write(s)
PY

echo "www/ listo: $(ls "$ROOT/www")"
