<!--
SPDX-FileCopyrightText: 2026 Diego Ale. C.
SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2
-->

# Repositorio de Releases: Fabrica-LabsX/toke-releases

> **BORRADOR – guía técnica y administrativa.**

Este documento establece las políticas de administración, contenido permitido y seguridad para el repositorio público `github.com/Fabrica-LabsX/toke-releases`.

---

## 1. Propósito del Repositorio

`Fabrica-LabsX/toke-releases` es el canal oficial y público de distribución de binarios para la aplicación TOKE fuera de Google Play. Su función es actuar como repositorio de almacenamiento para las descargas de APKs y proporcionar un registro inmutable y auditable de todas las versiones compiladas y firmadas oficialmente.

---

## 2. Contenido Permitido

El repositorio y sus *GitHub Releases* solo deben contener:
1. **Instaladores APK de producción**: Compilados en release y firmados con el keystore oficial `toke-release.jks`. Nomenclatura obligatoria: `Toke-<versionName>.apk`.
2. **Archivos de sumas de verificación**: `SHA256SUMS.txt` con el hash SHA-256 del binario.
3. **Notas de la versión**: Archivos markdown con el resumen de cambios (*Changelog*), enlaces al reporte de VirusTotal y la huella SHA-256 del certificado.

---

## 3. Contenido Estrictamente Prohibido

Bajo ninguna circunstancia se debe subir a este repositorio:
- **Código fuente**: El código reside únicamente en el repositorio `Fabrica-LabsX/Toke`.
- **Llaves criptográficas y secretos**: Queda terminantemente prohibido almacenar archivos `*.jks`, `*.keystore`, `keystore.properties`, tokens de API o variables de entorno.
- **APKs de depuración (debug)**: No se deben publicar instaladores firmados con llaves de desarrollo.

---

## 4. Control de Acceso y Responsabilidad

- **Administración exclusiva**: El repositorio es gestionado directamente y de forma exclusiva por el titular del software, `Diego Ale. C.`, a través de la cuenta `@Fabrica-LabsX`.
- **Cuentas no compartidas**: Las credenciales de acceso no son compartidas con terceros ni miembros no autorizados.
- **Autenticación reforzada**: El acceso administrativo requiere autenticación de dos factores (2FA) activa de manera obligatoria.

---

## 5. Política de Retención y Conservación de Versiones

- **Historial inmutable**: Todas las versiones liberadas en *GitHub Releases* deben conservarse de forma permanente.
- **No eliminación de versiones anteriores**: No se deben eliminar releases previas, a fin de permitir que los usuarios y auditores puedan verificar la integridad de versiones históricas o realizar downgrades de emergencia si fuera necesario.
