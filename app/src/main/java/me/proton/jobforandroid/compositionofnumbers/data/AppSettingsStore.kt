package me.proton.jobforandroid.compositionofnumbers.data

import android.content.Context
import android.content.SharedPreferences

/** Application preferences. The selected locale remains owned by AppCompat/Android. */
class AppSettingsStore(private val preferences: SharedPreferences) {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences(
        "app_settings", Context.MODE_PRIVATE)
    )

    fun isTimerEnabled(): Boolean = preferences.getBoolean(TIMER_ENABLED_ARGUMENT, true)

    fun setTimerEnabled(enabled: Boolean): Boolean =
        preferences.edit().putBoolean(TIMER_ENABLED_ARGUMENT, enabled).commit()

    fun isSoundEnabled(): Boolean = preferences.getBoolean(SOUND_ENABLED, true)

    fun setSoundEnabled(enabled: Boolean): Boolean =
        preferences.edit().putBoolean(SOUND_ENABLED, enabled).commit()

    fun hasExplicitLanguageChoice(): Boolean =
        preferences.getBoolean(EXPLICIT_LANGUAGE_CHOICE, false)

    /** Persist before locale changes can recreate the Activity. Keep the dialog on failure. */
    fun confirmLanguageChoice(): Boolean =
        preferences.edit().putBoolean(EXPLICIT_LANGUAGE_CHOICE, true).commit()

    companion object {
        const val TIMER_ENABLED_ARGUMENT = "timerEnabled"
        private const val SOUND_ENABLED = "sound_enabled"
        private const val EXPLICIT_LANGUAGE_CHOICE = "explicit_language_choice"
    }
}
