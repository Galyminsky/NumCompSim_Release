package me.proton.jobforandroid.compositionofnumbers.presentation

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.SoundPool
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import me.proton.jobforandroid.compositionofnumbers.data.AppSettingsStore

internal class UiSoundPool(
    context: Context,
    private val owner: LifecycleOwner,
    vararg sounds: Int
) {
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
    private var foreground = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    // Result screens request their first effect while creating the view, before RESUMED.
    private var awaitingFirstResume = !foreground
    private val lifecycleObserver = object : DefaultLifecycleObserver {
        override fun onResume(owner: LifecycleOwner) {
            synchronized(lock) {
                if (released) return
                foreground = true
                awaitingFirstResume = false
                val sampleId = pending
                if (!settings.isSoundEnabled()) stopPlayback()
                else if (sampleId != null && sampleId in loaded) {
                    pending = null
                    playLoadedSample(sampleId)
                }
            }
        }

        override fun onPause(owner: LifecycleOwner) {
            synchronized(lock) {
                foreground = false
                awaitingFirstResume = false
                stopPlayback()
            }
        }

        override fun onStop(owner: LifecycleOwner) {
            // Also discard a result requested by a view that never reached RESUMED.
            onPause(owner)
        }

        override fun onDestroy(owner: LifecycleOwner) = release()
    }
    // Keep a strong reference: SharedPreferences does not retain listeners strongly.
    private val settingsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        synchronized(lock) {
            if (!released && !settings.isSoundEnabled()) stopPlayback()
        }
    }

    init {
        preferences.registerOnSharedPreferenceChangeListener(settingsListener)
        pool.setOnLoadCompleteListener { _, sampleId, status -> onSampleLoaded(sampleId, status) }
        ids = sounds.associateWith { pool.load(context, it, 1) }
        owner.lifecycle.addObserver(lifecycleObserver)
    }

    private fun onSampleLoaded(sampleId: Int, status: Int) {
        synchronized(lock) {
            if (released) return
            if (status == 0) loaded += sampleId
            if (!settings.isSoundEnabled() || (!foreground && !awaitingFirstResume)) {
                stopPlayback()
            } else if (pending == sampleId) {
                if (status != 0) pending = null
                else if (foreground) {
                    pending = null
                    playLoadedSample(sampleId)
                }
            }
        }
    }

    fun play(sound: Int) {
        synchronized(lock) {
            if (released || (!foreground && !awaitingFirstResume)) return
            if (!settings.isSoundEnabled()) {
                stopPlayback()
                return
            }
            val id = ids[sound] ?: return
            // Every newer event supersedes an older event still waiting for its sample to load.
            pending = null
            if (foreground && id in loaded) playLoadedSample(id) else pending = id
        }
    }

    // Called only while holding lock; recheck immediately before either playback path.
    private fun playLoadedSample(sampleId: Int) {
        if (released || !foreground || !settings.isSoundEnabled()) {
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
            owner.lifecycle.removeObserver(lifecycleObserver)
            preferences.unregisterOnSharedPreferenceChangeListener(settingsListener)
            pool.setOnLoadCompleteListener(null)
            stopPlayback()
            loaded.clear()
            pool.release()
        }
    }
}
