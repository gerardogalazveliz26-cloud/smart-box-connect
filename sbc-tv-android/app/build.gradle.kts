import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Capturas del diseño (Paparazzi): solo con -Ppreviews, para no afectar la compilación del APK.
val conCapturas = project.hasProperty("previews")
if (conCapturas) {
    apply(plugin = "app.cash.paparazzi")
}

// SBC TV Voz (app aparte, solo para personas no videntes o con baja visión): se compila con -Pvoz.
// Mismo código, otro paquete (se instala junto a SBC TV) y su propia versión.
val versionVoz = project.hasProperty("voz")
val VERSION_VOZ = "1.0.0"

val keystorePath: String? = System.getenv("SBCTV_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
fun ofuscar(texto: String): String {
    val clave = "SBC-TV-2026".toByteArray()
    val datos = texto.toByteArray(Charsets.UTF_8)
    for (i in datos.indices) datos[i] = (datos[i].toInt() xor clave[i % clave.size].toInt()).toByte()
    return Base64.getEncoder().encodeToString(datos)
}

android {
    namespace = "com.smartboxconnect.sbctv"
    // Las capturas (Paparazzi 1.3.5) aún no funcionan con la plataforma 36: solo ellas usan la 35.
    compileSdk = if (conCapturas) 35 else 36

    defaultConfig {
        applicationId = if (versionVoz) "com.smartboxconnect.sbctv.voz" else "com.smartboxconnect.sbctv"
        manifestPlaceholders["etiqueta"] = if (versionVoz) "SBC TV Voz" else "@string/app_name"
        buildConfigField("boolean", "VOZ", versionVoz.toString())
        minSdk = 21
        targetSdk = 34
        // Cada compilación de GitHub Actions sube el número (1001 + n.º de ejecución): así cada cambio
        // publicado en main llega como actualización a los equipos (updates/sbc-tv.json).
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()?.let { 1001 + it } ?: 33
        versionName = "3.0.0"
        // (El workflow lee la línea de arriba: la versión de SBC TV Voz va aparte.)
        if (versionVoz) versionName = VERSION_VOZ
        // Lista principal: canales excluidos ("A|B|C") y si se muestran categorías (respaldo si no se lee la config remota).
        buildConfigField("String", "EXCLUIR", "\"${(project.findProperty("sbctv.excluir") as String?).orEmpty().replace("\"", "")}\"")
        // Canales que se suman de las cuentas Xtream por nombre («TVN|chile;Otro|pais»).
        buildConfigField("String", "INCLUIR", "\"${(project.findProperty("sbctv.incluir") as String?).orEmpty().replace("\"", "")}\"")
        // Versión de prueba (compilada desde una rama, no main): muestra el medidor de velocidad del reproductor.
        buildConfigField("boolean", "PRUEBA", ((System.getenv("GITHUB_REF_NAME") ?: "main") != "main").toString())
        buildConfigField("boolean", "CATEGORIAS", (project.findProperty("sbctv.categorias") as String? ?: "true").toBoolean().toString())
        // Clave del panel (secreto SBCTV_CLAVE_PANEL): descifra las listas que se administran desde panel/sbc-tv.html.
        buildConfigField("String", "CLAVE_PANEL", "\"${ofuscar(System.getenv("SBCTV_CLAVE_PANEL").orEmpty().trim())}\"")
        buildConfigField(
            "String",
            "ARCHIVOS_URL",
            // SBC TV Voz tiene su propio panel (panel-sbc-tv-voz/): sus listas, archivos y ajustes van aparte.
            "\"https://raw.githubusercontent.com/gerardogalazveliz26-cloud/smart-box-connect/main/updates/${if (versionVoz) "sbc-tv-voz-archivos" else "sbc-tv-archivos"}/\""
        )
        buildConfigField(
            "String",
            "PANEL_URL",
            "\"https://raw.githubusercontent.com/gerardogalazveliz26-cloud/smart-box-connect/main/updates/${if (versionVoz) "sbc-tv-voz-listas.json" else "sbc-tv-listas.json"}\""
        )
        // Aviso de actualizaciones (lo escribe el workflow en cada compilación de main).
        buildConfigField(
            "String",
            "ACTUALIZACION_URL",
            if (versionVoz) "\"https://raw.githubusercontent.com/gerardogalazveliz26-cloud/smart-box-connect/main/updates/sbc-tv-voz.json\""
            else "\"https://raw.githubusercontent.com/gerardogalazveliz26-cloud/smart-box-connect/main/updates/sbc-tv.json\""
        )
        buildConfigField(
            "String",
            "CONFIG_URL",
            "\"https://raw.githubusercontent.com/gerardogalazveliz26-cloud/smart-box-connect/main/updates/${if (versionVoz) "sbc-tv-voz-config.json" else "sbc-tv-config.json"}\""
        )
        // Todos los procesadores: ARM (casi todos los equipos) y x86 (algunos TV Box, Chromebooks y emuladores).
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64") }
    }

    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("SBCTV_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SBCTV_KEY_ALIAS")
                keyPassword = System.getenv("SBCTV_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (keystorePath != null) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        buildConfig = true
    }
    if (conCapturas) {
        sourceSets["test"].java.srcDir("src/capturas/java")
    }
    // SBC TV Voz: pantalla de apertura propia (Boxi en modo inclusión), con los mismos nombres de imagen.
    if (versionVoz) {
        sourceSets["release"].res.srcDir("src/voz/res")
        sourceSets["debug"].res.srcDir("src/voz/res")
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    val media3 = "1.8.0"
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    // FFmpeg (NextLib): audio AC-3/E-AC-3/DTS/MP2 y video H.264/H.265/MPEG-2/MPEG-4 por software,
    // para canales que el equipo no puede reproducir (no suenan o se escuchan pero no se ven).
    implementation("io.github.anilbeesetti:nextlib-media3ext:1.8.0-0.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")
    implementation("io.coil-kt:coil:2.7.0")
    implementation("io.coil-kt:coil-svg:2.7.0")
    implementation("com.google.zxing:core:3.5.3")
    // Transmitir a Chromecast / Google TV (solo se usa si el equipo tiene Google Play Services).
    implementation("com.google.android.gms:play-services-cast-framework:21.5.0")
    implementation("androidx.mediarouter:mediarouter:1.7.0")
    testImplementation("junit:junit:4.13.2")
}
