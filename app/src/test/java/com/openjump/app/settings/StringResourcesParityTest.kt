package com.openjump.app.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Unified, single-pass string resource parity and integrity suite across ALL 15 `values*`
 * catalogs. Replaces 11 separate per-feature/per-locale parity suites (which previously performed
 * 223 DOM parses per test run) with 15 cached DOM parses while expanding every check to all 15
 * packaged locales.
 */
class StringResourcesParityTest {

    private data class FormatSpec(val index: Int, val modifiers: String, val conversion: Char)

    private data class StringEntry(
        val value: String,
        val unformatted: Boolean,
        val markup: String,
    )

    private data class ParsedCatalog(
        val dirName: String,
        val file: File,
        val strings: Map<String, StringEntry>,
        val plurals: Map<String, Map<String, StringEntry>>,
    )

    @Test
    fun `all 15 catalogs share exact string and plural key sets without duplicates or blanks`() {
        val all = catalogs
        assertEquals("Expected all 15 resource catalogs", EXPECTED_DIRS.sorted(), all.keys.sorted())
        val base = all.getValue("values")
        assertTrue("Base catalog unexpectedly small: ${base.strings.size}", base.strings.size >= MIN_EXPECTED_STRINGS)
        assertTrue("Base plurals unexpectedly small: ${base.plurals.size}", base.plurals.size >= MIN_EXPECTED_PLURALS)

        for ((dir, catalog) in all) {
            assertEquals("[$dir] <string> key mismatch", base.strings.keys, catalog.strings.keys)
            assertEquals("[$dir] <plurals> key mismatch", base.plurals.keys, catalog.plurals.keys)
            catalog.strings.forEach { (key, entry) ->
                assertTrue("[$dir] blank string '$key'", entry.value.isNotBlank())
            }
            catalog.plurals.forEach { (key, items) ->
                items.forEach { (qty, entry) ->
                    assertTrue("[$dir] blank plural '$key/$qty'", entry.value.isNotBlank())
                }
            }
        }
    }

    @Test
    fun `values-en is byte-for-byte identical to default English values`() {
        val defaultText = catalogs.getValue("values").file.readText()
        val enText = catalogs.getValue("values-en").file.readText()
        assertEquals("values-en must mirror values/strings.xml verbatim", defaultText, enText)
    }

    @Test
    fun `all 15 catalogs preserve CLDR plural categories, format placeholders, markup, escapes and formatability`() {
        val base = catalogs.getValue("values")
        for ((dir, catalog) in catalogs) {
            val locale = localeForDir(dir)
            val expectedPluralCategories = when (dir) {
                "values-pl" -> setOf("one", "few", "many", "other")
                "values-ja", "values-ko" -> setOf("other")
                else -> setOf("one", "other")
            }

            catalog.strings.forEach { (key, entry) ->
                val ref = base.strings.getValue(key)
                assertEntryMatchesReference(dir, key, ref, entry, locale)
            }

            catalog.plurals.forEach { (key, items) ->
                assertEquals("[$dir] plural '$key' CLDR quantities", expectedPluralCategories, items.keys)
                val refItems = base.plurals.getValue(key)
                items.forEach { (qty, entry) ->
                    // Locales whose CLDR 'one' covers 0 and 1 (hi, pt-BR, pt-PT) use '%d' in series 'one' items.
                    val ref = if (dir in ZERO_AND_ONE_DIRS && qty == "one" && key in SERIES_ONE_USES_OTHER) {
                        refItems.getValue("other")
                    } else {
                        refItems[qty] ?: refItems.getValue("other")
                    }
                    assertEntryMatchesReference(dir, "$key/$qty", ref, entry, locale)
                }
            }
        }
    }

    @Test
    fun `native language autonyms exist identically in all 15 catalogs and localeFilters package every locale`() {
        for ((dir, catalog) in catalogs) {
            NATIVE_AUTONYMS.forEach { (key, expectedLabel) ->
                assertEquals("[$dir] autonym '$key'", expectedLabel, catalog.strings.getValue(key).value)
            }
        }
        val buildGradle = resolveFile("build.gradle.kts").readText()
        val filtersBlock = Regex("""localeFilters\s*\+=\s*listOf\(([^)]+)\)""").find(buildGradle)?.groupValues?.get(1)
            ?: error("Missing localeFilters in app/build.gradle.kts")
        EXPECTED_DIRS.filter { it != "values" }.forEach { dir ->
            val tag = dir.removePrefix("values-")
            assertTrue("localeFilters missing \"$tag\"", filtersBlock.contains("\"$tag\""))
        }
    }

    @Test
    fun `regional vocabulary and critical domain terminology contracts hold`() {
        val es = catalogs.getValue("values-es")
        val es419 = catalogs.getValue("values-b+es+419")
        val forbiddenInEs419 = mapOf(
            Regex("""\b[Vv]ídeo(s)?\b""") to "vídeo (debe ser video)",
            Regex("""\bAjustes\b""") to "Ajustes (debe ser Configuración)",
            Regex("""\bajustes\b""") to "ajustes (debe ser configuración)",
            Regex("""\bpulsa(r|do|da|ndo)?\b""") to "pulsa/pulsar (debe ser toca/tocar)",
            Regex("""\bPulsa(r|do|da|ndo)?\b""") to "Pulsa/Pulsar (debe ser Toca/Tocar)",
            Regex("""\bañad(e|ir|ida|ido|idas|idos)\b""") to "añadir (debe ser agregar)",
            Regex("""\bAñad(e|ir|ida|ido|idas|idos)\b""") to "Añadir (debe ser Agregar)",
            Regex("""\bmóvil\b""") to "móvil (debe ser celular)",
        )
        val allEs419Texts = es419.strings.values.map { it.value } +
            es419.plurals.values.flatMap { it.values }.map { it.value }
        for ((pattern, desc) in forbiddenInEs419) {
            val offenders = allEs419Texts.filter { pattern.containsMatchIn(it) }
            assertEquals("[es-419] valores con $desc", emptyList<String>(), offenders)
        }
        assertEquals("Configuración", es419.strings.getValue("nav_settings").value)
        assertEquals("Ajustes", es.strings.getValue("nav_settings").value)
        assertNotEquals(es.strings.getValue("nav_settings").value, es419.strings.getValue("nav_settings").value)

        // Italian bilateral mean regression (previously a standalone androidTest)
        assertEquals("Media", catalogs.getValue("values-it").strings.getValue("bilateral_mean").value)

        // Japanese, Korean & Polish biomechanics terminology checks
        val ja = catalogs.getValue("values-ja")
        val ko = catalogs.getValue("values-ko")
        val pl = catalogs.getValue("values-pl")
        assertTrue(ja.strings.getValue("encoder_metric_eccentric_time").value.contains("遠心"))
        assertTrue(ja.strings.values.none { it.value.contains("偏心") })
        assertTrue(ko.strings.getValue("encoder_metric_mcv").value.contains("구심성"))
        assertTrue(ko.strings.values.none { it.value.contains("추진 속도") })
        listOf("guidance_cmj_1", "guidance_sj_1").forEach { key ->
            assertTrue(ko.strings.getValue(key).value.contains("손을 허리에"))
        }
        assertTrue(pl.strings.getValue("formula_loss_spoken").value.contains("sto razy różnica"))

        // Non-seekable angle user message never leaks low-level POSIX/API jargon
        val nonSeekable = catalogs.getValue("values").strings.getValue("angle_multi_frame_unavailable_non_seekable").value
        for (jargon in listOf("descriptor", "API", "pipe", "socket", "fcntl", "O_NONBLOCK", "seekable", "errno")) {
            assertFalse("Leaked jargon '$jargon': $nonSeekable", nonSeekable.contains(jargon, ignoreCase = true))
        }
        assertTrue(nonSeekable.contains("local copy", ignoreCase = true))
    }

    private fun assertEntryMatchesReference(
        dir: String,
        key: String,
        ref: StringEntry,
        actual: StringEntry,
        locale: Locale,
    ) {
        assertEquals("[$dir/$key] inline markup", ref.markup, actual.markup)
        assertEquals("[$dir/$key] whitespace escapes", whitespaceEscapes(ref.value), whitespaceEscapes(actual.value))
        if (ref.unformatted) {
            assertTrue("[$dir/$key] must keep formatted=\"false\"", actual.unformatted)
            assertEquals(
                "[$dir/$key] literal % count",
                ref.value.count { it == '%' },
                actual.value.count { it == '%' },
            )
            return
        }
        val refArgs = formatSpecs(ref.value)
        if (refArgs.isNotEmpty()) {
            assertFalse("[$dir/$key] must not disable formatting when placeholders exist", actual.unformatted)
        }
        val actualArgs = formatSpecs(actual.value)
        assertEquals("[$dir/$key] format placeholders", refArgs, actualArgs)
        if (actualArgs.isNotEmpty()) {
            val maxIndex = actualArgs.maxOf { it.index }
            val sampleArgs = Array<Any>(maxIndex) { "sample" }
            actualArgs.forEach { spec ->
                sampleArgs[spec.index - 1] = when (spec.conversion) {
                    'd', 'o', 'x', 'X' -> 2L
                    'f', 'e', 'E', 'g', 'G', 'a', 'A' -> 2.5
                    else -> "sample"
                }
            }
            val unescaped = actual.value.replace("\\'", "'").replace("\\\"", "\"")
            try {
                String.format(locale, unescaped, *sampleArgs)
            } catch (e: Exception) {
                throw AssertionError("[$dir/$key] failed String.format: ${e.message}", e)
            }
        }
    }

    private companion object {
        const val MIN_EXPECTED_STRINGS = 2000
        const val MIN_EXPECTED_PLURALS = 12

        val EXPECTED_DIRS = listOf(
            "values",
            "values-en",
            "values-es",
            "values-b+es+419",
            "values-fr",
            "values-de",
            "values-it",
            "values-pt-rBR",
            "values-pt-rPT",
            "values-tr",
            "values-pl",
            "values-ja",
            "values-ko",
            "values-hi",
            "values-b+zh+Hans",
        )

        val ZERO_AND_ONE_DIRS = setOf("values-hi", "values-pt-rBR", "values-pt-rPT")

        val SERIES_ONE_USES_OTHER = setOf(
            "camera_series_before_recording",
            "camera_bilateral_series_before_recording",
            "camera_series_recording",
            "camera_bilateral_series_recording",
        )

        val NATIVE_AUTONYMS = mapOf(
            "settings_language_spanish_latin_america" to "Español (Latinoamérica)",
            "settings_language_polish" to "Polski",
            "settings_language_japanese" to "日本語",
            "settings_language_korean" to "한국어",
            "settings_language_hindi" to "हिंदी",
            "settings_language_chinese_simplified" to "简体中文",
        )

        val FORMAT_REGEX = Regex("""%(?:(\d+)\$)?([-#+0,(<]*\d*(?:\.\d+)?)([bBhHsScCdoxXeEfgGaA%])""")
        val WHITESPACE_ESCAPE_REGEX = Regex("""\\[ntr]""")

        val catalogs: Map<String, ParsedCatalog> by lazy {
            val resDir = resolveDir("src/main/res")
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            }
            val builder = factory.newDocumentBuilder()
            val dirs = resDir.listFiles()
                .orEmpty()
                .filter { it.isDirectory && it.name.startsWith("values") && File(it, "strings.xml").isFile }
                .sortedBy { it.name }
            dirs.associate { dir ->
                val xmlFile = File(dir, "strings.xml")
                dir.name to parseCatalog(builder, dir.name, xmlFile)
            }
        }

        fun resolveFile(relativePath: String): File =
            listOf(File(relativePath), File("app/$relativePath")).firstOrNull { it.isFile }
                ?: error("Cannot locate $relativePath from ${File(".").absolutePath}")

        fun resolveDir(relativePath: String): File =
            listOf(File(relativePath), File("app/$relativePath")).firstOrNull { it.isDirectory }
                ?: error("Cannot locate directory $relativePath from ${File(".").absolutePath}")

        fun localeForDir(dir: String): Locale = when (dir) {
            "values", "values-en" -> Locale.ENGLISH
            "values-b+es+419" -> Locale.forLanguageTag("es-419")
            "values-b+zh+Hans" -> Locale.forLanguageTag("zh-Hans")
            "values-pt-rBR" -> Locale.forLanguageTag("pt-BR")
            "values-pt-rPT" -> Locale.forLanguageTag("pt-PT")
            else -> Locale.forLanguageTag(dir.removePrefix("values-"))
        }

        fun parseCatalog(
            builder: javax.xml.parsers.DocumentBuilder,
            dirName: String,
            file: File,
        ): ParsedCatalog {
            val doc = builder.parse(file)
            val root = doc.documentElement
            val strings = LinkedHashMap<String, StringEntry>(2400)
            val plurals = LinkedHashMap<String, Map<String, StringEntry>>(16)
            val children = root.childNodes
            for (i in 0 until children.length) {
                val el = children.item(i) as? Element ?: continue
                when (el.tagName) {
                    "string" -> {
                        val name = el.getAttribute("name")
                        val entry = StringEntry(
                            value = el.textContent,
                            unformatted = el.getAttribute("formatted") == "false",
                            markup = inlineMarkup(el),
                        )
                        assertTrue("[$dirName] duplicate <string name=\"$name\">", strings.put(name, entry) == null)
                    }
                    "plurals" -> {
                        val name = el.getAttribute("name")
                        val items = LinkedHashMap<String, StringEntry>(4)
                        val pChildren = el.childNodes
                        for (j in 0 until pChildren.length) {
                            val item = pChildren.item(j) as? Element ?: continue
                            if (item.tagName != "item") continue
                            val qty = item.getAttribute("quantity")
                            val entry = StringEntry(
                                value = item.textContent,
                                unformatted = item.getAttribute("formatted") == "false" || el.getAttribute("formatted") == "false",
                                markup = inlineMarkup(item),
                            )
                            assertTrue("[$dirName] duplicate plural item '$name/$qty'", items.put(qty, entry) == null)
                        }
                        assertTrue("[$dirName] duplicate <plurals name=\"$name\">", plurals.put(name, items) == null)
                    }
                }
            }
            return ParsedCatalog(dirName, file, strings, plurals)
        }

        fun inlineMarkup(node: Node): String = buildString {
            val children = node.childNodes
            for (i in 0 until children.length) {
                val child = children.item(i) as? Element ?: continue
                append('<').append(child.tagName).append('>')
                append(inlineMarkup(child))
                append("</").append(child.tagName).append('>')
            }
        }

        fun whitespaceEscapes(value: String): List<String> =
            WHITESPACE_ESCAPE_REGEX.findAll(value).map { it.value }.sorted().toList()

        fun formatSpecs(value: String): List<FormatSpec> {
            val specs = ArrayList<FormatSpec>(4)
            var nextImplicit = 1
            for (m in FORMAT_REGEX.findAll(value)) {
                val conv = m.groupValues[3].single()
                if (conv == '%' || conv == 'n') continue
                val explicit = m.groupValues[1]
                val idx = explicit.toIntOrNull() ?: nextImplicit++
                specs += FormatSpec(idx, m.groupValues[2], conv)
            }
            return specs.sortedWith(compareBy<FormatSpec> { it.index }.thenBy { it.conversion }.thenBy { it.modifiers })
        }
    }
}
