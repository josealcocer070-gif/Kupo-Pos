#!/usr/bin/env python3
"""Parchea android/app/build.gradle (generado por `npx cap add android`) para
firmar el APK release con un keystore guardado en android/keystore.properties.

Solo se ejecuta en CI cuando existen los secretos de firma; sin ellos no se
corre y el build sigue siendo debug. Si el formato de build.gradle no es el
esperado, avisa y no rompe nada (el build release simplemente no se firmaría).
"""
import re
import sys
from pathlib import Path

GRADLE = Path("android/app/build.gradle")

# Espejo de Maven Central alojado por Google. El 15 Dic 2026 Maven Central
# devolvió 429 Too Many Requests a los runners de GitHub y tumbó los builds
# APK (huella V1.20.83) sin ser fallo de código; el espejo sirve los mismos
# artefactos y evita el límite. Se pone ANTES de mavenCentral() para que
# Gradle resuelva primero por el espejo y solo caiga a Central si falta algo.
ESPEJO_MAVEN = "maven { url 'https://maven-central.storage-download.googleapis.com/maven2' }"


def parchear_espejo_maven() -> None:
    raiz = Path("android/build.gradle")
    if not raiz.exists():
        print("No existe android/build.gradle; no se parchea espejo Maven.")
        return
    s = raiz.read_text(encoding="utf-8")
    if "maven-central.storage-download.googleapis.com" in s:
        print("android/build.gradle ya tiene el espejo de Maven Central.")
    elif "mavenCentral()" not in s:
        print("Sin mavenCentral() en android/build.gradle; no se parchea espejo.")
    else:
        s = s.replace("mavenCentral()", ESPEJO_MAVEN + "\n        mavenCentral()")
        raiz.write_text(s, encoding="utf-8")
        print("Espejo de Maven Central agregado a android/build.gradle.")

    # Cada módulo (Capacitor y plugins) declara sus propios repositories con
    # mavenCentral(), así que el espejo en la raíz no basta: se centraliza la
    # resolución en settings.gradle con PREFER_SETTINGS, que ignora los
    # repositories por proyecto y resuelve todo por google + espejo + Central.
    settings = Path("android/settings.gradle")
    if not settings.exists():
        print("No existe android/settings.gradle; no se centraliza Maven.")
        return
    t = settings.read_text(encoding="utf-8")
    if "dependencyResolutionManagement" in t:
        print("settings.gradle ya centraliza repositorios.")
        return
    t += (
        "\ndependencyResolutionManagement {\n"
        "    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)\n"
        "    repositories {\n"
        "        google()\n"
        f"        {ESPEJO_MAVEN}\n"
        "        mavenCentral()\n"
        "    }\n"
        "}\n"
    )
    settings.write_text(t, encoding="utf-8")
    print("Repositorios centralizados en settings.gradle con espejo Maven.")


def main() -> None:
    parchear_espejo_maven()
    if not GRADLE.exists():
        print("No existe android/app/build.gradle; no se parchea firma.")
        return
    s = GRADLE.read_text(encoding="utf-8")
    if "signingConfigs.release" in s:
        print("build.gradle ya tiene signingConfigs.release; no se duplica.")
        return

    signing = """
    signingConfigs {
        release {
            def props = new Properties()
            def propsFile = rootProject.file('keystore.properties')
            if (propsFile.exists()) {
                props.load(new FileInputStream(propsFile))
                storeFile rootProject.file(props['storeFile'])
                storePassword props['storePassword']
                keyAlias props['keyAlias']
                keyPassword props['keyPassword']
            }
        }
    }
"""
    # Insertar el bloque antes de buildTypes {
    if "buildTypes {" not in s:
        print("No se encontró 'buildTypes {' en build.gradle; no se parchea.")
        return
    s = s.replace("    buildTypes {", signing + "    buildTypes {", 1)

    # Usar la config de firma en el buildType release.
    m = re.search(
        r"(buildTypes \{\s*release \{\s*)",
        s,
    )
    if not m:
        print("No se encontró el bloque release; no se parchea.")
        return
    s = s[: m.end(1)] + "signingConfig signingConfigs.release\n            " + s[m.end(1):]
    GRADLE.write_text(s, encoding="utf-8")
    print("build.gradle parcheado con firma release (keystore.properties).")


if __name__ == "__main__":
    main()
