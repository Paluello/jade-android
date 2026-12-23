package me.paluello.jade.core

import me.paluello.jade.core.i18n.AppLanguage
import me.paluello.jade.core.i18n.EnglishCatalog
import me.paluello.jade.core.i18n.placeholder
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.i18n.trKey
import me.paluello.jade.core.logic.Format
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

/** Every text of the app needs its English in `resources/i18n/en.json`: these read the source files and say which one is missing. */
class TranslationTests {
    private val phone = Locale.getDefault()

    @After fun reset() {
        AppLanguage.override = null
        Locale.setDefault(phone)
    }

    private class Use(val key: String, val italian: String, val where: String)

    private val sources: List<File> = listOf("../app/src/main/java", "src/main/kotlin")
        .flatMap { File(it).walkTopDown().filter { f -> f.extension == "kt" }.toList() }
        .filter { it.name != "Translations.kt" }

    private fun unescape(s: String) = Regex("""\\(.)""").replace(s) { if (it.groupValues[1] == "n") "\n" else it.groupValues[1] }

    private val uses: List<Use> = sources.flatMap { file ->
        val text = file.readText()
        val literal = """"((?:[^"\\]|\\.)*)""""
        fun where(at: Int) = "${file.name}:${text.take(at).count { it == '\n' } + 1}"
        Regex("""\btr\(\s*$literal""").findAll(text).map { m -> unescape(m.groupValues[1]).let { Use(it, it, where(m.range.first)) } }.toList() +
            Regex("""\btrKey\(\s*$literal,\s*$literal""").findAll(text)
                .map { Use(unescape(it.groupValues[1]), unescape(it.groupValues[2]), where(it.range.first)) }
    }

    private fun placeholders(s: String) = placeholder.findAll(s).count()

    @Test fun theSourcesAreRead() = assertTrue("only ${uses.size} texts found", uses.size > 800)

    @Test fun everyTextHasItsEnglish() {
        val missing = uses.filter { it.key !in EnglishCatalog.texts }.map { "${it.where} \"${it.key}\"" }
        assertTrue("Add to core/src/main/resources/i18n/en.json:\n${missing.joinToString("\n")}", missing.isEmpty())
    }

    @Test fun theEnglishKeepsTheSameValues() {
        val wrong = uses.filter { use -> EnglishCatalog.texts[use.key]?.let { placeholders(it) != placeholders(use.italian) } == true }
        assertTrue("Different number of %s:\n${wrong.joinToString("\n") { "${it.where} \"${it.key}\"" }}", wrong.isEmpty())
    }

    @Test fun noEnglishWithoutItsText() {
        val unused = EnglishCatalog.texts.keys - uses.map { it.key }.toSet()
        assertTrue("In en.json but no longer in the code:\n${unused.joinToString("\n")}", unused.isEmpty())
    }

    /** `tr("$n brani")` would never be found in the catalog: values go after the text, as in `tr("%s brani", n)`. */
    @Test fun valuesAreNotWrittenInsideTheText() {
        val wrong = uses.filter { Regex("""\$[A-Za-z{]""").containsMatchIn(it.key) }
        assertTrue(wrong.joinToString("\n") { "${it.where} \"${it.key}\"" }, wrong.isEmpty())
    }

    /** Texts written straight in a `Text("…")` or as an icon's description, without [tr], would stay in Italian for everyone. */
    @Test fun noTextWithoutTr() {
        val direct = Regex("""\b(?:Text|SectionHeader|MenuItem|Page|SettingsPage|LabeledRow)\(\s*"((?:[^"\\]|\\.)*)"|contentDescription = "((?:[^"\\]|\\.)*)"""")
        val sameInBoth = setOf("Jade", "Jellyfin", "Jade-Server", "OK")
        val found = sources.flatMap { file ->
            val text = file.readText()
            direct.findAll(text).mapNotNull { m ->
                val shown = m.groupValues[1] + m.groupValues[2]
                val words = shown.replace(Regex("""\$\{[^}]*\}|\$\w+"""), "")
                if (shown in sameInBoth || !Regex("""\p{L}{2}""").containsMatchIn(words)) null
                else "${file.name}:${text.take(m.range.first).count { it == '\n' } + 1} \"$shown\""
            }
        }
        assertTrue("Without tr(…):\n${found.joinToString("\n")}", found.isEmpty())
    }

    @Test fun italianPhonesGetItalianEveryoneElseEnglish() {
        AppLanguage.override = null
        for ((phone, language) in listOf("it-IT" to "it", "it-CH" to "it", "en-US" to "en", "de-DE" to "en", "ja-JP" to "en")) {
            Locale.setDefault(Locale.forLanguageTag(phone))
            assertEquals(phone, language, AppLanguage.code)
        }
    }

    @Test fun textsFollowTheLanguage() {
        AppLanguage.override = "en"
        assertEquals("Shuffle", tr("Casuale"))
        assertEquals("1 song", Format.songs(1))
        assertEquals("2 songs", Format.songs(2))
        assertEquals("1.5 GB", Format.bytes(1_500_000_000))
        assertEquals("Queued", trKey("request.queued", "In coda"))
        AppLanguage.override = "it"
        assertEquals("Casuale", tr("Casuale"))
        assertEquals("1,5 GB", Format.bytes(1_500_000_000))
        assertEquals("In coda", trKey("request.queued", "In coda"))
    }

    @Test fun valuesAreWrittenAsTheyAre() {
        AppLanguage.override = "en"
        assertEquals("Can't reach Jade-Server: 100% \$1 %s", tr("Non raggiungo Jade-Server: %s", "100% \$1 %s"))
    }
}
