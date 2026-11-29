# Reglas de R8 para TOKE. Las librerías (Supabase, Ktor, Firebase, kotlinx.serialization) traen las suyas.
# Modelos serializables: se conservan los nombres de campos que viajan a Supabase.
-keepclassmembers class com.flabs.cobrate.core.** { @kotlinx.serialization.SerialName <fields>; }
-keep,includedescriptorclasses class com.flabs.cobrate.**$$serializer { *; }
-keepclassmembers class com.flabs.cobrate.** { *** Companion; }
-keepclasseswithmembers class com.flabs.cobrate.** { kotlinx.serialization.KSerializer serializer(...); }
-dontwarn org.slf4j.**

# WorkManager y Room (instanciación por reflexión en release con R8)
-keep class * extends androidx.room.RoomDatabase { public <init>(); }
-keep class androidx.work.impl.WorkDatabase_Impl { public <init>(); }
-keep class * extends androidx.work.ListenableWorker { public <init>(android.content.Context, androidx.work.WorkerParameters); }

# Versión pública: los Log.v/d/i desaparecen del código final (el código ya usa LogSeguro, que apaga d fuera de depuración).
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
