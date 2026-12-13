// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.mantenimiento

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import com.flabs.cobrate.BuildConfig
import com.flabs.cobrate.core.data.SupabaseClientProvider
import com.flabs.cobrate.core.logic.LogSeguro
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Estado remoto del servicio (aviso / mantenimiento) controlado desde Supabase.
 * Solo afecta la capa visual; nunca detiene ni altera los servicios de cobro o el listener.
 */
object MantenimientoStore {

    private const val TAG = "Mantenimiento"
    private const val PREFS = "toke_mantenimiento"
    private const val CLAVE_ESTADO = "estado_json"
    private const val CLAVE_VERIFICADO_EN = "verificado_en"
    private const val CLAVE_DESFASE_MS = "desfase_ms"
    private const val CLAVE_AVISO_DESCARTADO = "aviso_descartado_clave"
    private const val CLAVE_DIALOGO_MOSTRADO = "dialogo_actualizado_clave"
    private const val CLAVE_DIALOGO_5MIN = "dialogo_5min_mostrado"

    private const val POLL_NORMAL_O_AVISO_MS = 90_000L
    private const val POLL_MANTENIMIENTO_MS = 20_000L

    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val iniciado = AtomicBoolean(false)
    private var canal: io.github.jan.supabase.realtime.RealtimeChannel? = null

    private val _estado = MutableStateFlow(EstadoServicio())
    val estado: StateFlow<EstadoServicio> = _estado.asStateFlow()

    private val _modoActual = MutableStateFlow(ModoServicio.NORMAL)
    val modoActual: StateFlow<ModoServicio> = _modoActual.asStateFlow()

    private val _desfaseRelojMs = MutableStateFlow(0L)
    val desfaseRelojMs: StateFlow<Long> = _desfaseRelojMs.asStateFlow()

    private val _avisoDescartadoClave = MutableStateFlow<String?>(null)
    val avisoDescartadoClave: StateFlow<String?> = _avisoDescartadoClave.asStateFlow()

    private val _dialogoMostradoClave = MutableStateFlow<String?>(null)
    val dialogoMostradoClave: StateFlow<String?> = _dialogoMostradoClave.asStateFlow()

    private val _dialogo5MinMostrado = MutableStateFlow(false)
    val dialogo5MinMostrado: StateFlow<Boolean> = _dialogo5MinMostrado.asStateFlow()

    private val _enPrimerPlano = MutableStateFlow(true)
    @Volatile private var prefsRef: SharedPreferences? = null
    @Volatile private var ultimoIntentoMs: Long = 0L

    fun iniciar(contexto: Context) {
        if (!iniciado.compareAndSet(false, true)) return
        val appContext = contexto.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefsRef = prefs

        _avisoDescartadoClave.value = prefs.getString(CLAVE_AVISO_DESCARTADO, null)
        _dialogoMostradoClave.value = prefs.getString(CLAVE_DIALOGO_MOSTRADO, null)
        _dialogo5MinMostrado.value = prefs.getBoolean(CLAVE_DIALOGO_5MIN, false)
        _desfaseRelojMs.value = prefs.getLong(CLAVE_DESFASE_MS, 0L)

        val guardado = leerGuardado(prefs)
        if (guardado != null) {
            val (estadoGuardado, verificadoEn) = guardado
            val edadMs = (System.currentTimeMillis() - verificadoEn).coerceAtLeast(0L)
            _estado.value = estadoGuardado
            _modoActual.value = MantenimientoLogica.decidir(estadoGuardado, edadMs)
        }

        registrarCicloDeVida(appContext as? Application)
        consultarAhora()
        iniciarRealtime()
        iniciarSondeoRespaldo()
    }

    fun consultarAhora() {
        val prefs = prefsRef ?: return
        ultimoIntentoMs = System.currentTimeMillis()
        scope.launch { consultar(prefs) }
    }

    fun descartarAviso() {
        val clave = MantenimientoLogica.claveDescarte(_estado.value.actualizadoEn)
        _avisoDescartadoClave.value = clave
        prefsRef?.edit()?.putString(CLAVE_AVISO_DESCARTADO, clave)?.apply()
    }

    fun marcarDialogoAvisoMostrado(
        tipo: MantenimientoLogica.TipoDialogoAviso,
        segundosParaInicio: Long?,
    ) {
        if (tipo == MantenimientoLogica.TipoDialogoAviso.NINGUNO) return
        val clave = MantenimientoLogica.claveDescarte(_estado.value.actualizadoEn)
        val yaEn5Min = tipo == MantenimientoLogica.TipoDialogoAviso.RECORDATORIO_5_MIN ||
            (segundosParaInicio != null && segundosParaInicio <= MantenimientoLogica.UMBRAL_RECORDATORIO_5_MIN_SEG)
        _dialogoMostradoClave.value = clave
        _dialogo5MinMostrado.value = yaEn5Min
        prefsRef?.edit()
            ?.putString(CLAVE_DIALOGO_MOSTRADO, clave)
            ?.putBoolean(CLAVE_DIALOGO_5MIN, yaEn5Min)
            ?.apply()
    }

    private fun registrarCicloDeVida(app: Application?) {
        if (app == null) return
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private var activas = 0

            override fun onActivityStarted(activity: Activity) {
                val estabaEnFondo = activas == 0
                activas++
                _enPrimerPlano.value = true
                if (estabaEnFondo && (System.currentTimeMillis() - ultimoIntentoMs) > 2_000L) {
                    consultarAhora()
                }
            }

            override fun onActivityStopped(activity: Activity) {
                activas = (activas - 1).coerceAtLeast(0)
                if (activas == 0) {
                    _enPrimerPlano.value = false
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    private fun iniciarSondeoRespaldo() {
        scope.launch {
            _enPrimerPlano.collectLatest { enPrimerPlano ->
                if (!enPrimerPlano) return@collectLatest
                while (isActive && _enPrimerPlano.value) {
                    val intervalo = if (_modoActual.value == ModoServicio.MANTENIMIENTO) {
                        POLL_MANTENIMIENTO_MS
                    } else {
                        POLL_NORMAL_O_AVISO_MS
                    }
                    delay(intervalo)
                    if (_enPrimerPlano.value) {
                        prefsRef?.let { consultar(it) }
                    }
                }
            }
        }
    }

    /** Re-suscribe el canal si se perdió la conexión socket. */
    fun resuscribirSiEsNecesario() {
        val c = canal
        if (c == null || c.status.value != io.github.jan.supabase.realtime.RealtimeChannel.Status.SUBSCRIBED) {
            LogSeguro.d(TAG, "Canal de mantenimiento sin suscripción activa; resuscribiendo...")
            iniciarRealtime()
        }
    }

    private fun iniciarRealtime() {
        scope.launch {
            val canalPrevio = canal
            canal = null
            if (canalPrevio != null) {
                runCatching {
                    if (canalPrevio.status.value != io.github.jan.supabase.realtime.RealtimeChannel.Status.UNSUBSCRIBED) {
                        canalPrevio.unsubscribe()
                    }
                    SupabaseClientProvider.supabase.realtime.removeChannel(canalPrevio)
                }.onFailure {
                    LogSeguro.w(TAG, "Error cerrando canal previo de mantenimiento", it)
                }
            }

            val ch = runCatching {
                SupabaseClientProvider.supabase.realtime.channel("estado_servicio_rt") {}
            }.onFailure {
                LogSeguro.w(TAG, "No se pudo abrir canal Realtime de mantenimiento", it)
            }.getOrNull() ?: return@launch
            canal = ch

            launch {
                runCatching {
                    ch.postgresChangeFlow<PostgresAction.Update>(schema = "public") {
                        table = "estado_servicio"
                    }.collect { accion ->
                        val record = accion.record
                        val nuevo = EstadoServicio(
                            modo = record["modo"]?.jsonPrimitive?.contentOrNull ?: "normal",
                            titulo = record["titulo"]?.jsonPrimitive?.contentOrNull,
                            mensaje = record["mensaje"]?.jsonPrimitive?.contentOrNull,
                            inicioProgramado = record["inicio_programado"]?.jsonPrimitive?.contentOrNull,
                            finEstimado = record["fin_estimado"]?.jsonPrimitive?.contentOrNull,
                            actualizadoEn = record["actualizado_en"]?.jsonPrimitive?.contentOrNull,
                            ahora = _estado.value.ahora,
                        )
                        _estado.value = nuevo
                        _modoActual.value = MantenimientoLogica.decidir(nuevo, 0L)
                        prefsRef?.let { consultar(it) }
                    }
                }.onFailure {
                    LogSeguro.w(TAG, "Realtime mantenimiento interrumpido; respaldo por sondeo activo", it)
                }
            }
            runCatching { ch.subscribe() }.onFailure {
                LogSeguro.w(TAG, "No se pudo suscribir a estado_servicio", it)
            }
        }
    }

    private suspend fun consultar(prefs: SharedPreferences) {
        val respuesta = descargarEstado()
        if (respuesta == null) {
            // Sin red o 503: nunca bloquear por fallo; si había mantenimiento en caché > 15 min, liberar.
            val verificadoEn = prefs.getLong(CLAVE_VERIFICADO_EN, 0L)
            val edadMs = (System.currentTimeMillis() - verificadoEn).coerceAtLeast(0L)
            _modoActual.value = MantenimientoLogica.decidir(_estado.value, edadMs)
            return
        }

        val recibidoLocalMs = System.currentTimeMillis()
        val desfase = MantenimientoLogica.calcularDesfaseRelojMs(respuesta.ahora, recibidoLocalMs)

        prefs.edit()
            .putString(CLAVE_ESTADO, json.encodeToString(EstadoServicio.serializer(), respuesta))
            .putLong(CLAVE_VERIFICADO_EN, recibidoLocalMs)
            .putLong(CLAVE_DESFASE_MS, desfase)
            .apply()

        _desfaseRelojMs.value = desfase
        _estado.value = respuesta
        _modoActual.value = MantenimientoLogica.decidir(respuesta, 0L)
    }

    private fun leerGuardado(prefs: SharedPreferences): Pair<EstadoServicio, Long>? {
        val raw = prefs.getString(CLAVE_ESTADO, null) ?: return null
        val estado = runCatching { json.decodeFromString(EstadoServicio.serializer(), raw) }.getOrNull() ?: return null
        return estado to prefs.getLong(CLAVE_VERIFICADO_EN, 0L)
    }

    private suspend fun descargarEstado(): EstadoServicio? = withContext(Dispatchers.IO) {
        if (BuildConfig.SUPABASE_URL.isBlank()) return@withContext null
        var con: HttpURLConnection? = null
        try {
            val url = "${BuildConfig.SUPABASE_URL.trimEnd('/')}/functions/v1/check-service-status"
            con = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("apikey", BuildConfig.SUPABASE_ANON_KEY)
                setRequestProperty("Accept", "application/json")
            }
            if (con.responseCode != 200) return@withContext null
            val body = con.inputStream.bufferedReader().use { it.readText() }
            json.decodeFromString(EstadoServicio.serializer(), body)
        } catch (e: Exception) {
            LogSeguro.w(TAG, "No se pudo consultar estado de servicio", e)
            null
        } finally {
            con?.disconnect()
        }
    }
}
