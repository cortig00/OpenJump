package com.openjump.app.settings

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.openjump.app.MainActivity
import com.openjump.app.R
import com.openjump.app.ui.titleResource
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Android runtime locale resolution, CLDR quantity formatting, BCP 47 fallback (`es-419`,
 * `zh-Hans`, `pl`, `ja`, `ko`, `hi`), and `AppCompatDelegate` locale recreation checks.
 */
@RunWith(AndroidJUnit4::class)
class LocaleRuntimeInstrumentedTest {
    private val appContext: Context = ApplicationProvider.getApplicationContext()

    private fun contextWithLocales(vararg tags: String): Context {
        val locales = LocaleList(*tags.map { Locale.forLanguageTag(it) }.toTypedArray())
        val config = Configuration(appContext.resources.configuration)
        config.setLocales(locales)
        return appContext.createConfigurationContext(config)
    }

    @Test
    fun nativeCatalogsResolveAndFormatExpectedStringsAcrossLocales() {
        val checks = listOf(
            Triple(AppLanguage.POLISH, "Ustawienia", "Polski"),
            Triple(AppLanguage.JAPANESE, "設定", "日本語"),
            Triple(AppLanguage.KOREAN, "설정", "한국어"),
        )
        for ((language, expectedSettings, expectedAutonym) in checks) {
            val res = contextWithLocales(language.languageTag, "en")
            assertEquals(expectedSettings, res.getString(R.string.nav_settings))
            assertEquals(expectedSettings, res.getString(R.string.settings_title))
            assertTrue(res.getString(R.string.settings_jump_mark_start_title).isNotBlank())
            assertEquals(expectedAutonym, res.getString(language.titleResource()))
            val jumps = res.getString(R.string.home_jumps_title)
            assertFalse(jumps, jumps == "Jumps" || jumps == "Saltos")
        }

        // es-419 neutral Latin American vocabulary & fallback precedence over English
        val latam = contextWithLocales("es-419", "en")
        assertEquals("Configuración", latam.getString(R.string.nav_settings))
        assertEquals("Configuración", latam.getString(R.string.settings_title))
        assertEquals("Video", latam.getString(R.string.jump_flow_video))
        assertEquals("Video", latam.getString(R.string.encoder_result_tab_video))
        assertEquals("Saltos", latam.getString(R.string.home_jumps_title))
        val importVideo = latam.getString(R.string.common_import_video)
        assertTrue(importVideo, importVideo.contains("video"))
        assertFalse(importVideo, importVideo.contains("vídeo"))
        assertEquals("Paso 2 de 4", latam.getString(R.string.jump_flow_progress, 2, 4))
        assertEquals("1 medición", latam.resources.getQuantityString(R.plurals.comparison_measurements, 1, 1))
        assertEquals("3 mediciones", latam.resources.getQuantityString(R.plurals.comparison_measurements, 3, 3))

        // Neighboring locales remain distinct
        assertEquals("Ajustes", contextWithLocales("es").getString(R.string.nav_settings))
        assertEquals("Ajustes", contextWithLocales("es-ES").getString(R.string.nav_settings))
        assertEquals("Settings", contextWithLocales("en").getString(R.string.nav_settings))
        assertEquals("Jumps", contextWithLocales("en").getString(R.string.home_jumps_title))

        // Hindi & Simplified Chinese resolve natively rather than falling back to English
        assertFalse(contextWithLocales("hi", "en").getString(R.string.nav_settings) == "Settings")
        assertFalse(contextWithLocales("zh-Hans", "en").getString(R.string.nav_settings) == "Settings")
    }

    @Test
    fun polishAndCjkQuantitiesFollowCldrRulesWithoutFallback() {
        val pl = contextWithLocales("pl", "en").resources
        mapOf(
            1 to "1 pomiar",
            2 to "2 pomiary",
            5 to "5 pomiarów",
            12 to "12 pomiarów",
            22 to "22 pomiary",
            101 to "101 pomiarów",
        ).forEach { (count, expected) ->
            assertEquals(expected, pl.getQuantityString(R.plurals.comparison_measurements, count, count))
        }

        listOf("ja", "ko").forEach { tag ->
            val res = contextWithLocales(tag, "en").resources
            listOf(0, 1, 2, 12, 22).forEach { count ->
                val measurement = res.getQuantityString(R.plurals.comparison_measurements, count, count)
                val series = res.getQuantityString(R.plurals.camera_series_before_recording, count, count)
                assertTrue("$tag/$count $measurement", measurement.contains(count.toString()))
                assertTrue("$tag/$count $series", series.contains(count.toString()))
                assertFalse(measurement, measurement.contains("medición") || measurement.contains("measurement"))
                assertFalse(series, series.contains("Graba") || series.contains("Record"))
            }
        }
    }

    @Test fun polishSelectionSurvivesRecreation() = assertLocaleRecreation(AppLanguage.POLISH, "Ustawienia")
    @Test fun japaneseSelectionSurvivesRecreation() = assertLocaleRecreation(AppLanguage.JAPANESE, "設定")
    @Test fun koreanSelectionSurvivesRecreation() = assertLocaleRecreation(AppLanguage.KOREAN, "설정")
    @Test fun latinAmericanSpanishSurvivesRecreation() = assertLocaleRecreation(AppLanguage.SPANISH_LATIN_AMERICA, "Configuración")

    private fun assertLocaleRecreation(language: AppLanguage, expectedTitle: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var original: LocaleListCompat
            scenario.onActivity { original = AppCompatDelegate.getApplicationLocales() }
            try {
                scenario.onActivity { AppLanguageManager.apply(language) }
                instrumentation.waitForIdleSync()
                scenario.recreate()
                scenario.onActivity { activity ->
                    assertEquals(language, AppLanguageManager.current())
                    assertEquals(language.languageTag, AppCompatDelegate.getApplicationLocales().toLanguageTags())
                    assertEquals(expectedTitle, activity.getString(R.string.settings_title))
                }
            } finally {
                scenario.onActivity { AppCompatDelegate.setApplicationLocales(original) }
                instrumentation.waitForIdleSync()
            }
            scenario.onActivity {
                assertEquals(original.toLanguageTags(), AppCompatDelegate.getApplicationLocales().toLanguageTags())
            }
        }
    }
}
