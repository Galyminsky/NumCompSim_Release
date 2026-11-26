package me.proton.jobforandroid.compositionofnumbers

import android.app.Application
import android.os.Bundle
import android.os.Parcel
import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.proton.jobforandroid.compositionofnumbers.data.GameRepositoryImpl
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Level
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Question
import me.proton.jobforandroid.compositionofnumbers.presentation.GameViewModel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** New stores and parcelled snapshots exercise reconstruction, not just Activity.recreate(). */
@RunWith(AndroidJUnit4::class)
class ArithmeticSavedStateInstrumentedTest {
    private fun main(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    private fun copy(handle: SavedStateHandle): SavedStateHandle {
        val parcel = Parcel.obtain()
        return try {
            parcel.writeBundle(requireNotNull(handle.get<Bundle>("arithmeticSession")))
            parcel.setDataPosition(0)
            SavedStateHandle(mapOf("arithmeticSession" to requireNotNull(parcel.readBundle(javaClass.classLoader))))
        } finally { parcel.recycle() }
    }
    private fun owner(handle: SavedStateHandle, store: ViewModelStore, now: () -> Long): GameViewModel {
        val application = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val factory = object : ViewModelProvider.Factory {
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T =
                modelClass.cast(GameViewModel(application, Level.EASY, Question.Operation.ADDITION,
                    GameRepositoryImpl, handle, now))!!
        }
        return ViewModelProvider(store, factory)[GameViewModel::class.java]
    }

    @Test fun newOwnerPreservesQuestionCountersDeadlineAndRemainingFeedback() = main {
        var now = SystemClock.elapsedRealtime()
        val firstStore = ViewModelStore()
        val secondStore = ViewModelStore()
        try {
            val handle = SavedStateHandle()
            val first = owner(handle, firstStore) { now }
            val shown = requireNotNull(first.question.value)
            assertTrue(first.chooseAnswer(shown, shown.rightAnswer))
            val next = requireNotNull(first.question.value)
            val restoredHandle = copy(handle)
            firstStore.clear()
            now += 200
            val restored = owner(restoredHandle, secondStore) { now }
            assertEquals(next, restored.question.value)
            assertNotSame(next, restored.question.value)
            assertEquals(shown, restored.feedbackQuestion)
            assertEquals(300L, restored.feedbackRemainingMs)
            assertEquals(1, restored.correctAnswers.value)
            assertEquals(1, restoredHandle.get<Bundle>("arithmeticSession")?.getInt("answered"))
            assertEquals(handle.get<Bundle>("arithmeticSession")?.getLong("deadline"),
                restoredHandle.get<Bundle>("arithmeticSession")?.getLong("deadline"))
            assertFalse(restored.chooseAnswer(next, next.rightAnswer))
            now += 300
            restored.clearFeedback()
            assertNull(restored.feedbackQuestion)
            assertFalse(restored.chooseAnswer(next, next.rightAnswer)) // stale owner identity
            val current = requireNotNull(restored.question.value)
            assertTrue(restored.chooseAnswer(current, current.rightAnswer))
            assertEquals(2, restored.correctAnswers.value)
        } finally { firstStore.clear(); secondStore.clear() }
    }

    @Test fun expiredAndFinishedSnapshotsKeepResultsWithoutStartingAnotherAttempt() = main {
        var now = SystemClock.elapsedRealtime()
        val stores = List(3) { ViewModelStore() }
        try {
            val handle = SavedStateHandle()
            val first = owner(handle, stores[0]) { now }
            val question = requireNotNull(first.question.value)
            assertTrue(first.chooseAnswer(question, question.rightAnswer))
            val saved = copy(handle)
            stores[0].clear()
            now = requireNotNull(saved.get<Bundle>("arithmeticSession")).getLong("deadline")
            val expired = owner(saved, stores[1]) { now }
            val result = requireNotNull(expired.gameResult.value)
            assertEquals(1, result.countOfQuestions)
            assertEquals(1, result.countOfRightAnswers)
            assertFalse(result.winner)
            assertFalse(expired.chooseAnswer(requireNotNull(expired.question.value), 0))
            val finished = copy(saved)
            stores[1].clear()
            assertEquals(result, owner(finished, stores[2]) { now }.gameResult.value)
        } finally { stores.forEach { it.clear() } }
    }

    @Test fun invalidSnapshotDoesNotSilentlyStartANewTimedGame() = main {
        val store = ViewModelStore()
        try {
            val handle = SavedStateHandle(mapOf("arithmeticSession" to Bundle().apply { putInt("version", -1) }))
            val model = owner(handle, store) { SystemClock.elapsedRealtime() }
            val result = requireNotNull(model.gameResult.value)
            assertFalse(result.winner)
            assertEquals(0, result.countOfQuestions)
            assertTrue(requireNotNull(handle.get<Bundle>("arithmeticSession")).getBoolean("finished"))
        } finally { store.clear() }
    }
}
