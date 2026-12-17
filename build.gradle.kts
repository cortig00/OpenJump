plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}

val kaptProhibitionMessage = """
    OpenJump uses KSP (and AGP 9+ built-in Kotlin); applying Kotlin KAPT is prohibited.
""".trimIndent()

allprojects {
    listOf("org.jetbrains.kotlin.kapt", "kotlin-kapt").forEach { kaptPluginId ->
        pluginManager.withPlugin(kaptPluginId) {
            throw GradleException(kaptProhibitionMessage)
        }
    }
}
