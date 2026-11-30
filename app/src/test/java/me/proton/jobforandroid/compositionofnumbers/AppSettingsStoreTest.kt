package me.proton.jobforandroid.compositionofnumbers

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import me.proton.jobforandroid.compositionofnumbers.data.AppSettingsStore
import org.junit.Assert.*
import org.junit.Test

class AppSettingsStoreTest {
    private class Disk {
        val values = HashMap<String, Boolean>()
        val preferences: SharedPreferences = Proxy.newProxyInstance(SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "getBoolean" -> values[args!![0] as String] ?: args[1]
                "edit" -> {
                    val pending = HashMap<String, Boolean>()
                    Proxy.newProxyInstance(SharedPreferences.Editor::class.java.classLoader,
                        arrayOf(SharedPreferences.Editor::class.java)) { self, edit, parameters ->
                        when (edit.name) {
                            "putBoolean" -> { pending[parameters!![0] as String] = parameters[1] as Boolean; self }
                            "commit" -> { values.putAll(pending); true }
                            else -> error(edit.name)
                        }
                    }
                }
                else -> error(method.name)
            }
        } as SharedPreferences
    }

    @Test fun timerDefaultsToEnabledWithoutWritingAPreference() {
        val disk = Disk()
        assertTrue(AppSettingsStore(disk.preferences).isTimerEnabled())
        assertTrue(disk.values.isEmpty())
    }

    @Test fun timerIsPersistedAcrossOwnersAndLanguageConfirmationNeverResetsIt() {
        val disk = Disk()
        val first = AppSettingsStore(disk.preferences)
        assertTrue(first.setTimerEnabled(false))
        val nextLaunch = AppSettingsStore(disk.preferences)
        assertFalse(nextLaunch.isTimerEnabled())
        assertTrue(nextLaunch.confirmLanguageChoice())
        assertTrue(AppSettingsStore(disk.preferences).hasExplicitLanguageChoice())
        assertFalse(AppSettingsStore(disk.preferences).isTimerEnabled())
        assertTrue(nextLaunch.setTimerEnabled(true))
        assertTrue(AppSettingsStore(disk.preferences).isTimerEnabled())
        assertTrue(AppSettingsStore(disk.preferences).hasExplicitLanguageChoice())
        assertEquals(setOf("timerEnabled", "explicit_language_choice"), disk.values.keys)
    }
}
