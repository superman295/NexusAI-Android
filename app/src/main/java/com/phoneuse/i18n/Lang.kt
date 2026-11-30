package com.phoneuse.i18n

import android.os.LocaleList
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/**
 * The app's language: English by default, Korean when the device language is Korean.
 *
 * User-facing text is written in place as [tr]("English", "한국어"), so both languages stay next to each other
 * and plain JVM code (routines, nudges, cards) can be localized without a Context. Unit tests run in Korean
 * (`user.language=ko` in app/build.gradle.kts), so existing assertions keep their Korean text.
 */
object Lang {
    // Compose state: changing the in-app language preference recomposes visible text immediately.
    var korean: Boolean by mutableStateOf(isKorean(Locale.getDefault()))

    var portuguese: Boolean by mutableStateOf(isPortuguese(Locale.getDefault()))

    private var systemKorean: Boolean = korean
    private var systemPortuguese: Boolean = portuguese
    private var preference: String = "auto"

    /** Follows [locales]' first language; called at startup and when the configuration changes. */
    fun update(locales: LocaleList) {
        val locale = locales.takeIf { !it.isEmpty }?.get(0) ?: Locale.getDefault()
        systemKorean = isKorean(locale)
        systemPortuguese = isPortuguese(locale)
        applyPreference()
    }

    /** User-selected app language: auto, pt or en. Korean remains available through the system/per-app locale. */
    fun setPreference(value: String) {
        preference = value
        applyPreference()
    }

    private fun applyPreference() {
        when (preference) {
            "pt" -> { portuguese = true; korean = false }
            "en" -> { portuguese = false; korean = false }
            else -> { portuguese = systemPortuguese; korean = systemKorean }
        }
    }

    fun isKorean(locale: Locale): Boolean = locale.language == "ko"
    fun isPortuguese(locale: Locale): Boolean = locale.language == "pt"

    /** Locale for dates, weekday and number formatting. */
    val locale: Locale get() = if (korean) Locale.KOREA else if (portuguese) Locale("pt", "BR") else Locale.ENGLISH

    /** The language's English name, for instructions to the model. */
    val name: String get() = if (korean) "Korean" else if (portuguese) "Portuguese" else "English"

    /** The language tag the model is told to answer in when the user's own words do not settle it. */
    val tag: String get() = if (korean) "ko" else if (portuguese) "pt" else "en"
}

/** [en], [ko] in Korean, or [pt] in Portuguese; legacy call sites use the offline exact-string fallback. */
fun tr(en: String, ko: String, pt: String = en): String =
    if (Lang.korean) ko else if (Lang.portuguese) (if (pt != en) pt else PtTranslations.translate(en)) else en
