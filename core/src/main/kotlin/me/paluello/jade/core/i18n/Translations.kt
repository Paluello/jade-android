package me.paluello.jade.core.i18n

import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.util.Locale

/** The language Jade is shown in: Italian for whoever has the phone in Italian, English for everyone else. */
object AppLanguage {
    /** Set by tests only: "it" or "en" instead of the phone's language. */
    @Volatile var override: String? = null

    /** "it" or "en", also what Jade-Server is asked to write its mixes in. */
    val code: String get() = override ?: if (Locale.getDefault().language == "it") "it" else "en"

    /** For numbers written inside the texts ("1.284" or "1,284"). */
    val locale: Locale get() = if (code == "it") Locale.ITALY else Locale.ENGLISH
}

/** The English texts, by their Italian one (or by key, see [trKey]): `resources/i18n/en.json`. */
internal object EnglishCatalog {
    val texts: Map<String, String> by lazy {
        val json = checkNotNull(EnglishCatalog::class.java.getResourceAsStream("/i18n/en.json")) { "i18n/en.json is missing" }
            .use { it.readBytes().decodeToString() }
        Json.decodeFromString(MapSerializer(String.serializer(), String.serializer()), json)
    }
}

/**
 * A text of the app, written in Italian in the code, in the language of the phone. Each `%s` takes the next of [values];
 * a translation that needs them in another order says `%1$s`, `%2$s`.
 * Every text needs its English in `resources/i18n/en.json`: TranslationTests fails when one is missing.
 */
fun tr(italian: String, vararg values: Any?): String = trKey(italian, italian, *values)

/** Like [tr], for an Italian text that has more than one English translation: [key] tells them apart in `en.json`. */
fun trKey(key: String, italian: String, vararg values: Any?): String =
    fill(if (AppLanguage.code == "it") italian else EnglishCatalog.texts[key] ?: italian, values)

internal val placeholder = Regex("""%(?:(\d+)\$)?s""")

private fun fill(template: String, values: Array<out Any?>): String {
    if (values.isEmpty()) return template
    var next = 0
    return placeholder.replace(template) { match ->
        val index = match.groupValues[1].toIntOrNull()?.minus(1) ?: next++
        values.getOrNull(index).toString()
    }
}
