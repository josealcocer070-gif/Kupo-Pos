#!/usr/bin/env python3
# Firebase push en KUPO Admin: prepara lo que el build de Android necesita.
# Se corre en CI después de `npx cap add android` y antes de compilar.
# 1) Escribe android/app/google-services.json desde el secreto
#    GOOGLE_SERVICES_JSON (el build.gradle de Capacitor aplica solo el plugin
#    de Google Services si ese archivo existe; sin él, el push no funciona).
# 2) Genera el icono blanco de la notificación (una "K" blanca sobre
#    transparente) en res/drawable/ic_push.png.
# 3) Declara ese icono en el AndroidManifest como icono por defecto de las
#    notificaciones de Firebase (sin esto Android muestra un cuadro blanco).
# Idempotente: si todo ya está, no toca nada. Sin el secreto, falla claro.
import json
import os
import sys
from pathlib import Path

RAIZ = Path("android")
MANIFEST = RAIZ / "app/src/main/AndroidManifest.xml"
GS_JSON = RAIZ / "app/google-services.json"
ICONO = RAIZ / "app/src/main/res/drawable/ic_push.png"
META = ('<meta-data android:name="com.google.firebase.messaging.default_notification_icon" '
        'android:resource="@drawable/ic_push" />')


def escribir_google_services():
    contenido = os.environ.get("GOOGLE_SERVICES_JSON", "").strip()
    if not contenido:
        print("Falta el secreto GOOGLE_SERVICES_JSON (vacío).", file=sys.stderr)
        return False
    try:
        datos = json.loads(contenido)
    except json.JSONDecodeError as e:
        print("GOOGLE_SERVICES_JSON no es JSON válido: %s" % e, file=sys.stderr)
        return False
    if datos.get("project_info", {}).get("project_id") != "kupo-pos":
        print("GOOGLE_SERVICES_JSON no es del proyecto kupo-pos.", file=sys.stderr)
        return False
    GS_JSON.parent.mkdir(parents=True, exist_ok=True)
    GS_JSON.write_text(contenido if contenido.endswith("\n") else contenido + "\n",
                       encoding="utf-8")
    print("google-services.json escrito (%d bytes)." % GS_JSON.stat().st_size)
    return True


def generar_icono():
    if ICONO.exists():
        print("Icono push ya existe, sin cambios.")
        return True
    try:
        from PIL import Image, ImageDraw, ImageFont
    except ImportError:
        print("PIL no disponible para generar el icono push.", file=sys.stderr)
        return False
    ICONO.parent.mkdir(parents=True, exist_ok=True)
    img = Image.new("RGBA", (192, 192), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    fuente = None
    for ruta in ("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
                 "/usr/share/fonts/dejavu/DejaVuSans-Bold.ttf"):
        try:
            fuente = ImageFont.truetype(ruta, 150)
            break
        except (OSError, IOError):
            continue
    if fuente is None:
        fuente = ImageFont.load_default()
    d.text((96, 96), "K", font=fuente, fill=(255, 255, 255, 255), anchor="mm")
    img.save(ICONO)
    print("Icono push generado en %s." % ICONO)
    return True


def parchear_manifest():
    if not MANIFEST.exists():
        print("No existe", MANIFEST, file=sys.stderr)
        return False
    s = MANIFEST.read_text(encoding="utf-8")
    if "default_notification_icon" in s:
        print("Icono push ya declarado en el manifest, sin cambios.")
        return True
    ancla = "<application"
    if ancla not in s:
        print("No se encontró <application en el manifest", file=sys.stderr)
        return False
    fin = s.find(">", s.find(ancla))
    if fin == -1:
        print("No se encontró el cierre de <application", file=sys.stderr)
        return False
    s2 = s[:fin + 1] + "\n        " + META + s[fin + 1:]
    MANIFEST.write_text(s2, encoding="utf-8")
    print("Icono push declarado en el AndroidManifest.")
    return True


def main():
    ok = True
    ok = escribir_google_services() and ok
    ok = generar_icono() and ok
    ok = parchear_manifest() and ok
    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
