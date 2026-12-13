// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.services

import com.flabs.cobrate.core.model.MetodoDeCobro
import com.flabs.cobrate.core.model.Negocio
import com.flabs.cobrate.core.model.TipoMetodoCobro
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID

internal sealed class ResultadoSolicitudRebind {
    data class Solicitar(val intentoNumero: Int) : ResultadoSolicitudRebind()
    data class Omitido(val motivo: String) : ResultadoSolicitudRebind()
}

internal class CoordinadorReconexionListener(
    private val cooldownMs: Long = COOLDOWN_REBIND_MS,
    private val maxIntentosVentana: Int = MAX_INTENTOS_VENTANA,
    private val ventanaLimiteMs: Long = VENTANA_LIMITE_MS,
    private val tiempoEstableReinicioMs: Long = TIEMPO_ESTABLE_REINICIO_MS,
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
    private var conectadoDesdeMs: Long = 0L

    @Synchronized
    fun onConnected(ahoraMs: Long = System.currentTimeMillis()): Boolean {
        val eraRebindPendiente = rebindPendiente
        conectado = true
        desvinculacionIntencional = false
        rebindPendiente = false
        conectadoDesdeMs = ahoraMs
        return eraRebindPendiente
    }

    @Synchronized
    fun onDisconnected(ahoraMs: Long = System.currentTimeMillis()): Boolean {
        if (conectado && conectadoDesdeMs > 0L && (ahoraMs - conectadoDesdeMs) >= tiempoEstableReinicioMs) {
            intentosConsecutivos = 0
            inicioVentanaMs = 0L
        }
        conectado = false
        conectadoDesdeMs = 0L
        return !desvinculacionIntencional
    }

    @Synchronized
    fun onDestroy() {
        conectado = false
        rebindPendiente = false
        conectadoDesdeMs = 0L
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
        ahoraMs: Long,
        forzar: Boolean = false,
        contarIntento: Boolean = true,
    ): ResultadoSolicitudRebind {
        if (!tokeEncendido) {
            return ResultadoSolicitudRebind.Omitido("toke_apagado")
        }
        if (!permisoConcedido) {
            return ResultadoSolicitudRebind.Omitido("permiso_revocado")
        }
        if (conectado && !forzar) {
            return ResultadoSolicitudRebind.Omitido("ya_conectado")
        }
        if (!forzar) {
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
        }

        rebindPendiente = true
        desvinculacionIntencional = false
        if (contarIntento) intentosConsecutivos += 1
        ultimoRebindMs = ahoraMs
        return ResultadoSolicitudRebind.Solicitar(intentosConsecutivos)
    }

    companion object {
        const val COOLDOWN_REBIND_MS = 10_000L
        const val MAX_INTENTOS_VENTANA = 5
        const val VENTANA_LIMITE_MS = 120_000L
        const val TIEMPO_ESTABLE_REINICIO_MS = 30_000L
    }
}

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
    val esEventoEnVivo: Boolean = true,
)

internal data class NotificacionDrenada(
    val item: NotificacionPendienteContexto,
    val tardio: Boolean,
)

internal data class ResultadoDrenajePendientes(
    val vigentes: List<NotificacionDrenada>,
    val descartadas: List<Pair<String, String>>,
)

internal class BufferNotificacionesPendientes(
    private val maxPendientes: Int = MAX_PENDIENTES,
    private val ttlPendienteMs: Long = TTL_PENDIENTE_MS,
    private val maxDedupe: Int = MAX_DEDUPE,
    private val ttlDedupeMs: Long = TTL_DEDUPE_MS,
) {
    private val pendientes = ArrayList<NotificacionPendienteContexto>()
    private val procesadas = LinkedHashMap<String, Long>()

    // Reserva atómica para que evento en vivo y recuperación activa no procesen el mismo cobro.
    @Synchronized
    fun intentarReservarParaProcesar(dedupeKey: String, ahoraMs: Long): Boolean {
        purgarDedupeExpiradas(ahoraMs)
        if (procesadas.containsKey(dedupeKey)) return false
        procesadas[dedupeKey] = ahoraMs
        while (procesadas.size > maxDedupe) {
            val primero = procesadas.keys.firstOrNull() ?: break
            procesadas.remove(primero)
        }
        return true
    }

    @Synchronized
    fun encolarSiNoDuplicada(item: NotificacionPendienteContexto, ahoraMs: Long): Boolean {
        purgarPendientesExpiradas(ahoraMs)
        purgarDedupeExpiradas(ahoraMs)
        if (procesadas.containsKey(item.dedupeKey)) return false
        if (pendientes.any { it.dedupeKey == item.dedupeKey }) return false

        while (pendientes.size >= maxPendientes) {
            val idxDescartable = pendientes.indexOfFirst { it.sesionAlCapturar != null }
            pendientes.removeAt(if (idxDescartable >= 0) idxDescartable else 0)
        }
        pendientes.add(item)
        return true
    }

    @Synchronized
    fun drenarVigentes(sesionActual: String?, ahoraMs: Long): ResultadoDrenajePendientes {
        if (pendientes.isEmpty()) {
            return ResultadoDrenajePendientes(emptyList(), emptyList())
        }
        val vigentes = mutableListOf<NotificacionDrenada>()
        val descartadas = mutableListOf<Pair<String, String>>()
        for (item in pendientes) {
            val esTardio = (ahoraMs - item.capturadaEnMs) > ttlPendienteMs
            when {
                item.sesionAlCapturar == null -> {
                    vigentes.add(NotificacionDrenada(item, tardio = esTardio))
                }
                item.sesionAlCapturar != sesionActual -> {
                    descartadas.add(item.corrId to "cambio_de_sesion")
                }
                else -> {
                    vigentes.add(NotificacionDrenada(item, tardio = esTardio))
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
        pendientes.removeAll { it.sesionAlCapturar != null && (ahoraMs - it.capturadaEnMs) > ttlPendienteMs }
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
            val firmaContenido = sha256Bytes("${titulo.trim()}|${texto.trim()}")
                .joinToString("") { "%02x".format(it) }
            return "$paquete|$notifId|$postTimeMs|$firmaContenido"
        }

        fun idDeterministaEvento(dedupeKey: String): String =
            uuidDesdeSha256("evt:$dedupeKey")

        fun idDeterministaOperacion(dedupeKey: String): String =
            uuidDesdeSha256("op:$dedupeKey")

        private fun sha256Bytes(entrada: String): ByteArray =
            MessageDigest.getInstance("SHA-256").digest(entrada.toByteArray(Charsets.UTF_8))

        private fun uuidDesdeSha256(entrada: String): String {
            val hash128 = sha256Bytes(entrada).copyOf(16)
            val buffer = ByteBuffer.wrap(hash128)
            return UUID(buffer.long, buffer.long).toString()
        }
    }
}

internal sealed class ResultadoResolucionNegocio {
    data class Resuelto(
        val negocioId: String,
        val metodoCobroId: String,
        val regla: String,
    ) : ResultadoResolucionNegocio()

    data class PendienteAsignacion(
        val motivo: String,
        val negociosCandidatosIds: List<String>,
    ) : ResultadoResolucionNegocio()

    data class Rechazado(val motivo: String) : ResultadoResolucionNegocio()
}

internal object ResolucionNegocioCobro {
    fun resolver(
        uid: String?,
        todosNegocios: List<Negocio>,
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
            val m = metodos.find { it.tipo == tipoMetodo && it.activo }
            if (m != null) neg to m else null
        }

        return when {
            negociosConMetodoActivo.size == 1 -> {
                val (neg, m) = negociosConMetodoActivo.first()
                if (neg.dueñoCuentaId != uid) {
                    ResultadoResolucionNegocio.Rechazado("validacion_final_propiedad_fallida")
                } else {
                    ResultadoResolucionNegocio.Resuelto(neg.id, m.id, "REGLA_METODO_VINCULADO")
                }
            }
            negociosConMetodoActivo.size > 1 -> {
                ResultadoResolucionNegocio.PendienteAsignacion(
                    motivo = "multiples_metodos_vinculados",
                    negociosCandidatosIds = negociosConMetodoActivo.map { it.first.id }
                )
            }
            else -> {
                ResultadoResolucionNegocio.PendienteAsignacion(
                    motivo = "sin_metodo_vinculado",
                    negociosCandidatosIds = todosMisNegocios.map { it.id }
                )
            }
        }
    }
}
