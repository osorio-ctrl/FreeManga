package com.osorio.freemanga

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

internal object ReadingLanguages {
    val labels = linkedMapOf(
        "en" to "English", "es" to "Español", "pt" to "Português", "ja" to "日本語",
        "ko" to "한국어", "zh" to "中文", "fr" to "Français",
    )
    private val aliases = mapOf("eng" to "en", "spa" to "es", "es-la" to "es-419",
        "por" to "pt", "jpn" to "ja", "kor" to "ko", "chi" to "zh", "zho" to "zh",
        "fre" to "fr", "fra" to "fr", "zh-hant" to "zh-hk", "zh-tw" to "zh-hk")
    private val webtoonLocales = mapOf("en" to "en", "es" to "es", "fr" to "fr", "zh" to "zh-hant", "de" to "de", "id" to "id", "th" to "th")
    private val webtoonPaths = setOf("en", "es", "fr", "zh-hant", "de", "id", "th")

    fun code(value: String?): String? {
        val raw = value?.trim()?.lowercase(Locale.ROOT)?.replace('_', '-')?.takeIf(String::isNotBlank) ?: return null
        return aliases[raw] ?: raw
    }

    fun base(value: String?) = code(value)?.substringBefore('-')
    fun same(a: String?, b: String?) = base(a) != null && base(a) == base(b)
    fun label(value: String?) = labels[base(value)] ?: when (base(value)) {
        "id" -> "Bahasa Indonesia"
        "de" -> "Deutsch"
        "it" -> "Italiano"
        "ru" -> "Русский"
        "th" -> "ไทย"
        "vi" -> "Tiếng Việt"
        else -> value.orEmpty()
    }
    fun flag(value: String) = when (base(value)) {
        "en" -> "🇺🇸"; "es" -> "🇪🇸"; "pt" -> "🇧🇷"; "ja" -> "🇯🇵"; "ko" -> "🇰🇷"
        "zh" -> "🇨🇳"; "fr" -> "🇫🇷"; "id" -> "🇮🇩"; "de" -> "🇩🇪"; "it" -> "🇮🇹"
        "ru" -> "🇷🇺"; "th" -> "🇹🇭"; "vi" -> "🇻🇳"; else -> value.uppercase(Locale.ROOT)
    }
    fun editionKey(work: Work) = CatalogPolicy.canonical(work.url) + "|" + code(work.language).orEmpty()
    fun webtoonLocale(language: String) = webtoonLocales[base(language)]
    fun searchWebtoonLanguages(query: String, preferred: String): List<String> {
        val likely = when {
            query.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN } -> "zh"
            query.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.THAI } -> "th"
            else -> null
        }
        return (listOfNotNull(likely, base(preferred), "en", "es", "fr", "zh") + webtoonLocales.keys)
            .filter { it in webtoonLocales }.distinct()
    }
    fun webtoonLanguage(url: String) =
        url.toHttpUrlOrNull()?.pathSegments?.firstOrNull()?.takeIf { it in webtoonPaths }?.let(::code)

    fun mangaDexLocales(language: String): List<String> = when (base(language)) {
        "es" -> listOf("es", "es-la")
        "pt" -> listOf("pt-br", "pt")
        "zh" -> listOf("zh", "zh-hk")
        null -> emptyList()
        else -> listOfNotNull(base(language))
    }

    fun sourceSupports(source: Source, language: String) = when (source.name) {
        "MangaDex" -> true
        "WEBTOON" -> webtoonLocale(language) != null
        "ZonaTMO", "Uchuujin Mangas", "AnimeBbg" -> base(language) == "es"
        "MGeko" -> base(language) == "en"
        "Fliptru" -> base(language) == "pt"
        "NAVER WEBTOON" -> base(language) == "ko"
        "Shōnen Jump+" -> base(language) == "ja"
        else -> false
    }

    fun sources(language: String) = Sources.preferred.filter { sourceSupports(it, language) }

    fun editionSearches(source: Source, preferred: String): List<String> = when (source.name) {
        "MangaDex" -> listOf(base(preferred) ?: "en")
        "WEBTOON" -> (listOfNotNull(base(preferred), "es", "en", "fr", "zh") + webtoonLocales.keys)
            .distinct().filter { sourceSupports(source, it) }
        else -> labels.keys.filter { sourceSupports(source, it) }
    }

    fun forDiscovery(work: Work, language: String): Work? {
        val edition = when (work.source) {
            "MangaDex" -> work.translations.firstOrNull { it == language }
                ?: work.translations.firstOrNull { same(it, language) }
                ?: work.language?.takeIf { work.translations.isEmpty() && same(it, language) }
            "WEBTOON" -> webtoonLanguage(work.url) ?: code(work.language)
            "ZonaTMO", "Uchuujin Mangas", "AnimeBbg" -> code(work.language) ?: "es"
            "MGeko" -> code(work.language) ?: "en"
            else -> code(work.language)
        } ?: return null
        return work.copy(language = edition).takeIf { same(edition, language) }
    }
}
