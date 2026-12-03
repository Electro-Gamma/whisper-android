package com.whispercppdemo.overlay

import com.whispercppdemo.data.AppSettings
import com.whispercppdemo.ui.main.LIVE_LANGUAGES

/**
 * One row of the floating mic's long-press menu: which language Whisper listens for, whether it translates to
 * English (Whisper's offline translate task), and whether the text is cleaned before it is inserted.
 */
data class DictationProfile(
    val id: String,
    /** Short tag shown on the bubble, e.g. "FR". */
    val badge: String,
    val name: String,
    val detail: String,
    val language: String,
    val translate: Boolean,
    val polish: Boolean
) {
    companion object {
        const val MAX_LANGUAGES = 4

        /** Rows for the menu, top to bottom, built from the user's settings. */
        fun fromSettings(settings: AppSettings): List<DictationProfile> {
            val polish = settings.overlayPolish
            val list = ArrayList<DictationProfile>()
            for (code in settings.overlayLanguages.take(MAX_LANGUAGES)) {
                val name = LIVE_LANGUAGES.firstOrNull { it.first == code }?.second ?: continue
                list.add(
                    DictationProfile(
                        id = "lang:$code",
                        badge = if (code == "auto") "AUTO" else code.uppercase(),
                        name = name,
                        detail = if (polish) "Polish" else "Raw",
                        language = code,
                        translate = false,
                        polish = polish
                    )
                )
            }
            if (settings.overlayTranslateRow) {
                list.add(DictationProfile("translate", "→EN", "Translate to English", "Offline · Polish", "auto", true, polish))
            }
            list.add(DictationProfile("note", "NOTE", "Quick note", "Raw", "auto", false, false))
            return list
        }
    }
}
