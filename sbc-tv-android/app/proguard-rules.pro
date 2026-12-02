# Media3, OkHttp y Coil traen sus propias reglas.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Decodificador FFmpeg (NextLib): clases con métodos nativos (JNI).
-keep class io.github.anilbeesetti.nextlib.** { *; }

# Google Cast: la clase de opciones se nombra en el manifiesto.
-keep class com.smartboxconnect.sbctv.OpcionesCast { *; }
