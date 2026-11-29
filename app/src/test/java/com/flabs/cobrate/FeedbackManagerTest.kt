// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate

import com.flabs.cobrate.core.logic.FeedbackManager
import com.flabs.cobrate.core.logic.FeedbackType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class FeedbackManagerTest {

    @Before
    fun setUp() {
        FeedbackManager.clear()
    }

    @After
    fun tearDown() {
        FeedbackManager.clear()
    }

    @Test
    fun setLoadingFalseLimpiaLoaderSinBorrarErroresPosteriores() {
        FeedbackManager.setLoading(true, "Iniciando sesión...")
        assertEquals(FeedbackType.LOADING, FeedbackManager.currentFeedback.value?.type)

        FeedbackManager.setLoading(false)
        assertNull(FeedbackManager.currentFeedback.value)

        var reintentado = false
        FeedbackManager.showErrorWithRetry("La conexión tardó demasiado.") {
            reintentado = true
        }
        FeedbackManager.setLoading(false)
        val estado = FeedbackManager.currentFeedback.value
        assertEquals(FeedbackType.ERROR, estado?.type)
        assertEquals("Reintentar", estado?.actionLabel)
        assertNotNull(estado?.action)
        estado?.action?.invoke()
        assertEquals(true, reintentado)
    }
}
