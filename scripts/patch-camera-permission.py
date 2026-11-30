#!/usr/bin/env python3
# Agrega el permiso de cámara al AndroidManifest generado por `npx cap add android`.
# El Inventario escanea con la cámara (html5-qrcode / getUserMedia); sin este
# permiso declarado el WebView no puede abrir la cámara y el escaneo falla.
# Se corre en CI después de `npx cap add android` y antes de compilar.
# Idempotente: si el permiso ya está, no toca nada.
import sys
from pathlib import Path

MANIFEST = Path("android/app/src/main/AndroidManifest.xml")
PERMISO = '<uses-permission android:name="android.permission.CAMERA" />'
FEATURE = '<uses-feature android:name="android.hardware.camera" android:required="false" />'


def main():
    if not MANIFEST.exists():
        print("No existe", MANIFEST, file=sys.stderr)
        return 1
    s = MANIFEST.read_text(encoding="utf-8")
    if "android.permission.CAMERA" in s:
        print("Permiso de cámara ya presente, sin cambios.")
        return 0
    ancla = "<application"
    if ancla not in s:
        print("No se encontró <application en el manifest", file=sys.stderr)
        return 1
    s2 = s.replace(ancla, PERMISO + "\n    " + FEATURE + "\n    " + ancla, 1)
    MANIFEST.write_text(s2, encoding="utf-8")
    print("Permiso de cámara agregado al AndroidManifest.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
