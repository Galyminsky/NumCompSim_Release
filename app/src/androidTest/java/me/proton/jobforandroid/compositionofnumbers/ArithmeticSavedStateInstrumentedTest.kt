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
import org.junit.After
import androidx.lifecycle.Observer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ArithmeticHistory
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ArithmeticSessionMode
import me.proton.jobforandroid.compositionofnumbers.domain.repository.GameRepository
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

    @Test fun presentedHistoryExcludesPrefetchAndDoesNotDuplicateAfterParcelRestore() = main {
        var now = SystemClock.elapsedRealtime()
        val stores = List(3) { ViewModelStore() }
        try {
            val handle = SavedStateHandle()
            val first = owner(handle, stores[0]) { now }
            val shown = requireNotNull(first.question.value)
            assertEquals(1, requireNotNull(handle.get<Bundle>("arithmeticSession")).getIntArray("history")?.size)
            assertTrue(first.markQuestionPresented(shown))
            val once = requireNotNull(handle.get<Bundle>("arithmeticSession")).getIntArray("history")!!.copyOf()
            assertTrue(first.markQuestionPresented(shown))
            assertArrayEquals(once, requireNotNull(handle.get<Bundle>("arithmeticSession")).getIntArray("history"))
            assertTrue(first.chooseAnswer(shown, shown.rightAnswer))
            val pending = requireNotNull(first.question.value)
            assertFalse(first.markQuestionPresented(pending))
            assertArrayEquals(once, requireNotNull(handle.get<Bundle>("arithmeticSession")).getIntArray("history"))
            val restoredHandle = copy(handle)
            stores[0].clear()
            val restored = owner(restoredHandle, stores[1]) { now }
            assertFalse(restored.markQuestionPresented(requireNotNull(restored.question.value)))
            now += 500
            restored.clearFeedback()
            assertTrue(restored.markQuestionPresented(requireNotNull(restored.question.value)))
            val twice = requireNotNull(restoredHandle.get<Bundle>("arithmeticSession")).getIntArray("history")!!.copyOf()
            assertEquals(7, twice.size)
            val resumedHandle = copy(restoredHandle)
            stores[1].clear()
            val resumed = owner(resumedHandle, stores[2]) { now }
            assertTrue(resumed.markQuestionPresented(requireNotNull(resumed.question.value)))
            assertArrayEquals(twice, requireNotNull(resumedHandle.get<Bundle>("arithmeticSession")).getIntArray("history"))
        } finally { stores.forEach { it.clear() } }
    }

    @Test fun approvedLegacyMigrationKeepsKnownPresentedFeedbackAndNeverRegistersPendingEarly() = main {
        var now = SystemClock.elapsedRealtime()
        val stores = List(2) { ViewModelStore() }
        try {
            val handle = SavedStateHandle()
            val first = owner(handle, stores[0]) { now }
            val shown = requireNotNull(first.question.value)
            assertTrue(first.chooseAnswer(shown, shown.rightAnswer))
            val legacy = copy(handle)
            requireNotNull(legacy.get<Bundle>("arithmeticSession")).apply {
                putInt("version", 1)
                remove("history")
                remove("currentPresented")
            }
            stores[0].clear()
            val restored = owner(legacy, stores[1]) { now }
            val migrated = requireNotNull(legacy.get<Bundle>("arithmeticSession"))
            assertEquals(3, migrated.getInt("version"))
            assertEquals(4, migrated.getIntArray("history")?.size)
            assertFalse(migrated.getBoolean("currentPresented"))
            assertEquals(shown, restored.feedbackQuestion)
            now += 500
            restored.clearFeedback()
            assertTrue(restored.markQuestionPresented(requireNotNull(restored.question.value)))
            assertEquals(7, requireNotNull(legacy.get<Bundle>("arithmeticSession")).getIntArray("history")?.size)
        } finally { stores.forEach { it.clear() } }
    }

    @Test fun approvedLegacyMigrationKeepsVisibleCurrentQuestionWithoutReregisteringIt() = main {
        val now = SystemClock.elapsedRealtime()
        val stores = List(2) { ViewModelStore() }
        try {
            val handle = SavedStateHandle()
            val first = owner(handle, stores[0]) { now }
            val shown = requireNotNull(first.question.value)
            assertTrue(first.markQuestionPresented(shown))
            val legacy = copy(handle)
            requireNotNull(legacy.get<Bundle>("arithmeticSession")).apply {
                putInt("version", 1)
                remove("history")
                remove("currentPresented")
            }
            stores[0].clear()
            val restored = owner(legacy, stores[1]) { now }
            assertEquals(shown, restored.question.value)
            val migrated = requireNotNull(legacy.get<Bundle>("arithmeticSession"))
            val once = requireNotNull(migrated.getIntArray("history")).copyOf()
            assertEquals(4, once.size)
            assertTrue(migrated.getBoolean("currentPresented"))
            assertTrue(restored.markQuestionPresented(requireNotNull(restored.question.value)))
            assertArrayEquals(once, requireNotNull(legacy.get<Bundle>("arithmeticSession")).getIntArray("history"))
        } finally { stores.forEach { it.clear() } }
    }

    private val movedStores = ArrayList<ViewModelStore>()

    @After fun clearMovedSessionOwners() = main {
        movedStores.forEach { it.clear() }
        movedStores.clear()
    }

    private fun movedOwner(
        level: Level, operation: Question.Operation, repository: GameRepository,
        handle: SavedStateHandle, nowMs: () -> Long, sessionMode: ArithmeticSessionMode
    ): GameViewModel {
        val store = ViewModelStore().also { movedStores.add(it) }
        val application = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val factory = object : ViewModelProvider.Factory {
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T =
                modelClass.cast(GameViewModel(application, level, operation, repository, handle, nowMs, sessionMode))!!
        }
        return ViewModelProvider(store, factory)[GameViewModel::class.java]
    }

    private fun sessionTimer(model: GameViewModel): android.os.CountDownTimer? =
        GameViewModel::class.java.getDeclaredField("timer").apply { isAccessible = true }
            .get(model) as android.os.CountDownTimer?

    private class CountingRepository : GameRepository by GameRepositoryImpl {
        var generated = 0
        override fun generateQuestion(level: Level, countOfOptions: Int, history: ArithmeticHistory?): Question {
            generated++
            return GameRepositoryImpl.generateQuestion(level, countOfOptions, history)
        }
        override fun generateSubtractionQuestion(level: Level, countOfOptions: Int, history: ArithmeticHistory?): Question {
            generated++
            return GameRepositoryImpl.generateSubtractionQuestion(level, countOfOptions, history)
        }
        override fun generateMultiplicationQuestion(level: Level, countOfOptions: Int, history: ArithmeticHistory?): Question {
            generated++
            return GameRepositoryImpl.generateMultiplicationQuestion(level, countOfOptions, history)
        }
        override fun generateDivisionQuestion(level: Level, countOfOptions: Int, history: ArithmeticHistory?): Question {
            generated++
            return GameRepositoryImpl.generateDivisionQuestion(level, countOfOptions, history)
        }
    }


    private inner class Attempt(level: Level, operation: Question.Operation = Question.Operation.ADDITION) {
        var now = SystemClock.elapsedRealtime()
        val repository = CountingRepository()
        val saved = SavedStateHandle()
        val model = movedOwner(level, operation, repository, saved,
            nowMs = { now }, sessionMode = ArithmeticSessionMode.UNTIMED)

        fun answer(correct: Boolean): Question {
            val current = requireNotNull(model.question.value)
            val value = if (correct) current.rightAnswer else current.options.first { it != current.rightAnswer }
            assertTrue(model.chooseAnswer(current, value))
            return current
        }

        fun finishFeedback() {
            now += 500L
            model.clearFeedback()
        }
    }

    @Test fun eachLevelAndOperationFinishesAtItsConfiguredCountIncludingWrongAnswers() = main {
        for (level in Level.entries) for (operation in Question.Operation.entries) {
            val attempt = Attempt(level, operation)
            val model = attempt.model
            val count = GameRepositoryImpl.getGameSettings(level).untimedQuestionCount
            repeat(count) { index ->
                attempt.answer(correct = false)
                assertNull(model.gameResult.value)
                assertEquals(minOf(index + 2, count), attempt.repository.generated)
                attempt.finishFeedback()
                if (index < count - 1) assertNull(model.gameResult.value)
            }
            val result = requireNotNull(model.gameResult.value)
            assertEquals(count, result.countOfQuestions)
            assertEquals(0, result.countOfRightAnswers)
            assertFalse(result.winner)
            assertEquals(count, attempt.repository.generated)
        }
    }

    @Test fun elapsedTimeDoesNotFinishOrBlockAnUntimedSession() = main {
        for (level in Level.entries) {
            val attempt = Attempt(level)
            attempt.now += 86_400_000L
            attempt.model.finishIfTimeExpired()
            assertNull(attempt.model.gameResult.value)
            assertTrue(attempt.model.markQuestionPresented(requireNotNull(attempt.model.question.value)))
            attempt.answer(correct = true)
            attempt.finishFeedback()
            assertNull(attempt.model.gameResult.value)
            assertNull(attempt.model.formattedTime.value)
            assertEquals(false, attempt.model.timeUrgent.value)
            assertEquals("UNTIMED", attempt.saved.get<Bundle>("arithmeticSession")?.getString("mode"))
            assertFalse(requireNotNull(attempt.saved.get<Bundle>("arithmeticSession")).containsKey("deadline"))
        }
    }

    @Test fun finalAnswerWaitsExactlyForFeedbackAndCannotBeCountedTwice() = main {
        for (level in Level.entries) {
            val attempt = Attempt(level)
            val model = attempt.model
            val count = GameRepositoryImpl.getGameSettings(level).untimedQuestionCount
            repeat(count - 1) { attempt.answer(true); attempt.finishFeedback() }
            val last = attempt.answer(true)
            assertSame(last, model.question.value)
            assertFalse(model.chooseAnswer(last, last.rightAnswer))
            attempt.now += 499L
            model.clearFeedback()
            assertNull(model.gameResult.value)
            assertEquals(1L, model.feedbackRemainingMs)
            assertFalse(model.chooseAnswer(last, last.rightAnswer))
            attempt.now++
            // A late duplicate must finish pending feedback, never accept an extra answer.
            assertFalse(model.chooseAnswer(last, last.rightAnswer))
            val result = requireNotNull(model.gameResult.value)
            assertTrue(result.winner)
            assertEquals(count, result.countOfQuestions)
            repeat(3) {
                model.clearFeedback()
                model.finishIfTimeExpired()
                assertFalse(model.chooseAnswer(last, last.rightAnswer))
                assertFalse(model.markQuestionPresented(last))
                assertSame(result, model.gameResult.value)
                assertEquals(count, attempt.repository.generated)
            }
        }
    }

    @Test fun invalidAndStaleAnswersDoNotConsumeQuestionsOrGenerateMore() = main {
        val attempt = Attempt(Level.TEST)
        val model = attempt.model
        val first = requireNotNull(model.question.value)
        assertFalse(model.chooseAnswer(first, -1))
        assertFalse(model.chooseAnswer(first.copy(), first.rightAnswer))
        assertEquals(1, attempt.repository.generated)
        attempt.answer(true)
        assertFalse(model.chooseAnswer(first, first.rightAnswer))
        assertEquals(2, attempt.repository.generated)
        attempt.finishFeedback()
        assertFalse(model.chooseAnswer(first, first.rightAnswer))
        assertEquals(2, attempt.repository.generated)
        assertEquals(1, model.correctAnswers.value)
    }

    @Test fun completedResultsRespectTheExistingCountAndAccuracyBoundaries() = main {
        val boundaries = listOf(Level.TEST to 3, Level.EASY to 10, Level.NORMAL to 20, Level.HARD to 30)
        for ((level, passingCorrect) in boundaries) {
            val settings = GameRepositoryImpl.getGameSettings(level)
            val count = settings.untimedQuestionCount
            for (correct in listOf(passingCorrect - 1, passingCorrect, count)) {
                val attempt = Attempt(level)
                repeat(count) { index ->
                    attempt.answer(index < correct)
                    attempt.finishFeedback()
                }
                val result = requireNotNull(attempt.model.gameResult.value)
                assertEquals(correct, result.countOfRightAnswers)
                assertEquals(count, result.countOfQuestions)
                assertEquals(correct >= passingCorrect, result.winner)
                assertEquals(settings, result.gameSettings)
            }
        }
    }

    @Test fun untimedSnapshotRestoresQuestionFeedbackAndFinalAnswerAfterLongAbsence() = main {
        for (level in Level.entries) {
            val attempt = Attempt(level)
            fun restored(): GameViewModel = movedOwner(level, Question.Operation.ADDITION,
                attempt.repository, copy(attempt.saved),
                nowMs = { attempt.now }, sessionMode = ArithmeticSessionMode.TIMED)
            val first = attempt.answer(true)
            attempt.now += 499
            val feedback = restored()
            assertEquals(ArithmeticSessionMode.UNTIMED, feedback.sessionMode)
            assertEquals(1L, feedback.feedbackRemainingMs)
            assertEquals(first, feedback.feedbackQuestion)
            assertFalse(feedback.chooseAnswer(first, first.rightAnswer))
            assertEquals(1, feedback.correctAnswers.value)
            attempt.now += 86_400_000L
            val late = restored()
            late.finishIfTimeExpired()
            assertNull(late.gameResult.value)
            assertEquals(attempt.model.question.value, late.question.value)
            attempt.model.clearFeedback()
            val count = GameRepositoryImpl.getGameSettings(level).untimedQuestionCount
            repeat(count - 2) { attempt.answer(true); attempt.finishFeedback() }
            attempt.answer(true)
            attempt.now += 499
            val lastFeedback = restored()
            assertNull(lastFeedback.gameResult.value)
            assertEquals(1L, lastFeedback.feedbackRemainingMs)
            attempt.now += 86_400_000L
            val finished = restored()
            assertTrue(requireNotNull(finished.gameResult.value).winner)
            assertEquals(count, finished.gameResult.value?.countOfQuestions)
            listOf(attempt.model, feedback, late, lastFeedback, finished).forEach {
                assertNull("Untimed owners must not create a CountDownTimer", sessionTimer(it))
            }
        }
    }


    @Test fun legacyTimedSnapshotWithoutModeOverridesUntimedLaunchAndKeepsItsDeadline() {
        val tick = CountDownLatch(1)
        val observer = Observer<String> { if (!it.isNullOrBlank()) tick.countDown() }
        lateinit var model: GameViewModel
        var now = 0L
        main {
            val attempt = Attempt(Level.TEST)
            now = attempt.now
            val legacy = Bundle(requireNotNull(attempt.saved.get<Bundle>("arithmeticSession"))).apply {
                putInt("version", 2); remove("mode"); putLong("deadline", now + 8_000)
            }
            val handle = copy(SavedStateHandle(mapOf("arithmeticSession" to legacy)))
            model = movedOwner(Level.TEST, Question.Operation.ADDITION, attempt.repository,
                handle, nowMs = { now }, sessionMode = ArithmeticSessionMode.UNTIMED)
            assertEquals(ArithmeticSessionMode.TIMED, model.sessionMode)
            assertNotNull(sessionTimer(model))
            model.formattedTime.observeForever(observer)
        }
        try {
            assertTrue("The real CountDownTimer must deliver onTick", tick.await(3, TimeUnit.SECONDS))
            main {
                assertNotNull(model.formattedTime.value)
                now += 8_000
                model.finishIfTimeExpired()
                assertNotNull(model.gameResult.value)
            }
        } finally {
            main { model.formattedTime.removeObserver(observer) }
        }
    }
}
