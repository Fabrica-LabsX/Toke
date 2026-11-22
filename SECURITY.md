> **BORRADOR – requiere revisión legal**

# Política de Seguridad y Divulgación Coordinada de TOKE

En el proyecto TOKE (`com.flabs.cobrate`) otorgamos la más alta prioridad a la seguridad de la información y a la privacidad de los comercios y usuarios.

---

## 1. Versiones con soporte de seguridad

Únicamente la versión menor más reciente recibe mantenimiento y correcciones de seguridad:

| Versión | Soporte de seguridad | Alcance |
|---|---|---|
| `1.5.x` (vigente) | Sí | Recibe parches correctivos prioritarios |
| `< 1.5.0` (anteriores) | No | Sin soporte; actualización recomendada |

---

## 2. Procedimiento para reportar una vulnerabilidad

Si detectas una debilidad o vulnerabilidad de seguridad en TOKE, te solicitamos notificarla de manera responsable, privada y confidencial:

- **Canal preferente (correo electrónico)**: [AeroCorpKT@protonmail.com](mailto:AeroCorpKT@protonmail.com)
  - **Asunto**: `[SEGURIDAD] Reporte de vulnerabilidad - TOKE`
- **Canal directo (WhatsApp)**: `+51 998 360 217` (atención diaria de 2:00 p. m. a 8:00 p. m. PET).
- **GitHub Private Vulnerability Reporting**: Si la funcionalidad de reportes privados está habilitada en el repositorio, puedes usarla directamente desde la pestaña **Security**.

### Información requerida en el reporte:
1. Descripción técnica precisa y alcance del hallazgo.
2. Pasos secuenciales para reproducir el fallo (Proof of Concept conceptual).
3. Versión de TOKE evaluada y datos del dispositivo de prueba (modelo, versión de Android).
4. Evaluación del impacto en la confidencialidad, integridad o disponibilidad.

### Reglas estrictas de investigación:
- **NO expongas datos bancarios reales ni datos personales**: Nunca envíes capturas de pantalla con saldos reales, números de tarjeta, cuentas bancarias, códigos OTP o información privada de terceros.
- **NO accedas ni manipules datos de otros comercios**: Restringe tus pruebas a cuentas de prueba o entornos de laboratorio bajo tu control.
- **NO efectúes ataques volumétricos**: Prohibidos ataques de denegación de servicio (DoS/DDoS) o saturación intencional de infraestructura.

---

## 3. Compromisos del equipo (SLA y Divulgación Coordinada)

- **Acuse de recibo inicial**: Máximo **7 días hábiles** tras la recepción del informe.
- **Evaluación y mitigación**: Te mantendremos informado periódicamente sobre el estado del análisis y los avances del parche correctivo.
- **Divulgación coordinada (*Coordinated Disclosure*)**: Solicitamos un período de confidencialidad de **90 días calendario** contados a partir del acuse de recibo antes de realizar cualquier divulgación pública, permitiendo así que los comercios activos reciban e instalen la actualización.
- **Reconocimiento público**: Si lo autorizas, podrás figurar en el cuadro de agradecimientos (*Hall of Fame*) en las notas de lanzamiento de la versión corregida. **El proyecto no otorga recompensas económicas (*bug bounties*)**.

---

## 4. Política de Buena Fe (*Safe Harbor*)

TOKE no ejercerá acciones legales ni requerirá la intervención de autoridades judiciales contra personas o investigadores de seguridad que actúen de buena fe, respeten las pautas de esta política, limiten sus pruebas al alcance autorizado, eviten la alteración de datos ajenos y proporcionen un tiempo razonable para la subsanación.

---

## 5. Verificación de Autenticidad e Integridad de APKs

Para proteger a los usuarios frente a versiones manipuladas o paquetes troyanizados distribuidos fuera de Google Play Store, cada instalador oficial debe verificarse criptográficamente.

### Identificadores oficiales del certificado de firma:
- **Algoritmo**: RSA 4096 bits
- **Sujeto (Distinguished Name)**: `CN=TOKE, O=FLABS, C=PE`
- **Huella digital oficial SHA-256 del certificado**:
  ```text
  34:A2:8F:90:A1:DB:EE:55:CB:8A:9F:68:D3:7A:55:A8:91:D8:8D:6D:46:E5:E6:92:87:E4:5A:2C:9B:AD:8B:55
  ```

### Procedimientos de verificación técnica:

1. **Mediante `apksigner` (Android SDK Build-Tools)**:
   ```bash
   apksigner verify --print-certs app-release.apk
   ```
   *Verifica que en el bloque del firmante aparezca la huella SHA-256 exacta indicada arriba.*

2. **Mediante `keytool` (Java Development Kit)**:
   ```bash
   keytool -printcert -jarfile app-release.apk
   ```
   *Busca el valor `SHA256:` bajo la sección de huellas digitales del certificado.*

3. **Verificación de hash del archivo APK (SHA-256)**:
   - En Linux / macOS:
     ```bash
     sha256sum app-release.apk
     ```
   - En Windows (PowerShell):
     ```powershell
     Get-FileHash app-release.apk -Algorithm SHA256
     ```
   *El resultado debe coincidir con el hash publicado en el portal oficial: [https://tokelabs.pages.dev/verificar](https://tokelabs.pages.dev/verificar).*

---

## 6. Fuera de Alcance (*Exclusiones*)

Quedan fuera del alcance de este programa:
- Vulnerabilidades propias de aplicaciones bancarias o de pago de terceros (Yape, Plin, banca móvil).
- Fallas inherentes a la infraestructura central de servicios en la nube de terceros (Supabase, Firebase, Cloudflare).
- Vectores que requieran acceso físico previo a un dispositivo desbloqueado o con acceso *root* comprometido.
- Ataques de ingeniería social o suplantación dirigidos a operadores o usuarios.
