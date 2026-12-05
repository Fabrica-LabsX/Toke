// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.operaciones

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flabs.cobrate.components.BilleteraColores
import com.flabs.cobrate.components.TokeIcons
import com.flabs.cobrate.ui.theme.PlusJakartaSans
import com.flabs.cobrate.ui.theme.TokeMedidas
import com.flabs.cobrate.ui.theme.TokePaleta
import com.flabs.cobrate.ui.theme.scrimSolido

/**
 * Fila de chips bajo el buscador: selector de rango de tiempo (hoja modal estilo TOKE) y los
 * filtros de billetera registradas en el negocio. Tocar el chip activo lo desactiva.
 */
@Composable
fun OperacionesChips(
    paleta: TokePaleta,
    esOscuro: Boolean,
    rango: RangoTiempo,
    billetera: FiltroBilletera?,
    billeterasDisponibles: List<FiltroBilletera> = FiltroBilletera.entries,
    onRango: (RangoTiempo) -> Unit,
    onBilletera: (FiltroBilletera?) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChipRango(paleta = paleta, rango = rango, onRango = onRango)

        billeterasDisponibles.forEach { filtro ->
            val activo = billetera == filtro
            ChipBilletera(
                paleta = paleta,
                texto = filtro.etiqueta,
                colorFondo = colorPuntoDe(filtro, esOscuro),
                activo = activo,
                onClick = { onBilletera(if (activo) null else filtro) },
            )
        }
    }
}

private fun colorPuntoDe(filtro: FiltroBilletera, esOscuro: Boolean): Color {
    val par = when (filtro) {
        FiltroBilletera.YAPE -> BilleteraColores.Yape
        FiltroBilletera.PLIN -> BilleteraColores.Plin
        FiltroBilletera.BANCOS -> BilleteraColores.BCP
    }
    return if (esOscuro) par.oscuro else par.claro
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChipRango(
    paleta: TokePaleta,
    rango: RangoTiempo,
    onRango: (RangoTiempo) -> Unit,
) {
    var hojaAbierta by remember { mutableStateOf(false) }
    Surface(
        onClick = { hojaAbierta = true },
        shape = RoundedCornerShape(9999.dp),
        color = paleta.tarjeta,
        border = BorderStroke(1.dp, paleta.borde),
        modifier = Modifier.height(36.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = rango.etiqueta,
                style = textoChip(),
                color = paleta.textoPrincipal,
                maxLines = 1,
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                painter = painterResource(id = TokeIcons.ChevronDown),
                contentDescription = "Cambiar rango de tiempo",
                tint = paleta.textoSecundario,
                modifier = Modifier.size(12.dp),
            )
        }
    }

    if (hojaAbierta) {
        ModalBottomSheet(
            scrimColor = paleta.scrimSolido(),
            onDismissRequest = { hojaAbierta = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = paleta.fondo,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = TokeMedidas.MargenLateral),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Filtrar por fecha",
                    style = TextStyle(fontFamily = PlusJakartaSans, fontWeight = FontWeight.ExtraBold, fontSize = 21.sp),
                    color = paleta.textoPrincipal,
                )
                Text(
                    text = "Elige qué cobros quieres ver en la lista.",
                    style = TextStyle(fontFamily = PlusJakartaSans, fontWeight = FontWeight.Medium, fontSize = 14.sp),
                    color = paleta.textoSecundario,
                )
                RangoTiempo.entries.filter { it != RangoTiempo.SESENTA_MIN }.forEach { opcion ->
                    val activo = opcion == rango
                    Surface(
                        onClick = {
                            hojaAbierta = false
                            onRango(opcion)
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = paleta.tarjeta,
                        border = BorderStroke(if (activo) 2.dp else 1.dp, if (activo) paleta.verde else paleta.borde),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = opcion.etiqueta,
                                style = TextStyle(fontFamily = PlusJakartaSans, fontWeight = FontWeight.Bold, fontSize = 16.sp),
                                color = paleta.textoPrincipal,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                painter = painterResource(id = if (activo) TokeIcons.RadioMarcado else TokeIcons.RadioVacio),
                                contentDescription = null,
                                tint = if (activo) paleta.verde else paleta.bordeControl,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun ChipBilletera(
    paleta: TokePaleta,
    texto: String,
    colorFondo: Color,
    activo: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9999.dp),
        color = colorFondo,
        border = if (activo) BorderStroke(2.dp, paleta.textoPrincipal) else null,
        modifier = Modifier.height(36.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = texto,
                style = textoChip(),
                color = Color.White,
                maxLines = 1,
            )
        }
    }
}

private fun textoChip() = TextStyle(
    fontFamily = PlusJakartaSans,
    fontWeight = FontWeight.SemiBold,
    fontSize = 14.sp,
)
