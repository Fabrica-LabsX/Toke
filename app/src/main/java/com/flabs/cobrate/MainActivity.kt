// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.ui.res.stringResource
import com.flabs.cobrate.features.nav.irADetalle
import com.flabs.cobrate.features.nav.irAPestana
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import com.flabs.cobrate.components.ConfirmarAccionDialog
import com.flabs.cobrate.core.data.NegocioRepository
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.lifecycle.viewmodel.compose.viewModel
import com.flabs.cobrate.components.ConfirmarCierreSesionDialog
import com.flabs.cobrate.components.FeedbackOverlay
import com.flabs.cobrate.components.ItemMas
import com.flabs.cobrate.components.ItemNav
import com.flabs.cobrate.components.MasSheet
import com.flabs.cobrate.components.OpcionCard
import com.flabs.cobrate.components.PedirPermisoNotificaciones
import com.flabs.cobrate.components.TokeBottomBar
import com.flabs.cobrate.components.TokeIcons
import com.flabs.cobrate.core.data.ConfiguracionDeVozStore
import com.flabs.cobrate.core.data.MetodoDeCobroStore
import com.flabs.cobrate.core.data.CuentaStore
import com.flabs.cobrate.core.data.EstadoSincronizacionRemota
import com.flabs.cobrate.core.data.InMemoryOperationStore
import com.flabs.cobrate.core.data.EstadoServiciosStore
import com.flabs.cobrate.core.data.EstadoOperativoStore
import com.flabs.cobrate.services.TokeOperandoService
import com.flabs.cobrate.services.ServiciosToke
import com.flabs.cobrate.core.data.InvitacionStore
import com.flabs.cobrate.core.data.NegocioStore
import com.flabs.cobrate.core.data.PreferenciasAppStore
import com.flabs.cobrate.core.data.RelacionCuentaNegocioStore
import com.flabs.cobrate.core.data.SupabaseAuthBridge
import com.flabs.cobrate.core.data.DispositivoRepository
import com.flabs.cobrate.core.data.OperacionPendienteStore
import com.flabs.cobrate.core.data.RealtimeSyncManager
import com.flabs.cobrate.core.data.RelacionCuentaNegocioRepository
import com.flabs.cobrate.core.logic.AccesoNegocio
import com.flabs.cobrate.core.logic.AndroidNotifier
import com.flabs.cobrate.core.logic.FeedbackManager
import com.flabs.cobrate.core.logic.LogSeguro
import com.flabs.cobrate.core.logic.NetworkMonitor
import com.flabs.cobrate.core.logic.RegistroDispositivos
import com.flabs.cobrate.core.logic.RequisitosPermisos
import com.flabs.cobrate.core.logic.RolEfectivo
import com.flabs.cobrate.core.logic.TabRefreshManager
import com.flabs.cobrate.core.logic.TabRefreshState
import com.flabs.cobrate.core.logic.TransicionesRelacion
import com.flabs.cobrate.services.FirebaseProveedorDeToken
import kotlinx.coroutines.withTimeoutOrNull
import com.flabs.cobrate.core.model.EstadoRelacion
import com.flabs.cobrate.core.model.Negocio
import com.flabs.cobrate.core.model.RelacionCuentaNegocio
import com.flabs.cobrate.core.model.RolCuentaNegocio
import com.flabs.cobrate.features.auth.ArranqueScreen
import com.flabs.cobrate.features.auth.AuthViewModel
import com.flabs.cobrate.features.auth.BienvenidaScreen
import com.flabs.cobrate.features.auth.LoginScreen

import com.flabs.cobrate.features.business.CrearNegocioScreen
import com.flabs.cobrate.features.business.NegocioViewModel
import com.flabs.cobrate.features.onboarding.ConfirmarInvitacionScreen
import com.flabs.cobrate.features.onboarding.IngresarCodigoScreen
import com.flabs.cobrate.features.business.BillingPlanScreen
import com.flabs.cobrate.features.business.BusinessStatsScreen
import com.flabs.cobrate.features.business.BusinessViewModel
import com.flabs.cobrate.features.negocios.MisNegociosScreen
import com.flabs.cobrate.features.business.OwnerHistoryScreen
import com.flabs.cobrate.features.equipo.EquipoScreen
import com.flabs.cobrate.features.cobros.MetodosDeCobroScreen
import com.flabs.cobrate.features.permisos.DiagnosticoPermisosScreen
import com.flabs.cobrate.ui.theme.composableToke
import com.flabs.cobrate.features.settings.VoiceSettingsScreen
import com.flabs.cobrate.features.operaciones.DetalleOperacionScreen
import com.flabs.cobrate.features.shared.HomeScreen
import com.flabs.cobrate.features.worker.WorkerOperationsScreen
import com.flabs.cobrate.features.worker.EncuentraMiPedidoScreen
import com.flabs.cobrate.features.worker.WorkerViewModel
import com.flabs.cobrate.ui.theme.CobrateTheme
import com.flabs.cobrate.ui.theme.ThemeMode
import kotlinx.coroutines.delay

private object NotificacionOperacionPendiente {
    val id = MutableStateFlow<String?>(null)

    fun solicitar(idOperacion: String?) {
        id.value = idOperacion?.takeIf { it.isNotBlank() }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        val splashStartTime = System.currentTimeMillis()
        val splashScreen = installSplashScreen()

        // El splash se mantiene en pantalla mientras Supabase Auth se inicializa (máximo 2.5s)
        splashScreen.setKeepOnScreenCondition {
            SupabaseAuthBridge.estaInicializando.value && (System.currentTimeMillis() - splashStartTime < 2500L)
        }

        super.onCreate(savedInstanceState)
        NotificacionOperacionPendiente.solicitar(intent?.getStringExtra(AndroidNotifier.EXTRA_OPERACION_ID))

        // Inicialización del monitor de red (CAPA TAREA E-1)
        NetworkMonitor.init(applicationContext)
        // Inicialización de la cola offline (CAPA TAREA E-2)
        OperacionPendienteStore.init(applicationContext)
        // Carga las operaciones persistidas al iniciar la app.
        InMemoryOperationStore.init(applicationContext)
        // Carga las cuentas persistidas y restaura la última sesión activa.
        CuentaStore.init(applicationContext)
        com.flabs.cobrate.core.data.EventoDeNotificacionStore.init(applicationContext)
        // Carga negocios y relaciones persistidas (CAPA 3).
        NegocioStore.init(applicationContext)
        RelacionCuentaNegocioStore.init(applicationContext)
        // Carga métodos de cobro persistidos.
        MetodoDeCobroStore.init(applicationContext)
        // Carga invitaciones persistidas (CAPA 4).
        InvitacionStore.init(applicationContext)
        // Carga el estado de SERVICIOS persistido (CAPA 5b).
        EstadoServiciosStore.init(applicationContext)
        // Carga la configuración de voz persistida (CAPA 14).
        ConfiguracionDeVozStore.init(applicationContext)
        // Carga las preferencias de la app (C8 - Tema)
        PreferenciasAppStore.init(applicationContext)
        com.flabs.cobrate.features.planes.PlanStore.init(applicationContext)
        com.flabs.cobrate.features.reportes.ExportQuotaStore.init(applicationContext)
        com.flabs.cobrate.core.data.SesionUnicaStore.init(applicationContext)
        com.flabs.cobrate.features.operaciones.AsignacionPreferencia.init(applicationContext)
        // Carga el estado operativo global (CAPA 57)
        EstadoOperativoStore.init(applicationContext)
        // Registro persistente de operaciones ya avisadas (CAPA 65)
        com.flabs.cobrate.core.logic.RegistroAvisos.init(applicationContext)

        // Comprobación de versión en segundo plano; si ya se sabe que esta versión no es compatible, se bloquea de inmediato.
        com.flabs.cobrate.features.actualizacion.ActualizacionStore.iniciar(applicationContext)
        com.flabs.cobrate.features.mantenimiento.MantenimientoStore.iniciar(applicationContext)

        setContent {
            val themeMode by PreferenciasAppStore.themeMode.collectAsState()

            CobrateTheme(themeMode = themeMode) {
                val actualizacion by com.flabs.cobrate.features.actualizacion.ActualizacionStore.estado.collectAsState()
                val omitida by com.flabs.cobrate.features.actualizacion.ActualizacionStore.opcionalDescartada.collectAsState()
                val obligatoria = actualizacion as? com.flabs.cobrate.features.actualizacion.EstadoActualizacion.Obligatoria
                val opcional = actualizacion as? com.flabs.cobrate.features.actualizacion.EstadoActualizacion.Opcional
                val estadoServicio by com.flabs.cobrate.features.mantenimiento.MantenimientoStore.estado.collectAsState()
                val modoServicio by com.flabs.cobrate.features.mantenimiento.MantenimientoStore.modoActual.collectAsState()
                val desfaseServicioMs by com.flabs.cobrate.features.mantenimiento.MantenimientoStore.desfaseRelojMs.collectAsState()
                val avisoDescartadoClave by com.flabs.cobrate.features.mantenimiento.MantenimientoStore.avisoDescartadoClave.collectAsState()
                val dialogoMostradoClave by com.flabs.cobrate.features.mantenimiento.MantenimientoStore.dialogoMostradoClave.collectAsState()
                val dialogo5MinMostrado by com.flabs.cobrate.features.mantenimiento.MantenimientoStore.dialogo5MinMostrado.collectAsState()
                val enMantenimiento = modoServicio == com.flabs.cobrate.features.mantenimiento.ModoServicio.MANTENIMIENTO
                var ahoraAvisoMs by remember { mutableStateOf(System.currentTimeMillis()) }
                LaunchedEffect(modoServicio, estadoServicio.inicioProgramado, desfaseServicioMs) {
                    if (modoServicio != com.flabs.cobrate.features.mantenimiento.ModoServicio.AVISO) return@LaunchedEffect
                    while (true) {
                        ahoraAvisoMs = System.currentTimeMillis()
                        kotlinx.coroutines.delay(5_000L)
                    }
                }
                LaunchedEffect(obligatoria != null, enMantenimiento) {
                    if (obligatoria != null || enMantenimiento) com.flabs.cobrate.core.logic.FeedbackManager.setLoading(false)
                }
                Box {
                    // Versión no compatible: la pantalla de actualización reemplaza TODA la app (no se compone
                    // la navegación, así que Atrás, deep links o accesos directos no pueden saltarla).
                    if (obligatoria != null) {
                        com.flabs.cobrate.features.actualizacion.ActualizacionPantalla(
                            manifiesto = obligatoria.manifiesto,
                            obligatoria = true,
                            onDespues = {},
                            onSalir = { finishAffinity() },
                        )
                    } else if (enMantenimiento) {
                        com.flabs.cobrate.features.mantenimiento.MantenimientoPantalla(
                            estado = estadoServicio,
                            onReintentar = { com.flabs.cobrate.features.mantenimiento.MantenimientoStore.consultarAhora() },
                            onSalir = { finishAffinity() },
                        )
                    } else {
                        val segundosParaInicio = com.flabs.cobrate.features.mantenimiento.MantenimientoLogica.segundosRestantes(
                            objetivoIso = estadoServicio.inicioProgramado,
                            ahoraLocalMs = ahoraAvisoMs,
                            desfaseRelojMs = desfaseServicioMs,
                        )
                        val tipoDialogoAviso = com.flabs.cobrate.features.mantenimiento.MantenimientoLogica.decidirDialogoAviso(
                            modo = modoServicio,
                            actualizadoEn = estadoServicio.actualizadoEn,
                            claveMostrada = dialogoMostradoClave,
                            recordatorio5MinMostrado = dialogo5MinMostrado,
                            segundosParaInicio = segundosParaInicio,
                        )
                        Column(modifier = Modifier.fillMaxSize()) {
                            if (com.flabs.cobrate.features.mantenimiento.MantenimientoLogica.debeMostrarAviso(
                                    modo = modoServicio,
                                    actualizadoEn = estadoServicio.actualizadoEn,
                                    descartadoClave = avisoDescartadoClave,
                                )
                            ) {
                                com.flabs.cobrate.features.mantenimiento.AvisoMantenimientoBanner(
                                    estado = estadoServicio,
                                    desfaseRelojMs = desfaseServicioMs,
                                    onCerrar = { com.flabs.cobrate.features.mantenimiento.MantenimientoStore.descartarAviso() },
                                )
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                CobrateApp()
                            }
                        }
                        if (opcional != null && !omitida) {
                            com.flabs.cobrate.features.actualizacion.ActualizacionPantalla(
                                manifiesto = opcional.manifiesto,
                                obligatoria = false,
                                onDespues = { com.flabs.cobrate.features.actualizacion.ActualizacionStore.descartarOpcional() },
                                onSalir = {},
                            )
                        } else if (tipoDialogoAviso != com.flabs.cobrate.features.mantenimiento.MantenimientoLogica.TipoDialogoAviso.NINGUNO) {
                            com.flabs.cobrate.features.mantenimiento.AvisoMantenimientoDialogo(
                                estado = estadoServicio,
                                onEntendido = {
                                    com.flabs.cobrate.features.mantenimiento.MantenimientoStore.marcarDialogoAvisoMostrado(
                                        tipo = tipoDialogoAviso,
                                        segundosParaInicio = segundosParaInicio,
                                    )
                                },
                            )
                        }
                    }
                    FeedbackOverlay()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        NotificacionOperacionPendiente.solicitar(intent.getStringExtra(AndroidNotifier.EXTRA_OPERACION_ID))
    }
}

@Composable
fun CobrateApp() {
    val navController = rememberNavController()
    val onSeleccionarOperacion: (String) -> Unit = remember(navController) {
        { id -> navController.irADetalle("${Routes.DETALLE_OPERACION}/$id") }
    }
    val authViewModel: AuthViewModel = viewModel()
    val negocioViewModel: NegocioViewModel = viewModel()
    val workerViewModel: WorkerViewModel = viewModel()
    val businessViewModel: BusinessViewModel = viewModel()

    val sesionActual by CuentaStore.sesionActual.collectAsState()
    val estaInicializando by SupabaseAuthBridge.estaInicializando.collectAsState()
    val operacionDesdeNotificacion by NotificacionOperacionPendiente.id.collectAsState()

    LaunchedEffect(operacionDesdeNotificacion) {
        val operacionId = operacionDesdeNotificacion ?: return@LaunchedEffect
        snapshotFlow { sesionActual?.id to estaInicializando }
            .first { (uid, inicializando) -> uid != null && !inicializando }

        if (InMemoryOperationStore.operaciones.value.none { it.id == operacionId }) {
            runCatching { InMemoryOperationStore.refrescarUna(operacionId) }
        }

        NotificacionOperacionPendiente.solicitar(null)
        if (InMemoryOperationStore.operaciones.value.any { it.id == operacionId }) {
            onSeleccionarOperacion(operacionId)
        } else {
            navController.irAPestana(Routes.INICIO)
        }
    }

    // Sesión única: al abrir sesión en este celular se comprueba que la cuenta no esté abierta en otro.
    LaunchedEffect(sesionActual?.id) {
        if (sesionActual?.id != null) com.flabs.cobrate.core.data.SesionUnicaStore.verificar()
    }
    LaunchedEffect(Unit) {
        com.flabs.cobrate.core.data.SesionUnicaStore.onCerrarSesionRemoto = {
            authViewModel.cerrarSesion()
        }
    }
    com.flabs.cobrate.features.acceso.SesionUnicaAviso(authViewModel)

    // --- C9: Estado de navegación y BottomBar ---
    val backStackEntry by navController.currentBackStackEntryAsState()
    val rutaActual = backStackEntry?.destination?.route

    // Limpiar loader global en cualquier cambio de ruta o al terminar inicialización/restauración de sesión (CAPA 71 P8)
    LaunchedEffect(rutaActual) {
        com.flabs.cobrate.core.logic.SolicitudMetricas.establecerPantalla(rutaActual)
        com.flabs.cobrate.core.logic.FeedbackManager.setLoading(false)
    }
    LaunchedEffect(estaInicializando, sesionActual?.id) {
        if (!estaInicializando) {
            com.flabs.cobrate.core.logic.FeedbackManager.setLoading(false)
        }
    }

    val rolActivo by negocioViewModel.rolActivo.collectAsState()
    val rolEfectivo by negocioViewModel.rolEfectivo.collectAsState()
    val estadoAcceso by negocioViewModel.estadoAcceso.collectAsState()
    val negocioSeleccionadoId by negocioViewModel.negocioSeleccionadoId.collectAsState()
    val negocioExpulsado by negocioViewModel.negocioExpulsado.collectAsState()
    val misNegocios by negocioViewModel.misNegocios.collectAsState()
    val negociosElegibles by negocioViewModel.negociosElegibles.collectAsState()
    val estadoSync by CuentaStore.estadoSincronizacion.collectAsState()
    val negociosStoreListo by NegocioStore.listo.collectAsState()
    val relacionesStoreListo by RelacionCuentaNegocioStore.listo.collectAsState()
    val negocioSeleccionado = remember(negocioSeleccionadoId, misNegocios) { misNegocios.find { it.id == negocioSeleccionadoId } }
    val esDuenoReal = negocioSeleccionado != null && sesionActual != null && negocioSeleccionado.dueñoCuentaId == sesionActual?.id

    // Timeout de seguridad para evitar congelamiento infinito en Arranque (CAPA 56)
    LaunchedEffect(rutaActual, com.flabs.cobrate.features.auth.RecuperacionEnCurso.activa.collectAsState().value) {
        if (rutaActual == Routes.ARRANQUE) {
            delay(8000L)
            if (navController.currentBackStackEntry?.destination?.route == Routes.ARRANQUE) {
                val sesion = CuentaStore.sesionActual.value
                if (sesion != null && com.flabs.cobrate.features.auth.RecuperacionEnCurso.activa.value) return@LaunchedEffect
                LogSeguro.w("TokeArranque", "Timeout de 8s en Arranque. Forzando navegación a ${if (sesion != null) "INICIO" else "BIENVENIDA"}")
                val destino = if (sesion != null) Routes.INICIO else Routes.BIENVENIDA
                navController.navigate(destino) {
                    popUpTo(0) { inclusive = true }
                    launchSingleTop = true
                }
            }
        }
    }

    // Lógica de navegación global basada en sesión + carga real de negocios/relaciones (CAPA 19, 54 & CAPA 70 P7).
    val recuperandoClave by com.flabs.cobrate.features.auth.RecuperacionEnCurso.activa.collectAsState()
    LaunchedEffect(
        sesionActual,
        estaInicializando,
        rutaActual == Routes.ARRANQUE,
        recuperandoClave,
        negociosStoreListo,
        relacionesStoreListo,
        estadoSync,
        negocioSeleccionadoId,
        negociosElegibles.isNotEmpty(),
    ) {
        val intent = (navController.context as? Activity)?.intent
        val routeExtra = intent?.getStringExtra("route")

        val currentRoute = navController.currentBackStackEntry?.destination?.route
        val esRutaLoginOrAuth = currentRoute == Routes.LOGIN ||
                (currentRoute != null && currentRoute.startsWith(Routes.LOGIN)) ||
                currentRoute == Routes.BIENVENIDA ||
                currentRoute == Routes.ARRANQUE ||
                currentRoute == null

        val decision = com.flabs.cobrate.core.logic.EstadoArranque.evaluarRutaInicial(
            estaInicializandoAuth = estaInicializando,
            recuperandoClave = recuperandoClave,
            sesionActiva = sesionActual != null,
            negociosStoreListo = negociosStoreListo,
            relacionesStoreListo = relacionesStoreListo,
            estadoSync = estadoSync,
            negocioActivoId = negocioSeleccionadoId,
            hayNegociosElegibles = negociosElegibles.isNotEmpty(),
        )

        when (decision) {
            com.flabs.cobrate.core.logic.DecisionArranque.PERMANECER_EN_ARRANQUE -> {
                if (!estaInicializando && sesionActual != null && !recuperandoClave &&
                    (currentRoute == Routes.LOGIN || currentRoute?.startsWith(Routes.LOGIN) == true || currentRoute == Routes.BIENVENIDA)
                ) {
                    com.flabs.cobrate.core.logic.FeedbackManager.setLoading(false)
                    navController.navigate(Routes.ARRANQUE) {
                        popUpTo(0) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            }
            com.flabs.cobrate.core.logic.DecisionArranque.IR_A_INICIO -> {
                com.flabs.cobrate.core.logic.FeedbackManager.setLoading(false)
                if (esRutaLoginOrAuth) {
                    navController.navigate(Routes.INICIO) {
                        popUpTo(0) { inclusive = true }
                        launchSingleTop = true
                    }

                    // Si venimos de una notificación con ruta profunda (C11)
                    if (routeExtra == "metodos_cobro_dueno") {
                        navController.navigate(Routes.METODOS_COBRO_DUENO)
                        intent.removeExtra("route")
                    }
                }
            }
            com.flabs.cobrate.core.logic.DecisionArranque.IR_A_BIENVENIDA -> {
                if (!esRutaLoginOrAuth || currentRoute == Routes.ARRANQUE) {
                    navController.navigate(Routes.BIENVENIDA) {
                        popUpTo(0) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            }
        }
    }

    val context = LocalContext.current
    val estadoOperativoEncendido by EstadoOperativoStore.encendido.collectAsState()

    var mostrarMas by remember { mutableStateOf(false) }
    var mostrarConfirmarCierre by remember { mutableStateOf(false) }
    var mostrarConfirmarSalir by remember { mutableStateOf(false) }
    var mostrarConfirmarBorrar by remember { mutableStateOf(false) }
    var cargandoBorrar by remember { mutableStateOf(false) }
    var mostrarConfirmarApagarYSalir by remember { mutableStateOf(false) }
    var cargandoApagarYSalir by remember { mutableStateOf(false) }
    val scopeApagarYSalir = rememberCoroutineScope()

    val rutasAutenticadasConSalida = setOf(
        Routes.INICIO,
        Routes.HISTORIAL_DUENO,
        Routes.TRABAJADORES_DUENO,
        Routes.OPERACIONES_TRABAJADOR
    )

    val modalAbierto = mostrarMas ||
            mostrarConfirmarCierre ||
            mostrarConfirmarSalir ||
            mostrarConfirmarBorrar ||
            mostrarConfirmarApagarYSalir ||
            negocioExpulsado != null

    val backHandlerEnabled = sesionActual != null &&
            rutaActual != Routes.LOGIN &&
            rutaActual != Routes.ARRANQUE &&
            (modalAbierto || rutaActual in rutasAutenticadasConSalida)

    BackHandler(enabled = backHandlerEnabled) {
        when {
            mostrarMas -> mostrarMas = false
            mostrarConfirmarCierre -> mostrarConfirmarCierre = false
            mostrarConfirmarSalir -> mostrarConfirmarSalir = false
            mostrarConfirmarBorrar -> mostrarConfirmarBorrar = false
            mostrarConfirmarApagarYSalir -> {
                if (!cargandoApagarYSalir) {
                    mostrarConfirmarApagarYSalir = false
                }
            }
            negocioExpulsado != null -> negocioViewModel.descartarAvisoExpulsion()
            else -> mostrarConfirmarApagarYSalir = true
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val scopeLifecycle = rememberCoroutineScope()
    DisposableEffect(lifecycleOwner) {
        var refrescoPlanJob: kotlinx.coroutines.Job? = null
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val appContext = context.applicationContext
                NetworkMonitor.reevaluar(appContext)
                val uid = CuentaStore.sesionActual.value?.id
                val encendido = EstadoOperativoStore.encendido.value
                if (uid != null && encendido) {
                    RealtimeSyncManager.alVolverAPrimerPlano(appContext)
                }
                if (uid != null && encendido && CuentaStore.estadoSincronizacion.value != EstadoSincronizacionRemota.SINCRONIZANDO) {
                    LogSeguro.d("MainActivity", "[ON_RESUME] Sincronizando datos de ${uid.take(6)}")
                    scopeLifecycle.launch {
                        CuentaStore.sincronizarDatos(uid, forzar = false).onSuccess {
                            LogSeguro.d("MainActivity", "[ON_RESUME] Sincronización exitosa de ${uid.take(6)}")
                        }.onFailure { err ->
                            LogSeguro.w("MainActivity", "[ON_RESUME] Error en sincronización de ${uid.take(6)}", err)
                        }
                    }
                } else {
                    LogSeguro.d("MainActivity", "[ON_RESUME] Omitido por TOKE apagado o sin sesión.")
                }

                // El plan puede haber cambiado desde Supabase mientras la app estuvo en segundo plano.
                if (uid != null) {
                    scopeLifecycle.launch { com.flabs.cobrate.core.data.SesionUnicaStore.verificar(forzar = false) }
                    refrescoPlanJob?.cancel()
                    refrescoPlanJob = scopeLifecycle.launch {
                        // Refresca al volver a la app y mientras permanece abierta para que una promoción
                        // global llegue sin esperar el TTL de caché ni un nuevo cobro.
                        while (true) {
                            NegocioStore.negocioActivoId.value?.let { id ->
                                com.flabs.cobrate.features.planes.PlanStore.refrescar(id, forzar = true)
                            }
                            delay(30_000L)
                        }
                    }
                }

                // Re-evaluar servicio operativo al volver a primer plano (p.ej. tras otorgar/revocar permisos)
                if (TokeOperandoService.esElegibleParaOperar(appContext)) {
                    runCatching {
                        val intent = Intent(appContext, TokeOperandoService::class.java)
                        ContextCompat.startForegroundService(appContext, intent)
                    }
                    com.flabs.cobrate.services.TokeNotificationListenerService.checkUpdateAndRecoverListener(appContext)
                } else {
                    runCatching {
                        appContext.stopService(Intent(appContext, TokeOperandoService::class.java))
                    }
                }
            } else if (event == Lifecycle.Event.ON_PAUSE) {
                refrescoPlanJob?.cancel()
                refrescoPlanJob = null
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            refrescoPlanJob?.cancel()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(sesionActual?.id, estaInicializando) {
        if (estaInicializando) return@LaunchedEffect
        val uid = sesionActual?.id ?: return@LaunchedEffect
        val appContext = context.applicationContext
        LogSeguro.d("MainActivity", "Sesión activa confirmada tras inicializar Auth (UID ${uid.take(6)}). Activando TOKE...")
        ServiciosToke.encenderTodo(appContext)

        var fotoAnterior: List<RelacionCuentaNegocio>? = null

        RelacionCuentaNegocioStore.relaciones.collect { fotoActual ->
            if (fotoAnterior == null) {
                fotoAnterior = fotoActual
            } else {
                val antes = fotoAnterior!!
                val recienActivadas = TransicionesRelacion.recienActivadas(uid, antes, fotoActual)
                val dejaronDeSerActivas = TransicionesRelacion.dejaronDeSerActivas(uid, antes, fotoActual)

                if (recienActivadas.isNotEmpty()) {
                    LogSeguro.d("TokeSync", "Transición detectada: relaciones recién activadas $recienActivadas. Sincronizando datos...")
                    CuentaStore.sincronizarDatos(uid)
                }

                dejaronDeSerActivas.forEach { id ->
                    val esDueno = NegocioStore.negocios.value.any { it.id == id && it.dueñoCuentaId == uid }
                    if (!esDueno) {
                        LogSeguro.d("TokeSync", "Transición detectada: relación dejó de ser activa en negocio $id. Deteniendo escucha...")
                        RealtimeSyncManager.detenerNegocio(id)
                    }
                }

                fotoAnterior = fotoActual
            }
        }
    }

    // Arranque/Monitoreo de TokeOperandoService (CAPA 58)
    val relaciones by RelacionCuentaNegocioStore.relaciones.collectAsState()

    LaunchedEffect(sesionActual?.id, estadoOperativoEncendido, negocioSeleccionadoId, relaciones) {
        val appContext = context.applicationContext
        if (TokeOperandoService.esElegibleParaOperar(appContext)) {
            runCatching {
                val intent = Intent(appContext, TokeOperandoService::class.java)
                ContextCompat.startForegroundService(appContext, intent)
            }.onFailure { err ->
                LogSeguro.w("TokeSync", "Error iniciando TokeOperandoService", err)
            }
        } else {
            runCatching {
                appContext.stopService(Intent(appContext, TokeOperandoService::class.java))
            }
        }
    }

    // Registro del dispositivo en FCM / Supabase al iniciar sesión (CAPA 52 & CAPA 59)
    LaunchedEffect(sesionActual?.id, estadoOperativoEncendido) {
        val uidActual = sesionActual?.id ?: return@LaunchedEffect
        if (!estadoOperativoEncendido) return@LaunchedEffect
        RegistroDispositivos.init(context.applicationContext)
        scopeLifecycle.launch {
            RegistroDispositivos.registrar(FirebaseProveedorDeToken(), DispositivoRepository(), uid = uidActual, forzar = false)
                .onSuccess {
                    LogSeguro.d("TokeSync", "Dispositivo registrado exitosamente para push")
                }
                .onFailure { err ->
                    LogSeguro.w("TokeSync", "No se pudo registrar el dispositivo para push", err)
                }
        }
    }

    LaunchedEffect(estadoAcceso, rutaActual) {
        if (estadoAcceso != AccesoNegocio.EstadoAcceso.NORMAL && rutaActual != null && rutaActual != Routes.INICIO) {
            navController.popBackStack(Routes.INICIO, inclusive = false)
        }
    }

    // El trabajador no administra el equipo: su barra es Inicio, Operaciones y Más.
    val esSoloTrabajador = rolActivo == RolCuentaNegocio.TRABAJADOR && !esDuenoReal
    val rutasConBarra = if (esSoloTrabajador) setOf(Routes.INICIO, Routes.HISTORIAL_DUENO)
    else setOf(Routes.INICIO, Routes.HISTORIAL_DUENO, Routes.TRABAJADORES_DUENO)
    val mostrarBarra = estadoAcceso == AccesoNegocio.EstadoAcceso.NORMAL &&
            (rolActivo == RolCuentaNegocio.ADMINISTRADOR || rolActivo == RolCuentaNegocio.TRABAJADOR || esDuenoReal) &&
            negocioSeleccionadoId != null &&
            rutaActual in rutasConBarra

    val itemsNav = listOf(
        ItemNav(Routes.INICIO, stringResource(R.string.nombre_inicio), TokeIcons.NavInicio),
        ItemNav(Routes.HISTORIAL_DUENO, stringResource(R.string.nombre_mis_cobros), TokeIcons.NavOperaciones),
        ItemNav(Routes.TRABAJADORES_DUENO, stringResource(R.string.nombre_mi_equipo), TokeIcons.NavEquipo),
        ItemNav("MAS", stringResource(R.string.nombre_mas), TokeIcons.NavMas)
    ).filter { !(esSoloTrabajador && (it.id == Routes.TRABAJADORES_DUENO || it.id == "MAS")) }

    val cantidadSolicitudes by businessViewModel.cantidadSolicitudes.collectAsState()
    val refreshStates by TabRefreshManager.refreshStates.collectAsState()
    val cooldownSegundos by businessViewModel.cooldownRefrescoSegundos.collectAsState()
    val scopeRefresco = rememberCoroutineScope()

    val onRefrescarTab: (String) -> Unit = { route ->
        val uid = sesionActual?.id
        if (uid != null && businessViewModel.intentarIniciarRefresco(route)) {
            scopeRefresco.launch {
                TabRefreshManager.ejecutarRefresco(route) {
                    when (route) {
                        Routes.INICIO -> {
                            val r1 = CuentaStore.sincronizarDatos(uid)
                            businessViewModel.cargarMetodos()
                            businessViewModel.cargarEquipoDelNegocio(forzar = true)
                            r1
                        }
                        Routes.HISTORIAL_DUENO, Routes.OPERACIONES_TRABAJADOR -> {
                            businessViewModel.refrescarMisCobros()
                        }
                        Routes.TRABAJADORES_DUENO -> {
                            businessViewModel.refrescarEquipo()
                        }
                        else -> Result.success(Unit)
                    }
                }
            }
        }
    }

    Scaffold(
        bottomBar = {
            if (mostrarBarra) {
                TokeBottomBar(
                    items = itemsNav,
                    idSeleccionado = if (rutaActual in rutasConBarra) rutaActual else null,
                    onSeleccionar = { id ->
                        if (id == "MAS") {
                            mostrarMas = true
                        } else {
                            navController.irAPestana(id)
                        }
                    },
                    onRecibir = {
                        navController.irADetalle(Routes.METODOS_COBRO_DUENO)
                    },
                    onRefrescarTab = onRefrescarTab,
                    refreshStates = refreshStates,
                    cooldownSegundos = cooldownSegundos,
                    insigniaEquipo = if (esDuenoReal) cantidadSolicitudes else 0
                )
            }
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.ARRANQUE,
            // En Android 15+ la app se dibuja bajo la barra de estado: se deja ese espacio libre en todas las
            // pantallas. Las que ya lo reservaban no lo duplican (el espacio queda consumido aquí).
            modifier = Modifier.padding(innerPadding).statusBarsPadding(),
            enterTransition = { fadeIn(tween(180)) + slideInHorizontally(tween(180)) { it / 14 } },
            exitTransition = { fadeOut(tween(120)) },
            popEnterTransition = { fadeIn(tween(180)) + slideInHorizontally(tween(180)) { -it / 14 } },
            popExitTransition = { fadeOut(tween(120)) }
        ) {
            composable(Routes.ARRANQUE) {
                ArranqueScreen()
            }

            composable(Routes.BIENVENIDA) {
                BienvenidaScreen(
                    onIniciarSesion = {
                        navController.navigate("${Routes.LOGIN}?modo=login")
                    },
                    onCrearCuenta = {
                        navController.navigate("${Routes.LOGIN}?modo=crear")
                    }
                )
            }

            composable(
                route = "${Routes.LOGIN}?modo={modo}",
                arguments = listOf(navArgument("modo") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = "login"
                })
            ) { backStackEntry ->
                val modo = backStackEntry.arguments?.getString("modo") ?: "login"
                LoginScreen(
                    authViewModel = authViewModel,
                    modoInicialCrear = (modo == "crear"),
                    onVolver = { navController.popBackStack() }
                )
            }

            composable(Routes.INICIO) {
                InicioScreen(
                    negocioViewModel = negocioViewModel,
                    workerViewModel = workerViewModel,
                    businessViewModel = businessViewModel,
                    authViewModel = authViewModel,
                    navController = navController,
                    onSalirDelNegocio = { mostrarConfirmarSalir = true },
                    onRefrescarTab = { onRefrescarTab(Routes.INICIO) },
                    onAbrirMas = { mostrarMas = true },
                    onSeleccionarOperacion = onSeleccionarOperacion
                )
            }

            // ---- Unirse con invitación (CAPA 4) ----
            composable(Routes.INGRESAR_CODIGO) {
                IngresarCodigoScreen(
                    onCodigoValido = { invitacion ->
                        InvitacionStore.agregarManual(invitacion)
                        navController.navigate("${Routes.CONFIRMAR_INVITACION}/${invitacion.codigo}")
                    },
                    onVolver = { navController.popBackStack() }
                )
            }

            composable(
                route = "${Routes.CONFIRMAR_INVITACION}/{codigo}",
                arguments = listOf(navArgument("codigo") { type = NavType.StringType })
            ) { backStackEntry ->
                val codigo = backStackEntry.arguments?.getString("codigo") ?: ""
                val invitacion = InvitacionStore.invitaciones.collectAsState().value.find { it.codigo == codigo }
                ConfirmarInvitacionScreen(
                    codigo = codigo,
                    invitacion = invitacion,
                    onAceptada = {
                        negocioViewModel.descartarAvisoExpulsion()
                        navController.navigate(Routes.INICIO) {
                            popUpTo(Routes.INICIO) { inclusive = true }
                        }
                    },
                    onVolver = { navController.popBackStack() }
                )
            }

            // ---- Crear negocio (CAPA 3) ----
            composable(Routes.CREAR_NEGOCIO) {
                val misNegocios by NegocioStore.negocios.collectAsState()
                val planEstado by com.flabs.cobrate.features.planes.PlanStore.estado.collectAsState()
                val esPro = planEstado?.plan == com.flabs.cobrate.features.planes.Plan.PRO

                val sesionActualCrear by CuentaStore.sesionActual.collectAsState()
                val uidCrear = sesionActualCrear?.id
                // Barrera infranqueable anti-bypass: Plan Free solo permite 1 negocio propio (dueño).
                // Los negocios como colaborador/trabajador no cuentan para este límite.
                val yaTeniaNegocioPropioAlEntrar = remember {
                    misNegocios.any { it.dueñoCuentaId == uidCrear }
                }
                if (yaTeniaNegocioPropioAlEntrar && !esPro) {
                    LaunchedEffect(Unit) {
                        navController.navigate(Routes.PLAN_FACTURACION_DUENO) {
                            popUpTo(Routes.CREAR_NEGOCIO) { inclusive = true }
                        }
                    }
                } else {
                    CrearNegocioScreen(
                        negocioViewModel = negocioViewModel,
                        businessViewModel = businessViewModel,
                        onVolver = { navController.popBackStack() },
                        onIrAMisQRs = {
                            navController.navigate(Routes.INICIO) {
                                popUpTo(Routes.INICIO) { inclusive = true }
                            }
                            navController.irADetalle(Routes.METODOS_COBRO_DUENO)
                        },
                        onCreado = {
                            navController.navigate(Routes.INICIO) {
                                popUpTo(Routes.INICIO) { inclusive = true }
                            }
                        }
                    )
                }
            }

            // ---- Flujo Trabajador ----
            composableToke(Routes.OPERACIONES_TRABAJADOR) {
                WorkerOperationsScreen(
                    workerViewModel = workerViewModel,
                    onEncontrarPedido = { navController.navigate(Routes.ENCUENTRA_PEDIDO) },
                    onCerrarSesion = { mostrarConfirmarCierre = true }
                )
            }

            composableToke(Routes.ENCUENTRA_PEDIDO) {
                EncuentraMiPedidoScreen(
                    viewModel = workerViewModel,
                    onBack = { navController.popBackStack() }
                )
            }

            // ---- Sub-pantallas Dueño ----
            composableToke(Routes.HISTORIAL_DUENO) {
                OwnerHistoryScreen(
                    businessViewModel = businessViewModel,
                    onRefrescarTab = { onRefrescarTab(Routes.HISTORIAL_DUENO) },
                    onSeleccionarOperacion = onSeleccionarOperacion
                )
            }

            composableToke(Routes.TRABAJADORES_DUENO) {
                EquipoScreen(
                    businessViewModel = businessViewModel,
                    soloLectura = (rolActivo == RolCuentaNegocio.TRABAJADOR && !esDuenoReal),
                    onIrAPlanes = { navController.irADetalle(Routes.PLAN_FACTURACION_DUENO) },
                )
            }

            composableToke(Routes.METODOS_COBRO_DUENO) {
                val esTrabajador = (rolActivo == RolCuentaNegocio.TRABAJADOR && !esDuenoReal)
                if (esTrabajador) {
                    MetodosDeCobroScreen(
                        businessViewModel = businessViewModel,
                        soloLectura = true,
                        onBack = { navController.popBackStack() }
                    )
                } else {
                    val uid = CuentaStore.sesionActual.collectAsState().value?.id
                    val negocioActivoId by NegocioStore.negocioActivoId.collectAsState()
                    val misRelaciones by RelacionCuentaNegocioStore.relaciones.collectAsState()
                    val misNegocios by NegocioStore.negocios.collectAsState()

                    val esAutorizado = remember(negocioActivoId, uid, misRelaciones, misNegocios) {
                        if (negocioActivoId == null || uid == null) false
                        else {
                            val negocio = misNegocios.find { it.id == negocioActivoId }
                            val esDueno = negocio?.dueñoCuentaId == uid
                            val relacion = misRelaciones.find { it.cuentaId == uid && it.negocioId == negocioActivoId }
                            val esAdminActivo = relacion?.rol == RolCuentaNegocio.ADMINISTRADOR && relacion.estado == EstadoRelacion.ACTIVA
                            esDueno || esAdminActivo
                        }
                    }

                    if (esAutorizado) {
                        MetodosDeCobroScreen(
                            businessViewModel = businessViewModel,
                            soloLectura = false,
                            onBack = { navController.popBackStack() },
                            onIrAPlanes = { navController.irADetalle(Routes.PLAN_FACTURACION_DUENO) },
                        )
                    } else {
                        LaunchedEffect(Unit) {
                            navController.popBackStack()
                        }
                    }
                }
            }



            composableToke(Routes.ESTADISTICAS_DUENO) {
                BusinessStatsScreen(
                    businessViewModel = businessViewModel,
                    onIrAPlanes = { navController.irADetalle(Routes.PLAN_FACTURACION_DUENO) },
                    onVolver = { navController.popBackStack() },
                )
            }

            composableToke(Routes.PLAN_FACTURACION_DUENO) {
                BillingPlanScreen(
                    onVolver = { navController.popBackStack() },
                )
            }

            composableToke(Routes.ACERCA_DE) {
                com.flabs.cobrate.features.soporte.AcercaDeScreen(
                    onVolver = { navController.popBackStack() },
                    onManual = { navController.navigate(Routes.MANUAL) },
                    onPreguntas = { navController.navigate(Routes.PREGUNTAS) },
                    onLicencias = { navController.navigate(Routes.LICENCIAS_LEGALES) },
                )
            }

            composableToke(Routes.LICENCIAS_LEGALES) {
                com.flabs.cobrate.features.soporte.LicenciasScreen(onVolver = { navController.popBackStack() })
            }

            composable(Routes.MI_CUENTA) {
                com.flabs.cobrate.features.cuenta.MiCuentaScreen(
                    onVolver = { navController.popBackStack() },
                    onCuentaEliminada = { authViewModel.cuentaEliminada() },
                )
            }

            composableToke(Routes.MANUAL) {
                com.flabs.cobrate.features.soporte.ManualScreen(onVolver = { navController.popBackStack() })
            }

            composableToke(Routes.PREGUNTAS) {
                com.flabs.cobrate.features.soporte.PreguntasFrecuentesScreen(onVolver = { navController.popBackStack() })
            }

            composable(Routes.PERMISOS_DUENO) {
                val cuentaId = CuentaStore.sesionActual.collectAsState().value?.id ?: ""
                val negocioActivoId by NegocioStore.negocioActivoId.collectAsState()
                val negocios by NegocioStore.negocios.collectAsState()
                val misRelaciones by RelacionCuentaNegocioStore.relaciones.collectAsState()
                val reqs = remember(cuentaId, negocioActivoId, negocios, misRelaciones) {
                    RequisitosPermisos.paraNegocioActivo(cuentaId, negocioActivoId, negocios, misRelaciones)
                }
                DiagnosticoPermisosScreen(
                    requisitos = reqs,
                    onVolver = {
                        navController.popBackStack()
                    }
                )
            }

            composableToke(Routes.VOZ) {
                VoiceSettingsScreen(
                    onVolver = { navController.popBackStack() },
                )
            }

            composable(Routes.MIS_NEGOCIOS) {
                val misNegociosList by NegocioStore.negocios.collectAsState()
                val planEstado by com.flabs.cobrate.features.planes.PlanStore.estado.collectAsState()
                val esPro = planEstado?.plan == com.flabs.cobrate.features.planes.Plan.PRO

                MisNegociosScreen(
                    negocioViewModel = negocioViewModel,
                    onVolver = { navController.popBackStack() },
                    onCrearNegocio = {
                        val uid = CuentaStore.sesionActual.value?.id
                        val propios = misNegociosList.count { it.dueñoCuentaId == uid }
                        if (propios >= 1 && !esPro) {
                            navController.navigate(Routes.PLAN_FACTURACION_DUENO)
                        } else {
                            navController.navigate(Routes.CREAR_NEGOCIO)
                        }
                    },
                    onUnirmeNegocio = { navController.navigate(Routes.INGRESAR_CODIGO) },
                    onBorrarNegocio = { id ->
                        NegocioStore.seleccionarNegocio(id)
                        mostrarConfirmarBorrar = true
                    }
                )
            }

            composable(Routes.PENDIENTES_ASIGNACION_DUENO) {
                com.flabs.cobrate.features.operaciones.PendientesAsignacionScreen(
                    onBack = { navController.popBackStack() }
                )
            }

            composable(
                route = "${Routes.DETALLE_OPERACION}/{operacionId}",
                arguments = listOf(navArgument("operacionId") { type = NavType.StringType })
            ) { backStackEntry ->
                val operacionId = backStackEntry.arguments?.getString("operacionId") ?: ""
                DetalleOperacionScreen(
                    operacionId = operacionId,
                    businessViewModel = businessViewModel,
                    onBack = { navController.popBackStack() },
                    onVolverInicio = { navController.irAPestana(Routes.INICIO) }
                )
            }
        }
    }

    val planActivado by com.flabs.cobrate.features.planes.PlanStore.activacionPendiente.collectAsState()
    val estadoDelPlan by com.flabs.cobrate.features.planes.PlanStore.estado.collectAsState()
    if (planActivado) {
        com.flabs.cobrate.features.planes.ProActivadoPantalla(
            proHasta = estadoDelPlan?.proHasta,
            onEmpezar = { com.flabs.cobrate.features.planes.PlanStore.cerrarActivacion() },
        )
    }

    if (mostrarMas) {
        val esTrabajador = (rolActivo == RolCuentaNegocio.TRABAJADOR && !esDuenoReal)
        val itemsMas = if (esTrabajador) {
            val baseItems = mutableListOf(
                ItemMas(stringResource(R.string.nombre_mis_negocios), TokeIcons.Maletin) {
                    navController.irADetalle(Routes.MIS_NEGOCIOS)
                },
                ItemMas(stringResource(R.string.nombre_permisos), TokeIcons.EscudoCandado) {
                    navController.irADetalle(Routes.PERMISOS_DUENO)
                },
                ItemMas(stringResource(R.string.nombre_mi_cuenta), TokeIcons.Persona) {
                    navController.irADetalle(Routes.MI_CUENTA)
                },
                ItemMas(stringResource(R.string.nombre_acerca_soporte), TokeIcons.Soporte) {
                    navController.irADetalle(Routes.ACERCA_DE)
                }
            )
            if (negocioSeleccionadoId != null) {
                baseItems.add(
                    ItemMas(stringResource(R.string.accion_salir_negocio), TokeIcons.CerrarSesion, destructivo = true) {
                        mostrarConfirmarSalir = true
                    }
                )
            }
            baseItems
        } else {
            val baseItems = mutableListOf(
                ItemMas(stringResource(R.string.nombre_mis_negocios), TokeIcons.Maletin) {
                    navController.irADetalle(Routes.MIS_NEGOCIOS)
                },
                ItemMas(stringResource(R.string.nombre_mi_equipo), TokeIcons.NavEquipo) {
                    navController.irAPestana(Routes.TRABAJADORES_DUENO)
                },
                ItemMas(stringResource(R.string.nombre_reportes), TokeIcons.Reportes) {
                    navController.irADetalle(Routes.ESTADISTICAS_DUENO)
                },
                ItemMas(stringResource(R.string.nombre_mis_qr), TokeIcons.MisQrs) {
                    navController.irADetalle(Routes.METODOS_COBRO_DUENO)
                },
                ItemMas("Cobros por asignar", TokeIcons.Recibo) {
                    navController.irADetalle(Routes.PENDIENTES_ASIGNACION_DUENO)
                },
                ItemMas(stringResource(R.string.nombre_aviso_voz), TokeIcons.VolumenAlto) {
                    navController.irADetalle(Routes.VOZ)
                },
                ItemMas(stringResource(R.string.nombre_permisos), TokeIcons.EscudoCandado) {
                    navController.irADetalle(Routes.PERMISOS_DUENO)
                },
                ItemMas(stringResource(R.string.nombre_mi_plan), TokeIcons.Recibo) {
                    navController.irADetalle(Routes.PLAN_FACTURACION_DUENO)
                },
                ItemMas(stringResource(R.string.nombre_mi_cuenta), TokeIcons.Persona) {
                    navController.irADetalle(Routes.MI_CUENTA)
                },
                ItemMas(stringResource(R.string.nombre_acerca_soporte), TokeIcons.Soporte) {
                    navController.irADetalle(Routes.ACERCA_DE)
                }
            )
            if (esDuenoReal) {
                baseItems.add(
                    ItemMas(stringResource(R.string.accion_borrar_negocio), TokeIcons.Papelera, destructivo = true) {
                        mostrarConfirmarBorrar = true
                    }
                )
            }
            baseItems
        }
        MasSheet(
            items = itemsMas,
            onDismiss = { mostrarMas = false },
            onCerrarSesion = {
                mostrarMas = false
                mostrarConfirmarCierre = true
            },
            onApagarToke = {
                mostrarMas = false
                val appContext = context.applicationContext
                val activity = context as? Activity
                scopeApagarYSalir.launch {
                    runCatching {
                        withTimeoutOrNull(4000L) {
                            ServiciosToke.apagarTodo(appContext)
                        }
                    }
                    ServiciosToke.cerrarTarea(activity, appContext)
                }
            }
        )
    }

    if (mostrarConfirmarCierre) {
        val estadoServicio = com.flabs.cobrate.features.permisos.rememberEstadoServicio()
        ConfirmarCierreSesionDialog(
            recibiendoCobros = negocioSeleccionado != null &&
                estadoServicio != com.flabs.cobrate.features.permisos.EstadoServicio.DESACTIVADO,
            onConfirmar = {
                mostrarConfirmarCierre = false
                authViewModel.cerrarSesion()
            },
            onCancelar = {
                mostrarConfirmarCierre = false
            }
        )
    }

    if (mostrarConfirmarSalir && negocioSeleccionado != null) {
        val scopeSalir = rememberCoroutineScope()
        var cargandoSalir by remember { mutableStateOf(false) }
        ConfirmarAccionDialog(
            titulo = stringResource(R.string.dialogo_salir_titulo, negocioSeleccionado.nombre),
            texto = stringResource(R.string.dialogo_salir_texto),
            textoConfirmar = stringResource(R.string.dialogo_confirmar_salir),
            cargando = cargandoSalir,
            destructivo = true,
            onConfirmar = {
                if (cargandoSalir) return@ConfirmarAccionDialog
                val cuentaId = sesionActual?.id
                val negocioId = negocioSeleccionado.id
                val esDueno = negocioSeleccionado.dueñoCuentaId == cuentaId
                cargandoSalir = true
                scopeSalir.launch {
                    try {
                        RelacionCuentaNegocioRepository().salirDelNegocio(negocioId).onSuccess {
                            mostrarConfirmarSalir = false
                            if (cuentaId != null) {
                                RelacionCuentaNegocioStore.quitarRelacion(negocioId, cuentaId)
                            }
                            if (!esDueno) {
                                NegocioStore.quitarNegocio(negocioId)
                            }
                            negocioViewModel.seleccionarNegocio(null)
                            navController.irAPestana(Routes.INICIO)
                            FeedbackManager.showSuccess("Saliste del negocio.")
                        }.onFailure { err ->
                            mostrarConfirmarSalir = false
                            FeedbackManager.showErrorMessage(com.flabs.cobrate.core.logic.ErrorMapper.amable(err, "Error al salir del negocio"))
                        }
                    } finally {
                        cargandoSalir = false
                    }
                }
            },
            onCancelar = {
                if (!cargandoSalir) {
                    mostrarConfirmarSalir = false
                }
            }
        )
    }

    if (mostrarConfirmarBorrar && negocioSeleccionado != null) {
        val scopeBorrar = rememberCoroutineScope()
        ConfirmarAccionDialog(
            titulo = stringResource(R.string.dialogo_borrar_titulo, negocioSeleccionado.nombre),
            texto = stringResource(R.string.dialogo_borrar_texto),
            textoConfirmar = stringResource(R.string.dialogo_confirmar_borrar),
            textoQueHayQueEscribir = negocioSeleccionado.nombre,
            cargando = cargandoBorrar,
            destructivo = true,
            onConfirmar = {
                val negocioId = negocioSeleccionado.id
                cargandoBorrar = true
                scopeBorrar.launch {
                    NegocioRepository().eliminarNegocio(negocioId).onSuccess {
                        cargandoBorrar = false
                        mostrarConfirmarBorrar = false
                        NegocioStore.quitarNegocio(negocioId)
                        RelacionCuentaNegocioStore.quitarPorNegocio(negocioId)
                        negocioViewModel.seleccionarNegocio(null)
                        navController.irAPestana(Routes.INICIO)
                        FeedbackManager.showSuccess("Negocio borrado.")
                    }.onFailure { err ->
                        cargandoBorrar = false
                        FeedbackManager.showErrorMessage(com.flabs.cobrate.core.logic.ErrorMapper.amable(err, "Error al borrar el negocio"))
                    }
                }
            },
            onCancelar = { mostrarConfirmarBorrar = false }
        )
    }

    if (mostrarConfirmarApagarYSalir) {
        ConfirmarAccionDialog(
            titulo = stringResource(R.string.dialogo_apagar_titulo),
            texto = stringResource(R.string.dialogo_apagar_texto),
            textoConfirmar = stringResource(R.string.dialogo_apagar_confirmar),
            textoCancelar = stringResource(R.string.dialogo_cancelar),
            destructivo = true,
            cargando = cargandoApagarYSalir,
            onConfirmar = {
                cargandoApagarYSalir = true
                val appContext = context.applicationContext
                val activity = context as? Activity
                scopeApagarYSalir.launch {
                    runCatching {
                        withTimeoutOrNull(4000L) {
                            ServiciosToke.apagarTodo(appContext)
                        }
                    }
                    ServiciosToke.cerrarTarea(activity, appContext)
                }
            },
            onCancelar = {
                if (!cargandoApagarYSalir) {
                    mostrarConfirmarApagarYSalir = false
                }
            }
        )
    }

    if (negocioExpulsado != null) {
        com.flabs.cobrate.components.DialogoToke(
            titulo = "Lo sentimos",
            texto = "Te han expulsado de este negocio.",
            textoConfirmar = "Entendido",
            textoCancelar = null,
            onConfirmar = { negocioViewModel.descartarAvisoExpulsion() },
            onCancelar = { negocioViewModel.descartarAvisoExpulsion() },
        )
    }
}

@Composable
private fun InicioScreen(
    negocioViewModel: NegocioViewModel,
    workerViewModel: WorkerViewModel,
    businessViewModel: BusinessViewModel,
    authViewModel: AuthViewModel,
    navController: NavController,
    onSalirDelNegocio: () -> Unit = {},
    onRefrescarTab: (() -> Unit)? = null,
    onAbrirMas: () -> Unit = {},
    onSeleccionarOperacion: (String) -> Unit
) {
    val misNegocios by negocioViewModel.misNegocios.collectAsState()
    val seleccionadoId by negocioViewModel.negocioSeleccionadoId.collectAsState()

    // Los avisos de permisos solo tienen sentido con un negocio abierto (Home), no en "¿Cómo deseas empezar?".
    if (misNegocios.isNotEmpty()) {
        PedirPermisoNotificaciones()
        // La exención de batería ya no se pide con diálogo: vive en "Permisos y Servicio".
    }

    // Sincronizar el negocio seleccionado con el BusinessViewModel para que los datos
    // del Home correspondan siempre al negocio elegido en el Hub.
    // DECISIÓN C9: Ya no se requiere sync manual, BusinessViewModel observa NegocioStore.negocioActivoId.

    val negocioActual = misNegocios.find { it.id == seleccionadoId }

    HomeScreen(
        negocio = negocioActual,
        businessViewModel = businessViewModel,
        negocioViewModel = negocioViewModel,
        authViewModel = authViewModel,
        workerViewModel = workerViewModel,
        onVerTodas = { navController.irAPestana(Routes.HISTORIAL_DUENO) },
        onMisQRs = { navController.irADetalle(Routes.METODOS_COBRO_DUENO) },
        onAnadirTrabajador = { navController.irAPestana(Routes.TRABAJADORES_DUENO) },
        onReclamarPagos = {},
        onCrearNegocio = {
            val uid = CuentaStore.sesionActual.value?.id
            val esPro = com.flabs.cobrate.features.planes.PlanStore.plan == com.flabs.cobrate.features.planes.Plan.PRO
            val propios = misNegocios.count { it.dueñoCuentaId == uid }
            if (propios >= 1 && !esPro) {
                navController.navigate(Routes.PLAN_FACTURACION_DUENO)
            } else {
                navController.navigate(Routes.CREAR_NEGOCIO)
            }
        },
        onUnirmeNegocio = { navController.navigate(Routes.INGRESAR_CODIGO) },
        onConfirmarInvitacion = { invitacion ->
            InvitacionStore.agregarManual(invitacion)
            navController.navigate("${Routes.CONFIRMAR_INVITACION}/${invitacion.codigo}")
        },
        onSalirDelNegocio = onSalirDelNegocio,
        onRefrescarTab = onRefrescarTab,
        onSeleccionarOperacion = onSeleccionarOperacion,
        onAbrirPermisos = { navController.irADetalle(Routes.PERMISOS_DUENO) },
        onMisNegocios = { navController.irADetalle(Routes.MIS_NEGOCIOS) },
        onAbrirMas = onAbrirMas,
        onPendientesAsignacion = { navController.irADetalle(Routes.PENDIENTES_ASIGNACION_DUENO) }
    )
}

object Routes {
    const val ARRANQUE = "arranque"
    const val BIENVENIDA = "bienvenida"
    const val LOGIN = "login"
    const val INICIO = "inicio"
    const val CREAR_NEGOCIO = "crear_negocio"
    const val INGRESAR_CODIGO = "ingresar_codigo"
    const val CONFIRMAR_INVITACION = "confirmar_invitacion"
    const val DETALLE_OPERACION = "detalle_operacion"
    const val MIS_NEGOCIOS = "mis_negocios"

    // Trabajador
    const val OPERACIONES_TRABAJADOR = "operaciones_trabajador"
    const val ENCUENTRA_PEDIDO = "encuentra_pedido"

    // Dueño
    const val HISTORIAL_DUENO = "historial_dueno"
    const val PENDIENTES_ASIGNACION_DUENO = "pendientes_asignacion_dueno"
    const val TRABAJADORES_DUENO = "trabajadores_dueno"
    const val METODOS_COBRO_DUENO = "metodos_cobro_dueno"
    const val ESTADISTICAS_DUENO = "estadisticas_dueno"
    const val PLAN_FACTURACION_DUENO = "plan_facturacion_dueno"
    const val ACERCA_DE = "acerca_de"
    const val LICENCIAS_LEGALES = "licencias_legales"
    const val MI_CUENTA = "mi_cuenta"
    const val MANUAL = "manual"
    const val PREGUNTAS = "preguntas_frecuentes"
    const val PERMISOS_DUENO = "permisos_dueno"
    const val VOZ = "voz"
}
