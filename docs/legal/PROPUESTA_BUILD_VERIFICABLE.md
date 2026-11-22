<!--
SPDX-FileCopyrightText: 2026 Diego Ale. C.
SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2
-->

# Propuesta Técnica: Compilación Verificable y Atestación de Artefactos (Reproducible Builds)

> **BORRADOR – propuesta técnica de arquitectura.**

Este documento describe el diseño técnico propuesto para implementar compilaciones reproducibles (*Reproducible Builds*) y atestaciones criptográficas de compilación (*Build Attestations*) para TOKE, sin exponer jamás las llaves criptográficas de firma de producción en GitHub Actions.

---

## 1. Objetivo y Reto de Seguridad

El objetivo es permitir que cualquier auditor, desarrollador o usuario de TOKE pueda comprobar fehacientemente que el instalador APK distribuido fue generado exactamente a partir del código fuente público disponible en `Fabrica-LabsX/Toke`, sin modificaciones encubiertas ni inyecciones de código malicioso.

**Restricción crítica**: La llave de firma de producción (`toke-release.jks`) **nunca** debe cargarse en GitHub Secrets ni procesarse en ejecutores de CI en la nube, garantizando que el titular (`Diego Ale. C.`) mantenga el control exclusivo sobre la autenticidad del APK.

---

## 2. Arquitectura en Dos Fases: CI Público + Firma Segura

```
[ Commit / Tag vX.Y.Z en GitHub ]
              │
              ▼
    GitHub Actions (Público)
  ├── Compilación limpia en ubuntu-latest
  ├── ./gradlew assembleRelease (sin firma de producción)
  ├── Generación de GitHub Artifact Attestation (SLSA / Sigstore)
  └── Publica app-unsigned.apk + Attestation pública
              │
              ▼
   Descarga por el Titular (Entorno Local Seguro)
  ├── Verificación del hash contra la atestación de GitHub
  ├── Firma con toke-release.jks vía apksigner (v2/v3)
  └── Genera Toke-<version>.apk firmado oficialmente
              │
              ▼
    Publicación en Fabrica-LabsX/toke-releases
```

### Fase A: Compilación y Atestación Pública (GitHub Actions)

1. **Disparador**: Creación de un tag de release `v*.*.*` en la rama `main`.
2. **Entorno determinista**:
   - Contenedor con versiones fijadas de Java JBR, Android SDK y Gradle.
   - Activación de banderas de reproducibilidad en Gradle (`org.gradle.caching=false`, timestamps normalizados).
3. **Compilación sin secretos**:
   - Se compila el binario en modo release sin bloque de firma de producción (`app-release-unsigned.apk`).
4. **Atestación de artefactos (GitHub Attestations)**:
   - Uso de la acción oficial `actions/attest-build-provenance@v1`.
   - Genera una atestación criptográfica basada en OIDC y Sigstore que certifica:
     - El hash criptográfico SHA-256 del binario sin firmar.
     - El repositorio (`Fabrica-LabsX/Toke`), el commit exacto y el workflow que lo produjo.
   - La atestación queda registrada en el log de transparencia pública de GitHub.

### Fase B: Firma Criptográfica en Entorno Aislado

1. **Descarga y comprobación**:
   - El titular descarga el binario `app-release-unsigned.apk` y comprueba que su hash SHA-256 coincida con la atestación pública mediante el CLI de GitHub (`gh attestation verify`).
2. **Firma con esquema v2 / v3**:
   - En Android, los esquemas de firma APK Signature Scheme v2 y v3 insertan los certificados en el *APK Signing Block* sin alterar el contenido de los archivos ZIP (clases DEX, recursos y assets).
   - El titular ejecuta localmente:
     ```bash
     zipalign -v -p 4 app-release-unsigned.apk Toke-<version>.apk
     apksigner sign --ks toke-release.jks --out Toke-<version>.apk Toke-<version>.apk
     ```
3. **Auditoría retrospectiva**:
   - Un auditor puede extraer el contenido de `Toke-<version>.apk` descartando el bloque de firma y comprobar que el hash de los componentes coincide exactamente con el artefacto atestado por GitHub Actions.

---

## 3. Beneficios del Modelo Propuesto

1. **Confianza verificable (SLSA Nivel 3)**: Los usuarios pueden validar de forma independiente el origen del software sin depender únicamente de la palabra de los desarrolladores.
2. **Cero riesgo para el keystore**: Si GitHub Actions sufre un compromiso de seguridad, los atacantes no obtienen la llave de firma del APK.
3. **Defensa contra suplantación**: Protege tanto al titular como a los usuarios frente a acusaciones de discrepancias entre el código abierto auditado y el APK distribuido.
