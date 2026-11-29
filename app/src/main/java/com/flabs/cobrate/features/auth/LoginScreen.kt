// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.auth

import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import com.flabs.cobrate.R
import com.flabs.cobrate.core.data.CuentaStore
import com.flabs.cobrate.core.logic.FeedbackManager
import com.flabs.cobrate.features.acceso.AccesoFondo
import com.flabs.cobrate.features.acceso.AccesoLogica
import com.flabs.cobrate.features.acceso.BotonAtras
import com.flabs.cobrate.features.acceso.EnlaceAcceso
import com.flabs.cobrate.features.acceso.EspacioAcceso
import com.flabs.cobrate.features.acceso.FormLogin
import com.flabs.cobrate.features.acceso.FormPasswords
import com.flabs.cobrate.features.acceso.FormRegistroClave
import com.flabs.cobrate.features.acceso.FormRegistroDatos
import com.flabs.cobrate.features.acceso.FormUnCampo
import com.flabs.cobrate.features.acceso.LogoTokeSuave
import com.flabs.cobrate.features.acceso.TituloAcceso
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.flabs.cobrate.ui.theme.tokePaleta
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

private const val LOGIN_WATCHDOG_MS = 15_000L

@Composable
private fun Titulo(paleta: com.flabs.cobrate.ui.theme.TokePaleta, titulo: String, subtitulo: String? = null) =
    TituloAcceso(paleta, titulo, subtitulo, centrado = true)

private enum class ModoAuth {
    LOGIN,
    RECUPERACION_EMAIL,
    RECUPERACION_OTP,
    RECUPERACION_PASSWORD,
    REGISTRO_PASOS
}

/**
 * Pantalla de acceso: iniciar sesión, recuperar la contraseña y crear la cuenta en pasos.
 * Guarda el estado y hace las llamadas de autenticación; el dibujo vive en `features/acceso`.
 */
@Composable
fun LoginScreen(
    authViewModel: AuthViewModel,
    modoInicialCrear: Boolean = false,
    onVolver: () -> Unit = {}
) {
    var modoAuth by rememberSaveable {
        mutableStateOf(if (modoInicialCrear) ModoAuth.REGISTRO_PASOS else ModoAuth.LOGIN)
    }

    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }

    // Estado Recuperación
    var otpTokenRecuperacion by rememberSaveable { mutableStateOf("") }
    var nuevaPasswordRecuperacion by rememberSaveable { mutableStateOf("") }
    var confirmarPasswordRecuperacion by rememberSaveable { mutableStateOf("") }
    var mostrarDialogoConfirmarCierreOtrasSesiones by rememberSaveable { mutableStateOf(false) }

    // Estado Registro por Pasos (1: Nombre, 2: Correo, 3: OTP, 4: Contraseña)
    var pasoRegistro by rememberSaveable { mutableIntStateOf(1) }
    var nombreRegistro by rememberSaveable { mutableStateOf("") }
    var otpTokenRegistro by rememberSaveable { mutableStateOf("") }
    var passwordRegistro by rememberSaveable { mutableStateOf("") }
    var confirmarPasswordRegistro by rememberSaveable { mutableStateOf("") }
    // El código de correo solo sirve una vez: si crear la cuenta falla, se reintenta sin pedirlo otra vez.
    var codigoRegistroVerificado by rememberSaveable { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val paleta = tokePaleta()
    var accionEnCurso by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            FeedbackManager.setLoading(false)
        }
    }

    fun ejecutarConWatchdog(
        mensaje: String,
        onReintentar: (() -> Unit)? = null,
        alTimeout: (() -> Unit)? = null,
        bloque: suspend () -> Unit,
    ) {
        if (accionEnCurso) return
        scope.launch {
            accionEnCurso = true
            FeedbackManager.setLoading(true, mensaje)
            try {
                withTimeout(LOGIN_WATCHDOG_MS) {
                    bloque()
                }
            } catch (_: TimeoutCancellationException) {
                alTimeout?.invoke()
                FeedbackManager.setLoading(false)
                if (onReintentar != null) {
                    FeedbackManager.showErrorWithRetry(
                        message = "La conexión tardó demasiado. Intenta nuevamente.",
                        onRetry = onReintentar,
                    )
                } else {
                    FeedbackManager.showErrorMessage("La operación tardó demasiado. Intenta nuevamente.")
                }
            } finally {
                accionEnCurso = false
                FeedbackManager.setLoading(false)
            }
        }
    }

    val handleVolver = {
        when (modoAuth) {
            ModoAuth.LOGIN -> onVolver()
            ModoAuth.RECUPERACION_EMAIL -> modoAuth = ModoAuth.LOGIN
            ModoAuth.RECUPERACION_OTP -> modoAuth = ModoAuth.RECUPERACION_EMAIL
            ModoAuth.RECUPERACION_PASSWORD -> {
                // Salir sin cambiar la contraseña: se cierra la sesión que abrió el código.
                RecuperacionEnCurso.terminar()
                authViewModel.cerrarSesion()
                modoAuth = ModoAuth.LOGIN
            }
            ModoAuth.REGISTRO_PASOS -> {
                if (codigoRegistroVerificado) {
                    // Ya se abrió sesión con el código pero no se eligió contraseña: se cierra y se vuelve a empezar.
                    RecuperacionEnCurso.terminar()
                    authViewModel.cerrarSesion()
                    codigoRegistroVerificado = false
                }
                if (pasoRegistro > 1) {
                    pasoRegistro -= 1
                } else if (modoInicialCrear) {
                    // Se entró desde "Crear cuenta": atrás vuelve a la bienvenida, no al inicio de sesión.
                    onVolver()
                } else {
                    modoAuth = ModoAuth.LOGIN
                }
            }
        }
    }

    BackHandler(onBack = handleVolver)

    AccesoFondo(paleta = paleta) {
        BotonAtras(paleta, handleVolver)
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (modoAuth == ModoAuth.REGISTRO_PASOS) {
                // Crear cuenta tiene su propio icono: una persona con "+" sobre la loseta verde de la marca.
                com.flabs.cobrate.features.acceso.IconoAccesoAnimado(paleta, com.flabs.cobrate.components.TokeIcons.PersonaAgregarBlanca, tamano = 76)
            } else {
                LogoTokeSuave(paleta, tamano = 96, descripcion = stringResource(R.string.app_name))
            }
        }

        when (modoAuth) {
            // ---- MODO 1: LOGIN NORMAL ----
            ModoAuth.LOGIN -> {
                Titulo(paleta, "Ingresa a tu cuenta", "¡Bienvenido de vuelta!")
                lateinit var intentarEntrar: () -> Unit
                intentarEntrar = {
                    if (email.isBlank() || password.isBlank()) {
                        FeedbackManager.showErrorMessage("Por favor ingresa tu correo y contraseña.")
                    } else {
                        ejecutarConWatchdog(
                            mensaje = "Iniciando sesión...",
                            onReintentar = intentarEntrar,
                        ) {
                            val result = authViewModel.iniciarSesion(email, password)
                            result.onFailure { err -> FeedbackManager.showError(err) }
                        }
                    }
                }
                FormLogin(
                    paleta = paleta,
                    email = email,
                    onEmail = { email = it },
                    password = password,
                    onPassword = { password = it },
                    passwordVisible = passwordVisible,
                    onAlternarVisible = { passwordVisible = !passwordVisible },
                    onOlvide = { modoAuth = ModoAuth.RECUPERACION_EMAIL },
                    onEntrar = { intentarEntrar() },
                    onCrear = {
                        modoAuth = ModoAuth.REGISTRO_PASOS
                        pasoRegistro = 1
                    },
                )
            }

            // ---- MODO 2: RECUPERACIÓN - EMAIL ----
            ModoAuth.RECUPERACION_EMAIL -> {
                Titulo(paleta, "Recuperar acceso", "Ingresa tu correo para recibir las instrucciones y tu código de verificación.")
                FormUnCampo(
                    paleta = paleta,
                    etiqueta = "Correo electrónico",
                    valor = email,
                    placeholder = "tu@correo.com",
                    teclado = KeyboardType.Email,
                    onCambia = { email = it },
                    textoBoton = "Enviar código",
                    onAccion = {
                        if (!AccesoLogica.correoValido(email)) {
                            FeedbackManager.showErrorMessage("Ingresa un correo electrónico válido.")
                        } else {
                            ejecutarConWatchdog(mensaje = "Enviando código...") {
                                val res = authViewModel.solicitarRecuperacionPassword(email)
                                res.onSuccess {
                                    FeedbackManager.showSuccess("Si el correo está registrado en TOKE!, recibirás un código.")
                                    modoAuth = ModoAuth.RECUPERACION_OTP
                                }.onFailure { err -> FeedbackManager.showError(err) }
                            }
                        }
                    },
                    textoEnlace = "Volver al inicio de sesión",
                    onEnlace = { modoAuth = ModoAuth.LOGIN },
                )
            }

            // ---- MODO 3: RECUPERACIÓN - OTP ----
            ModoAuth.RECUPERACION_OTP -> {
                Titulo(paleta, "Verifica tu código", "Revisa tu bandeja de entrada e ingresa el código enviado a $email")
                FormUnCampo(
                    paleta = paleta,
                    etiqueta = "Código de verificación",
                    valor = otpTokenRecuperacion,
                    placeholder = "Código",
                    teclado = KeyboardType.Number,
                    onCambia = { otpTokenRecuperacion = it },
                    textoBoton = "Verificar código",
                    onAccion = {
                        if (otpTokenRecuperacion.isBlank()) {
                            FeedbackManager.showErrorMessage("Ingresa el código de verificación.")
                        } else {
                            ejecutarConWatchdog(
                                mensaje = "Verificando código...",
                                alTimeout = { RecuperacionEnCurso.terminar() },
                            ) {
                                RecuperacionEnCurso.iniciar() // antes: verificar abre sesión y la navegación no debe saltar
                                val res = authViewModel.verificarOtpRecuperacion(email, otpTokenRecuperacion)
                                res.onSuccess {
                                    FeedbackManager.showSuccess("Código verificado correctamente.")
                                    modoAuth = ModoAuth.RECUPERACION_PASSWORD
                                }.onFailure { err ->
                                    RecuperacionEnCurso.terminar()
                                    FeedbackManager.showErrorMessage(com.flabs.cobrate.core.logic.ErrorMapper.amable(err, "Código de verificación inválido o expirado."))
                                }
                            }
                        }
                    },
                    textoEnlace = "Cambiar correo o reenviar",
                    onEnlace = { modoAuth = ModoAuth.RECUPERACION_EMAIL },
                )
            }

            // ---- MODO 4: RECUPERACIÓN - NUEVA CONTRASEÑA ----
            ModoAuth.RECUPERACION_PASSWORD -> {
                Titulo(paleta, "Nueva contraseña", "Establece tu nueva contraseña para acceder a TOKE!.")
                FormPasswords(
                    paleta = paleta,
                    etiqueta = "Nueva contraseña",
                    password = nuevaPasswordRecuperacion,
                    onPassword = { nuevaPasswordRecuperacion = it },
                    confirmacion = confirmarPasswordRecuperacion,
                    onConfirmacion = { confirmarPasswordRecuperacion = it },
                    textoBoton = "Aceptar y actualizar",
                    onAccion = {
                        val error = AccesoLogica.errorPasswords(nuevaPasswordRecuperacion, confirmarPasswordRecuperacion)
                        if (error != null) {
                            FeedbackManager.showErrorMessage(error)
                        } else {
                            mostrarDialogoConfirmarCierreOtrasSesiones = true
                        }
                    },
                    textoEnlace = "Continuar sin cambiar",
                    onEnlace = {
                        FeedbackManager.showSuccess("Sesión iniciada correctamente.")
                        RecuperacionEnCurso.terminar()
                    },
                )
            }

            // ---- MODO 5: REGISTRO EN 2 PASOS ----
            ModoAuth.REGISTRO_PASOS -> {
                Titulo(
                    paleta,
                    "Crea tu cuenta",
                    if (pasoRegistro <= 1) "Paso 1 de 2 · Tus datos" else "Paso 2 de 2 · Confirma tu correo",
                )
                if (pasoRegistro <= 1) {
                    FormRegistroDatos(
                        paleta = paleta,
                        nombre = nombreRegistro,
                        onNombre = { nombreRegistro = it },
                        email = email,
                        onEmail = { email = it },
                        onContinuar = {
                            val errorNombre = AccesoLogica.errorNombreUsuario(nombreRegistro)
                            if (errorNombre != null) {
                                FeedbackManager.showErrorMessage(errorNombre)
                            } else if (!AccesoLogica.correoValido(email)) {
                                FeedbackManager.showErrorMessage("Ingresa un correo electrónico válido.")
                            } else {
                                ejecutarConWatchdog(mensaje = "Enviando código de confirmación...") {
                                    val res = authViewModel.solicitarOtpRegistro(email)
                                    res.onSuccess {
                                        FeedbackManager.showSuccess("Código enviado a $email")
                                        codigoRegistroVerificado = false
                                        pasoRegistro = 2
                                    }.onFailure { err -> FeedbackManager.showError(err) }
                                }
                            }
                        },
                    )
                } else {
                    FormRegistroClave(
                        paleta = paleta,
                        email = email,
                        codigo = otpTokenRegistro,
                        onCodigo = {
                            otpTokenRegistro = it
                            codigoRegistroVerificado = false
                        },
                        password = passwordRegistro,
                        onPassword = { passwordRegistro = it },
                        confirmacion = confirmarPasswordRegistro,
                        onConfirmacion = { confirmarPasswordRegistro = it },
                        onCompletar = {
                            val error = AccesoLogica.errorPasswords(passwordRegistro, confirmarPasswordRegistro)
                            if (otpTokenRegistro.isBlank()) {
                                FeedbackManager.showErrorMessage("Ingresa el código enviado a tu correo.")
                            } else if (error != null) {
                                FeedbackManager.showErrorMessage(error)
                            } else {
                                ejecutarConWatchdog(
                                    mensaje = "Verificando código...",
                                    alTimeout = { RecuperacionEnCurso.terminar() },
                                ) {
                                    // Verificar el código abre sesión: sin esta marca la app saltaría a Inicio y
                                    // cancelaría el guardado del nombre y la contraseña.
                                    RecuperacionEnCurso.iniciar()
                                    if (!codigoRegistroVerificado) {
                                        val verif = authViewModel.verificarOtpRegistro(email, otpTokenRegistro)
                                        if (verif.isFailure) {
                                            RecuperacionEnCurso.terminar()
                                            FeedbackManager.showErrorMessage(
                                                com.flabs.cobrate.core.logic.ErrorMapper.amable(verif.exceptionOrNull(), "Código incorrecto o expirado.")
                                            )
                                            return@ejecutarConWatchdog
                                        }
                                        codigoRegistroVerificado = true
                                    }
                                    FeedbackManager.setLoading(true, "Completando registro...")
                                    val res = authViewModel.completarRegistro(nombreRegistro, passwordRegistro)
                                    res.onSuccess {
                                        // El nombre elegido reemplaza al que se dedujo del correo al abrir la sesión.
                                        CuentaStore.actualizarNombre(nombreRegistro)
                                        FeedbackManager.showSuccess("¡Bienvenido a TOKE!, ${nombreRegistro.trim()}")
                                        RecuperacionEnCurso.terminar()
                                    }.onFailure { err -> FeedbackManager.showError(err) }
                                }
                            }
                        },
                    )
                }
                EnlaceAcceso(paleta, "¿Ya tienes cuenta? Inicia sesión", onClick = {
                    modoAuth = ModoAuth.LOGIN
                })
            }
        }
        if (modoAuth == ModoAuth.LOGIN || modoAuth == ModoAuth.REGISTRO_PASOS) {
            Spacer(modifier = Modifier.weight(1f))
            com.flabs.cobrate.features.acceso.AvisoTerminos(paleta)
        }
        EspacioAcceso(8)
    }

    if (mostrarDialogoConfirmarCierreOtrasSesiones) {
        AlertDialog(
            onDismissRequest = { mostrarDialogoConfirmarCierreOtrasSesiones = false },
            containerColor = paleta.tarjeta,
            title = { Text("Advertencia de seguridad", fontWeight = FontWeight.Bold, color = paleta.textoPrincipal) },
            text = {
                Text(
                    "Al actualizar tu contraseña, por seguridad se cerrarán las sesiones activas en otros dispositivos.",
                    color = paleta.textoSecundario,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        mostrarDialogoConfirmarCierreOtrasSesiones = false
                        ejecutarConWatchdog(mensaje = "Actualizando contraseña...") {
                            val res = authViewModel.actualizarPasswordYRevocarOtros(nuevaPasswordRecuperacion)
                            res.onSuccess {
                                FeedbackManager.showSuccess("Contraseña actualizada. Otras sesiones han sido cerradas.")
                                modoAuth = ModoAuth.LOGIN
                                RecuperacionEnCurso.terminar() // la sesión ya está abierta: ahora sí entra a la app
                            }.onFailure { err -> FeedbackManager.showError(err) }
                        }
                    }
                ) {
                    Text("Entendido y actualizar", fontWeight = FontWeight.Bold, color = paleta.enlaceVerde)
                }
            },
            dismissButton = {
                TextButton(onClick = { mostrarDialogoConfirmarCierreOtrasSesiones = false }) {
                    Text("Cancelar", color = paleta.textoSecundario)
                }
            }
        )
    }
}
