// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.operaciones

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flabs.cobrate.components.OperacionCard
import com.flabs.cobrate.components.TokeIcons
import com.flabs.cobrate.core.data.CuentaStore
import com.flabs.cobrate.core.data.InMemoryOperationStore
import com.flabs.cobrate.core.data.NegocioStore
import com.flabs.cobrate.core.logic.ErrorMapper
import com.flabs.cobrate.core.logic.FeedbackManager
import com.flabs.cobrate.ui.theme.PlusJakartaSans
import com.flabs.cobrate.ui.theme.TokeMedidas
import com.flabs.cobrate.ui.theme.tokePaleta
import kotlinx.coroutines.launch

@Composable
fun PendientesAsignacionScreen(
    onBack: () -> Unit,
) {
    val paleta = tokePaleta()
    val scope = rememberCoroutineScope()
    val pendientes by InMemoryOperationStore.pendientesAsignacion.collectAsState()
    val negocios by NegocioStore.negocios.collectAsState()
    val sesion by CuentaStore.sesionActual.collectAsState()

    val uid = sesion?.id
    val negociosPropios = remember(negocios, uid) {
        if (uid == null) emptyList() else negocios.filter { it.dueñoCuentaId == uid }
    }

    Scaffold(
        containerColor = paleta.fondo,
        topBar = {
            Surface(color = paleta.fondo) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(id = TokeIcons.FlechaAtras),
                            contentDescription = "Volver",
                            tint = paleta.textoPrincipal,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Text(
                        text = "Cobros por asignar",
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                        ),
                        color = paleta.textoPrincipal,
                        maxLines = 1,
                    )
                }
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = TokeMedidas.MargenLateral, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (pendientes.isEmpty()) {
                item {
                    OperacionesVacio(paleta = paleta, hayOperaciones = false)
                }
            } else {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Elige el negocio",
                            style = TextStyle(
                                fontFamily = PlusJakartaSans,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                            ),
                            color = paleta.textoPrincipal,
                            maxLines = 1,
                        )
                        Box(modifier = Modifier.padding(horizontal = 4.dp)) {
                            Text(
                                text = "${pendientes.size}",
                                style = TextStyle(
                                    fontFamily = PlusJakartaSans,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                ),
                                color = paleta.textoSecundario,
                            )
                        }
                    }
                }
                items(pendientes, key = { it.id }) { op ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OperacionCard(
                            operacion = op,
                            asignacionHabilitada = false,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            negociosPropios.forEach { negocio ->
                                Surface(
                                    onClick = {
                                        scope.launch {
                                            FeedbackManager.setLoading(true, "Asignando cobro...")
                                            val res = InMemoryOperationStore.asignarNegocioPendiente(
                                                operacionId = op.id,
                                                negocioIdDestino = negocio.id,
                                            )
                                            FeedbackManager.setLoading(false)
                                            res.onSuccess {
                                                FeedbackManager.showSuccess("Cobro asignado a ${negocio.nombre}")
                                            }.onFailure { err ->
                                                FeedbackManager.showErrorMessage(
                                                    ErrorMapper.amable(err, "No se pudo asignar el cobro")
                                                )
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    color = paleta.seleccionFondo,
                                    border = BorderStroke(1.dp, paleta.verde),
                                ) {
                                    Text(
                                        text = negocio.nombre,
                                        style = TextStyle(
                                            fontFamily = PlusJakartaSans,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp,
                                        ),
                                        color = paleta.seleccionTexto,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                    }
                }
            }
        }
    }
}
