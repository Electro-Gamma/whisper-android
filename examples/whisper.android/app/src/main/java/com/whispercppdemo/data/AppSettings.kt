package com.whispercppdemo.data

import android.content.Context

/** Settings shared by the app screens, background jobs and the floating mic (same file as before: "whisper_demo"). */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("whisper_demo", Context.MODE_PRIVATE)

    var lastModel: String?
        get() = prefs.getString("last_model", null)
        set(value) = prefs.edit().putString("last_model", value).apply()

    var language: String
        get() = prefs.getString("language", "auto") ?: "auto"
        set(value) = prefs.edit().putString("language", value).apply()

    var translate: Boolean
        get() = prefs.getBoolean("translate", false)
        set(value) = prefs.edit().putBoolean("translate", value).apply()

    var speedBoost: Boolean
        get() = prefs.getBoolean("speed_boost", true)
        set(value) = prefs.edit().putBoolean("speed_boost", value).apply()

    /** Save every live-transcription session to the history. */
    var autoSaveLive: Boolean
        get() = prefs.getBoolean("auto_save_live", true)
        set(value) = prefs.edit().putBoolean("auto_save_live", value).apply()

    /** Keep a copy of imported / shared audio so it can be played back from the history. */
    var keepAudio: Boolean
        get() = prefs.getBoolean("keep_audio", true)
        set(value) = prefs.edit().putBoolean("keep_audio", value).apply()

    // ---- floating mic (works on top of any app, any keyboard) ----

    /** The floating mic should be on screen (re-started whenever the app is opened). */
    var overlayEnabled: Boolean
        get() = prefs.getBoolean("overlay_enabled", false)
        set(value) = prefs.edit().putBoolean("overlay_enabled", value).apply()

    /** Language codes shown as rows in the long-press menu (comma separated, at most 4). */
    var overlayLanguages: List<String>
        get() = (prefs.getString("overlay_languages", "auto,en,fr,ar") ?: "auto").split(",").filter { it.isNotBlank() }
        set(value) = prefs.edit().putString("overlay_languages", value.joinToString(",")).apply()

    /** Adds a "Translate to English" row (Whisper translation, offline). */
    var overlayTranslateRow: Boolean
        get() = prefs.getBoolean("overlay_translate_row", true)
        set(value) = prefs.edit().putBoolean("overlay_translate_row", value).apply()

    /** Clean the text (capitals, punctuation, filler words) before it is inserted. */
    var overlayPolish: Boolean
        get() = prefs.getBoolean("overlay_polish", true)
        set(value) = prefs.edit().putBoolean("overlay_polish", value).apply()

    /** Id of the menu row a simple tap on the bubble uses (the last one you picked). */
    var overlayLastProfile: String
        get() = prefs.getString("overlay_last_profile", "lang:auto") ?: "lang:auto"
        set(value) = prefs.edit().putString("overlay_last_profile", value).apply()

    /** Which screen edge the bubble sits on, and how far down (0..1). */
    var overlayOnRight: Boolean
        get() = prefs.getBoolean("overlay_right", true)
        set(value) = prefs.edit().putBoolean("overlay_right", value).apply()

    var overlayYFraction: Float
        get() = prefs.getFloat("overlay_y", 0.62f)
        set(value) = prefs.edit().putFloat("overlay_y", value).apply()
}
