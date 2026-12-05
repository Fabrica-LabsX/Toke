// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.services

import com.flabs.cobrate.core.model.MetodoDeCobro
import com.flabs.cobrate.core.model.Negocio
import com.flabs.cobrate.core.model.TipoMetodoCobro

/**
 * Resultado de evaluar si corresponde solicitar `requestRebind()`.
 */
internal sealed class ResultadoSolicitudRebind {
    data class Solicitar(val intentoNumero: Int) : ResultadoSolicitudRebind()
    data class Omitido(val motivo: String) : ResultadoSolicitudRebind()
}

/**
 * Coordinador puro del ciclo de vida y recuperación del `NotificationListenerService`.
 * Evita llamadas repetidas innecesarias a `requestRebind()` y protege contra ciclos infinitos.
 */
internal class CoordinadorReconexionListener(
    private val cooldownMs: Long = COOLDOWN_REBIND_MS,
    private val maxIntentosVentana: Int = MAX_INTENTOS_VENTANA,
    private val ventanaLimiteMs: Long = VENTANA_LIMITE_MS,
) {
    @Volatile
    var conectado: Boolean = false
        private set

    @Volatile
    var desvinculacionIntencional: Boolean = false
        private set

    @Volatile
    var rebindPendiente: Boolean = false
        private set

    private var intentosConsecutivos: Int = 0
    private var ultimoRebindMs: Long = 0L
    private var inicioVentanaMs: Long = 0L

    /**
     * Registra la confirmación real de conexión desde `onListenerConnected()`.
     * Devuelve `true` si existía una solicitud de revinculación pendiente.
     */
    @Synchronized
    fun onConnected(): Boolean {
        val eraRebindPendiente = rebindPendiente
        conectado = true
        desvinculacionIntencional = false
        rebindPendiente = false
        intentosConsecutivos = 0
        return eraRebindPendiente
    }

    /**
     * Registra la desconexión desde `onListenerDisconnected()`.
     * Devuelve `true` si la desconexión no fue intencional y corresponde evaluar recuperación.
     */
    @Synchronized
    fun onDisconnected(): Boolean {
        conectado = false
        return !desvinculacionIntencional
    }

    @Synchronized
    fun onDestroy() {
        conectado = false
        rebindPendiente = false
    }

    @Synchronized
    fun marcarDesvinculacionIntencional() {
        desvinculacionIntencional = true
        rebindPendiente = false
    }

    @Synchronized
    fun evaluarSolicitudRebind(
        tokeEncendido: Boolean,
        permisoConcedido: Boolean,
        ahoraMs: Long
    ): ResultadoSolicitudRebind {
        if (!tokeEncendido) {
            return ResultadoSolicitudRebind.Omitido("toke_apagado")
        }
        if (!permisoConcedido) {
            return ResultadoSolicitudRebind.Omitido("permiso_revocado")
        }
        if (conectado) {
            return ResultadoSolicitudRebind.Omitido("ya_conectado")
        }
        if (inicioVentanaMs == 0L || (ahoraMs - inicioVentanaMs) > ventanaLimiteMs) {
            intentosConsecutivos = 0
            inicioVentanaMs = ahoraMs
        }
        if (intentosConsecutivos >= maxIntentosVentana) {
            return ResultadoSolicitudRebind.Omitido("limite_intentos_alcanzado")
        }
        if (rebindPendiente && (ahoraMs - ultimoRebindMs) < cooldownMs) {
            return ResultadoSolicitudRebind.Omitido("cooldown_activo")
        }

        rebindPendiente = true
        desvinculacionIntencional = false
        intentosConsecutivos += 1
        ultimoRebindMs = ahoraMs
        return ResultadoSolicitudRebind.Solicitar(intentosConsecutivos)
    }

    companion object {
        const val COOLDOWN_REBIND_MS = 10_000L
        const val MAX_INTENTOS_VENTANA = 5
        const val VENTANA_LIMITE_MS = 120_000L
    }
}

/**
 * Representa una notificación de fuente confiable retenida temporalmente en memoria
 * mientras los Stores terminan de inicializarse.
 */
internal data class NotificacionPendienteContexto(
    val corrId: String,
    val dedupeKey: String,
    val paquete: String,
    val titulo: String,
    val texto: String,
    val datosAdicionales: String?,
    val postTimeMs: Long,
    val capturadaEnMs: Long,
    val sesionAlCapturar: String?,
)

internal data class ResultadoDrenajePendientes(
    val vigentes: List<NotificacionPendienteContexto>,
    val descartadas: List<Pair<String, String>>,
)

/**
 * Buffer acotado en memoria (sin persistencia en disco) para notificaciones recibidas
 * durante la inicialización tardía de Stores, más deduplicación temporal contra
 * reprocesamiento al reconectar.
 */
internal class BufferNotificacionesPendientes(
    private val maxPendientes: Int = MAX_PENDIENTES,
    private val ttlPendienteMs: Long = TTL_PENDIENTE_MS,
    private val maxDedupe: Int = MAX_DEDUPE,
    private val ttlDedupeMs: Long = TTL_DEDUPE_MS,
) {
    private val pendientes = ArrayList<NotificacionPendienteContexto>()
    private val procesadas = LinkedHashMap<String, Long>()

    @Synchronized
    fun yaProcesada(dedupeKey: String, ahoraMs: Long): Boolean {
        purgarDedupeExpiradas(ahoraMs)
        return procesadas.containsKey(dedupeKey)
    }

    @Synchronized
    fun marcarProcesada(dedupeKey: String, ahoraMs: Long) {
        purgarDedupeExpiradas(ahoraMs)
        procesadas[dedupeKey] = ahoraMs
        while (procesadas.size > maxDedupe) {
            val primero = procesadas.keys.firstOrNull() ?: break
            procesadas.remove(primero)
        }
    }

    @Synchronized
    fun encolarSiNoDuplicada(item: NotificacionPendienteContexto, ahoraMs: Long): Boolean {
        purgarPendientesExpiradas(ahoraMs)
        purgarDedupeExpiradas(ahoraMs)
        if (procesadas.containsKey(item.dedupeKey)) return false
        if (pendientes.any { it.dedupeKey == item.dedupeKey }) return false

        while (pendientes.size >= maxPendientes) {
            pendientes.removeAt(0)
        }
        pendientes.add(item)
        return true
    }

    @Synchronized
    fun drenarVigentes(sesionActual: String?, ahoraMs: Long): ResultadoDrenajePendientes {
        if (pendientes.isEmpty()) {
            return ResultadoDrenajePendientes(emptyList(), emptyList())
        }
        val vigentes = mutableListOf<NotificacionPendienteContexto>()
        val descartadas = mutableListOf<Pair<String, String>>()
        for (item in pendientes) {
            when {
                (ahoraMs - item.capturadaEnMs) > ttlPendienteMs -> {
                    descartadas.add(item.corrId to "caducada")
                }
                item.sesionAlCapturar != null && item.sesionAlCapturar != sesionActual -> {
                    descartadas.add(item.corrId to "cambio_de_sesion")
                }
                else -> {
                    vigentes.add(item)
                }
            }
        }
        pendientes.clear()
        return ResultadoDrenajePendientes(vigentes, descartadas)
    }

    @Synchronized
    fun descartarPorCambioSesion(nuevaSesion: String?): List<String> {
        if (pendientes.isEmpty()) return emptyList()
        val descartadas = mutableListOf<String>()
        val iter = pendientes.iterator()
        while (iter.hasNext()) {
            val item = iter.next()
            if (item.sesionAlCapturar != null && item.sesionAlCapturar != nuevaSesion) {
                descartadas.add(item.corrId)
                iter.remove()
            }
        }
        return descartadas
    }

    @Synchronized
    fun limpiarTodo(): Int {
        val count = pendientes.size
        pendientes.clear()
        return count
    }

    @Synchronized
    fun cantidadPendiente(): Int = pendientes.size

    private fun purgarPendientesExpiradas(ahoraMs: Long) {
        pendientes.removeAll { (ahoraMs - it.capturadaEnMs) > ttlPendienteMs }
    }

    private fun purgarDedupeExpiradas(ahoraMs: Long) {
        val iter = procesadas.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if ((ahoraMs - entry.value) > ttlDedupeMs) {
                iter.remove()
            }
        }
    }

    companion object {
        const val MAX_PENDIENTES = 20
        const val TTL_PENDIENTE_MS = 60_000L
        const val MAX_DEDUPE = 150
        const val TTL_DEDUPE_MS = 10 * 60_000L

        fun construirClaveDedupe(
            paquete: String,
            notifId: Int,
            postTimeMs: Long,
            titulo: String,
            texto: String,
        ): String {
            val firmaContenido = "${titulo.trim()}|${texto.trim()}".hashCode()
            return "$paquete|$notifId|$postTimeMs|$firmaContenido"
        }
    }
}

/**
 * Resultado de la resolución segura del negocio propietario para un cobro detectado.
 */
internal sealed class ResultadoResolucionNegocio {
    data class Resuelto(
        val negocioId: String,
        val metodoCobroId: String?,
        val regla: String,
    ) : ResultadoResolucionNegocio()

    data class Rechazado(val motivo: String) : ResultadoResolucionNegocio()
}

/**
 * Resuelve de forma pura y determinista el negocio propietario destino de un cobro detectado.
 * Garantiza que nunca se seleccione un negocio cuya propiedad (`dueñoCuentaId`) no corresponda
 * al `uid` autenticado.
 */
internal object ResolucionNegocioCobro {
    fun resolver(
        uid: String?,
        todosNegocios: List<Negocio>,
        negocioActivoId: String?,
        metodosPorNegocio: Map<String, List<MetodoDeCobro>>,
        tipoMetodo: TipoMetodoCobro?,
    ): ResultadoResolucionNegocio {
        if (uid.isNullOrBlank()) {
            return ResultadoResolucionNegocio.Rechazado("sin_sesion_activa")
        }
        if (tipoMetodo == null) {
            return ResultadoResolucionNegocio.Rechazado("metodo_no_determinable")
        }

        val todosMisNegocios = todosNegocios.filter { it.dueñoCuentaId == uid }
        if (todosMisNegocios.isEmpty()) {
            return ResultadoResolucionNegocio.Rechazado("usuario_no_es_dueno_de_ningun_negocio")
        }

        val negociosConMetodoActivo = todosMisNegocios.mapNotNull { neg ->
            val metodos = metodosPorNegocio[neg.id].orEmpty()
            val m = metodos.find { it.tipo == tipoMetodo && it.activo && !it.oculto }
            if (m != null) neg to m else null
        }

        val candidato = when {
            negociosConMetodoActivo.size == 1 -> {
                val (neg, m) = negociosConMetodoActivo.first()
                ResultadoResolucionNegocio.Resuelto(neg.id, m.id, "REGLA_A_METODO_ACTIVO")
            }
            negociosConMetodoActivo.size > 1 -> {
                ResultadoResolucionNegocio.Rechazado("violacion_billetera_unica_multiple_activo")
            }
            else -> {
                val seleccionadoPropio = negocioActivoId?.let { id ->
                    todosMisNegocios.find { it.id == id }
                }
                when {
                    seleccionadoPropio != null -> {
                        ResultadoResolucionNegocio.Resuelto(
                            negocioId = seleccionadoPropio.id,
                            metodoCobroId = null,
                            regla = "REGLA_B_SELECCION_PROPIA"
                        )
                    }
                    todosMisNegocios.size == 1 -> {
                        ResultadoResolucionNegocio.Resuelto(
                            negocioId = todosMisNegocios.first().id,
                            metodoCobroId = null,
                            regla = "REGLA_B_UNICO_PROPIO"
                        )
                    }
                    else -> {
                        val motivo = if (negocioActivoId != null) {
                            "negocio_seleccionado_ajeno_con_multiples_propios"
                        } else {
                            "sin_seleccion_propia_inequivoca_con_multiples_propios"
                        }
                        ResultadoResolucionNegocio.Rechazado(motivo)
                    }
                }
            }
        }

        if (candidato is ResultadoResolucionNegocio.Resuelto) {
            val esPropio = todosMisNegocios.any { it.id == candidato.negocioId && it.dueñoCuentaId == uid }
            if (!esPropio) {
                return ResultadoResolucionNegocio.Rechazado("validacion_final_propiedad_fallida")
            }
        }
        return candidato
    }
}
