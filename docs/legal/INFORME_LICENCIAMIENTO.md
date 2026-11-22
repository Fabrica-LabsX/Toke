<!--
SPDX-FileCopyrightText: 2026 Diego Ale. C.
SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2
-->

# INFORME CONSOLIDADO DE LICENCIAMIENTO, COBERTURA LEGAL Y RELEASE SEGURO DE TOKE

> **BORRADOR – requiere revisión legal por un abogado en Perú.**

**Proyecto:** TOKE (`com.flabs.cobrate`)  
**Titular del copyright:** Diego Ale. C.  
**Grupo operador y gestor de versiones:** Fábrica Labs (`@Fabrica-LabsX`)  
**Fecha de consolidación:** 21 de noviembre de 2026  
**Canal de distribución auditado:** APK directo vía web (`tokelabs.pages.dev`) y GitHub Releases (`Fabrica-LabsX/toke-releases`)

---

## 1. Resumen Ejecutivo

El presente trabajo implementa la arquitectura legal integral, el licenciamiento de código fuente, la protección de marcas y la verificación de autenticidad criptográfica para la aplicación móvil **TOKE**, un aplicativo para pequeños comercios en el Perú que procesa avisos de pago de billeteras digitales (Yape, Plin y banca móvil) mediante la lectura de notificaciones locales.

### Decisiones Fundamentales Consolidadas:
1. **Licencia del código propio:** **Functional Source License, Version 1.1, ALv2 Future License (`LicenseRef-FSL-1.1-ALv2`)**.
   - Garantiza que el código esté disponible para auditoría de seguridad y uso no comercial/interno.
   - Prohíbe expresamente la explotación comercial competitiva de terceros durante dos (2) años.
   - Establece una conversión automática a **Apache License 2.0** al cumplirse dos años desde la publicación de cada versión.
2. **Titularidad del copyright:** Asignada a la persona natural **Diego Ale. C.** en todos los archivos del repositorio, encabezados SPDX y metadatos legales. Fábrica Labs opera como el grupo administrador de versiones y soporte sin personería jurídica atribuida.
3. **Tratamiento de marcas de pago de terceros:** Los identificadores y marcas de **Yape (BCP), Plin, BCP e Interbank** quedan formalmente excluidos de la licencia de TOKE y se mantienen bajo un estricto régimen de **uso nominativo descriptivo**, deslindando cualquier afiliación o patrocinio financiero.
4. **Tratamiento de activos gráficos e íconos de interfaz:** Los 91 íconos en `res/drawable-nodpi/` y el logotipo `ic_toke_logo.webp` (generados con IA mediante Google Stitch y Figma) han sido catalogados como `GENERADOS CON IA – términos no verificados`, sin declararlos como propios ni de código abierto, y se estructuró un plan de reemplazo hacia librerías de licencia permisiva libre (Lucide, Tabler o Material Symbols).
5. **Cero impacto en el core del producto:** Se mantuvo una estricta política de cambios mínimos y no destructivos:
   - **Cero dependencias nuevas** en Gradle.
   - **Cero alteraciones** en la lógica de cobros, sincronización con Supabase o filtros de notificaciones.
   - **100% de éxito en pruebas unitarias** (243 tests pasando sin fallos).

---

## 2. Matriz Completa de Licenciamiento del Proyecto

| Componente | Archivos / Rutas | Titular / Origen | Licencia / Identificador SPDX | Términos clave |
|---|---|---|---|---|
| **Código propio TOKE (Kotlin / Compose)** | `app/src/main/java/**/*.kt`, `build.gradle.kts`, scripts | Diego Ale. C. | `LicenseRef-FSL-1.1-ALv2` | Código disponible; prohibido uso competitivo; conversión automática a Apache 2.0 en 2 años. |
| **Archivos de configuración XML** | `app/src/main/res/**/*.xml`, `AndroidManifest.xml` | Diego Ale. C. | `LicenseRef-FSL-1.1-ALv2` | Incluye encabezados SPDX XML compatibles. |
| **Dependencias de tiempo de ejecución (297 librerías)** | `releaseRuntimeClasspath` (AndroidX, Compose, Coroutines, Serialization, Ktor, OkHttp, Supabase SDK, Guava, Tink, FCM) | Diversos autores (Google, JetBrains, Square, Supabase) | `Apache-2.0`, `MIT`, `BSD-3-Clause`, `EPL-1.0` | 100% compatibles con FSL y Apache 2.0. Detalle en `THIRD_PARTY_NOTICES.md`. |
| **Tipografía de interfaz** | `app/src/main/res/font/*.ttf` (14 archivos) | The Plus Jakarta Sans Project Authors | `OFL-1.1` (SIL Open Font License) | Gratuita para uso comercial y personal. Prohibida venta individual de las fuentes. |
| **Marcas de terceros** | `ic_pago_yape`, `ic_pago_plin`, `ic_pago_bcp`, `ic_pago_interbank` | BCP, Interbank, Plin | `LicenseRef-Trademark-Third-Party` | Fuera de la licencia de TOKE. Uso estrictamente nominativo. |
| **Íconos de UI y Logotipo** | 91 archivos `.webp` en `drawable-nodpi/` y `ic_toke_logo.webp` | Generados con IA (Google Stitch / Figma) | `LicenseRef-AI-Generated-Stitch` | Catalogados cautelarmente; pendientes de reemplazo por set permisivo. |
| **Firma criptográfica del APK** | Keystore `toke-release.jks` | Diego Ale. C. | Huella SHA-256 oficial | `34:A2:8F:90:A1:DB:EE:55:CB:8A:9F:68:D3:7A:55:A8:91:D8:8D:6D:46:E5:E6:92:87:E4:5A:2C:9B:AD:8B:55` |

---

## 3. Inventario de Cambios y Commits Aplicados

Todos los cambios fueron estructurados en commits atómicos y descriptivos, sin realizar ningún push remoto:

| Fase | Commit Git | Descripción de los cambios | Archivos involucrados |
|---|---|---|---|
| **Fase 1** | `e37d5f7` | Archivos legales base y textos de licencias | `LICENSE`, `NOTICE`, `LICENSING.md`, `TRADEMARKS.md`, `SECURITY.md`, `CONTRIBUTING.md`, `THIRD_PARTY_NOTICES.md`, `README.md`, `docs/legal/VERSIONES_Y_CONVERSION.md`, `LICENSES/*` |
| **Fase 2** | `cd7f095` | Encabezados SPDX y especificación REUSE 3.3 | Encabezados SPDX en 307 archivos `.kt`, 3 `.kts`, 9 `.xml`; creación de `REUSE.toml`; reemplazo del marcador titular por `Diego Ale. C.` |
| **Fase 3** | `93e437c` | Inventario de assets y tratamiento de marcas | Creación de `docs/legal/ASSETS_INVENTORY.md` (121 assets catalogados con estado legal, herramienta y propuesta de reemplazo) |
| **Fase 4** | `39e7d34` | Pantalla de licencias y visor de huella criptográfica | `LicenciasScreen.kt`, `LicenciasContenido.kt`, `HuellaCertificadoUtil.kt`, `AcercaDeScreen.kt`, `MainActivity.kt`, `HuellaCertificadoUtilTest.kt` (243 tests pasando) |
| **Fase 5** | `a20d1dd` | Checklists de GitHub, release y build reproducible | `.github/CODEOWNERS`, `.github/dependabot.yml`, plantillas de issues, `docs/GITHUB_SETTINGS_CHECKLIST.md`, `docs/RELEASE_CHECKLIST.md`, `docs/legal/README_toke-releases.md`, `docs/legal/PROPUESTA_BUILD_VERIFICABLE.md` |
| **Fase 6** | `5bbfd9f` | Borradores de políticas web y EULA de distribución directa | `docs/legal/BORRADOR_EULA_APK.md`, `web/licencias.html`, `web/marca.html`, `web/reportar-infraccion.html`, `web/.well-known/security.txt`, `web/terminos.html`, `web/verificar.html` |
| **Fase 7** | `3e0daee` | Auditoría de contraste entre el sitio web y el código | `docs/legal/AUDITORIA_CONTRASTE_WEB_VS_CODIGO.md` (análisis de 6 puntos críticos de transparencia y permisos) |
| **Fase 8** | *(Pendiente)* | Consolidación del informe maestro de licenciamiento | `docs/legal/INFORME_LICENCIAMIENTO.md` |

---

## 4. Cambios Mínimos Dentro de la Aplicación (Fase 4)

La implementación dentro de la aplicación móvil respetó escrupulosamente la arquitectura existente:
1. **Pantalla "Licencias y avisos" (`LicenciasScreen.kt`)**:
   - Totalmente nativa en Jetpack Compose, utilizando la paleta unificada del sistema (`tokePaleta()`), la tipografía institucional (`PlusJakartaSans`) y medidas estándar (`TokeMedidas`).
   - Muestra de forma modular la licencia FSL-1.1-ALv2 de TOKE, el deslinde bancario, los créditos de la tipografía Plus Jakarta Sans y las licencias de dependencias de terceros (Apache-2.0, MIT, BSD-3-Clause, EPL-1.0) con acordeones colapsables para consultar el texto oficial.
2. **Visor de Huella Criptográfica SHA-256 en tiempo de ejecución (`HuellaCertificadoUtil.kt`)**:
   - Lee el certificado X.509 activo mediante `PackageManager.GET_SIGNING_CERTIFICATES` (API 28+) y fallback a `GET_SIGNATURES` (API 24-27).
   - Calcula el resumen SHA-256 y formatea la huella en pares hexadecimales (`34:A2:8F:...`).
   - Clasifica automáticamente la firma y muestra un badge visual:
     - **Verde**: *"Firma oficial de release (producción)"* cuando coincide exactamente con la firma de `toke-release.jks`.
     - **Ámbar**: *"Firma de desarrollo / Debug – no para uso en producción"* cuando se ejecuta en compilaciones de prueba.
     - **Rojo**: *"Firma no oficial / modificada"* si un tercero alteró o reempaquetó el APK.
   - Permite al usuario copiar la huella al portapapeles con un solo toque y verificarla frente a `tokelabs.pages.dev/verificar`.
3. **Pruebas unitarias de JVM (`HuellaCertificadoUtilTest.kt`)**:
   - Verifica el formateo de bytes a hexadecimal con delimitadores `:`.
   - Comprueba vectores estándar de SHA-256.
   - Valida la lógica de clasificación de firmas sin necesidad de emulador físico.

---

## 5. Auditoría de Contraste: Web vs. Código (Fase 7)

De las 6 áreas auditadas:
- **Confirmadas al 100%:**
  - *Filtrado de notificaciones*: `TokeNotificationListenerService` descarta paquetes ajenos antes de acceder a los extras de la notificación.
  - *Eliminación de cuenta*: Las reglas de backup (`backup_rules.xml` y `data_extraction_rules.xml`) excluyen absolutamente la base de datos local y los tokens, respaldando únicamente preferencias de tema y voz.
  - *Billeteras compatibles*: Los 13 package IDs en el código corresponden exactamente a las 12 marcas comerciales indicadas en la web (Interbank cuenta con 2 aplicaciones: banca personas y banca negocios).
  - *Ausencia de trackers*: Cero librerías de analítica o publicidad; FCM se utiliza estrictamente para notificaciones push de cobro.
- **Requieren matiz en la redacción web:**
  - *Permisos:* Clarificar en `/verificar` que el permiso `REQUEST_INSTALL_PACKAGES` existe con el único propósito de habilitar el actualizador interno de la app al distribuirse fuera de Google Play.
  - *Fotos:* Aclarar que la app no lee fotos personales ni comprobantes, pero sí almacena la imagen del código QR que el dueño sube voluntariamente para el punto de venta.

---

## 6. Tareas Pendientes para el Titular (Acciones Fuera del Código)

Las siguientes tareas requieren gestión directa por parte de Diego Ale. C. fuera del entorno de desarrollo:

1. **Registro de la marca "TOKE" ante INDECOPI (Perú)**:
   - Presentar solicitud de registro en las clases de Niza pertinentes:
     - **Clase 9:** Software descargable para dispositivos móviles, aplicaciones para gestión comercial.
     - **Clase 36:** Servicios de información financiera y consulta de operaciones (como software auxiliar).
     - **Clase 42:** Software como servicio (SaaS), provisión de software no descargable en línea.
2. **Evaluación de personería jurídica para Fábrica Labs**:
   - Evaluar la constitución de una sociedad (por ejemplo, S.A.C. o S.A.C. Cerrada Simplificada en Perú) para operar como entidad titular de los contratos de servicio, o mantener la titularidad personal bajo persona natural con negocio (RUC 10).
3. **Configuración manual del repositorio GitHub (`Fabrica-LabsX/Toke`)**:
   - Aplicar los controles listados en `docs/GITHUB_SETTINGS_CHECKLIST.md` (2FA obligatorio, protección de rama `main`, bloqueo de force-push, firmas criptográficas de commits y secret scanning push protection).
4. **Registro de TOKE en Android Developer Console**:
   - Inscribir el paquete `com.flabs.cobrate` y la huella SHA-256 en la consola de Google Play / Android Developer Console como aplicación de distribución externa, protegiendo la identidad de la app frente a suplantaciones de terceros en el ecosistema Android.
5. **Dominio web propio**:
   - Adquirir y configurar un dominio propio (por ejemplo, `toke.pe`, `tokelabs.pe` o `tokeapp.pe`) para complementar o sustituir el subdominio `tokelabs.pages.dev`, elevando la confianza de los comerciantes.
6. **Plan de sustitución de íconos de la UI**:
   - Si se decide reemplazar los 91 íconos generados con IA por un set de licencia verificable, ejecutar la sustitución utilizando Lucide Icons (ISC), Tabler Icons (MIT) o Material Symbols (Apache 2.0), conforme al plan detallado en `docs/legal/ASSETS_INVENTORY.md`.
7. **Revisión legal colegiada**:
   - Someter los documentos marcados como borrador (`docs/legal/BORRADOR_EULA_APK.md`, `TRADEMARKS.md`, `LICENSING.md` y las políticas web) a la revisión final de un abogado colegiado especialista en derecho informático y propiedad intelectual en el Perú.
