package me.proton.jobforandroid.compositionofnumbers.presentation

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.SoundPool
import me.proton.jobforandroid.compositionofnumbers.data.AppSettingsStore

internal class UiSoundPool(context: Context, vararg sounds: Int) {
    private val lock = Any()
    private val preferences = context.applicationContext.getSharedPreferences(
        "app_settings", Context.MODE_PRIVATE
    )
    private val settings = AppSettingsStore(preferences)
    private val pool = SoundPool.Builder()
        .setMaxStreams(1)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        ).build()
    private val ids: Map<Int, Int>
    private val loaded = mutableSetOf<Int>()
    private var pending: Int? = null
    private var activeStreamId = 0
    private var released = false
    // Keep a strong reference: SharedPreferences does not retain listeners strongly.
    private val settingsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        synchronized(lock) {
            if (!released && !settings.isSoundEnabled()) stopPlayback()
        }
    }

    init {
        preferences.registerOnSharedPreferenceChangeListener(settingsListener)
        pool.setOnLoadCompleteListener { _, sampleId, status ->
            synchronized(lock) {
                if (!released) {
                    if (status == 0) loaded += sampleId
                    if (!settings.isSoundEnabled()) {
                        stopPlayback()
                    } else if (pending == sampleId) {
                        pending = null
                        if (status == 0) playLoadedSample(sampleId)
                    }
                }
            }
        }
        ids = sounds.associateWith { pool.load(context, it, 1) }
    }

    fun play(sound: Int) {
        synchronized(lock) {
            if (released) return
            if (!settings.isSoundEnabled()) {
                stopPlayback()
                return
            }
            val id = ids[sound] ?: return
            // Every newer event supersedes an older event still waiting for its sample to load.
            pending = null
            if (id in loaded) playLoadedSample(id) else pending = id
        }
    }

    // Called only while holding lock; recheck immediately before either playback path.
    private fun playLoadedSample(sampleId: Int) {
        if (!settings.isSoundEnabled()) {
            stopPlayback()
            return
        }
        val streamId = pool.play(sampleId, 1f, 1f, 1, 0, 1f)
        // A failed start must not lose the handle of a stream that may still be playing.
        if (streamId != 0) activeStreamId = streamId
    }

    private fun stopPlayback() {
        pending = null
        if (activeStreamId != 0) {
            pool.stop(activeStreamId)
            activeStreamId = 0
        }
    }

    fun release() {
        synchronized(lock) {
            if (released) return
            released = true
            preferences.unregisterOnSharedPreferenceChangeListener(settingsListener)
            pool.setOnLoadCompleteListener(null)
            stopPlayback()
            loaded.clear()
            pool.release()
        }
    }
}
