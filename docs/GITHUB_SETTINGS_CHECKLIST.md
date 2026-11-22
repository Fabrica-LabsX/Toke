<!--
SPDX-FileCopyrightText: 2026 Diego Ale. C.
SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2
-->

# Checklist de Configuración de Seguridad en GitHub: Fabrica-LabsX/Toke

> **BORRADOR – guía técnica para el titular y el equipo operador.**

Este documento detalla las configuraciones manuales que deben aplicarse directamente en la interfaz web de GitHub (`github.com/Fabrica-LabsX/Toke/settings`) para asegurar la integridad de la cadena de suministro, evitar filtraciones accidentales de credenciales y prevenir la alteración maliciosa del código.

---

## 1. Acceso y Autenticación de Cuentas

- [ ] **2FA obligatorio (Two-Factor Authentication)**:
  - Activar en la configuración de la organización `Fabrica-LabsX` (`Settings > Security > Require two-factor authentication`).
  - Todas las cuentas con acceso al repositorio deben tener 2FA activo mediante llave de seguridad física (FIDO2/WebAuthn) o app autenticadora (TOTP).
- [ ] **Auditoría de llaves SSH y Personal Access Tokens (PAT)**:
  - Utilizar únicamente Fine-Grained Personal Access Tokens con permisos mínimos sobre este repositorio y expiración obligatoria de máximo 90 días.

---

## 2. Reglas de Protección de Rama (`main`)

Navegar a `Settings > Branches > Add branch protection rule`:
- [ ] **Branch name pattern**: `main`
- [ ] **Require a pull request before merging**:
  - Exigir revisión antes de incorporar cambios a la rama principal.
- [ ] **Require status checks to pass before merging**:
  - Marcar como obligatoria la ejecución de pruebas unitarias (`testDebugUnitTest`) y compilación (`assembleDebug`).
  - Requiere que las ramas estén actualizadas con `main` antes de hacer merge (*Require branches to be up to date before merging*).
- [ ] **Require signed commits**:
  - Solo permite mergear commits que cuenten con firma criptográfica verificada (GPG o SSH).
- [ ] **Do not allow bypassing the above settings**:
  - Aplicar las reglas incluso a administradores del repositorio para evitar commits directos involuntarios.
- [ ] **Block force pushes**:
  - Impedir reescrituras de historia (`git push --force` / `--force-with-lease`).
- [ ] **Block deletions**:
  - Evitar el borrado accidental de la rama `main`.

---

## 3. Seguridad de Código y Prevención de Filtraciones

Navegar a `Settings > Code security and analysis`:
- [ ] **Dependabot Alerts**: Habilitado (alertas de vulnerabilidades en dependencias de Gradle).
- [ ] **Dependabot Security Updates**: Habilitado (creación automática de PRs para parches de seguridad).
- [ ] **Secret Scanning**: Habilitado.
- [ ] **Secret Scanning Push Protection**: Habilitado (rechaza activamente cualquier push que contenga API keys de Supabase, tokens de Firebase, llaves privadas o certificados).
- [ ] **Private Vulnerability Reporting**: Habilitado (permite a investigadores reportar vulnerabilidades de forma privada sin exponerlas públicamente).

---

## 4. Firma de Commits y Tags Locales

En la máquina local de desarrollo (`Diego Ale. C.`):
- [ ] **Configurar firma de commits**:
  ```bash
  # Para llave SSH
  git config --global gpg.format ssh
  git config --global user.signingkey ~/.ssh/id_ed25519.pub
  git config --global commit.gpgsign true
  git config --global tag.gpgsign true
  ```
- [ ] **Firma obligatoria de tags de release**:
  ```bash
  git tag -s v1.X.Y -m "Release v1.X.Y: versión oficial firmada"
  ```
- [ ] **Activar "Vigilant Mode" en GitHub**:
  En `github.com/settings/keys`, marcar *Flag signing status on unverified commits*.
