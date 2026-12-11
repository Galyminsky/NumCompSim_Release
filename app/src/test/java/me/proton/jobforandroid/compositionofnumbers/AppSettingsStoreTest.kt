package me.proton.jobforandroid.compositionofnumbers

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import me.proton.jobforandroid.compositionofnumbers.data.AppSettingsStore
import org.junit.Assert.*
import org.junit.Test

class AppSettingsStoreTest {
    private class Disk {
        val values = HashMap<String, Boolean>()
        var commitSucceeds = true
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
                            "commit" -> {
                                // SharedPreferences publishes memory before reporting the disk-write result.
                                values.putAll(pending)
                                commitSucceeds
                            }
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

    @Test fun soundDefaultsToEnabledWithoutWritingAPreference() {
        val disk = Disk()
        assertTrue(AppSettingsStore(disk.preferences).isSoundEnabled())
        assertTrue(disk.values.isEmpty())
    }

    @Test fun soundIsSavedInItsOwnKeyAndRestoredAcrossStoreOwners() {
        val disk = Disk()
        val first = AppSettingsStore(disk.preferences)
        assertTrue(first.setSoundEnabled(false))
        assertEquals(mapOf("sound_enabled" to false), disk.values)
        val restored = AppSettingsStore(disk.preferences)
        assertFalse(restored.isSoundEnabled())
        assertTrue(restored.setSoundEnabled(true))
        assertTrue(AppSettingsStore(disk.preferences).isSoundEnabled())
        assertEquals(mapOf("sound_enabled" to true), disk.values)
    }

    @Test fun soundTimerAndLanguageConfirmationRemainIndependent() {
        val disk = Disk()
        val settings = AppSettingsStore(disk.preferences)
        assertTrue(settings.setSoundEnabled(false))
        assertTrue(settings.isTimerEnabled())
        assertFalse(settings.hasExplicitLanguageChoice())
        assertTrue(settings.setTimerEnabled(false))
        assertTrue(settings.confirmLanguageChoice())
        val restored = AppSettingsStore(disk.preferences)
        assertFalse(restored.isSoundEnabled())
        assertFalse(restored.isTimerEnabled())
        assertTrue(restored.hasExplicitLanguageChoice())
        assertTrue(restored.setSoundEnabled(true))
        assertFalse(restored.isTimerEnabled())
        assertTrue(restored.hasExplicitLanguageChoice())
        assertTrue(restored.setSoundEnabled(false))
        assertTrue(restored.setTimerEnabled(true))
        assertTrue(restored.confirmLanguageChoice())
        val nextOwner = AppSettingsStore(disk.preferences)
        assertFalse(nextOwner.isSoundEnabled())
        assertTrue(nextOwner.isTimerEnabled())
        assertTrue(nextOwner.hasExplicitLanguageChoice())
        assertEquals(setOf("sound_enabled", "timerEnabled", "explicit_language_choice"), disk.values.keys)
    }

    @Test fun failedSoundCommitReturnsFalseWithoutRollingBackPreferencesMemory() {
        val disk = Disk()
        val settings = AppSettingsStore(disk.preferences)
        assertTrue(settings.setTimerEnabled(false))
        assertTrue(settings.confirmLanguageChoice())
        assertTrue(settings.isSoundEnabled())
        disk.commitSucceeds = false
        assertFalse(settings.setSoundEnabled(false))
        assertEquals(false, disk.values["sound_enabled"])
        assertFalse(settings.isSoundEnabled())
        val nextOwner = AppSettingsStore(disk.preferences)
        assertFalse(nextOwner.isSoundEnabled())
        assertFalse(nextOwner.isTimerEnabled())
        assertTrue(nextOwner.hasExplicitLanguageChoice())
    }

    @Test fun failedTimerCommitReportsFailureAndCanBeRetriedWithoutChangingOtherKeys() {
        val disk = Disk()
        val settings = AppSettingsStore(disk.preferences)
        assertTrue(settings.setSoundEnabled(false))
        assertTrue(settings.confirmLanguageChoice())
        disk.commitSucceeds = false
        assertFalse(settings.setTimerEnabled(false))
        assertFalse(settings.isTimerEnabled())
        assertFalse(settings.isSoundEnabled())
        assertTrue(settings.hasExplicitLanguageChoice())
        disk.commitSucceeds = true
        assertTrue(settings.setTimerEnabled(false))
        assertEquals(mapOf("sound_enabled" to false, "explicit_language_choice" to true,
            "timerEnabled" to false), disk.values)
    }

    @Test fun failedLanguageConfirmationReportsFailureWithoutResettingSoundOrTimer() {
        val disk = Disk()
        val settings = AppSettingsStore(disk.preferences)
        assertTrue(settings.setSoundEnabled(false))
        assertTrue(settings.setTimerEnabled(false))
        disk.commitSucceeds = false
        assertFalse(settings.confirmLanguageChoice())
        // A failed commit has still published its value in SharedPreferences memory.
        assertTrue(settings.hasExplicitLanguageChoice())
        assertFalse(settings.isSoundEnabled())
        assertFalse(settings.isTimerEnabled())
        disk.commitSucceeds = true
        assertTrue(settings.confirmLanguageChoice())
        assertEquals(mapOf("sound_enabled" to false, "timerEnabled" to false,
            "explicit_language_choice" to true), disk.values)
    }
}
