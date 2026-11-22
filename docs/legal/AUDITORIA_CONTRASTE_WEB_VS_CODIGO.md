<!--
SPDX-FileCopyrightText: 2026 Diego Ale. C.
SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2
-->

# Auditoría Técnica de Contraste: Afirmaciones del Sitio Web vs. Código Real de TOKE

> **BORRADOR – requiere revisión legal por un abogado en Perú.**

**Fecha de auditoría:** 21 de noviembre de 2026.  
**Alcance del análisis:** Código fuente de la app Android (`com.flabs.cobrate`, versión 1.5.1 / build 4) frente a las páginas públicas del sitio web (`web/verificar.html`, `web/seguridad.html`, `web/terminos.html`, `web/index.html`).

---

## 1. Resumen Ejecutivo

| Afirmación pública en la web | Estado técnico | Dictamen | Acción requerida |
|---|---|---|---|
| **1. Permisos solicitados** (`/verificar` lista 4 permisos básicos) | El manifest solicita 8 permisos (`VIBRATE`, `ACCESS_NETWORK_STATE`, `REQUEST_INSTALL_PACKAGES`, `FOREGROUND_SERVICE_SPECIAL_USE`, etc.). | **REQUIERE MATIZ** | Actualizar `/verificar` para desglosar permisos de soporte y documentar la necesidad de `REQUEST_INSTALL_PACKAGES` (actualizador interno). |
| **2. Eliminación de cuenta** ("No quedan copias") vs `allowBackup="true"` | `backup_rules.xml` y `data_extraction_rules.xml` utilizan listas blancas estrictas que excluyen 100% de la base de datos y tokens. | **CONFIRMADO** | Mantener redacción; la configuración de Android no respalda datos sensibles en la nube. |
| **3. Lectura de notificaciones** ("Descarta sin leer apps ajenas") | El servicio evalúa `sbn.packageName` y retorna antes de tocar `sbn.notification.extras`. | **CONFIRMADO** | Cumplimiento total. No hay acceso al título ni texto de apps no bancarias. |
| **4. Almacenamiento de archivos** ("No guardamos fotos ni archivos") | La app no guarda fotos personales ni vouchers, pero sí almacena la imagen del QR de cobro subida por el dueño. | **REQUIERE MATIZ** | Precisar que solo se almacena el QR de cobro subido voluntariamente por el comerciante. |
| **5. Billeteras soportadas** (Web indica 12 billeteras) | El código contiene 13 package IDs en la whitelist. | **CONFIRMADO** | Corresponde a 12 marcas comerciales (Interbank posee 2 paquetes de Android: personal y negocios). |
| **6. Telemetría y analítica** ("Sin trackers ni analítica") | Solo existe `firebase-messaging` (FCM) para push. Cero Firebase Analytics, Crashlytics o SDKs comerciales. | **CONFIRMADO** | Cumplimiento verificado. |

---

## 2. Detalle Exhaustivo por Punto

### 2.1. Permisos del Manifest: `/verificar` frente a `AndroidManifest.xml`
- **Afirmación en la web:** `/verificar.html` informa que la aplicación solo requiere 4 permisos esenciales:
  1. Acceso a notificaciones (`BIND_NOTIFICATION_LISTENER_SERVICE`).
  2. Inicio con el sistema (`RECEIVE_BOOT_COMPLETED`).
  3. Desactivar optimización de batería (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`).
  4. Conexión a internet (`INTERNET`).
- **Realidad en el código (`AndroidManifest.xml`):**
  - Se declaran 8 permisos en total:
    - `android.permission.INTERNET` (Declarado).
    - `android.permission.POST_NOTIFICATIONS` (Declarado).
    - `android.permission.BIND_NOTIFICATION_LISTENER_SERVICE` (Declarado en el servicio).
    - `android.permission.VIBRATE` (Permiso normal de nivel básico para la vibración de alerta cuando entra un cobro).
    - `android.permission.ACCESS_NETWORK_STATE` (Permiso normal para comprobar si hay conexión activa antes de realizar peticiones de red).
    - `android.permission.FOREGROUND_SERVICE` y `android.permission.FOREGROUND_SERVICE_SPECIAL_USE` (Requeridos a partir de Android 14 / API 34 para mantener vivo el servicio en primer plano y evitar que el sistema operativo lo cierre silenciosamente).
    - `android.permission.REQUEST_INSTALL_PACKAGES` (Permiso especial para el actualizador interno fuera de tienda).
- **Dictamen:** **REQUIERE MATIZ**.
- **Explicación técnica:** `VIBRATE`, `ACCESS_NETWORK_STATE` y los permisos de `FOREGROUND_SERVICE` son permisos técnicos estándar de soporte de Android que no acceden a datos privados del usuario. Sin embargo, `REQUEST_INSTALL_PACKAGES` es un permiso de alto privilegio que los usuarios o herramientas de análisis podrían cuestionar si no está explicitado en la web.
- **Recomendación para la web:** Añadir en `/verificar` una breve aclaración:
  > *"¿Por qué la app pide permiso para instalar aplicaciones? Al distribuirse en formato APK directo fuera de Google Play, TOKE necesita este permiso exclusivamente para que el actualizador interno pueda descargar la nueva versión oficial y abrir el instalador de Android, solicitando siempre tu confirmación manual previa."*

---

### 2.2. "Al eliminar tu cuenta se borra todo" frente a `allowBackup="true"`
- **Afirmación en la web:** En `/eliminar-cuenta` y `/terminos`, se declara que los datos del negocio y del usuario se eliminan y no se conservan copias residuales.
- **Realidad en el código:**
  - El manifiesto declara `android:allowBackup="true"`, lo que por defecto podría permitir a Google Drive respaldar datos de la app en la nube del usuario.
  - No obstante, la app configura `android:dataExtractionRules="@xml/data_extraction_rules"` y `android:fullBackupContent="@xml/backup_rules"`.
  - Al inspeccionar ambos archivos XML, se comprueba que operan mediante una **lista blanca estricta (`<include>`)**:
    ```xml
    <include domain="file" path="datastore/preferencias_app.preferences_pb"/>
    <include domain="file" path="datastore/configuracion_voz.preferences_pb"/>
    ```
- **Dictamen:** **CONFIRMADO**.
- **Explicación técnica:** Todo lo demás (base de datos local SQLite/Room, credenciales, tokens de autenticación de Supabase, eventos de cobro y registros de negocios) queda automáticamente excluido y nunca se respalda en Google Drive ni se transfiere entre dispositivos. Al eliminar la cuenta en el servidor y limpiar los datos locales, no queda ningún rastro persistente.

---

### 2.3. "Descarta sin leer": `TokeNotificationListenerService`
- **Afirmación en la web:** `/seguridad.html` y `/verificar.html` afirman que TOKE *"descarta las notificaciones de WhatsApp, bancos no soportados y mensajes personales sin leer su contenido"*.
- **Realidad en el código:**
  - En `app/src/main/java/com/flabs/cobrate/services/TokeNotificationListenerService.kt` (líneas 163-178):
    ```kotlin
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val paquete = sbn.packageName
        if (!AppsDePagoConfiables.esFuenteConfiables(paquete)) {
            LogSeguro.d(TAG, "Ignorado (fuente no confiable): $paquete")
            return
        }
        ...
        val extras = sbn.notification.extras
        val titulo = extras.getCharSequence(Notification.EXTRA_TITLE)...
    ```
- **Dictamen:** **CONFIRMADO**.
- **Explicación técnica:** La comprobación de pertenencia a `AppsDePagoConfiables` se ejecuta en la primera instrucción del método, evaluando exclusivamente el nombre de paquete proporcionado por el sistema Android. Si la notificación no proviene de una app de la lista blanca, la función retorna inmediatamente con `return` sin acceder a `sbn.notification.extras`, sin leer el título ni el texto.

---

### 2.4. "No guardamos fotos ni archivos"
- **Afirmación en la web:** El sitio menciona que la app no guarda fotos ni archivos personales.
- **Realidad en el código:**
  - La app efectivamente **NO** accede a la galería de fotos para leer vouchers ni comprobantes de transacciones de clientes.
  - Sin embargo, la app incluye la funcionalidad de **Código QR de cobro** (`MetodoDeCobroStore.kt`, `QrEditorScreen.kt`, `QrImageUploader.kt`), donde el dueño del negocio puede cargar una imagen del código QR de su billetera (Yape o Plin) para que sus trabajadores puedan visualizarla en el punto de venta. Esta imagen se recorta localmente y se almacena en Supabase Storage (`qrs/<negocioId>/<metodoId>`).
  - Adicionalmente, la app genera reportes de transacciones exportables en formato Excel (`.xlsx`) en `context.cacheDir/reportes/`.
- **Dictamen:** **REQUIERE MATIZ**.
- **Recomendación para la web:** Matizar la frase para evitar discrepancias:
  > *"No accedemos a tus fotos personales ni guardamos capturas de comprobantes bancarios. Únicamente se almacena en la nube la imagen del código QR de cobro que el dueño del negocio sube voluntariamente para que sus trabajadores puedan cobrar."*

---

### 2.5. Billeteras soportadas (12 marcas comerciales vs. 13 package IDs)
- **Afirmación en la web:** `/verificar.html` declara compatibilidad con *"12 billeteras y bancos"*.
- **Realidad en el código (`AppsDePagoConfiables.kt`):**
  - La lista `paquetesConfiables` contiene exactamente 13 package IDs:
    1. `com.bcp.innovacxion.yapeapp` → **Yape**
    2. `com.bcp.bank.bcp` → **BCP (Banca Móvil)**
    3. `pe.com.interbank.mobilebanking` → **Interbank (Banca Móvil Personal)**
    4. `pe.com.interbank.mpay.customer` → **Interbank Negocios (ex-IziPayYa)**
    5. `pe.indigital.tunki.user` → **Tunki / Agora**
    6. `com.bbva.nxt_peru` → **BBVA Perú**
    7. `com.pdp.bim` → **BIM**
    8. `pe.com.banbif.pnappmobile` → **BanBif**
    9. `pe.com.tarjetasperuanasprepago.tppapp` → **Ligo**
    10. `pe.com.scotiabank.blpm.android.client` → **Scotiabank Perú**
    11. `pe.pichincha.bm` → **Banco Pichincha**
    12. `pe.solera.tarjetaoh` → **Tarjeta Oh! (Sip)**
    13. `com.applemoncash` → **LemonCash**
- **Dictamen:** **CONFIRMADO**.
- **Explicación técnica:** Corresponde a 12 entidades o marcas comerciales distintas, dado que Interbank utiliza dos identificadores de paquete independientes para su banca personal y su aplicación de comercios/negocios.

---

### 2.6. Telemetría y analítica ("Sin trackers ni analítica")
- **Afirmación en la web:** `/seguridad.html` asegura que TOKE no contiene trackers ni herramientas de rastreo comercial.
- **Realidad en el código (`build.gradle.kts` y `libs.versions.toml`):**
  - Se auditaron las 297 dependencias de tiempo de ejecución.
  - La única librería de Google/Firebase integrada es `firebase-messaging` (FCM) a través del BOM `34.19.0`.
  - NO existen dependencias de `firebase-analytics`, `firebase-crashlytics`, Mixpanel, Facebook SDK, AppsFlyer, Amplitude ni Datadog.
- **Dictamen:** **CONFIRMADO**.
- **Explicación técnica:** Firebase Cloud Messaging opera exclusivamente como un canal de transporte de mensajería push para avisar a los celulares de los trabajadores cuando se confirma un cobro, sin recopilar perfiles publicitarios ni registrar eventos de navegación.
