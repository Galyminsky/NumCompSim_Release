package me.proton.jobforandroid.compositionofnumbers

import androidx.lifecycle.SavedStateHandle
import android.content.SharedPreferences
import java.lang.reflect.Proxy
import me.proton.jobforandroid.compositionofnumbers.data.EquationProgressStore
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationGameSession
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationLevel
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationTemplate
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationValidator
import me.proton.jobforandroid.compositionofnumbers.presentation.EquationsGameViewModel
import me.proton.jobforandroid.compositionofnumbers.presentation.formatEquation
import org.junit.Assert.*
import org.junit.Test

class EquationsGameViewModelTest {
    private class Clock(var now: Long = 1000L)
    private fun saved(level: EquationLevel = EquationLevel.TEST) = SavedStateHandle(
        mapOf("level" to level.name, "equationsSeed" to 183L))
    private fun copied(source: SavedStateHandle) = SavedStateHandle(source.keys().associateWith { source.get<Any?>(it) })
    private fun enter(model: EquationsGameViewModel, value: Int) {
        model.clearInput()
        value.toString().forEach { assertTrue(model.digit(it - '0')) }
    }

    @Test fun allLevelsUseDomainDurationAndRejectAtTheExactDeadline() {
        for (level in EquationLevel.values()) {
            val clock = Clock()
            val model = EquationsGameViewModel(saved(level)) { clock.now }
            assertNull(model.errorMessage)
            val duration = EquationGameSession.settingsFor(level).durationSeconds * 1000L
            assertEquals(duration, model.refresh())
            val question = requireNotNull(model.question)
            enter(model, EquationValidator.solutions(question).single())
            clock.now += duration
            assertFalse(model.submit(question))
            assertEquals(0L, model.refresh())
            assertEquals(0, model.answeredCount)
            assertFalse(model.canEdit)
            assertTrue(model.resultReady)
            assertNotNull(model.result)
        }
    }

    @Test fun digitsDeletionClearEmptyAndOverflowDoNotCreateAnswers() {
        val model = EquationsGameViewModel(saved()) { 0L }
        val question = requireNotNull(model.question)
        assertFalse(model.submit(question))
        assertFalse(model.delete())
        assertFalse(model.digit(-1))
        assertFalse(model.digit(10))
        assertTrue(model.digit(1))
        assertTrue(model.digit(2))
        assertEquals("12", model.input)
        assertTrue(model.delete())
        assertEquals("1", model.input)
        assertTrue(model.clearInput())
        enter(model, Int.MAX_VALUE)
        assertFalse(model.digit(8))
        assertEquals(Int.MAX_VALUE.toString(), model.input)
        assertEquals(0, model.answeredCount)
        assertTrue(model.submit(question))
        assertEquals(false, model.lastAnswerCorrect)
        assertEquals(1, model.answeredCount)
        assertEquals(0, model.correctCount)
        assertFalse(model.digit(1))
        assertFalse(model.delete())
        assertFalse(model.clearInput())
    }

    @Test fun acceptedAnswerAutomaticallyAdvancesAt500msAndCannotBeAcceptedTwice() {
        val clock = Clock()
        val model = EquationsGameViewModel(saved()) { clock.now }
        val first = requireNotNull(model.question)
        val solution = EquationValidator.solutions(first).single()
        enter(model, solution)
        assertFalse(model.submit(first.copy()))
        assertTrue(model.submit(first))
        assertEquals(EquationGameSession.State.ANSWERED, model.state)
        assertSame(first, model.question)
        assertEquals(solution, model.feedbackSolution)
        assertFalse(model.submit(first))
        assertEquals(1, model.answeredCount)
        assertEquals(1, model.correctCount)
        clock.now += 499
        model.refresh()
        assertSame(first, model.question)
        clock.now++
        model.refresh()
        val second = requireNotNull(model.question)
        assertTrue(EquationValidator.isValid(second, listOf(first)))
        assertEquals("", model.input)
        assertFalse(model.submit(first))
        assertEquals(1, model.answeredCount)
    }

    @Test fun deadlineDuringFeedbackFinishesDomainButPreservesThe500msDisplay() {
        val clock = Clock()
        val model = EquationsGameViewModel(saved()) { clock.now }
        val question = requireNotNull(model.question)
        enter(model, EquationValidator.solutions(question).single())
        clock.now += 89_999L
        assertTrue(model.submit(question))
        assertEquals(1L, model.refresh())
        clock.now++
        model.refresh()
        assertSame(question, model.question)
        assertEquals(1, requireNotNull(model.result).answeredCount)
        assertEquals(1, requireNotNull(model.result).correctCount)
        assertFalse(model.resultReady)
        assertFalse(model.submit(question))
        clock.now += 498
        model.refresh()
        assertFalse(model.resultReady)
        clock.now++
        model.refresh()
        assertTrue(model.resultReady)
        assertSame(question, model.question)
    }

    @Test fun replayRestoresInputCountersCurrentQuestionAndTheFutureGeneratorSequence() {
        for (level in EquationLevel.values()) {
            val clock = Clock()
            val originalSaved = saved(level)
            val original = EquationsGameViewModel(originalSaved) { clock.now }
            assertEquals(2, originalSaved.get<Int>("equationsVersion"))
            repeat(8) { index ->
                val question = requireNotNull(original.question)
                enter(original, EquationValidator.solutions(question).single() + index % 2)
                assertTrue(original.submit(question))
                clock.now += 500
                original.refresh()
            }
            original.digit(1)
            original.digit(2)
            clock.now += 12_000
            val restoredSaved = copied(originalSaved)
            val restored = EquationsGameViewModel(restoredSaved) { clock.now }
            assertNull(restored.errorMessage)
            assertEquals(2, restoredSaved.get<Int>("equationsVersion"))
            assertEquals(original.question, restored.question)
            assertEquals(original.input, restored.input)
            assertEquals(original.answeredCount, restored.answeredCount)
            assertEquals(original.correctCount, restored.correctCount)
            assertEquals(original.refresh(), restored.refresh())
            repeat(8) {
                val first = requireNotNull(original.question)
                val second = requireNotNull(restored.question)
                val value = EquationValidator.solutions(first).single()
                enter(original, value)
                enter(restored, value)
                assertTrue(original.submit(first))
                assertTrue(restored.submit(second))
                clock.now += 500
                original.refresh()
                restored.refresh()
                assertEquals(original.question, restored.question)
            }
        }
    }

    @Test fun recreationDuringFeedbackPreservesItsOriginalEndAndDoesNotRecountAnswer() {
        val clock = Clock()
        val state = saved()
        val first = EquationsGameViewModel(state) { clock.now }
        val question = requireNotNull(first.question)
        enter(first, EquationValidator.solutions(question).single())
        assertTrue(first.submit(question))
        clock.now += 200
        val restored = EquationsGameViewModel(copied(state)) { clock.now }
        assertEquals(EquationGameSession.State.ANSWERED, restored.state)
        assertEquals(1, restored.answeredCount)
        assertEquals(true, restored.lastAnswerCorrect)
        assertEquals(first.input, restored.input)
        assertEquals(89_800L, restored.refresh())
        assertFalse(restored.submit(requireNotNull(restored.question)))
        clock.now += 300
        restored.refresh()
        assertEquals(EquationGameSession.State.QUESTION, restored.state)
        assertEquals(1, restored.answeredCount)
    }

    @Test fun backgroundExpiryAndFinishedReplayNeverReenableInput() {
        val clock = Clock()
        val state = saved()
        val active = EquationsGameViewModel(state) { clock.now }
        active.digit(9)
        clock.now += 120_000 // No refresh/tick while the view was absent.
        val restored = EquationsGameViewModel(copied(state)) { clock.now }
        assertEquals(0L, restored.refresh())
        assertNotNull(restored.result)
        assertFalse(restored.digit(1))
        assertFalse(restored.submit(requireNotNull(restored.question)))
        val replay = EquationsGameViewModel(copied(state)) { clock.now }
        assertEquals(0, requireNotNull(replay.result).answeredCount)
        assertFalse(replay.canEdit)
    }

    @Test fun incompleteSnapshotOrMissingSeedFailsExplicitlyInsteadOfStartingANewGame() {
        val broken = SavedStateHandle(mapOf("level" to "TEST", "equationsVersion" to 2))
        val model = EquationsGameViewModel(broken) { 0L }
        assertNotNull(model.errorMessage)
        assertNull(model.question)
        assertFalse(model.canEdit)
        assertEquals(0, model.answeredCount)
    }

    @Test fun versionOneIsRejectedOnEveryRecreationWithoutReplayingOrWritingProgress() {
        for (finished in listOf(false, true)) {
            val clock = Clock()
            val handle = saved(EquationLevel.EASY)
            val original = EquationsGameViewModel(handle) { clock.now }
            val question = requireNotNull(original.question)
            enter(original, EquationValidator.solutions(question).single())
            assertTrue(original.submit(question))
            if (finished) {
                clock.now += original.settings.durationSeconds * 1000L
                original.refresh()
                assertNotNull(original.result)
            }
            // Complete replay payload with an old version marker must never reach the new generator.
            val legacy = copied(handle)
            legacy["equationsVersion"] = 1
            legacy["equationsProgressHandled"] = true
            legacy["equationsResultNavigated"] = true
            legacy["equationsNewlyUnlocked"] = EquationLevel.NORMAL.name
            val recorded = requireNotNull(legacy.get<IntArray>("equationsAnswers")).copyOf()
            val seed = legacy.get<Long>("equationsSeed")
            val deadline = legacy.get<Long>("equationsDeadline")
            val issuedNext = legacy.get<Int>("equationsIssuedNext")
            val disk = TestPreferences(EquationLevel.NORMAL)
            val store = EquationProgressStore(disk.proxy)
            repeat(2) {
                val rejected = EquationsGameViewModel(legacy) { clock.now }
                assertEquals(R.string.equations_restore_error, rejected.errorMessage)
                assertNull(rejected.question)
                assertNull(rejected.state)
                assertNull(rejected.result)
                assertFalse(rejected.canEdit)
                assertEquals(0, rejected.answeredCount)
                assertTrue(rejected.recordProgress(store).isFailure)
                assertEquals(0, disk.writes)
                assertEquals(EquationLevel.NORMAL, store.highestUnlocked())
                assertEquals(1, legacy.get<Int>("equationsVersion"))
                assertEquals("restore", legacy.get<String>("equationsError"))
                assertArrayEquals(recorded, legacy.get<IntArray>("equationsAnswers"))
                assertEquals(seed, legacy.get<Long>("equationsSeed"))
                assertEquals(deadline, legacy.get<Long>("equationsDeadline"))
                assertEquals(issuedNext, legacy.get<Int>("equationsIssuedNext"))
                assertEquals(finished, legacy.get<Boolean>("equationsFinished"))
                assertEquals(true, legacy.get<Boolean>("equationsProgressHandled"))
                assertEquals(true, legacy.get<Boolean>("equationsResultNavigated"))
                assertEquals(EquationLevel.NORMAL.name, legacy.get<String>("equationsNewlyUnlocked"))
            }
        }
    }

    @Test fun correctAndWrongAnswersBothAdvanceAndPreserveTheGeneratorHistory() {
        for (level in EquationLevel.values()) {
            val clock = Clock()
            val model = EquationsGameViewModel(saved(level)) { clock.now }
            val history = mutableListOf<me.proton.jobforandroid.compositionofnumbers.domain.entity.Equation>()
            repeat(20) { index ->
                val question = requireNotNull(model.question)
                assertTrue(EquationValidator.isValid(question, history))
                history.add(question)
                enter(model, EquationValidator.solutions(question).single() + index % 2)
                assertTrue(model.submit(question))
                assertEquals(index % 2 == 0, model.lastAnswerCorrect)
                assertFalse(model.submit(question))
                clock.now += 500
                model.refresh()
                assertEquals(index + 1, model.answeredCount)
                assertEquals(EquationGameSession.State.QUESTION, model.state)
            }
            assertEquals(10, model.correctCount)
        }
    }

    @Test fun finishedResultsAreDeliveredOnceAcrossRepeatedRefreshAndReplay() {
        val clock = Clock()
        val handle = saved()
        val model = EquationsGameViewModel(handle) { clock.now }
        assertFalse(model.markResultNavigated())
        clock.now += 90_000
        repeat(3) { model.refresh() }
        assertTrue(model.resultReady)
        assertTrue(model.markResultNavigated())
        assertFalse(model.markResultNavigated())
        val restored = EquationsGameViewModel(copied(handle)) { clock.now }
        assertTrue(restored.resultReady)
        assertTrue(restored.resultNavigated)
        assertFalse(restored.markResultNavigated())
        assertFalse(requireNotNull(restored.result).isSuccess)
    }

    @Test fun onlySuccessfulFinishedSessionsPersistUnlocksAndCompletionIsIdempotent() {
        for (level in EquationLevel.values()) {
            for (success in listOf(true, false)) {
                val clock = Clock()
                val handle = saved(level)
                val model = EquationsGameViewModel(handle) { clock.now }
                val disk = TestPreferences(level)
                val store = EquationProgressStore(disk.proxy)
                assertTrue(model.recordProgress(store).isFailure)
                repeat(5) { index ->
                    val question = requireNotNull(model.question)
                    val correct = success && index < 4 // Exact 80%, sufficient minimum for all levels.
                    enter(model, EquationValidator.solutions(question).single() + if (correct) 0 else 1)
                    assertTrue(model.submit(question))
                    clock.now += 500
                    model.refresh()
                }
                clock.now = 1000L + model.settings.durationSeconds * 1000L
                model.refresh()
                assertEquals(success, requireNotNull(model.result).isSuccess)
                assertTrue(model.recordProgress(store).isSuccess)
                val expected = if (success && level != EquationLevel.HARD) EquationLevel.values()[level.ordinal + 1] else level
                assertEquals(expected, store.highestUnlocked())
                assertEquals(if (success && level != EquationLevel.HARD) expected.name else "", model.newlyUnlocked)
                model.recordProgress(store).getOrThrow()
                val restored = EquationsGameViewModel(copied(handle)) { clock.now }
                restored.recordProgress(store).getOrThrow()
                assertEquals(if (expected != level) 1 else 0, disk.writes)
            }
        }
    }

    private class TestPreferences(initial: EquationLevel) {
        private var value = initial.name
        var writes = 0
        private val editor = Proxy.newProxyInstance(SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java)) { self, method, args ->
            when (method.name) {
                "putString" -> { value = args!![1] as String; self }
                "commit" -> { writes++; true }
                else -> error(method.name)
            }
        } as SharedPreferences.Editor
        val proxy = Proxy.newProxyInstance(SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)) { _, method, _ ->
            when (method.name) { "getString" -> value; "edit" -> editor; else -> error(method.name) }
        } as SharedPreferences
    }

    @Test fun formatterPreservesTemplateParenthesesAndNeverSolvesTheEquation() {
        assertEquals("x + 7 = 15", formatEquation(EquationTemplate.X_PLUS_A.equation(EquationLevel.TEST, 7, 0, 15)))
        assertEquals("3 × x + 5 = 26", formatEquation(EquationTemplate.NORMAL_1.equation(EquationLevel.NORMAL, 3, 5, 26)))
        assertEquals("3 × (x + 4) − 6 = 24", formatEquation(EquationTemplate.HARD_1.equation(EquationLevel.HARD, 3, 4, 24, 6)))
        assertEquals("(10 − 2) ÷ x + 1 = 5", formatEquation(EquationTemplate.HARD_8.equation(EquationLevel.HARD, 10, 2, 5, 1)))
    }
}
