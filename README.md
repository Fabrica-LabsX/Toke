# TOKE (`com.flabs.cobrate`)

Asistente operativo de cobros en tiempo real para comercios y puntos de venta en Perú (Yape, Plin y transferencias). Desarrollado por Fábrica Labs.

---

## 1. Qué es TOKE y qué problema resuelve

En comercios físicos con atención al público, los pagos por billeteras digitales (Yape, Plin y bancos locales) llegan al teléfono del dueño del negocio. Para confirmar un pago, el colaborador en caja suele depender de capturas de pantalla del cliente (susceptibles a fraudes) o interrumpir al dueño para verificar el saldo.

**TOKE resuelve este problema mediante:**
- Detección automática en tiempo real de notificaciones oficiales de cobro recibidas en el dispositivo mediante `NotificationListenerService`.
- Sincronización instantánea con el equipo autorizado en el punto de venta a través de Supabase Realtime y Firebase Cloud Messaging (FCM).
- Aviso audible y visual con síntesis de voz (TTS) para confirmación inmediata sin tocar el dispositivo.
- Aislamiento estricto por comercio y usuario mediante políticas de seguridad a nivel de fila (RLS en PostgreSQL).

> **Aviso de seguridad**: TOKE no procesa transacciones bancarias, no mueve fondos, no solicita claves de acceso bancarias ni lee SMS o chats privados.

---

## 2. Tecnologías principales

- **Lenguaje**: Kotlin 2.0+ (JVM Toolchain 17).
- **UI Framework**: Jetpack Compose con Material 3 y Single Activity Architecture.
- **Concurrencia**: Kotlin Coroutines y StateFlow / Flow reactivo.
- **Backend & Base de datos**: Supabase (PostgREST, Auth, Realtime, Storage).
- **Mensajería Push**: Firebase Cloud Messaging (FCM).
- **Optimización & Seguridad**: R8 / ProGuard con ofuscación, reducción de recursos y desinfección de logs en release (`LogSeguro`).
- **Web Pública**: Cloudflare Pages (`https://tokelabs.pages.dev`).

---

## 3. Seguridad y Privacidad

- **Arquitectura de aislamiento**: La aplicación implementa un filtro estricto por lista blanca en memoria volátil (`AppsDePagoConfiables`). Las notificaciones que no provienen de los 13 paquetes bancarios y de billeteras autorizados (Yape, Plin, BCP, BBVA, Interbank, etc.) son descartadas de inmediato sin leer su contenido ni registrarse.
- **Mínimo privilegio**: No solicita permisos invasivos (sin acceso a SMS, contactos, ubicación geográfica, cámara, micrófono ni almacenamiento privado).
- **Integridad de versiones**: Distribución firmada criptográficamente (RSA 4096) y verificable mediante hash SHA-256 en VirusTotal.

---

## 4. Reporte de vulnerabilidades y contacto

Si detectas un problema de seguridad o deseas más información técnica:
- **Correo de seguridad**: [AeroCorpKT@protonmail.com](mailto:AeroCorpKT@protonmail.com)
- **WhatsApp de soporte**: +51 998 360 217 (atención diaria de 2:00 p. m. a 8:00 p. m. PET)
- **Portal de descargas y transparencia**: [https://tokelabs.pages.dev/verificar](https://tokelabs.pages.dev/verificar)

---

## 5. Licencia y Verificación de Integridad

### 5.1. Licencia de código disponible y EULA
El código fuente propio de TOKE se distribuye bajo la licencia **Functional Source License, Version 1.1, ALv2 Future License** ([LICENSE](LICENSE)). El titular de los derechos de autor es **Diego Ale. C. / Fábrica Labs** (2026).

TOKE es un proyecto de **código disponible** (*source-available*), **no** de código abierto (*open source* según los criterios de la *Open Source Initiative* - OSI), debido a la cláusula que restringe el uso comercial competidor durante los primeros dos (2) años contados desde la publicación de cada versión (tras lo cual cada versión convierte automáticamente a la licencia permisiva **Apache 2.0**).

El uso de la aplicación móvil compilada (binario APK) y los servicios operativos asociados por parte de los usuarios finales está regulado de forma complementaria por el **Contrato de Licencia de Usuario Final (EULA)** oficial: [https://tokelabs.pages.dev/eula](https://tokelabs.pages.dev/eula).

Para consultar la información legal y términos aplicables:
- **Términos de la licencia de código fuente**: [LICENSE](LICENSE)
- **Explicación clara de la licencia FSL**: [LICENSING.md](LICENSING.md)
- **Contrato de Licencia de Usuario Final (EULA)**: [https://tokelabs.pages.dev/eula](https://tokelabs.pages.dev/eula)
- **Aviso oficial de autoría y derechos**: [NOTICE](NOTICE)
- **Política de marcas comerciales e identidad**: [TRADEMARKS.md](TRADEMARKS.md)
- **Avisos y licencias de componentes de terceros**: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) y directorio [`LICENSES/`](LICENSES/) (también visible en la app en **Ajustes > Acerca de > Licencias**)
- **Especificación de licencias REUSE**: [REUSE.toml](REUSE.toml)
- **Política de seguridad y reporte de vulnerabilidades**: [SECURITY.md](SECURITY.md)
- **Guía de contribución al proyecto**: [CONTRIBUTING.md](CONTRIBUTING.md)

### 5.2. Verificación de Autenticidad e Integridad del APK
Para comprobar de manera independiente que el instalador APK descargado no ha sido alterado ni suplantado, puedes verificar su firma criptográfica antes de la instalación.

**Huella digital oficial del certificado (SHA-256):**
```text
34:A2:8F:90:A1:DB:EE:55:CB:8A:9F:68:D3:7A:55:A8:91:D8:8D:6D:46:E5:E6:92:87:E4:5A:2C:9B:AD:8B:55
```
*(Sujeto del certificado: `CN=TOKE, O=FLABS, C=PE`)*

#### Métodos de comprobación:

1. **Mediante `apksigner` (Android SDK Build-Tools):**
   ```bash
   apksigner verify --print-certs app-release.apk
   ```
   *Comprueba que en la salida aparezca la huella digital SHA-256 indicada arriba.*

2. **Mediante `keytool` (Java Development Kit estándar):**
   ```bash
   keytool -printcert -jarfile app-release.apk
   ```
   *Comprueba el valor en la línea `SHA256:` bajo las huellas digitales del certificado.*

3. **Verificación de hash del archivo APK (SHA-256):**
   - En Linux o macOS:
     ```bash
     sha256sum app-release.apk
     ```
   - En Windows (PowerShell):
     ```powershell
     Get-FileHash app-release.apk -Algorithm SHA256
     ```
   *El valor resultante debe coincidir exactamente con el hash publicado en el portal oficial: [https://tokelabs.pages.dev/verificar](https://tokelabs.pages.dev/verificar).*

