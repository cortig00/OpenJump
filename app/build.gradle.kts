plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val uploadSigningProperties = listOf(
    "OPENJUMP_UPLOAD_STORE_FILE",
    "OPENJUMP_UPLOAD_STORE_PASSWORD",
    "OPENJUMP_UPLOAD_KEY_ALIAS",
    "OPENJUMP_UPLOAD_KEY_PASSWORD",
).associateWith { providers.gradleProperty(it).orNull }

require(uploadSigningProperties.values.count { it != null } in setOf(0, uploadSigningProperties.size)) {
    "Provide all OPENJUMP_UPLOAD_* Gradle properties or none of them. See RELEASE.md."
}
val uploadSigningConfigured = uploadSigningProperties.values.all { it != null }

val versionFile = rootProject.file("version.properties")
require(versionFile.isFile) {
    "Missing version.properties at ${versionFile.absolutePath}."
}
val versionValues = linkedMapOf<String, String>()
versionFile.readLines().forEachIndexed { index, rawLine ->
    val line = rawLine.trimEnd('\r')
    if (line.isBlank() || line.trimStart().startsWith("#") || line.trimStart().startsWith("!")) {
        return@forEachIndexed
    }
    val separator = line.indexOf('=')
    require(separator > 0 && line.substring(0, separator).matches(Regex("[A-Z][A-Z0-9_]*"))) {
        "${versionFile.name}:${index + 1}: expected KEY=VALUE."
    }
    val key = line.substring(0, separator)
    require(key in setOf("VERSION_CODE", "VERSION_NAME")) {
        "${versionFile.name}:${index + 1}: unexpected key $key."
    }
    require(key !in versionValues) {
        "${versionFile.name}:${index + 1}: repeated key $key."
    }
    val value = line.substring(separator + 1)
    require(value.isNotEmpty() && value == value.trim()) {
        "${versionFile.name}:${index + 1}: empty or padded value for $key."
    }
    versionValues[key] = value
}
require(versionValues.keys == setOf("VERSION_CODE", "VERSION_NAME")) {
    "${versionFile.name} must contain exactly VERSION_CODE and VERSION_NAME."
}
val configuredVersionCode = versionValues.getValue("VERSION_CODE")
require(configuredVersionCode.matches(Regex("[1-9][0-9]*"))) {
    "${versionFile.name}: VERSION_CODE must be a positive integer."
}
val versionCodeValue = requireNotNull(configuredVersionCode.toLongOrNull()) {
    "${versionFile.name}: VERSION_CODE must be an integer."
}
require(versionCodeValue <= 2_100_000_000L) {
    "${versionFile.name}: VERSION_CODE must be between 1 and 2100000000."
}
val versionNameValue = versionValues.getValue("VERSION_NAME")
require(
    versionNameValue == "1.0" ||
        versionNameValue == "1.3" ||
        Regex("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)(-beta\\.[1-9][0-9]*)?").matches(versionNameValue),
) {
    "${versionFile.name}: VERSION_NAME must be the authorized public 1.0 or 1.3, " +
        "stable MAJOR.MINOR.PATCH or beta MAJOR.MINOR.PATCH-beta.N."
}

android {
    namespace = "com.openjump.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.openjump.app"
        minSdk = 26
        targetSdk = 36
        versionCode = versionCodeValue.toInt()
        versionName = versionNameValue
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // El guardado multi-fotograma de ángulos (V2) es el flujo activo en todos los builds
        // (`debug`, `release`, `demo` y `anglesV2Test`), manteniendo paridad entre desarrollo y producción.
        buildConfigField("boolean", "ANGLE_MULTI_FRAME_SAVE_UI_ENABLED", "true")
    }

    androidResources {
        generateLocaleConfig = true
        localeFilters += listOf("es", "en", "fr", "de", "pt-rBR", "pt-rPT", "it", "tr", "b+es+419", "pl", "ja", "ko", "hi", "b+zh+Hans")
    }

    signingConfigs {
        if (uploadSigningConfigured) {
            create("upload") {
                storeFile = file(requireNotNull(uploadSigningProperties["OPENJUMP_UPLOAD_STORE_FILE"]))
                storePassword = requireNotNull(uploadSigningProperties["OPENJUMP_UPLOAD_STORE_PASSWORD"])
                keyAlias = requireNotNull(uploadSigningProperties["OPENJUMP_UPLOAD_KEY_ALIAS"])
                keyPassword = requireNotNull(uploadSigningProperties["OPENJUMP_UPLOAD_KEY_PASSWORD"])
            }
        }
    }

    buildTypes {
        // Separate sandbox: no demo code/data is included in debug or release.
        create("demo") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".fvpdemo"
            versionNameSuffix = "-fvp-demo"
            matchingFallbacks += listOf("debug")
            buildConfigField("boolean", "FVP_ENABLED", "true")
        }
        debug {
            buildConfigField("boolean", "FVP_ENABLED", "false")
        }
        release {
            buildConfigField("boolean", "FVP_ENABLED", "false")
            buildConfigField("boolean", "ANGLE_MULTI_FRAME_SAVE_UI_ENABLED", "true")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.findByName("upload")
        }
        create("benchmark") {
            initWith(getByName("release"))
            applicationIdSuffix = ".benchmark"
            versionNameSuffix = "-benchmark"
            matchingFallbacks += listOf("release")
            signingConfig = signingConfigs.getByName("debug")
        }
        // Variante de prueba manual aislada para el flujo de ángulos V2: parte de `debug`, no
        // incluye el código demo, usa otro applicationId (datos privados separados) y es la única
        // variante aislada que compila el gate `ANGLE_MULTI_FRAME_SAVE_UI_ENABLED` como `true`
        // (además de `release`, que solo lo enciende para el candidato autorizado).
        create("anglesV2Test") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".anglesv2test"
            versionNameSuffix = "-angles-v2-test"
            matchingFallbacks += listOf("debug")
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("boolean", "ANGLE_MULTI_FRAME_SAVE_UI_ENABLED", "true")
            // La app aislada que se entrega en QA no ofrece el perfil F-V-P: parte de `debug`
            // (donde sigue encendido para desarrollo y regresiones internas), así que aquí se apaga
            // explícitamente. Hace lo mismo que `release` y no borra perfiles, sesiones ni datos.
            buildConfigField("boolean", "FVP_ENABLED", "false")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/*.version",
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json",
                "kotlin/*.kotlin_builtins",
                "kotlin/**/*.kotlin_builtins",
                "META-INF/androidx/**/LICENSE.txt",
            )
        }
    }

    sourceSets.getByName("test").kotlin.directories.add("src/jumpValidationTest/java")
    sourceSets.getByName("test").resources.directories.add("$rootDir/testdata/jump_video/catalog")
    sourceSets.getByName("androidTest").kotlin.directories.add("src/jumpValidationTest/java")
    sourceSets.getByName("androidTest").assets.directories.add("$projectDir/schemas")
    sourceSets.getByName("androidTest").assets.directories.add("$rootDir/testdata/jump_video/catalog")
}

androidComponents {
    beforeVariants(selector().withBuildType("anglesV2Test")) { variant ->
        variant.androidTest.enable = false
    }
    beforeVariants(selector().withBuildType("benchmark")) { variant ->
        variant.androidTest.enable = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose_stability.conf"))
    if (providers.gradleProperty("composeCompilerReports").orNull == "true") {
        val composeReportsDir = layout.buildDirectory.dir("compose_compiler")
        reportsDestination = composeReportsDir
        metricsDestination = composeReportsDir
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    inputs.file(layout.projectDirectory.file("compose_stability.conf"))
        .withPropertyName("composeStabilityConfig")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// StringResourcesParityTest lee src/main/res/values*/strings.xml directamente; declara esos
// ficheros como entrada para que un cambio solo de strings no quede cacheado como UP-TO-DATE.
tasks.withType<Test>().configureEach {
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)
    inputs.files(fileTree("src/main/res") { include("values*/strings.xml") })
        .withPropertyName("stringResources")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)
    implementation(libs.kotlinx.serialization.json)
    implementation(project(":fvp"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.video)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.camera.compose)

    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.inspector)
    implementation(libs.androidx.media3.inspector.frame)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.ui.compose)
    implementation(libs.androidx.media3.transformer) {
        // Transformer 1.9.x pulls Lottie only for its optional LottieOverlay.
        exclude(group = "com.airbnb.android", module = "lottie")
    }

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.boofcv.feature)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    // Older transitive Espresso versions call InputManager.getInstance(), absent on API 37.
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    androidTestImplementation(libs.androidx.room.testing)
}
