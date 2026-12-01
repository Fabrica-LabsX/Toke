// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.logic

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.flabs.cobrate.MainActivity
import com.flabs.cobrate.core.model.TipoMetodoCobro
import com.flabs.cobrate.services.TokeActionReceiver

/**
 * Estados posibles para la observabilidad de envío de un cobro hacia Supabase.
 */
enum class EstadoObservabilidadEnvio {
    ESPERANDO_RED,
    ERROR,
    ENVIADO
}

/**
 * Disparador de notificaciones internas de TOKE (CAPA 13).
 * Actualizado para soporte de estado "Operando", Alertas de Configuración y Observabilidad de Envío.
 */
object AndroidNotifier {

    private const val CHANNEL_EVENTOS_ID = "toke_eventos"
    private const val CHANNEL_EVENTOS_NOMBRE = "Eventos de TOKE"

    private const val CHANNEL_COBROS_ID = "toke_cobros"
    private const val CHANNEL_COBROS_NOMBRE = "Cobros recibidos"

    private const val CHANNEL_RUNNING_ID = "toke_running"
    private const val CHANNEL_RUNNING_NOMBRE = "TOKE en ejecución"

    private const val CHANNEL_OBSERVABILIDAD_ID = "toke_observabilidad_envio"
    private const val CHANNEL_OBSERVABILIDAD_NOMBRE = "Estado de envío a trabajadores"

    // IDs estables de notificación (C11 & CAPA 30)
    const val NOTIF_ID_OPERANDO = 5001
    const val NOTIF_ID_ALERTA_METODO_BASE = 6000 // Se suma el ordinal del tipo

    @Volatile
    private var canalesDeclarados = false

    /** ID determinista y único por operación para que cobros consecutivos no se sobrescriban. */
    fun notifIdParaOperacion(operacionId: String): Int =
        10_000 + (operacionId.hashCode() and 0x7FFFFFFF) % 1_000_000

    enum class EstadoCanalCobros { HABILITADO, NOTIFICACIONES_DESACTIVADAS, CANAL_SILENCIADO }

    /** Verifica si el sistema y el canal de cobros permiten mostrar avisos visibles. */
    fun diagnosticarCanalCobros(context: Context): EstadoCanalCobros {
        val appContext = context.applicationContext
        declararCanales(appContext)
        if (!NotificationManagerCompat.from(appContext).areNotificationsEnabled()) {
            return EstadoCanalCobros.NOTIFICACIONES_DESACTIVADAS
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = appContext.getSystemService(NotificationManager::class.java)
            val canal = manager?.getNotificationChannel(CHANNEL_COBROS_ID)
            if (canal != null && canal.importance == NotificationManager.IMPORTANCE_NONE) {
                return EstadoCanalCobros.CANAL_SILENCIADO
            }
        }
        return EstadoCanalCobros.HABILITADO
    }

    /** Publica una notificación de cobro de prioridad alta identificada por [operacionId]. */
    fun mostrarCobro(context: Context, titulo: String, texto: String, operacionId: String) {
        val appContext = context.applicationContext
        declararCanales(appContext)

        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val notifId = notifIdParaOperacion(operacionId)
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            notifId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notificacion = NotificationCompat.Builder(appContext, CHANNEL_COBROS_ID)
            .setSmallIcon(com.flabs.cobrate.R.drawable.ic_stat_toke)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texto))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(appContext).notify(notifId, notificacion)
    }

    /** Aviso genérico inmediato (sin datos sensibles) que luego es actualizado en el mismo [notifIdParaOperacion]. */
    fun mostrarCobroGenerico(context: Context, operacionId: String) {
        mostrarCobro(
            context = context,
            titulo = "Nuevo pago recibido",
            texto = "Confirmando detalle del cobro…",
            operacionId = operacionId
        )
    }

    /**
     * Dispara una notificación local estándar.
     */
    fun mostrar(context: Context, titulo: String, texto: String, notificationId: Int) {
        val appContext = context.applicationContext
        declararCanales(appContext)

        val notificacion = NotificationCompat.Builder(appContext, CHANNEL_EVENTOS_ID)
            .setSmallIcon(com.flabs.cobrate.R.drawable.ic_stat_toke)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texto))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        notificarSeguro(appContext, notificationId, notificacion)
    }

    /**
     * Construye la notificación transitoria "TOKE / Comprobando..." mientras el servicio de primer plano valida requisitos.
     */
    fun construirComprobando(context: Context): Notification {
        val appContext = context.applicationContext
        declararCanales(appContext)

        return NotificationCompat.Builder(appContext, CHANNEL_RUNNING_ID)
            .setSmallIcon(com.flabs.cobrate.R.drawable.ic_stat_toke)
            .setContentTitle("TOKE")
            .setContentText("Comprobando si puede funcionar…")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    /**
     * Construye la notificación persistente de "TOKE está operando" (C11 & CAPA 58).
     */
    fun construirOperando(context: Context, negocioNombre: String?): Notification {
        val appContext = context.applicationContext
        declararCanales(appContext)

        val texto = if (negocioNombre != null) {
            "Detectando pagos en segundo plano · $negocioNombre"
        } else {
            "Detectando pagos en segundo plano."
        }

        // Acción de Apagar
        val intentApagar = Intent(appContext, TokeActionReceiver::class.java).apply {
            action = TokeActionReceiver.ACTION_APAGAR_SERVICIOS
        }
        val pendingApagar = PendingIntent.getBroadcast(
            appContext, 0, intentApagar,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(appContext, CHANNEL_RUNNING_ID)
            .setSmallIcon(com.flabs.cobrate.R.drawable.ic_stat_toke)
            .setContentTitle("TOKE está operando")
            .setContentText(texto)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "Apagar", pendingApagar)
            .build()
    }

    /**
     * Muestra alerta de método no configurado o inactivo (C11). Solo Dueños.
     */
    fun mostrarMetodoNoConfigurado(
        context: Context,
        tipo: TipoMetodoCobro,
        existePeroInactivo: Boolean
    ) {
        val appContext = context.applicationContext
        declararCanales(appContext)

        val titulo = "${tipo.name} detectado"
        val texto = if (existePeroInactivo) {
            "${tipo.name} está desactivado en este negocio."
        } else {
            "No tienes ${tipo.name} configurado en este negocio. ¿Quieres agregarlo?"
        }

        // Acción Agregar -> Abre la app en Métodos de Cobro
        val intentAgregar = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            putExtra("route", "metodos_cobro_dueno") 
        }
        val pendingAgregar = PendingIntent.getActivity(
            appContext, tipo.ordinal, intentAgregar,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notificacion = NotificationCompat.Builder(appContext, CHANNEL_EVENTOS_ID)
            .setSmallIcon(com.flabs.cobrate.R.drawable.ic_stat_toke)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setAutoCancel(true)
            .addAction(0, "Configurar", pendingAgregar)
            .build()

        notificarSeguro(appContext, NOTIF_ID_ALERTA_METODO_BASE + tipo.ordinal, notificacion)
    }

    /**
     * Muestra una notificación discreta de observabilidad sobre el estado de transmisión
     * de un cobro hacia Supabase ("Esperando red", "Hubo un error", "Cobro enviado a trabajadores").
     * Canal exclusivo: toke_observabilidad_envio (IMPORTANCE_LOW, silencioso).
     * ID Estable por operación: operacionId.hashCode() para actualizar/reemplazar transiciones.
     */
    /** Quita el aviso "esperando red" de un cobro cuando ya llegó al equipo. */
    fun cancelarObservabilidadEnvio(context: Context, operacionId: String) {
        androidx.core.app.NotificationManagerCompat.from(context.applicationContext).cancel(operacionId.hashCode())
    }

    fun mostrarObservabilidadEnvio(
        context: Context,
        operacionId: String,
        monto: Double,
        metodoNombre: String?,
        estado: EstadoObservabilidadEnvio
    ) {
        val appContext = context.applicationContext
        declararCanales(appContext)

        val prefijo = if (estado == EstadoObservabilidadEnvio.ESPERANDO_RED) "¡Cobro detectado!" else "Cobro"
        val titulo = if (!metodoNombre.isNullOrBlank()) {
            "$prefijo $metodoNombre · S/ ${"%.2f".format(monto)}"
        } else {
            "$prefijo · S/ ${"%.2f".format(monto)}"
        }

        val texto = when (estado) {
            EstadoObservabilidadEnvio.ESPERANDO_RED -> "Esperando red. Se enviará a tu equipo al reconectar."
            EstadoObservabilidadEnvio.ERROR -> "Hubo un error al enviar el cobro."
            EstadoObservabilidadEnvio.ENVIADO -> "Cobro enviado a trabajadores."
        }

        val notifId = operacionId.hashCode()
        val builder = NotificationCompat.Builder(appContext, CHANNEL_OBSERVABILIDAD_ID)
            .setSmallIcon(com.flabs.cobrate.R.drawable.ic_stat_toke)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .setAutoCancel(true)

        if (estado == EstadoObservabilidadEnvio.ENVIADO) {
            // Notificación ENVIADO es discreta y auto-expira tras 10s para evitar acumulación
            builder.setTimeoutAfter(10000L)
        } else if (estado == EstadoObservabilidadEnvio.ERROR) {
            val intentRetry = Intent(appContext, TokeActionReceiver::class.java).apply {
                action = TokeActionReceiver.ACTION_REINTENTAR_ENVIO_COBRO
                putExtra(TokeActionReceiver.EXTRA_OPERACION_ID, operacionId)
            }
            val pendingRetry = PendingIntent.getBroadcast(
                appContext,
                notifId,
                intentRetry,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Reintentar", pendingRetry)
        }

        notificarSeguro(appContext, notifId, builder.build())
    }

    /** Cancela una notificación activa. */
    fun cancelar(context: Context, notificationId: Int) {
        NotificationManagerCompat.from(context.applicationContext).cancel(notificationId)
    }

    const val NOTIF_ID_AVISO_SIMPLE = 7000

    /**
     * Muestra una notificación simple de evento con prioridad alta (CAPA 53).
     */
    fun mostrarAvisoSimple(context: Context, tag: String, titulo: String, texto: String) {
        val appContext = context.applicationContext
        declararCanales(appContext)

        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notificacion = NotificationCompat.Builder(appContext, CHANNEL_EVENTOS_ID)
            .setSmallIcon(com.flabs.cobrate.R.drawable.ic_stat_toke)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texto))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        notificarSeguro(appContext, tag, NOTIF_ID_AVISO_SIMPLE, notificacion)
    }

    private fun notificarSeguro(context: Context, tag: String, id: Int, notification: Notification) {
        try {
            NotificationManagerCompat.from(context).notify(tag, id, notification)
        } catch (e: SecurityException) {
            LogSeguro.w(TAG, "Sin permiso POST_NOTIFICATIONS", e)
        }
    }

    private fun notificarSeguro(context: Context, id: Int, notification: Notification) {
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (e: SecurityException) {
            LogSeguro.w(TAG, "Sin permiso POST_NOTIFICATIONS", e)
        }
    }

    private fun declararCanales(context: Context) {
        if (canalesDeclarados || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        // 1. Canal de Eventos (Default)
        if (manager.getNotificationChannel(CHANNEL_EVENTOS_ID) == null) {
            val canal = NotificationChannel(
                CHANNEL_EVENTOS_ID,
                CHANNEL_EVENTOS_NOMBRE,
                NotificationManager.IMPORTANCE_DEFAULT
            )
            manager.createNotificationChannel(canal)
        }

        // 1b. Canal de Cobros (High: sonido, vibración y aviso emergente; respeta cambios del usuario)
        if (manager.getNotificationChannel(CHANNEL_COBROS_ID) == null) {
            val canal = NotificationChannel(
                CHANNEL_COBROS_ID,
                CHANNEL_COBROS_NOMBRE,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                enableVibration(true)
                enableLights(true)
            }
            manager.createNotificationChannel(canal)
        }

        // 2. Canal de Estado (Low/Silent)
        if (manager.getNotificationChannel(CHANNEL_RUNNING_ID) == null) {
            val canal = NotificationChannel(
                CHANNEL_RUNNING_ID,
                CHANNEL_RUNNING_NOMBRE,
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
                enableVibration(false)
                enableLights(false)
            }
            manager.createNotificationChannel(canal)
        }

        // 3. Canal de Observabilidad de Envío (Low/Silent)
        if (manager.getNotificationChannel(CHANNEL_OBSERVABILIDAD_ID) == null) {
            val canal = NotificationChannel(
                CHANNEL_OBSERVABILIDAD_ID,
                CHANNEL_OBSERVABILIDAD_NOMBRE,
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
                enableVibration(false)
                enableLights(false)
            }
            manager.createNotificationChannel(canal)
        }
        
        canalesDeclarados = true
    }

    private const val TAG = "TokeAndroidNotifier"
}
