// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.flabs.cobrate.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Persistencia de preferencias globales de la aplicación aisladas por cuenta (UID).
 * CAPA 8-TEMA.
 */
object PreferenciasAppStore {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _themeMode = MutableStateFlow(ThemeMode.LIGHT)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private var currentSessionUid: String? = null
    private var appContext: Context? = null

    private val Context.dataStore by preferencesDataStore(name = "preferencias_app")

    private fun keyTema(uid: String) = stringPreferencesKey("theme_$uid")

    /**
     * Inicializa el store y observa la sesión para cargar las preferencias correspondientes.
     */
    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx

        scope.launch {
            CuentaStore.sesionActual.collect { cuenta ->
                val newUid = cuenta?.id
                if (newUid != currentSessionUid) {
                    currentSessionUid = newUid
                    if (newUid != null) {
                        cargarPreferencias(newUid)
                    } else {
                        _themeMode.value = ThemeMode.LIGHT
                    }
                }
            }
        }
    }

    private suspend fun cargarPreferencias(uid: String) {
        val ctx = appContext ?: return
        val tema = ctx.dataStore.data.map { prefs ->
            prefs[keyTema(uid)]?.let { name ->
                runCatching { ThemeMode.valueOf(name) }.getOrNull()
            } ?: ThemeMode.LIGHT
        }.first()

        _themeMode.value = tema
    }

    /**
     * Cambia el tema global y lo persiste para la cuenta activa.
     */
    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        val uid = currentSessionUid
        val ctx = appContext
        if (uid != null && ctx != null) {
            scope.launch {
                ctx.dataStore.edit { prefs ->
                    prefs[keyTema(uid)] = mode.name
                }
            }
        }
    }
}
