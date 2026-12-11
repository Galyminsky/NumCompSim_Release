package me.proton.jobforandroid.compositionofnumbers

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.proton.jobforandroid.compositionofnumbers.data.AppSettingsStore
import me.proton.jobforandroid.compositionofnumbers.presentation.UiSoundPool
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Real Android SoundPool/preferences/lifecycle; assertions cover scheduling, not audibility. */
@RunWith(AndroidJUnit4::class)
class UiSoundPoolLifecycleInstrumentedTest {
    private class Owner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
        fun resume() {
            registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
    }

    private fun scenario(block: (UiSoundPool, Owner, SharedPreferences) -> Unit) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val target = InstrumentationRegistry.getInstrumentation().targetContext
            val preferences = target.getSharedPreferences("ui_sound_pool_stage04", Context.MODE_PRIVATE)
            assertTrue(preferences.edit().clear().commit())
            val context = object : ContextWrapper(target) {
                override fun getApplicationContext(): Context = this
                override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = preferences
            }
            val owner = Owner()
            owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            val player = UiSoundPool(context, owner, R.raw.key_press, R.raw.game_win)
            try {
                block(player, owner, preferences)
            } finally {
                player.release()
                owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
                assertTrue(preferences.edit().clear().commit())
            }
        }
    }

    private fun field(player: UiSoundPool, name: String): Any? =
        UiSoundPool::class.java.getDeclaredField(name).apply { isAccessible = true }.get(player)

    @Suppress("UNCHECKED_CAST")
    private fun sample(player: UiSoundPool, sound: Int): Int =
        (field(player, "ids") as Map<Int, Int>).getValue(sound).also { assertTrue(it > 0) }

    private fun loaded(player: UiSoundPool, id: Int, status: Int = 0) {
        // Deliver the existing callback deterministically while native callbacks wait on this Looper.
        UiSoundPool::class.java.getDeclaredMethod("onSampleLoaded", Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType).apply { isAccessible = true }.invoke(player, id, status)
    }

    private fun assertStopped(player: UiSoundPool) {
        assertNull(field(player, "pending"))
        assertEquals(0, field(player, "activeStreamId"))
    }

    @Test fun initialResultWaitsForFirstResumeAndIsNotQueuedAgainAfterPause() = scenario { player, owner, _ ->
        val id = sample(player, R.raw.game_win)
        player.play(R.raw.game_win)
        loaded(player, id)
        assertEquals(id, field(player, "pending"))
        assertEquals(0, field(player, "activeStreamId"))
        owner.resume()
        assertNull(field(player, "pending"))
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        assertStopped(player)
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        assertStopped(player)
    }

    @Test fun pauseDropsPendingAndRejectsLateLoadAndPlayUntilResume() = scenario { player, owner, _ ->
        owner.resume()
        val id = sample(player, R.raw.key_press)
        player.play(R.raw.key_press)
        assertEquals(id, field(player, "pending"))
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        assertStopped(player)
        player.play(R.raw.game_win)
        loaded(player, id)
        assertStopped(player)
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        assertStopped(player)
        player.play(R.raw.game_win)
        assertEquals(sample(player, R.raw.game_win), field(player, "pending"))
    }

    @Test fun stopBeforeFirstResumeDropsTheInitialResult() = scenario { player, owner, _ ->
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        player.play(R.raw.game_win)
        val id = sample(player, R.raw.game_win)
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        loaded(player, id)
        assertStopped(player)
        owner.resume()
        assertStopped(player)
    }

    @Test fun ownerDestructionReleasesAndLateCallbacksCannotRevivePlayback() = scenario { player, owner, _ ->
        val id = sample(player, R.raw.key_press)
        player.play(R.raw.key_press)
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        assertEquals(true, field(player, "released"))
        loaded(player, id)
        player.play(R.raw.key_press)
        player.release()
        assertStopped(player)
        assertTrue((field(player, "loaded") as Set<*>).isEmpty())
    }

    @Test fun muteDropsPendingAndReenableAcceptsOnlyNewEvents() = scenario { player, owner, preferences ->
        owner.resume()
        val id = sample(player, R.raw.key_press)
        player.play(R.raw.key_press)
        assertTrue(AppSettingsStore(preferences).setSoundEnabled(false))
        assertStopped(player)
        loaded(player, id)
        player.play(R.raw.key_press)
        assertStopped(player)
        assertTrue(AppSettingsStore(preferences).setSoundEnabled(true))
        assertStopped(player)
        player.play(R.raw.game_win)
        assertEquals(sample(player, R.raw.game_win), field(player, "pending"))
    }

    @Test fun newerPendingEventSupersedesOlderAndLoadFailureDoesNotPlay() = scenario { player, owner, _ ->
        owner.resume()
        val first = sample(player, R.raw.key_press)
        val second = sample(player, R.raw.game_win)
        player.play(R.raw.key_press)
        player.play(R.raw.game_win)
        loaded(player, first)
        assertEquals(second, field(player, "pending"))
        assertEquals(0, field(player, "activeStreamId"))
        loaded(player, second, 1)
        assertStopped(player)
    }
}
