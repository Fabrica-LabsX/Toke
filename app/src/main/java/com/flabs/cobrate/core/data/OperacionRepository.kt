// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.data

import com.flabs.cobrate.core.data.dto.SafeTipoMetodoCobroSerializer
import com.flabs.cobrate.core.logic.LogSeguro
import com.flabs.cobrate.core.logic.SolicitudMetricas
import com.flabs.cobrate.core.model.CambioDeEstado
import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.core.model.OrigenOperacion
import com.flabs.cobrate.core.model.TipoMetodoCobro
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.user.UserSession
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.rpc
import io.github.jan.supabase.postgrest.query.Order
import io.ktor.client.plugins.ResponseException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** Serializador tolerante para [EstadoOperacion] ante variaciones de mayúsculas en servidor. */
internal object SafeEstadoOperacionSerializer : KSerializer<EstadoOperacion> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("EstadoOperacion", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: EstadoOperacion) =
        encoder.encodeString(value.name)

    override fun deserialize(decoder: Decoder): EstadoOperacion {
        val raw = runCatching { decoder.decodeString() }.getOrNull()?.trim()?.uppercase() ?: return EstadoOperacion.SIN_ASIGNAR
        return runCatching { EstadoOperacion.valueOf(raw) }.getOrDefault(EstadoOperacion.SIN_ASIGNAR)
    }
}

/**
 * Error recuperable cuando no existe una sesión Supabase Auth vigente o el servidor responde 401.
 * No debe descartarse la operación pendiente ni marcarse como confirmada/cuota consumida.
 */
internal class SesionSupabaseNoDisponibleException(
    val codigoHttp: Int? = null,
    message: String
) : Exception(message)

internal class OperacionYaRegistradaException(
    val origenEventoId: String
) : Exception("Operación ya registrada para origen $origenEventoId")

/**
 * Abstracción mínima sobre la sesión de Supabase Auth para validar/refrescar el JWT antes de insertar
 * operaciones y permitir pruebas unitarias deterministas sin red.
 */
internal interface ProveedorSesionOperacion {
    suspend fun asegurarTokenVigente(forzarRefresco: Boolean = false): Result<String>
}

internal object SupabaseProveedorSesionOperacion : ProveedorSesionOperacion {
    private const val TAG = "OperacionAuth"
    private const val MARGEN_EXPIRACION_SEG = 30L
    internal const val TIMEOUT_AUTH_INIT_MS = 5_000L

    override suspend fun asegurarTokenVigente(forzarRefresco: Boolean): Result<String> {
        val auth = SupabaseClientProvider.supabase.auth
        return asegurarTokenVigenteCon(
            forzarRefresco = forzarRefresco,
            timeoutMs = TIMEOUT_AUTH_INIT_MS,
            awaitInitFn = { auth.awaitInitialization() },
            sesionActualFn = { auth.currentSessionOrNull() },
            refrescarFn = { auth.refreshCurrentSession() },
            sesionGuardadaLocalFn = { CuentaStore.leerSesionSeguraLocal() }
        )
    }

    internal suspend fun asegurarTokenVigenteCon(
        forzarRefresco: Boolean,
        timeoutMs: Long = TIMEOUT_AUTH_INIT_MS,
        awaitInitFn: suspend () -> Unit,
        sesionActualFn: () -> UserSession?,
        refrescarFn: suspend () -> Unit,
        sesionGuardadaLocalFn: () -> String?,
    ): Result<String> = runCatching {
        val inicioMs = System.currentTimeMillis()
        LogSeguro.d(TAG, "AUTH_INIT_START forzarRefresco=$forzarRefresco")

        val initCompletado = withTimeoutOrNull(timeoutMs) {
            awaitInitFn()
            true
        } ?: false

        var sesion = sesionActualFn()
        val sesionLocal = if (!initCompletado) sesionGuardadaLocalFn() else null
        if (!initCompletado && sesionLocal != null && sesion?.user?.id != null && sesion.user?.id != sesionLocal) {
            sesion = null
        }

        val ahoraSeg = System.currentTimeMillis() / 1000L

        if (sesion == null) {
            val duracionMs = System.currentTimeMillis() - inicioMs
            val resTag = if (initCompletado) "sin_token" else "timeout"
            LogSeguro.w(
                TAG,
                "AUTH_INIT_END duracionMs=$duracionMs resultado=$resTag hasSession=false hasToken=false"
            )
            throw SesionSupabaseNoDisponibleException(message = "No hay sesión vigente en Supabase Auth ($resTag)")
        }

        val expiracionRestanteSeg = sesion.expiresAt.epochSeconds - ahoraSeg
        val necesitaRefresco = forzarRefresco ||
            sesion.accessToken.isBlank() ||
            expiracionRestanteSeg <= MARGEN_EXPIRACION_SEG

        if (necesitaRefresco) {
            LogSeguro.d(
                TAG,
                "endpoint=/rest/v1/operaciones hasSession=true expiracionEnSeg=$expiracionRestanteSeg accion=refrescar_sesion"
            )
            val refresco = runCatching { refrescarFn() }
            if (refresco.isFailure) {
                val duracionMs = System.currentTimeMillis() - inicioMs
                val resTag = if (initCompletado) "sin_token" else "timeout"
                LogSeguro.w(
                    TAG,
                    "AUTH_INIT_END duracionMs=$duracionMs resultado=$resTag accion=fallo_refresco",
                    refresco.exceptionOrNull()
                )
                throw SesionSupabaseNoDisponibleException(
                    message = "No se pudo renovar la sesión de Supabase Auth"
                )
            }
            sesion = sesionActualFn()
        }

        val token = sesion?.accessToken?.takeIf { it.isNotBlank() }
        if (token == null) {
            val duracionMs = System.currentTimeMillis() - inicioMs
            val resTag = if (initCompletado) "sin_token" else "timeout"
            LogSeguro.w(TAG, "AUTH_INIT_END duracionMs=$duracionMs resultado=$resTag hasToken=false")
            throw SesionSupabaseNoDisponibleException(message = "Access token ausente tras validar sesión")
        }

        val duracionMs = System.currentTimeMillis() - inicioMs
        val resTag = if (initCompletado) "token_disponible" else "timeout"
        val restanteFinalSeg = sesion.expiresAt.epochSeconds - ahoraSeg
        LogSeguro.d(
            TAG,
            "AUTH_INIT_END duracionMs=$duracionMs resultado=$resTag hasToken=true expiracionEnSeg=$restanteFinalSeg"
        )
        token
    }

    /**
     * Garantiza sesión vigente antes de ejecutar una petición Postgrest y reintenta una vez
     * forzando refresco de JWT si el servidor responde HTTP 401.
     */
    suspend fun <T> ejecutarConSesion(etiqueta: String, block: suspend () -> T): T {
        asegurarTokenVigente(forzarRefresco = false).getOrElse { err ->
            throw (err as? SesionSupabaseNoDisponibleException
                ?: SesionSupabaseNoDisponibleException(message = "Sesión Supabase no disponible ($etiqueta)"))
        }
        return try {
            block()
        } catch (e: Throwable) {
            val status = when (e) {
                is RestException -> e.statusCode
                is ResponseException -> e.response.status.value
                else -> null
            }
            if (status == 401) {
                LogSeguro.w(TAG, "endpoint=$etiqueta http=401 accion=reintento_con_refresco")
                asegurarTokenVigente(forzarRefresco = true).getOrElse {
                    throw SesionSupabaseNoDisponibleException(
                        codigoHttp = 401,
                        message = "Sesión rechazada con HTTP 401 en $etiqueta y no pudo renovarse"
                    )
                }
                block()
            } else {
                throw e
            }
        }
    }
}

/**
 * Contrato del Repositorio de Operaciones para inyección desacoplada en ViewModels y Tests.
 */
internal interface OperacionRepositoryContract {
    suspend fun crear(operacion: Operacion): Result<Operacion>
    suspend fun obtenerPorId(id: String): Result<Operacion?>
    suspend fun obtenerParaNotificacionPush(id: String): Result<Operacion?> = obtenerPorId(id)
    suspend fun obtenerDelNegocio(negocioId: String): Result<List<Operacion>>
    suspend fun obtenerDesde(negocioId: String, desdeCambioSecuencia: Long): Result<List<Operacion>> =
        obtenerDelNegocio(negocioId).map { lista -> lista.filter { (it.cambioSecuencia ?: 0L) >= desdeCambioSecuencia } }
    suspend fun obtenerAbiertas(negocioId: String): Result<List<Operacion>> =
        obtenerDelNegocio(negocioId).map { lista -> lista.filter { it.estado == EstadoOperacion.SIN_ASIGNAR || it.estado == EstadoOperacion.ASIGNADA } }
    suspend fun obtenerDeVariosNegocios(negocioIds: List<String>): Result<List<Operacion>>
    suspend fun reclamar(operacionId: String): Result<ResultadoReclamo>
    suspend fun confirmarPago(operacionId: String): Result<ResultadoConfirmarPago>
}

/**
 * Repositorio de Operaciones conectado a Supabase.
 * CAPA 7e-1.
 *
 * Maneja la persistencia de [Operacion] y su historial de [CambioDeEstado]
 * en las tablas 'operaciones' y 'cambios_de_estado'.
 */
internal open class OperacionRepository(
    private val proveedorSesion: ProveedorSesionOperacion = SupabaseProveedorSesionOperacion,
    private val validadorDueno: (negocioId: String, uid: String) -> Boolean = { negocioId, uid ->
        val negocio = NegocioStore.buscarPorId(negocioId)
        negocio != null && negocio.dueñoCuentaId == uid
    },
    private val sesionLocalUidProvider: () -> String? = { CuentaStore.sesionActual.value?.id },
    private val insertorRemoto: (suspend (OperacionDto, List<CambioDeEstadoDto>, String) -> Unit)? = null,
    private val lectorOperacionPorId: (suspend (String) -> OperacionDto?)? = null,
    private val lectorHistorialPorOperacionId: (suspend (String) -> List<CambioDeEstadoDto>)? = null,
    private val verificadorOrigenExistente: (suspend (String) -> Boolean)? = null
) : OperacionRepositoryContract {

    private val postgrest by lazy { SupabaseClientProvider.supabase.postgrest }

    /**
     * Inserta una operación y su historial inicial en Supabase.
     * REGLA DE NEGOCIO: Solo la sesión activa del DUEÑO del negocio puede crear operaciones.
     * Inserción sin pedir la fila de vuelta (returnMinimal) para no depender de la política SELECT.
     */
    override suspend fun crear(operacion: Operacion): Result<Operacion> = runCatching {
        val uid = sesionLocalUidProvider()
            ?: throw SesionSupabaseNoDisponibleException(message = "No hay sesión activa para crear la operación")
        if (!validadorDueno(operacion.negocioId, uid)) {
            throw SecurityException("Solo el dueño del negocio puede crear operaciones")
        }

        val tokenInicial = proveedorSesion.asegurarTokenVigente(forzarRefresco = false).getOrElse { err ->
            throw (err as? SesionSupabaseNoDisponibleException
                ?: SesionSupabaseNoDisponibleException(message = "Sesión Supabase no disponible"))
        }

        val ahora = System.currentTimeMillis()
        val dto = operacion.toDto(fechaCreacion = ahora)
        val historialDtos = operacion.historial.map { it.toDto(operacion.id) }

        val origenId = dto.origenEventoId?.takeIf { it.isNotBlank() }
        if (origenId != null && existePorOrigen(origenId)) {
            LogSeguro.d(TAG, "endpoint=/rest/v1/operaciones resultado=duplicado_por_origen id=${operacion.id.take(8)}")
            throw OperacionYaRegistradaException(origenId)
        }

        try {
            ejecutarInsercionIdempotente(dto, historialDtos, tokenInicial)
            LogSeguro.d(TAG, "endpoint=/rest/v1/operaciones http=201 resultado=confirmada id=${operacion.id.take(8)}")
        } catch (e: Throwable) {
            val status = extraerCodigoHttp(e)
            if (status == 401) {
                LogSeguro.w(TAG, "endpoint=/rest/v1/operaciones http=401 accion=reintento_con_refresco id=${operacion.id.take(8)}")
                val tokenRenovado = proveedorSesion.asegurarTokenVigente(forzarRefresco = true).getOrElse {
                    LogSeguro.w(TAG, "endpoint=/rest/v1/operaciones http=401 resultado=pendiente_por_auth id=${operacion.id.take(8)}")
                    throw SesionSupabaseNoDisponibleException(
                        codigoHttp = 401,
                        message = "Sesión rechazada con HTTP 401 y no pudo renovarse"
                    )
                }
                try {
                    ejecutarInsercionIdempotente(dto, historialDtos, tokenRenovado)
                    LogSeguro.d(TAG, "endpoint=/rest/v1/operaciones http=201 resultado=confirmada_tras_refresco id=${operacion.id.take(8)}")
                } catch (reintentoErr: Throwable) {
                    val statusReintento = extraerCodigoHttp(reintentoErr)
                    if (statusReintento == 401) {
                        LogSeguro.w(TAG, "endpoint=/rest/v1/operaciones http=401 resultado=pendiente_tras_reintento id=${operacion.id.take(8)}")
                        throw SesionSupabaseNoDisponibleException(
                            codigoHttp = 401,
                            message = "HTTP 401 persistente al insertar operación"
                        )
                    }
                    throw reintentoErr
                }
            } else {
                throw e
            }
        }

        operacion
    }

    private suspend fun existePorOrigen(origenEventoId: String): Boolean {
        if (verificadorOrigenExistente != null) {
            return verificadorOrigenExistente.invoke(origenEventoId)
        }
        return runCatching {
            val filas = postgrest.from("operaciones")
                .select(Columns.list("id")) {
                    filter { eq("origen_evento_id", origenEventoId) }
                    limit(1)
                }
                .decodeList<IdSoloDto>()
            filas.isNotEmpty()
        }.getOrDefault(false)
    }

    @Serializable
    private data class IdSoloDto(@SerialName("id") val id: String)

    private suspend fun ejecutarInsercionIdempotente(
        dto: OperacionDto,
        historialDtos: List<CambioDeEstadoDto>,
        tokenVigente: String
    ) {
        if (insertorRemoto != null) {
            insertorRemoto.invoke(dto, historialDtos, tokenVigente)
            return
        }
        try {
            postgrest.from("operaciones").insert(dto)
        } catch (e: Throwable) {
            if (!esDuplicadoIdempotente(e)) throw e
            LogSeguro.d(TAG, "endpoint=/rest/v1/operaciones resultado=idempotente_ya_existente id=${dto.id.take(8)}")
        }

        if (historialDtos.isNotEmpty()) {
            try {
                postgrest.from("cambios_de_estado").insert(historialDtos)
            } catch (e: Throwable) {
                if (!esDuplicadoIdempotente(e)) throw e
            }
        }
    }

    internal open fun extraerCodigoHttp(error: Throwable): Int? = when (error) {
        is RestException -> error.statusCode
        is ResponseException -> error.response.status.value
        else -> null
    }

    private fun esDuplicadoIdempotente(error: Throwable): Boolean {
        val status = extraerCodigoHttp(error)
        if (status == 409) return true
        val msg = error.message.orEmpty()
        return msg.contains("23505") || msg.contains("duplicate key", ignoreCase = true)
    }

    companion object {
        private const val TAG = "OperacionRepository"
        internal const val LIMITE_HISTORIAL_DEFECTO = 150L
        private val COLUMNAS_OPERACION = Columns.list(
            "id",
            "negocio_id",
            "trabajador_asignado_id",
            "metodo_pago",
            "metodo_cobro_id",
            "monto",
            "estado",
            "origen_tipo",
            "origen_evento_id",
            "fecha_hora",
            "fecha_creacion",
            "notif_snapshot_titulo",
            "notif_snapshot_texto",
            "notif_snapshot_app",
            "cambio_secuencia",
            "historica"
        )
        private val COLUMNAS_CAMBIO_ESTADO = Columns.list("operacion_id", "estado", "timestamp")
    }

    /**
     * Consulta los cambios de estado en bloques seguros; un fallo parcial o consulta vacía
     * no debe descartar operaciones ya descargadas de 'operaciones'.
     */
    private suspend fun cargarHistorialesSeguro(ids: List<String>): Map<String, List<CambioDeEstadoDto>> {
        if (ids.isEmpty()) return emptyMap()
        return runCatching {
            val acumulados = mutableListOf<CambioDeEstadoDto>()
            for (lote in ids.distinct().chunked(80)) {
                val parte = postgrest.from("cambios_de_estado")
                    .select {
                        filter { isIn("operacion_id", lote) }
                    }
                    .decodeList<CambioDeEstadoDto>()
                acumulados.addAll(parte)
            }
            acumulados.groupBy { it.operacionId }
        }.onFailure { err ->
            LogSeguro.w(TAG, "No se pudo consultar cambios_de_estado (${ids.size} ops); usando estado actual", err)
        }.getOrDefault(emptyMap())
    }

    private suspend fun <T> ejecutarConSesion(etiqueta: String, block: suspend () -> T): T {
        proveedorSesion.asegurarTokenVigente(forzarRefresco = false).getOrElse { err ->
            throw (err as? SesionSupabaseNoDisponibleException
                ?: SesionSupabaseNoDisponibleException(message = "Sesión Supabase no disponible ($etiqueta)"))
        }
        return try {
            SolicitudMetricas.medirHttp(etiqueta, etiqueta, esReintento = false) { block() }
        } catch (e: Throwable) {
            if (extraerCodigoHttp(e) == 401) {
                LogSeguro.w(TAG, "endpoint=$etiqueta http=401 accion=reintento_con_refresco")
                proveedorSesion.asegurarTokenVigente(forzarRefresco = true).getOrElse {
                    throw SesionSupabaseNoDisponibleException(
                        codigoHttp = 401,
                        message = "Sesión rechazada con HTTP 401 en $etiqueta y no pudo renovarse"
                    )
                }
                SolicitudMetricas.medirHttp(etiqueta, "$etiqueta:retry401", esReintento = true) { block() }
            } else {
                throw e
            }
        }
    }

    private suspend fun consultarOperacionDtoPorId(id: String): OperacionDto? {
        if (lectorOperacionPorId != null) {
            return lectorOperacionPorId.invoke(id)
        }
        return postgrest.from("operaciones")
            .select(COLUMNAS_OPERACION) {
                filter { eq("id", id) }
            }
            .decodeSingleOrNull<OperacionDto>()
    }

    /**
     * Obtiene una operación por ID y reconstruye su historial completo.
     */
    override suspend fun obtenerPorId(id: String): Result<Operacion?> = runCatching {
        ejecutarConSesion("operaciones/obtenerPorId") {
            val operacionDto = consultarOperacionDtoPorId(id) ?: return@ejecutarConSesion null

            val historialDtos = runCatching {
                if (lectorHistorialPorOperacionId != null) {
                    lectorHistorialPorOperacionId.invoke(id)
                } else {
                    postgrest.from("cambios_de_estado")
                        .select(COLUMNAS_CAMBIO_ESTADO) {
                            filter { eq("operacion_id", id) }
                            order("timestamp", Order.ASCENDING)
                        }
                        .decodeList<CambioDeEstadoDto>()
                }
            }.getOrDefault(emptyList())

            operacionDto.toDomain(historialDtos)
        }
    }

    /**
     * Consulta mínima para el flujo push FCM: obtiene únicamente los campos de la tabla
     * `operaciones` necesarios para validar y construir la notificación, sin consultar `cambios_de_estado`.
     */
    override suspend fun obtenerParaNotificacionPush(id: String): Result<Operacion?> = runCatching {
        ejecutarConSesion("operaciones/obtenerParaNotificacionPush") {
            val operacionDto = consultarOperacionDtoPorId(id) ?: return@ejecutarConSesion null
            operacionDto.toDomain(emptyList())
        }
    }

    /**
     * Obtiene las operaciones recientes de un negocio con ordenamiento determinista (fecha_hora DESC, id DESC).
     */
    override suspend fun obtenerDelNegocio(negocioId: String): Result<List<Operacion>> = runCatching {
        ejecutarConSesion("operaciones/obtenerDelNegocio") {
            val operacionesDtos = postgrest.from("operaciones")
                .select(COLUMNAS_OPERACION) {
                    filter { eq("negocio_id", negocioId) }
                    order("fecha_hora", Order.DESCENDING)
                    order("id", Order.DESCENDING)
                    limit(LIMITE_HISTORIAL_DEFECTO)
                }
                .decodeList<OperacionDto>()

            if (operacionesDtos.isEmpty()) return@ejecutarConSesion emptyList()

            val historialesPorOperacion = cargarHistorialesSeguro(operacionesDtos.map { it.id })
            operacionesDtos.map { dto ->
                dto.toDomain(historialesPorOperacion[dto.id] ?: emptyList())
            }
        }
    }

    /**
     * Pedir operaciones con cambio_secuencia > [desdeCambioSecuencia],
     * ordenadas ascendente de 500 en 500.
     */
    override suspend fun obtenerDesde(negocioId: String, desdeCambioSecuencia: Long): Result<List<Operacion>> = runCatching {
        ejecutarConSesion("operaciones/obtenerDesde") {
            val operacionesDtos = postgrest.from("operaciones")
                .select(COLUMNAS_OPERACION) {
                    filter {
                        eq("negocio_id", negocioId)
                        gt("cambio_secuencia", desdeCambioSecuencia)
                    }
                    order("cambio_secuencia", Order.ASCENDING)
                    limit(500L)
                }
                .decodeList<OperacionDto>()

            if (operacionesDtos.isEmpty()) return@ejecutarConSesion emptyList()

            val historialesPorOperacion = cargarHistorialesSeguro(operacionesDtos.map { it.id })
            operacionesDtos.map { dto ->
                dto.toDomain(historialesPorOperacion[dto.id] ?: emptyList())
            }
        }
    }

    /**
     * Recuperación de abiertas: pide operaciones con estado SIN_ASIGNAR o ASIGNADA, paginado, sin filtro de tiempo.
     */
    override suspend fun obtenerAbiertas(negocioId: String): Result<List<Operacion>> = runCatching {
        ejecutarConSesion("operaciones/obtenerAbiertas") {
            val todasAbiertas = mutableListOf<OperacionDto>()
            val limit = 500
            var ultimoFechaHora: Long? = null
            var ultimoId: String? = null
            var continuar = true

            while (continuar) {
                val pagina = postgrest.from("operaciones")
                    .select(COLUMNAS_OPERACION) {
                        filter {
                            eq("negocio_id", negocioId)
                            isIn("estado", listOf(EstadoOperacion.SIN_ASIGNAR, EstadoOperacion.ASIGNADA))
                            val fechaCursor = ultimoFechaHora
                            val idCursor = ultimoId
                            if (fechaCursor != null && idCursor != null) {
                                or {
                                    lt("fecha_hora", fechaCursor)
                                    and {
                                        eq("fecha_hora", fechaCursor)
                                        lt("id", idCursor)
                                    }
                                }
                            }
                        }
                        order("fecha_hora", Order.DESCENDING)
                        order("id", Order.DESCENDING)
                        limit(limit.toLong())
                    }
                    .decodeList<OperacionDto>()

                todasAbiertas.addAll(pagina)
                val ultimaFila = pagina.lastOrNull()
                if (pagina.size < limit || ultimaFila == null) {
                    continuar = false
                } else {
                    ultimoFechaHora = ultimaFila.fechaHora
                    ultimoId = ultimaFila.id
                }
            }

            if (todasAbiertas.isEmpty()) return@ejecutarConSesion emptyList()

            val historialesPorOperacion = cargarHistorialesSeguro(todasAbiertas.map { it.id })
            todasAbiertas.map { dto ->
                dto.toDomain(historialesPorOperacion[dto.id] ?: emptyList())
            }
        }
    }

    /**
     * Obtiene las operaciones recientes de varios negocios con sus respectivos historiales
     * en un número mínimo de peticiones.
     */
    override suspend fun obtenerDeVariosNegocios(negocioIds: List<String>): Result<List<Operacion>> = runCatching {
        if (negocioIds.isEmpty()) return@runCatching emptyList()

        ejecutarConSesion("operaciones/obtenerDeVariosNegocios") {
            val operacionesDtos = postgrest.from("operaciones")
                .select(COLUMNAS_OPERACION) {
                    filter { isIn("negocio_id", negocioIds) }
                    order("fecha_hora", Order.DESCENDING)
                    order("id", Order.DESCENDING)
                    limit(LIMITE_HISTORIAL_DEFECTO)
                }
                .decodeList<OperacionDto>()

            if (operacionesDtos.isEmpty()) return@ejecutarConSesion emptyList()

            val historialesPorOperacion = cargarHistorialesSeguro(operacionesDtos.map { it.id })
            operacionesDtos.map { dto ->
                dto.toDomain(historialesPorOperacion[dto.id] ?: emptyList())
            }
        }
    }

    /**
     * Invoca la función RPC 'reclamar_operacion' para asignar una operación 
     * SIN_ASIGNAR al trabajador actual de forma atómica.
     */
    override suspend fun reclamar(operacionId: String): Result<ResultadoReclamo> = runCatching {
        ejecutarConSesion("rpc/reclamar_operacion") {
            postgrest.rpc(
                function = "reclamar_operacion",
                parameters = mapOf("operacion_id" to operacionId)
            ).decodeSingle<ResultadoReclamo>()
        }
    }

    /**
     * Invoca la función RPC 'confirmar_pago' para mover la operación a CONFIRMADA.
     */
    override suspend fun confirmarPago(operacionId: String): Result<ResultadoConfirmarPago> = runCatching {
        ejecutarConSesion("rpc/confirmar_pago") {
            postgrest.rpc(
                function = "confirmar_pago",
                parameters = mapOf("operacion_id" to operacionId)
            ).decodeSingle<ResultadoConfirmarPago>()
        }
    }

    // ---- DTOs de Infraestructura (espejo de las tablas de Supabase) ----

    @Serializable
    internal data class OperacionDto(
        @SerialName("id") val id: String,
        @SerialName("negocio_id") val negocioId: String,
        @SerialName("trabajador_asignado_id") val trabajadorAsignadoId: String? = null,
        @Serializable(with = SafeTipoMetodoCobroSerializer::class)
        @SerialName("metodo_pago") val metodoPago: TipoMetodoCobro? = null,
        @SerialName("metodo_cobro_id") val metodoCobroId: String? = null,
        @SerialName("monto") val monto: Double,
        @Serializable(with = SafeEstadoOperacionSerializer::class)
        @SerialName("estado") val estado: EstadoOperacion,
        @OptIn(ExperimentalSerializationApi::class)
        @EncodeDefault(EncodeDefault.Mode.ALWAYS)
        @SerialName("origen_tipo") val origenTipo: String = "DETECTADA",
        @SerialName("origen_evento_id") val origenEventoId: String? = null,
        @SerialName("fecha_hora") val fechaHora: Long,
        @SerialName("fecha_creacion") val fechaCreacion: Long? = null,
        @SerialName("notif_snapshot_titulo") val notifSnapshotTitulo: String? = null,
        @SerialName("notif_snapshot_texto") val notifSnapshotTexto: String? = null,
        @SerialName("notif_snapshot_app") val notifSnapshotApp: String? = null,
        @SerialName("cambio_secuencia") val cambioSecuencia: Long? = null,
        @SerialName("historica") val historica: Boolean = false,
    )

    @Serializable
    internal data class CambioDeEstadoDto(
        @SerialName("operacion_id") val operacionId: String,
        @Serializable(with = SafeEstadoOperacionSerializer::class)
        @SerialName("estado") val estado: EstadoOperacion,
        @SerialName("timestamp") val timestamp: Long
    )
}

/** Resultado de la operación atómica de reclamo en el servidor. */
@Serializable
internal data class ResultadoReclamo(
    @SerialName("exito") val exito: Boolean,
    @SerialName("mensaje") val mensaje: String
)

/** Resultado de la confirmación de pago en el servidor. */
@Serializable
internal data class ResultadoConfirmarPago(
    @SerialName("exito") val exito: Boolean,
    @SerialName("mensaje") val mensaje: String
)

// ---- Funciones de Mapeo (Domain <-> DTO) ----

internal fun Operacion.toDto(fechaCreacion: Long? = null) = OperacionRepository.OperacionDto(
    id = id,
    negocioId = negocioId,
    trabajadorAsignadoId = trabajadorAsignadoId,
    metodoPago = metodoPago,
    metodoCobroId = metodoCobroId,
    monto = monto,
    estado = estado,
    origenTipo = "DETECTADA",
    origenEventoId = (origen as? OrigenOperacion.Detectada)?.eventoId,
    fechaHora = fechaHora,
    fechaCreacion = fechaCreacion ?: this.fechaCreacion,
    notifSnapshotTitulo = notifSnapshotTitulo ?: pagador,
    notifSnapshotTexto = notifSnapshotTexto,
    notifSnapshotApp = notifSnapshotApp,
    cambioSecuencia = cambioSecuencia,
    historica = historica,
)

private fun CambioDeEstado.toDto(operacionId: String) = OperacionRepository.CambioDeEstadoDto(
    operacionId = operacionId,
    estado = estado,
    timestamp = timestamp
)

private fun OperacionRepository.OperacionDto.toDomain(historial: List<OperacionRepository.CambioDeEstadoDto>) = Operacion(
    id = id,
    negocioId = negocioId,
    trabajadorAsignadoId = trabajadorAsignadoId,
    metodoPago = metodoPago,
    metodoCobroId = metodoCobroId,
    monto = monto,
    estado = estado,
    origen = OrigenOperacion.Detectada(origenEventoId ?: ""),
    fechaHora = fechaHora,
    historial = if (historial.isNotEmpty()) {
        historial.map { it.toDomain() }.sortedBy { it.timestamp }
    } else {
        listOf(CambioDeEstado(fechaHora, estado))
    },
    pagador = com.flabs.cobrate.core.logic.PagadorExtractor.resolverPagadorDesdeSnapshot(
        notifSnapshotTitulo,
        notifSnapshotTexto
    ),
    fechaCreacion = fechaCreacion,
    notifSnapshotTitulo = notifSnapshotTitulo,
    notifSnapshotTexto = notifSnapshotTexto,
    notifSnapshotApp = notifSnapshotApp,
    cambioSecuencia = cambioSecuencia,
    historica = historica,
)

private fun OperacionRepository.CambioDeEstadoDto.toDomain() = CambioDeEstado(
    timestamp = timestamp,
    estado = estado
)
