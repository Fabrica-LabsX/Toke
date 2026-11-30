// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

import com.android.build.api.dsl.ApplicationExtension
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    id("com.google.gms.google-services")
}

extensions.configure<ApplicationExtension> {
    buildFeatures {
        compose = true
        buildConfig = true
    }
    namespace = "com.flabs.cobrate"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.flabs.cobrate"
        minSdk = 24
        targetSdk = 37
        versionCode = 11
        versionName = "1.7.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Propiedades de Supabase (privadas en local.properties, ignoradas por Git)
        val supabaseProps = Properties()
        val supabasePropsFile = rootProject.file("local.properties")
        if (supabasePropsFile.exists()) {
            supabasePropsFile.inputStream().use { supabaseProps.load(it) }
        }
        val supabaseUrl = supabaseProps.getProperty("SUPABASE_URL")?.takeIf { it.isNotBlank() }
            ?: (project.findProperty("SUPABASE_URL") as? String)?.takeIf { it.isNotBlank() }
            ?: System.getenv("SUPABASE_URL")?.takeIf { it.isNotBlank() }
            ?: "https://your-project.supabase.co"

        val supabaseAnonKey = supabaseProps.getProperty("SUPABASE_ANON_KEY")?.takeIf { it.isNotBlank() }
            ?: (project.findProperty("SUPABASE_ANON_KEY") as? String)?.takeIf { it.isNotBlank() }
            ?: System.getenv("SUPABASE_ANON_KEY")?.takeIf { it.isNotBlank() }
            ?: "your-anon-key-here"

        buildConfigField("String", "SUPABASE_URL", "\"" + supabaseUrl + "\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"" + supabaseAnonKey + "\"")
    }

    // Firma de la versión pública: la llave vive FUERA del repositorio y se describe en keystore.properties (ignorado por git).
    // Sin ese archivo, la versión final sale sin firmar (o con la llave de depuración si se pasa -PfirmarConDebug, solo para probar).
    val keystoreProps = Properties()
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { keystoreProps.load(it) }
    if (keystoreProps.getProperty("storeFile") != null) {
        signingConfigs {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        release {
            val minificar = project.hasProperty("minificar")
            // R8: achica, ofusca y quita los Log.d/v/i de la versión final. Reglas en proguard-rules.pro.
            optimization {
                enable = minificar
                keepRules {
                    files.add(getDefaultProguardFile("proguard-android-optimize.txt"))
                    files.add(file("proguard-rules.pro"))
                }
            }
            val firmaPublica = signingConfigs.findByName("release")
            if (firmaPublica != null) {
                signingConfig = firmaPublica
            } else if (project.hasProperty("firmarConDebug")) {
                // Solo para probar la versión final en un teléfono propio: ./gradlew assembleRelease -PfirmarConDebug
                signingConfig = signingConfigs.getByName("debug")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    androidResources {
        localeFilters += listOf("es", "en")
    }
}

kotlin {
    jvmToolchain(17)
    compilerOptions {
        freeCompilerArgs.add("-opt-in=androidx.compose.material3.ExperimentalMaterial3Api")
    }
}


dependencies {
    implementation(libs.androidx.appcompat)
    implementation(libs.profileinstaller)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.material)
    implementation(platform(libs.composerbom))
    implementation(libs.composeUi)
    implementation(libs.composeGraphics)
    implementation(libs.composeToolingPreview)
    implementation(libs.composeMaterial3)
    implementation(libs.composeMaterialIconsCore)
    implementation(libs.activityCompose)
    implementation(libs.navigationCompose)
    implementation(libs.lifecycleViewmodelCompose)
    implementation(libs.lifecycleRuntimeCompose)
    implementation(libs.datastorePreferences)
    implementation(libs.androidx.security.crypto)

    // Supabase SDK
    implementation(platform(libs.supabaseBom))
    implementation(libs.supabasePostgrest)
    implementation(libs.supabaseAuth)
    implementation(libs.supabaseRealtime)
    implementation(libs.supabaseStorage)
    implementation(libs.coil)
    implementation(libs.ktorClientOkhttp)
    implementation(libs.kotlinxSerializationJson)
    testImplementation(libs.junit)
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)

    // Firebase
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.androidx.work.runtime.ktx)
}
