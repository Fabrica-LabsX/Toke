// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.soporte

data class LicenciaTercero(
    val nombre: String,
    val spdxId: String,
    val descripcion: String,
    val librerias: List<String>,
    val textoCompleto: String,
)

/**
 * Contenido estructurado de licencias y avisos legales para visualización nativa en la app.
 */
object LicenciasContenido {

    const val TOKE_TITULAR = "Diego Ale. C. (Fábrica Labs)"
    const val TOKE_LICENCIA_NOMBRE = "Functional Source License, Version 1.1, ALv2 Future License"
    const val TOKE_SPDX = "LicenseRef-FSL-1.1-ALv2"
    const val TOKE_REPO_URL = "https://github.com/Fabrica-LabsX/Toke"
    const val TOKE_VERIFICAR_URL = "https://tokelabs.pages.dev/verificar"
    const val TOKE_EULA_URL = "https://tokelabs.pages.dev/eula"

    const val TOKE_RESUMEN =
        "El código fuente de TOKE está disponible públicamente bajo los términos de la Functional Source License, Version 1.1 (FSL-1.1-ALv2).\n\n" +
        "• Uso permitido: Puede usar, estudiar, auditar y modificar este software para fines personales, educativos o empresariales internos, siempre que no se utilice para competir con TOKE.\n\n" +
        "• Restricción de competencia: No está permitido distribuir o comercializar este software (ni una versión derivada) como un producto o servicio que compita comercialmente con TOKE.\n\n" +
        "• Conversión a código abierto: Exactamente a los dos (2) años de la fecha de publicación de cada versión, dicha versión pasa de manera automática a estar disponible bajo la licencia Apache License, Version 2.0 (Open Source permisiva).\n\n" +
        "• Acuerdo de Licencia de Usuario Final (EULA): El uso de la aplicación móvil distribuida se rige por el EULA oficial disponible en https://tokelabs.pages.dev/eula."

    const val DESLINDE_BANCARIO =
        "Yape (Banco de Crédito del Perú), Plin, BCP e Interbank son marcas comerciales registradas y propiedad exclusiva de sus respectivos titulares.\n\n" +
        "TOKE y Fábrica Labs no tienen afiliación, patrocinio, asociación comercial ni vínculo contractual alguno con dichas entidades financieras ni servicios de billetera digital.\n\n" +
        "Las referencias a dichas marcas dentro de la aplicación se realizan con carácter estrictamente nominativo e informativo, al único fin de indicar compatibilidad técnica e interoperabilidad en la lectura de notificaciones autorizada expresamente por el usuario."

    const val FUENTE_NOMBRE = "Plus Jakarta Sans"
    const val FUENTE_LICENCIA = "SIL Open Font License 1.1 (OFL-1.1)"
    const val FUENTE_COPYRIGHT = "Copyright 2020 The Plus Jakarta Sans Project Authors (https://github.com/tokotype/Plus-Jakarta-Sans)"
    const val FUENTE_AVISO =
        "Esta tipografía está licenciada bajo la SIL Open Font License, Version 1.1. Se proporciona tal cual, sin garantías de ningún tipo."

    val licenciasTerceros = listOf(
        LicenciaTercero(
            nombre = "Apache License 2.0",
            spdxId = "Apache-2.0",
            descripcion = "Licencia permisiva de software libre y código abierto con concesión expresa de derechos de autor y patentes.",
            librerias = listOf(
                "AndroidX (Core, Activity, Fragment, Lifecycle, Navigation, Room, DataStore, WorkManager)",
                "Jetpack Compose (UI, Foundation, Material 3, Animation, Runtime)",
                "KotlinX Coroutines (core y android)",
                "KotlinX Serialization (core y json)",
                "Google Tink Cryptography (seguridad de almacenamiento)",
                "Ktor Client (motores CIO, Core, Content Negotiation)",
                "Square OkHttp y Okio",
                "Supabase Kotlin SDK (GoTrue, Postgrest, Realtime, Storage)",
                "Google Guava (ListenableFuture)",
                "Firebase Cloud Messaging (FCM)",
            ),
            textoCompleto =
                "Licensed under the Apache License, Version 2.0 (the \"License\"); " +
                "you may not use this file except in compliance with the License. " +
                "You may obtain a copy of the License at\n\n" +
                "    http://www.apache.org/licenses/LICENSE-2.0\n\n" +
                "Unless required by applicable law or agreed to in writing, software " +
                "distributed under the License is distributed on an \"AS IS\" BASIS, " +
                "WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. " +
                "See the License for the specific language governing permissions and " +
                "limitations under the License.",
        ),
        LicenciaTercero(
            nombre = "MIT License",
            spdxId = "MIT",
            descripcion = "Licencia permisiva breve que permite el uso, copia, modificación y distribución sin restricciones, requiriendo conservar el aviso de copyright.",
            librerias = listOf(
                "SLF4J (Simple Logging Facade for Java - api)",
            ),
            textoCompleto =
                "Permission is hereby granted, free of charge, to any person obtaining a copy " +
                "of this software and associated documentation files (the \"Software\"), to deal " +
                "in the Software without restriction, including without limitation the rights " +
                "to use, copy, modify, merge, publish, distribute, sublicense, and/or sell " +
                "copies of the Software, and to permit persons to whom the Software is " +
                "furnished to do so, subject to the following conditions:\n\n" +
                "The above copyright notice and this permission notice shall be included in all " +
                "copies or substantial portions of the Software.\n\n" +
                "THE SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR " +
                "IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, " +
                "FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.",
        ),
        LicenciaTercero(
            nombre = "BSD 3-Clause License",
            spdxId = "BSD-3-Clause",
            descripcion = "Licencia permisiva que exige mantener avisos de copyright y prohíbe el uso de nombres de los autores para promocionar productos derivados sin permiso.",
            librerias = listOf(
                "Protocol Buffers (com.google.protobuf:protobuf-javalite)",
                "ASM (ObjectWeb ASM)",
            ),
            textoCompleto =
                "Redistribution and use in source and binary forms, with or without " +
                "modification, are permitted provided that the following conditions are met:\n\n" +
                "1. Redistributions of source code must retain the above copyright notice, this " +
                "list of conditions and the following disclaimer.\n\n" +
                "2. Redistributions in binary form must reproduce the above copyright notice, " +
                "this list of conditions and the following disclaimer in the documentation " +
                "and/or other materials provided with the distribution.\n\n" +
                "3. Neither the name of the copyright holder nor the names of its contributors " +
                "may be used to endorse or promote products derived from this software without " +
                "specific prior written permission.\n\n" +
                "THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS \"AS IS\" " +
                "AND ANY EXPRESS OR IMPLIED WARRANTIES ARE DISCLAIMED.",
        ),
        LicenciaTercero(
            nombre = "Eclipse Public License 1.0",
            spdxId = "EPL-1.0",
            descripcion = "Licencia de código abierto de la Eclipse Foundation.",
            librerias = listOf(
                "Logback Classic / Core (ch.qos.logback)",
            ),
            textoCompleto =
                "All rights reserved. This program and the accompanying materials are made " +
                "available under the terms of the Eclipse Public License v1.0 which accompanies " +
                "this distribution, and is available at http://www.eclipse.org/legal/epl-v10.html",
        ),
    )
}
