// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.onboarding
import com.flabs.cobrate.ui.theme.TokeRojo
import com.flabs.cobrate.ui.theme.TokeAmbarTexto

import android.util.Log
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flabs.cobrate.R
import com.flabs.cobrate.components.TokeIcons
import com.flabs.cobrate.core.data.CuentaStore
import com.flabs.cobrate.core.data.InvitacionRepository
import com.flabs.cobrate.core.data.NegocioStore
import com.flabs.cobrate.core.logic.ErrorMapper
import com.flabs.cobrate.core.logic.FeedbackManager
import com.flabs.cobrate.core.logic.LogSeguro
import com.flabs.cobrate.core.logic.TokeErrorCodes
import com.flabs.cobrate.core.model.InvitacionTrabajador
import com.flabs.cobrate.core.model.PreviewInvitacion
import com.flabs.cobrate.features.acceso.AccesoFondo
import com.flabs.cobrate.features.acceso.AccesoLogica
import com.flabs.cobrate.features.acceso.AvisoAcceso
import com.flabs.cobrate.features.acceso.BotonAcceso
import com.flabs.cobrate.features.acceso.BotonAtras
import com.flabs.cobrate.features.acceso.EspacioAcceso
import com.flabs.cobrate.features.acceso.TituloAcceso
import com.flabs.cobrate.ui.theme.PlusJakartaSans
import com.flabs.cobrate.ui.theme.TokeMedidas
import com.flabs.cobrate.ui.theme.TokePaleta
import com.flabs.cobrate.ui.theme.tokePaleta
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Pantalla "Negocio encontrado": muestra el negocio y quién invitó antes de aceptar la invitación.
 */
@Composable
fun ConfirmarInvitacionScreen(
    codigo: String,
    invitacion: InvitacionTrabajador? = null,
    onAceptada: () -> Unit,
    onVolver: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val repository = remember { InvitacionRepository() }
    val paleta = tokePaleta()

    var preview by remember { mutableStateOf<PreviewInvitacion?>(null) }
    var loading by remember { mutableStateOf(true) }
    var aceptando by remember { mutableStateOf(false) }
    var errorPreview by remember { mutableStateOf<String?>(null) }
    var errorAceptar by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(codigo) {
        loading = true
        errorPreview = null
        repository.obtenerPreview(codigo)
            .onSuccess {
                preview = it
                loading = false
                if (it == null) {
                    LogSeguro.w("TokeInvitacion", "preview devolvió null")
                    errorPreview = "Código de invitación no encontrado. Código de ayuda: ${TokeErrorCodes.INVITACION_NO_ENCONTRADA}"
                }
            }
            .onFailure { throwable ->
                LogSeguro.e("TokeInvitacion", "preview falló", throwable)
                errorPreview = ErrorMapper.translateInvitacionError(
                    throwable,
                    TokeErrorCodes.ERROR_VERIFICANDO_INVITACION
                )
                loading = false
            }
    }

    AccesoFondo(paleta = paleta, esDesplazable = true) {
        BotonAtras(paleta, onVolver)
        TituloAcceso(paleta, stringResource(R.string.encontrado_titulo))

        if (loading) {
            Box(modifier = Modifier.fillMaxWidth().height(140.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = paleta.verde)
            }
        }
        errorPreview?.let { MensajeError(it) }
        errorAceptar?.let { MensajeError(it) }

        if (!loading && errorPreview == null) {
            val negocio = preview?.negocioNombre ?: "Comercio"
            val dueno = remember(preview) {
                AccesoLogica.nombreDueno(preview?.duenoNombreVisible, preview?.duenoUsername)
            }
            Spacer(modifier = Modifier.height(TokeMedidas.EntreTituloYContenido))
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TarjetaNegocio(paleta, negocio, stringResource(R.string.encontrado_te_invito, dueno))
                Spacer(modifier = Modifier.height(14.dp))
                AvisoAcceso(
                    paleta = paleta,
                    titulo = stringResource(R.string.encontrado_verificacion_importante),
                    texto = stringResource(R.string.encontrado_verificacion_texto),
                )
            }
            Spacer(modifier = Modifier.height(TokeMedidas.EntreTituloYContenido))
        } else {
            Spacer(modifier = Modifier.height(TokeMedidas.EntreTituloYContenido))
        }
        BotonAcceso(
            paleta = paleta,
            texto = stringResource(R.string.encontrado_aceptar),
            principal = !loading && !aceptando && errorPreview == null,
        ) {
            if (loading || aceptando || errorPreview != null) return@BotonAcceso
            aceptando = true
            scope.launch {
                try {
                    errorAceptar = null
                    FeedbackManager.setLoading(true, "Uniéndose al negocio...")
                    var cuentaId = CuentaStore.sesionActual.value?.id

                    if (cuentaId == null) {
                        val cuentaReady = withTimeoutOrNull(8000L) {
                            CuentaStore.sesionActual.filter { it != null }.first()
                        }
                        cuentaId = cuentaReady?.id
                    }

                    if (cuentaId == null) {
                        errorAceptar = "Sesión del trabajador no disponible. Código de ayuda: ${TokeErrorCodes.SESION_TRABAJADOR_NO_DISPONIBLE}"
                        return@launch
                    }

                    repository.aceptarInvitacion(codigo)
                        .onSuccess { resultado ->
                            if (resultado.exito) {
                                CuentaStore.sincronizarDatos(cuentaId, forzar = true)
                                preview?.negocioId?.let { negId ->
                                    if (NegocioStore.buscarPorId(negId) != null) {
                                        NegocioStore.seleccionarNegocio(negId)
                                    }
                                }
                                FeedbackManager.setLoading(false)
                                FeedbackManager.showSuccess(resultado.mensaje)
                                onAceptada()
                            } else {
                                errorAceptar = "${resultado.mensaje} (Código de ayuda: ${TokeErrorCodes.ERROR_ACEPTANDO_INVITACION})"
                            }
                        }
                        .onFailure { throwable ->
                            LogSeguro.e("TokeInvitacion", "aceptarInvitacion falló", throwable)
                            errorAceptar = ErrorMapper.translateInvitacionError(
                                throwable,
                                TokeErrorCodes.ERROR_ACEPTANDO_INVITACION
                            )
                        }
                } finally {
                    FeedbackManager.setLoading(false)
                    aceptando = false
                }
            }
        }
        BotonAcceso(
            paleta = paleta,
            texto = stringResource(R.string.pausado_volver),
            principal = false,
            onClick = onVolver,
        )
        Text(
            text = stringResource(R.string.encontrado_footer_nota),
            style = TextStyle(fontFamily = PlusJakartaSans, fontWeight = FontWeight.Medium, fontSize = 11.5.sp),
            color = paleta.textoSecundario,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun TarjetaNegocio(paleta: TokePaleta, negocio: String, invito: String) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = paleta.tarjeta,
        border = BorderStroke(1.dp, paleta.borde),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(shape = RoundedCornerShape(18.dp), color = paleta.tileFondo, modifier = Modifier.size(72.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(id = TokeIcons.Tienda),
                        contentDescription = null,
                        tint = paleta.textoPrincipal,
                        modifier = Modifier.size(36.dp),
                    )
                }
            }
            Text(
                text = negocio,
                style = TextStyle(fontFamily = PlusJakartaSans, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp),
                color = paleta.textoPrincipal,
                textAlign = TextAlign.Center,
            )
            Surface(
                shape = RoundedCornerShape(9999.dp),
                color = paleta.tileFondo,
                border = BorderStroke(1.dp, paleta.bordeControl)
            ) {
                Text(
                    text = invito,
                    style = TextStyle(fontFamily = PlusJakartaSans, fontWeight = FontWeight.Bold, fontSize = 13.5.sp),
                    color = paleta.textoSecundario,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun MensajeError(texto: String) {
    val paleta = tokePaleta()
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = paleta.rojoFondo,
        border = BorderStroke(1.dp, paleta.rojoBorde),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = texto,
            modifier = Modifier.padding(16.dp),
            style = TextStyle(fontFamily = PlusJakartaSans, fontWeight = FontWeight.Medium, fontSize = 14.sp),
            color = paleta.rojo,
        )
    }
}
