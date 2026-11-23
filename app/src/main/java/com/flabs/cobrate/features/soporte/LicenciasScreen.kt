// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.soporte

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flabs.cobrate.components.TokeIcons
import com.flabs.cobrate.core.logic.FeedbackManager
import com.flabs.cobrate.features.acceso.BotonAtras
import com.flabs.cobrate.ui.theme.PlusJakartaSans
import com.flabs.cobrate.ui.theme.TokeMedidas
import com.flabs.cobrate.ui.theme.TokePaleta
import com.flabs.cobrate.ui.theme.tokePaleta

private fun estilo(peso: FontWeight, tam: Int) = TextStyle(fontFamily = PlusJakartaSans, fontWeight = peso, fontSize = tam.sp)

/**
 * Pantalla de Licencias y Avisos Legales:
 * Presenta la licencia FSL-1.1-ALv2 de TOKE, el deslinde bancario,
 * la licencia de la tipografía Plus Jakarta Sans y el software de terceros.
 */
@Composable
fun LicenciasScreen(onVolver: () -> Unit) {
    val paleta = tokePaleta()
    val contexto = LocalContext.current
    val infoHuella = remember { HuellaCertificadoUtil.obtenerInfoHuella(contexto) }

    fun abrir(url: String) {
        runCatching {
            contexto.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun copiarHuella(huella: String) {
        val clipboard = contexto.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("Huella SHA-256", huella))
        FeedbackManager.showSuccess("Huella copiada al portapapeles")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(paleta.fondo)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = TokeMedidas.MargenLateral, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(TokeMedidas.EntreGrupos),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BotonAtras(paleta, onVolver)
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = "Licencias y avisos",
                style = estilo(FontWeight.ExtraBold, 22),
                color = paleta.textoPrincipal,
            )
        }

        // 1. Licencia de TOKE
        SeccionTarjeta(paleta, titulo = "Licencia de TOKE") {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = LicenciasContenido.TOKE_LICENCIA_NOMBRE,
                    style = estilo(FontWeight.Bold, 16),
                    color = paleta.textoPrincipal,
                )
                Text(
                    text = "Titular del copyright: ${LicenciasContenido.TOKE_TITULAR}",
                    style = estilo(FontWeight.SemiBold, 13),
                    color = paleta.enlaceVerde,
                )
                Text(
                    text = "Identificador SPDX: ${LicenciasContenido.TOKE_SPDX}",
                    style = estilo(FontWeight.Medium, 12),
                    color = paleta.textoSecundario,
                )
                HorizontalDivider(color = paleta.borde)
                Text(
                    text = LicenciasContenido.TOKE_RESUMEN,
                    style = estilo(FontWeight.Normal, 13),
                    color = paleta.textoPrincipal,
                )
                Surface(
                    onClick = { abrir(LicenciasContenido.TOKE_EULA_URL) },
                    shape = RoundedCornerShape(12.dp),
                    color = paleta.tileFondo,
                    border = BorderStroke(1.dp, paleta.borde),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Leer EULA oficial",
                            style = estilo(FontWeight.Bold, 13),
                            color = paleta.textoPrincipal,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            painter = painterResource(id = TokeIcons.ChevronDerecha),
                            contentDescription = null,
                            tint = paleta.textoSecundario,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                Surface(
                    onClick = { abrir(LicenciasContenido.TOKE_REPO_URL) },
                    shape = RoundedCornerShape(12.dp),
                    color = paleta.tileFondo,
                    border = BorderStroke(1.dp, paleta.borde),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Ver repositorio en GitHub",
                            style = estilo(FontWeight.Bold, 13),
                            color = paleta.textoPrincipal,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            painter = painterResource(id = TokeIcons.ChevronDerecha),
                            contentDescription = null,
                            tint = paleta.textoSecundario,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }

        // 2. Deslinde bancario
        SeccionTarjeta(paleta, titulo = "Deslinde de marcas") {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Marcas de terceros y deslinde",
                    style = estilo(FontWeight.Bold, 15),
                    color = paleta.textoPrincipal,
                )
                Text(
                    text = LicenciasContenido.DESLINDE_BANCARIO,
                    style = estilo(FontWeight.Normal, 13),
                    color = paleta.textoPrincipal,
                )
            }
        }

        // 3. Tipografía
        SeccionTarjeta(paleta, titulo = "Tipografía") {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = LicenciasContenido.FUENTE_NOMBRE,
                    style = estilo(FontWeight.Bold, 15),
                    color = paleta.textoPrincipal,
                )
                Text(
                    text = LicenciasContenido.FUENTE_LICENCIA,
                    style = estilo(FontWeight.SemiBold, 13),
                    color = paleta.enlaceVerde,
                )
                Text(
                    text = LicenciasContenido.FUENTE_COPYRIGHT,
                    style = estilo(FontWeight.Medium, 12),
                    color = paleta.textoSecundario,
                )
                HorizontalDivider(color = paleta.borde)
                Text(
                    text = LicenciasContenido.FUENTE_AVISO,
                    style = estilo(FontWeight.Normal, 13),
                    color = paleta.textoPrincipal,
                )
            }
        }

        // 4. Software de terceros
        SeccionTarjeta(paleta, titulo = "Software de terceros") {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Librerías de código abierto",
                    style = estilo(FontWeight.Bold, 15),
                    color = paleta.textoPrincipal,
                )
                Text(
                    text = "297 dependencias de tiempo de ejecución auditadas bajo licencias permisivas.",
                    style = estilo(FontWeight.Normal, 13),
                    color = paleta.textoSecundario,
                )
                HorizontalDivider(color = paleta.borde)

                LicenciasContenido.licenciasTerceros.forEach { lic ->
                    TarjetaLicenciaColapsable(paleta, lic)
                }
            }
        }

        // 5. Autenticidad de la aplicación
        SeccionTarjeta(paleta, titulo = "Firma y autenticidad") {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Huella criptográfica SHA-256",
                    style = estilo(FontWeight.Bold, 15),
                    color = paleta.textoPrincipal,
                )
                Text(
                    text = infoHuella.detalle,
                    style = estilo(FontWeight.SemiBold, 12),
                    color = when (infoHuella.tipoFirma) {
                        HuellaCertificadoUtil.TipoFirmaCertificado.OFICIAL_RELEASE -> paleta.verde
                        HuellaCertificadoUtil.TipoFirmaCertificado.DEBUG_DESARROLLO -> paleta.ambar
                        else -> paleta.rojo
                    },
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = paleta.tileFondo,
                    border = BorderStroke(1.dp, paleta.borde),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = infoHuella.huellaSha256,
                        style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Normal),
                        color = paleta.textoPrincipal,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                Text(
                    text = "Compara esta huella con la publicada en tokelabs.pages.dev/verificar para confirmar que esta copia es auténtica.",
                    style = estilo(FontWeight.Normal, 12),
                    color = paleta.textoSecundario,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        onClick = { copiarHuella(infoHuella.huellaSha256) },
                        shape = RoundedCornerShape(12.dp),
                        color = paleta.verde,
                        modifier = Modifier.weight(1f),
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 10.dp)) {
                            Text(
                                text = "Copiar huella",
                                style = estilo(FontWeight.Bold, 13),
                                color = paleta.verdeTexto,
                            )
                        }
                    }
                    Surface(
                        onClick = { abrir(LicenciasContenido.TOKE_VERIFICAR_URL) },
                        shape = RoundedCornerShape(12.dp),
                        color = paleta.tileFondo,
                        border = BorderStroke(1.dp, paleta.borde),
                        modifier = Modifier.weight(1f),
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 10.dp)) {
                            Text(
                                text = "Verificar web",
                                style = estilo(FontWeight.Bold, 13),
                                color = paleta.textoPrincipal,
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun SeccionTarjeta(paleta: TokePaleta, titulo: String, contenido: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = titulo.uppercase(),
            style = TextStyle(fontFamily = PlusJakartaSans, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 0.8.sp),
            color = paleta.textoSecundario,
            modifier = Modifier.padding(start = 4.dp),
        )
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = paleta.tarjeta,
            border = BorderStroke(1.dp, paleta.borde),
            modifier = Modifier.fillMaxWidth(),
        ) {
            contenido()
        }
    }
}

@Composable
private fun TarjetaLicenciaColapsable(paleta: TokePaleta, licencia: LicenciaTercero) {
    var expandido by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = paleta.tileFondo,
        border = BorderStroke(1.dp, paleta.borde),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expandido = !expandido },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = licencia.nombre,
                        style = estilo(FontWeight.Bold, 14),
                        color = paleta.textoPrincipal,
                    )
                    Text(
                        text = "SPDX: ${licencia.spdxId}",
                        style = estilo(FontWeight.Medium, 11),
                        color = paleta.textoSecundario,
                    )
                }
                Icon(
                    painter = painterResource(id = TokeIcons.ChevronDerecha),
                    contentDescription = if (expandido) "Colapsar" else "Expandir",
                    tint = paleta.textoSecundario,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = licencia.descripcion,
                style = estilo(FontWeight.Normal, 12),
                color = paleta.textoSecundario,
            )

            AnimatedVisibility(visible = expandido) {
                Column(
                    modifier = Modifier.padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Librerías principales:",
                        style = estilo(FontWeight.Bold, 12),
                        color = paleta.textoPrincipal,
                    )
                    licencia.librerias.forEach { lib ->
                        Text(
                            text = "• $lib",
                            style = estilo(FontWeight.Normal, 11),
                            color = paleta.textoPrincipal,
                        )
                    }
                    HorizontalDivider(color = paleta.borde, modifier = Modifier.padding(vertical = 4.dp))
                    Text(
                        text = "Texto de la licencia:",
                        style = estilo(FontWeight.Bold, 12),
                        color = paleta.textoPrincipal,
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = paleta.fondo,
                        border = BorderStroke(1.dp, paleta.borde),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = licencia.textoCompleto,
                            style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Normal),
                            color = paleta.textoSecundario,
                            modifier = Modifier.padding(8.dp),
                        )
                    }
                }
            }
        }
    }
}
