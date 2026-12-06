// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.mantenimiento

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flabs.cobrate.R
import com.flabs.cobrate.features.acceso.BotonAcceso
import com.flabs.cobrate.features.acceso.LogoToke
import com.flabs.cobrate.ui.theme.PlusJakartaSans
import com.flabs.cobrate.ui.theme.TokeMedidas
import com.flabs.cobrate.ui.theme.tokePaleta

private fun estilo(peso: FontWeight, tam: Int) =
    TextStyle(fontFamily = PlusJakartaSans, fontWeight = peso, fontSize = tam.sp)

/**
 * Pantalla completa de mantenimiento. Bloquea solo la interfaz (Atrás no sale);
 * los servicios de cobro y el listener siguen operando en segundo plano.
 */
@Composable
fun MantenimientoPantalla(
    estado: EstadoServicio,
    onReintentar: () -> Unit,
    onSalir: () -> Unit,
) {
    val paleta = tokePaleta()
    val titulo = estado.titulo?.trim()?.takeIf { it.isNotEmpty() }
    val mensaje = estado.mensaje?.trim()?.takeIf { it.isNotEmpty() }
    val horaLima = remember(estado.finEstimado) {
        MantenimientoLogica.formatoHoraLima12h(estado.finEstimado)
    }

    BackHandler(enabled = true) {}

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(paleta.fondo)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = TokeMedidas.MargenLateral, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(TokeMedidas.EntreGrupos),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(TokeMedidas.EntreGrupos),
        ) {
            LogoToke(paleta, tamano = 52, descripcion = "TOKE")
            if (titulo != null) {
                Text(
                    text = titulo,
                    style = estilo(FontWeight.ExtraBold, 24),
                    color = paleta.textoPrincipal,
                )
            }
            if (mensaje != null) {
                Text(
                    text = mensaje,
                    style = estilo(FontWeight.Medium, 15),
                    color = paleta.textoSecundario,
                )
            }
            if (horaLima != null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = paleta.tarjeta,
                    border = BorderStroke(1.dp, paleta.borde),
                ) {
                    Text(
                        text = stringResource(R.string.mantenimiento_volvemos_aprox, horaLima),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(TokeMedidas.PaddingTarjeta),
                        style = estilo(FontWeight.Bold, 14),
                        color = paleta.textoPrincipal,
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = paleta.tileFondo,
                border = BorderStroke(1.dp, paleta.borde),
            ) {
                Text(
                    text = stringResource(R.string.mantenimiento_cobros_siguen),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(TokeMedidas.PaddingTarjeta),
                    style = estilo(FontWeight.SemiBold, 14),
                    color = paleta.textoPrincipal,
                )
            }
        }

        BotonAcceso(
            paleta = paleta,
            texto = stringResource(R.string.actualizacion_reintentar),
            principal = true,
            onClick = onReintentar,
        )
        BotonAcceso(
            paleta = paleta,
            texto = stringResource(R.string.actualizacion_salir),
            principal = false,
            onClick = onSalir,
        )
    }
}
