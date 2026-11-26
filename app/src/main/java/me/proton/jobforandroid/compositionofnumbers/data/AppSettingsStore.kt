package me.proton.jobforandroid.compositionofnumbers.data

import android.content.Context

/** UI preferences only. The selected locale remains owned by AppCompat/Android. */
class AppSettingsStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        "app_settings", Context.MODE_PRIVATE
    )

    fun hasExplicitLanguageChoice(): Boolean =
        preferences.getBoolean(EXPLICIT_LANGUAGE_CHOICE, false)

    /** Persist before locale changes can recreate the Activity. Keep the dialog on failure. */
    fun confirmLanguageChoice(): Boolean =
        preferences.edit().putBoolean(EXPLICIT_LANGUAGE_CHOICE, true).commit()

    private companion object {
        const val EXPLICIT_LANGUAGE_CHOICE = "explicit_language_choice"
    }
}
