package me.proton.jobforandroid.compositionofnumbers

import me.proton.jobforandroid.compositionofnumbers.domain.entity.Equation
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationGameSession
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationGameSession.State
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationLevel
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationValidator
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class EquationGameSessionTest {
    private fun start(level: EquationLevel = EquationLevel.TEST) =
        EquationGameSession.start(level, Random(481)).getOrThrow()

    private fun solution(question: Equation) = EquationValidator.solutions(question).single()

    /** Leaves the last accepted question in ANSWERED, so expiry must not issue another. */
    private fun play(level: EquationLevel, answers: Int, correct: Int): EquationGameSession {
        val session = start(level)
        repeat(answers) { index ->
            val question = requireNotNull(session.currentQuestion)
            val value = solution(question) + if (index < correct) 0 else 1
            assertTrue(session.answer(question, value))
            assertNull(session.result)
            assertEquals(State.ANSWERED, session.state)
            if (index < answers - 1) session.nextQuestion(question).getOrThrow()
        }
        assertEquals(answers, session.answeredCount)
        assertEquals(correct, session.correctCount)
        return session
    }

    @Test fun eachLevelHasApprovedSettingsAndStartsWithAValidatedQuestion() {
        val durations = listOf(90, 120, 180, 300)
        val minima = listOf(5, 4, 4, 3)
        EquationLevel.values().forEachIndexed { index, level ->
            val session = start(level)
            assertEquals(durations[index], session.settings.durationSeconds)
            assertEquals(minima[index], session.settings.minimumAnswers)
            assertEquals(80, session.settings.accuracyPercent)
            assertEquals(level, session.level)
            assertEquals(State.QUESTION, session.state)
            assertTrue(EquationValidator.isValid(requireNotNull(session.currentQuestion)))
            assertEquals(0, session.answeredCount)
            assertEquals(0, session.correctCount)
            assertNull(session.lastAnswerCorrect)
            assertNull(session.result)
        }
    }

    @Test fun successAndBothIndependentFailureConditionsForEveryLevel() {
        for (level in EquationLevel.values()) {
            val minimum = EquationGameSession.settingsFor(level).minimumAnswers
            val passed = play(level, minimum, minimum)
            passed.expireTime()
            assertTrue(requireNotNull(passed.result).isSuccess)

            val tooFew = play(level, minimum - 1, minimum - 1)
            tooFew.expireTime()
            assertFalse(requireNotNull(tooFew.result).isSuccess)

            val inaccurate = play(level, minimum, (minimum * 80 - 1) / 100)
            inaccurate.expireTime()
            assertFalse(requireNotNull(inaccurate.result).isSuccess)
            assertEquals(minimum, requireNotNull(inaccurate.result).answeredCount)
        }
    }

    @Test fun accuracyIsComparedExactlyAndMinimumDoesNotEndTheSession() {
        for (level in EquationLevel.values()) {
            val exact = play(level, 5, 4)
            assertEquals(State.ANSWERED, exact.state)
            exact.nextQuestion(requireNotNull(exact.currentQuestion)).getOrThrow()
            assertEquals(State.QUESTION, exact.state)
            assertNull(exact.result)
            exact.expireTime()
            assertTrue(requireNotNull(exact.result).isSuccess)
            // Issued sixth question was not answered and does not enter the denominator.
            assertEquals(5, requireNotNull(exact.result).answeredCount)

            val below = play(level, 19, 15) // 78.947...%, not 80%
            below.expireTime()
            assertFalse(requireNotNull(below.result).isSuccess)

            val above = play(level, 6, 5) // 83.333...%
            above.expireTime()
            assertTrue(requireNotNull(above.result).isSuccess)

            // 79/99 = 79.797...% must not become a success by rounding to the nearest percent.
            assertFalse(EquationGameSession.Result(level, 99, 79).isSuccess)
            assertTrue(EquationGameSession.Result(level, 100, 80).isSuccess)
        }
    }

    @Test fun nullInputDuplicateAnswerAndStaleQuestionNeverChangeCounters() {
        val session = start()
        val first = requireNotNull(session.currentQuestion)
        assertFalse(session.answer(first, null)) // empty, malformed or integer overflow at input boundary
        assertFalse(session.answer(first.copy(), solution(first))) // equal data is not the rendered token
        assertTrue(session.nextQuestion(first).isFailure) // no answer yet
        assertEquals(0, session.answeredCount)
        assertEquals(State.QUESTION, session.state)

        assertTrue(session.answer(first, solution(first)))
        assertEquals(true, session.lastAnswerCorrect)
        assertSame(first, session.currentQuestion) // no automatic transition/delay
        assertFalse(session.answer(first, solution(first)))
        assertFalse(session.answer(first, null))
        assertEquals(1, session.answeredCount)
        val second = session.nextQuestion(first).getOrThrow()
        assertSame(second, session.currentQuestion)
        assertNull(session.lastAnswerCorrect)
        assertFalse(session.answer(first, solution(first)))
        assertTrue(session.nextQuestion(first).isFailure)
        assertSame(second, session.currentQuestion)
        assertEquals(1, session.correctCount)

        // A representable integer is an answer, even when it cannot be the nonnegative solution.
        assertTrue(session.answer(second, Int.MIN_VALUE))
        assertEquals(false, session.lastAnswerCorrect)
        assertEquals(2, session.answeredCount)
        assertEquals(1, session.correctCount)
        assertFalse(session.answer(second, Int.MAX_VALUE))
    }

    @Test fun expiryBeforeAnswerFinishesWithNoAnswersAndIsIdempotent() {
        for (level in EquationLevel.values()) {
            val session = start(level)
            val first = requireNotNull(session.currentQuestion)
            session.expireTime()
            val result = requireNotNull(session.result)
            assertEquals(State.FINISHED, session.state)
            assertEquals(0, result.answeredCount)
            assertEquals(0, result.correctCount)
            assertFalse(result.isSuccess)
            assertNull(session.currentQuestion)
            assertFalse(session.answer(first, solution(first)))
            assertTrue(session.nextQuestion(first).isFailure)
            session.expireTime()
            assertEquals(result, session.result)
        }
    }

    @Test fun expiryAfterAcceptedAnswerRetainsItAndBlocksAdvancement() {
        val session = start()
        val question = requireNotNull(session.currentQuestion)
        assertTrue(session.answer(question, solution(question)))
        session.expireTime()
        assertEquals(1, session.answeredCount)
        assertEquals(1, session.correctCount)
        assertFalse(requireNotNull(session.result).isSuccess)
        assertFalse(session.answer(question, solution(question)))
        assertFalse(session.answer(question, null))
        assertTrue(session.nextQuestion(question).isFailure)
        assertNull(session.currentQuestion)
    }

    @Test fun fiftySequentialQuestionsAtEveryLevelPreserveGeneratorHistoryRules() {
        for (level in EquationLevel.values()) {
            val session = start(level)
            val history = mutableListOf<Equation>()
            repeat(50) { index ->
                val question = requireNotNull(session.currentQuestion)
                assertTrue(EquationValidator.isValid(question, history))
                history.add(question)
                assertTrue(session.answer(question, solution(question) + if (index % 2 == 0) 0 else 1))
                assertEquals(index + 1, session.answeredCount)
                if (index < 49) session.nextQuestion(question).getOrThrow()
            }
            session.expireTime()
            val result = requireNotNull(session.result)
            assertEquals(50, result.answeredCount)
            assertEquals(25, result.correctCount)
            assertFalse(result.isSuccess)
        }
    }

    @Test fun generationFailureIsExplicitAndDoesNotLoseOrDoubleCountAcceptedAnswer() {
        // Every attempt selects NORMAL_1, x=0, a=b=1. First is valid, subsequent exact repeats are not.
        val zeroRandom = object : Random() {
            override fun nextBits(bitCount: Int): Int = 0
        }
        val session = EquationGameSession.start(EquationLevel.NORMAL, zeroRandom, 8).getOrThrow()
        val first = requireNotNull(session.currentQuestion)
        assertTrue(session.answer(first, 0))
        repeat(2) {
            val failure = session.nextQuestion(first)
            assertTrue(failure.isFailure)
            assertTrue(failure.exceptionOrNull() is IllegalStateException)
            assertEquals(State.ANSWERED, session.state)
            assertSame(first, session.currentQuestion)
            assertEquals(1, session.answeredCount)
            assertEquals(1, session.correctCount)
            assertFalse(session.answer(first, 0))
            assertNull(session.result)
        }
        session.expireTime()
        assertTrue(session.nextQuestion(first).isFailure)
        assertEquals(1, requireNotNull(session.result).answeredCount)
    }

    @Test fun initialGenerationFailureDoesNotReturnAnIncompleteSession() {
        assertTrue(EquationGameSession.start(EquationLevel.TEST, Random(1), 0).isFailure)
    }
}
