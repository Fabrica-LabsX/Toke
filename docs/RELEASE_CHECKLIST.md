<!--
SPDX-FileCopyrightText: 2026 Diego Ale. C.
SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2
-->

# Protocolo y Checklist de Publicación de Versiones (Release de TOKE APK)

> **BORRADOR – protocolo operativo para publicación de versiones.**

Este protocolo debe seguirse de forma rigurosa antes de liberar cada nueva versión del APK de TOKE para distribución directa vía web (`tokelabs.pages.dev`) y repositorio de releases (`github.com/Fabrica-LabsX/toke-releases`).

---

## 1. Preparación de la Compilación

- [ ] **Estado limpio de Git**:
  - Asegurar que la rama de trabajo esté actualizada con `main` y no existan cambios locales sin commitear:
    ```bash
    git status
    ```
- [ ] **Incremento de versión en `app/build.gradle.kts`**:
  - `versionCode`: Incrementar en +1 respecto a la release anterior.
  - `versionName`: Establecer el identificador semántico (ej. `"1.5.2"`).
- [ ] **Validación completa de pruebas**:
  - Ejecutar todas las pruebas unitarias y verificar 0 fallos:
    ```bash
    ./gradlew testDebugUnitTest
    ```

---

## 2. Generación y Firma del APK

- [ ] **Compilación de release**:
  ```bash
  ./gradlew assembleRelease
  ```
- [ ] **Nomenclatura estandarizada del archivo**:
  - Renombrar el APK generado a `Toke-<versionName>.apk` (ejemplo: `Toke-1.5.2.apk`).
  - *Regla estricta: Sin espacios, acentos ni caracteres especiales.*
- [ ] **Firma con el keystore de producción**:
  - Firmar utilizando `toke-release.jks` exclusivamente en la máquina segura del titular (`Diego Ale. C.`).
- [ ] **Verificación de la firma con `apksigner`**:
  ```bash
  apksigner verify --verbose --print-certs Toke-<versionName>.apk
  ```
  - Confirmar que la huella SHA-256 del certificado coincida exactamente con:
    ```
    34:A2:8F:90:A1:DB:EE:55:CB:8A:9F:68:D3:7A:55:A8:91:D8:8D:6D:46:E5:E6:92:87:E4:5A:2C:9B:AD:8B:55
    ```

---

## 3. Integridad y Escaneo de Seguridad

- [ ] **Cálculo del hash SHA-256 del archivo APK**:
  ```powershell
  # En PowerShell:
  Get-FileHash Toke-<versionName>.apk -Algorithm SHA256
  ```
  ```bash
  # En Linux/macOS:
  sha256sum Toke-<versionName>.apk
  ```
  - Registrar la cadena resultante en mayúsculas.
- [ ] **Escaneo en VirusTotal**:
  - Subir el archivo `Toke-<versionName>.apk` a [virustotal.com](https://www.virustotal.com/).
  - Confirmar 0 detecciones de motores de seguridad.
  - Copiar la URL del análisis (ejemplo: `https://www.virustotal.com/gui/file/<hash>/detection`) para adjuntarla en las notas de la release.

---

## 4. Prueba en Dispositivo Físico

- [ ] **Instalación limpia en celular de prueba**:
  ```bash
  adb install -r Toke-<versionName>.apk
  ```
- [ ] **Comprobación de la pantalla "Acerca de y soporte"**:
  - Abrir la app e ir a *Más > Acerca de y soporte*.
  - Verificar que la versión coincida con `<versionName> (<versionCode>)`.
  - Verificar que el recuadro "Autenticidad de la app" muestre en verde:
    `"Firma oficial de release (producción)"`.
  - Tocar "Copiar huella SHA-256" y confirmar que copie correctamente al portapapeles.
- [ ] **Verificación funcional mínima**:
  - Confirmar que el servicio de lectura de notificaciones se active correctamente y no ocurran crashes de arranque.

---

## 5. Publicación en GitHub (`Fabrica-LabsX/toke-releases`)

- [ ] **Creación del tag firmado**:
  ```bash
  git tag -s v<versionName> -m "Release v<versionName>"
  git push origin v<versionName>
  ```
- [ ] **Publicación de la Release en GitHub**:
  - Título: `TOKE v<versionName>`
  - Archivos adjuntos:
    - `Toke-<versionName>.apk`
    - `SHA256SUMS.txt` (con el hash y nombre del binario).
  - Cuerpo de la release:
    - Registro de cambios (*Changelog*).
    - Hash SHA-256 del APK para verificación manual.
    - Huella SHA-256 del certificado (`34:A2:8F:...`).
    - Enlace permanente al reporte de VirusTotal.

---

## 6. Actualización de Canales Web y Actualizador Interno

- [ ] **Actualizar `tokelabs.pages.dev/verificar`**:
  - Publicar la nueva versión, fecha de release y hash SHA-256 del APK.
- [ ] **Actualizar enlace de descarga directa**:
  - Apuntar el botón de descarga en `tokelabs.pages.dev` al nuevo binario alojado en GitHub Releases o CDN oficial.
- [ ] **Actualizar `version.json` del actualizador interno**:
  - Actualizar el archivo `version.json` consumido por la app:
    ```json
    {
      "versionCode": <nuevo_codigo>,
      "versionName": "<nuevo_nombre>",
      "apkUrl": "https://github.com/Fabrica-LabsX/toke-releases/releases/download/v<versionName>/Toke-<versionName>.apk",
      "sha256": "<hash_sha256_del_apk>",
      "novedades": "Descripción resumida de mejoras..."
    }
    ```
- [ ] **Verificar el diálogo de actualización**:
  - Abrir una instalación previa y confirmar que detecte la actualización y verifique el hash antes de solicitar la instalación.
