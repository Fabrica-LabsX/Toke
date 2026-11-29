// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.logic

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.flabs.cobrate.core.data.ConfiguracionDeVozStore
import com.flabs.cobrate.core.model.ConfiguracionDeVoz
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/**
 * Hablador de voz (CAPA 14 + CAPA 66 P3): envuelve [TextToSpeech] de Android sin depender de ViewModel.
 * Si recibe una frase antes de terminar la inicialización asíncrona del motor TTS, la encola y la
 * reproduce inmediatamente al estar listo.
 */
class TtsSpeaker(context: Context) {

    private val _disponible = MutableStateFlow(false)
    /** ¿El TTS está inicializado y listo para hablar? */
    val disponible: StateFlow<Boolean> = _disponible

    private val _hablando = MutableStateFlow(false)
    /** ¿Hay una frase en reproducción? */
    val hablando: StateFlow<Boolean> = _hablando

    private val lock = Any()
    private var tts: TextToSpeech? = null
    private var textoPendiente: String? = null
    private var velocidadPendiente: Float = 1.0f

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val pendiente = synchronized(lock) {
                    val engine = tts ?: return@synchronized null
                    val resultado = engine.setLanguage(Locale.getDefault())
                    _hablando.value = false
                    val listo = resultado != TextToSpeech.LANG_MISSING_DATA &&
                        resultado != TextToSpeech.LANG_NOT_SUPPORTED
                    _disponible.value = listo
                    if (listo) {
                        val txt = textoPendiente
                        val vel = velocidadPendiente
                        textoPendiente = null
                        if (txt != null) txt to vel else null
                    } else {
                        null
                    }
                }
                if (pendiente != null) {
                    hablarEnEngine(pendiente.first, pendiente.second)
                }
            } else {
                synchronized(lock) {
                    _disponible.value = false
                    textoPendiente = null
                }
            }
        }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _hablando.value = true
            }

            override fun onDone(utteranceId: String?) {
                _hablando.value = false
            }

            @Deprecated("Deprecated en versiones recientes de API")
            override fun onError(utteranceId: String?) {
                _hablando.value = false
            }
        })
    }

    /**
     * Reproduce [texto] en voz alta a la [velocidad] indicada.
     * Si el motor TTS todavía está inicializándose, guarda la frase para decirla apenas esté listo.
     */
    fun hablar(texto: String, velocidad: Float) {
        val hablarAhora = synchronized(lock) {
            if (tts == null) return
            if (!_disponible.value) {
                textoPendiente = texto
                velocidadPendiente = velocidad
                false
            } else {
                true
            }
        }
        if (hablarAhora) {
            hablarEnEngine(texto, velocidad)
        }
    }

    private fun hablarEnEngine(texto: String, velocidad: Float) {
        val engine = tts ?: return
        engine.setSpeechRate(ConfiguracionDeVoz.velocidadNormalizada(velocidad))

        ConfiguracionDeVozStore.configuracion.value.vozSeleccionada?.let { voz ->
            val soportada = engine
                .voices
                ?.firstOrNull { it.name == voz || it.locale.toLanguageTag() == voz }
            if (soportada != null) {
                engine.voice = soportada
            }
        }

        engine.speak(texto, TextToSpeech.QUEUE_FLUSH, null, "cap14_voz_pago")
    }

    /** Libera los recursos del TTS (detiene y apaga el motor). */
    fun liberar() {
        synchronized(lock) {
            textoPendiente = null
            _disponible.value = false
            tts?.stop()
            tts?.shutdown()
            tts = null
        }
    }
}
