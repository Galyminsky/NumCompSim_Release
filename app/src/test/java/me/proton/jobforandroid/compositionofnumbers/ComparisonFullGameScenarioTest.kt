package me.proton.jobforandroid.compositionofnumbers

import me.proton.jobforandroid.compositionofnumbers.data.ComparisonSessionDataSource
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonGameSession
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonLevel
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonOperation
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonQuestionValidator
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonSessionSettings
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonSessionMode
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonSign
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ComparisonFullGameScenarioTest {
    private val source = ComparisonSessionDataSource()
    private val sets by lazy {
        ComparisonLevel.entries.associateWith { source.generateQuestions(it, Random(3404)) }
    }

    private fun game(level: ComparisonLevel) = ComparisonGameSession(sets.getValue(level))

    private fun wrongSign(correct: ComparisonSign): ComparisonSign = when (correct) {
        ComparisonSign.LESS -> ComparisonSign.GREATER
        ComparisonSign.EQUAL, ComparisonSign.GREATER -> ComparisonSign.LESS
    }

    private fun answer(session: ComparisonGameSession, correct: Boolean) {
        val question = requireNotNull(session.currentQuestion)
        val sign = if (correct) question.correctSign else wrongSign(question.correctSign)
        session.answer(sign)
    }

    @Test
    fun generatedFullSessionsEndAtMaximumForEveryLevel() {
        for (level in ComparisonLevel.entries) {
            val settings = ComparisonSessionSettings.forLevel(level)
            val generated = sets.getValue(level)
            assertEquals(settings.maximumAnswers, generated.size)
            assertTrue(generated.all { it.level == level && ComparisonQuestionValidator.isValid(it) })
            val session = game(level)
            generated.forEachIndexed { index, question ->
                assertEquals(ComparisonGameSession.State.QUESTION, session.state)
                assertEquals(question, session.currentQuestion)
                answer(session, true)
                assertEquals(index + 1, session.answeredCount)
                assertEquals(ComparisonGameSession.State.FEEDBACK, session.state)
                session.finishFeedback()
            }
            assertEquals(ComparisonGameSession.State.FINISHED, session.state)
            assertEquals(settings.maximumAnswers, session.result?.answeredCount)
            assertEquals(settings.maximumAnswers, session.result?.correctCount)
            assertTrue(requireNotNull(session.result).isSuccess)
            assertNull(session.currentQuestion)
        }
    }

    @Test
    fun allWrongAnswersReachMaximumButFail() {
        for (level in ComparisonLevel.entries) {
            val session = game(level)
            repeat(ComparisonSessionSettings.forLevel(level).maximumAnswers) {
                answer(session, false)
                assertEquals(false, session.lastAnswerCorrect)
                session.finishFeedback()
            }
            assertEquals(ComparisonGameSession.State.FINISHED, session.state)
            assertEquals(0, session.result?.correctCount)
            assertFalse(requireNotNull(session.result).isSuccess)
            assertThrows(IllegalStateException::class.java) { session.answer(ComparisonSign.LESS) }
        }
    }

    @Test
    fun mixedAnswersRespectExactPassingBoundaryAndMinimum() {
        val cases = listOf(
            Triple(ComparisonLevel.TEST, 5, 3),
            Triple(ComparisonLevel.EASY, 20, 14),
            Triple(ComparisonLevel.NORMAL, 12, 9),
            Triple(ComparisonLevel.HARD, 10, 8)
        )
        for ((level, answered, passingCorrect) in cases) {
            for (correctCount in listOf(passingCorrect - 1, passingCorrect)) {
                val session = game(level)
                repeat(answered) { index ->
                    answer(session, index < correctCount)
                    session.finishFeedback()
                }
                assertEquals(ComparisonGameSession.State.QUESTION, session.state)
                assertNull(session.result)
                session.expireTime()
                val result = requireNotNull(session.result)
                assertEquals(answered, result.answeredCount)
                assertEquals(correctCount, result.correctCount)
                assertEquals(correctCount == passingCorrect, result.isSuccess)
            }
            val minimum = ComparisonSessionSettings.forLevel(level).minimumAnswers
            val belowMinimum = game(level)
            repeat(minimum - 1) {
                answer(belowMinimum, true)
                belowMinimum.finishFeedback()
            }
            belowMinimum.expireTime()
            assertFalse(requireNotNull(belowMinimum.result).isSuccess)
        }
    }

    @Test
    fun expiryBeforeAnswerExcludesDisplayedQuestion() {
        for (level in ComparisonLevel.entries) {
            val session = game(level)
            assertEquals(sets.getValue(level).first(), session.currentQuestion)
            session.expireTime()
            assertEquals(ComparisonGameSession.State.FINISHED, session.state)
            assertEquals(0, session.result?.answeredCount)
            assertEquals(0, session.result?.accuracyPercent)
            assertFalse(requireNotNull(session.result).isSuccess)
            assertNull(session.currentQuestion)
            assertThrows(IllegalStateException::class.java) { session.answer(ComparisonSign.LESS) }
        }
    }

    @Test
    fun expiryDuringFeedbackKeepsAnswerAndWaitsForFeedback() {
        for (level in ComparisonLevel.entries) {
            val session = game(level)
            val first = session.currentQuestion
            answer(session, true)
            session.expireTime()
            assertEquals(ComparisonGameSession.State.FEEDBACK, session.state)
            assertEquals(first, session.currentQuestion)
            assertEquals(1, session.answeredCount)
            assertEquals(1, session.correctCount)
            assertNull(session.result)
            assertThrows(IllegalStateException::class.java) { session.answer(ComparisonSign.EQUAL) }
            session.finishFeedback()
            assertEquals(ComparisonGameSession.State.FINISHED, session.state)
            assertEquals(1, session.result?.answeredCount)
            assertEquals(1, session.result?.correctCount)
            assertNull(session.currentQuestion)
            assertThrows(IllegalStateException::class.java) { session.answer(ComparisonSign.EQUAL) }
        }
    }

    @Test
    fun duplicateAnswerCannotAdvanceBeforeFeedback() {
        for (level in ComparisonLevel.entries) {
            val session = game(level)
            val first = session.currentQuestion
            answer(session, false)
            assertThrows(IllegalStateException::class.java) { answer(session, true) }
            assertEquals(1, session.answeredCount)
            assertEquals(0, session.correctCount)
            assertEquals(first, session.currentQuestion)
            assertNull(session.result)
            session.finishFeedback()
            assertEquals(sets.getValue(level)[1], session.currentQuestion)
        }
    }

    @Test
    fun sequentialDataRequestsCreateIndependentSessions() {
        for (level in ComparisonLevel.entries) {
            val firstSet = source.generateQuestions(level, Random(77))
            val secondSet = source.generateQuestions(level, Random(77))
            assertNotSame(firstSet, secondSet)
            assertEquals(firstSet, secondSet)
            val first = ComparisonGameSession(firstSet)
            val second = ComparisonGameSession(secondSet)
            answer(first, true)
            first.finishFeedback()
            first.expireTime()
            assertEquals(ComparisonGameSession.State.FINISHED, first.state)
            assertEquals(ComparisonGameSession.State.QUESTION, second.state)
            assertEquals(0, second.answeredCount)
            assertNull(second.result)
            assertEquals(secondSet.first(), second.currentQuestion)
        }
    }

    @Test fun fiftySeedUntimedSessionsHaveValidMathAndReportSignStatistics() {
        fun evaluate(side: ComparisonSide, context: String): Long = when (side) {
            is ComparisonSide.Number -> side.value.toLong()
            is ComparisonSide.Expression -> {
                val first = side.firstOperand.toLong()
                val second = side.secondOperand.toLong()
                when (side.operation) {
                    ComparisonOperation.ADDITION -> first + second
                    ComparisonOperation.SUBTRACTION -> first - second
                    ComparisonOperation.MULTIPLICATION -> first * second
                    ComparisonOperation.DIVISION -> {
                        assertTrue(context, second != 0L)
                        assertEquals(context, 0L, first % second)
                        first / second
                    }
                }
            }
        }
        for ((level, count) in listOf(ComparisonLevel.TEST to 5, ComparisonLevel.EASY to 15,
            ComparisonLevel.NORMAL to 12, ComparisonLevel.HARD to 10)) {
            val signCounts = IntArray(3)
            val sessionsWithout = IntArray(3)
            var maximumRun = 0
            for (seed in 0 until 50) {
                val context = "$level seed=$seed"
                val generated = source.generateQuestions(level, Random(seed))
                val session = ComparisonGameSession(generated, ComparisonSessionMode.UNTIMED)
                val inSession = IntArray(3)
                var previous: ComparisonSign? = null
                var run = 0
                repeat(count) { index ->
                    assertEquals(context, ComparisonGameSession.State.QUESTION, session.state)
                    val question = requireNotNull(session.currentQuestion)
                    assertEquals(context, level, question.level)
                    val left = evaluate(question.left, context)
                    val right = evaluate(question.right, context)
                    assertEquals(context, left, question.leftValue.toLong())
                    assertEquals(context, right, question.rightValue.toLong())
                    val expectedSign = when {
                        left < right -> ComparisonSign.LESS
                        left > right -> ComparisonSign.GREATER
                        else -> ComparisonSign.EQUAL
                    }
                    assertEquals(context, expectedSign, question.correctSign)
                    signCounts[expectedSign.ordinal]++
                    inSession[expectedSign.ordinal]++
                    run = if (previous == expectedSign) run + 1 else 1
                    previous = expectedSign
                    maximumRun = maxOf(maximumRun, run)
                    session.answer(expectedSign)
                    assertEquals(context, index + 1, session.answeredCount)
                    assertNull(context, session.result)
                    session.finishFeedback()
                    assertEquals(context, if (index == count - 1)
                        ComparisonGameSession.State.FINISHED else ComparisonGameSession.State.QUESTION,
                        session.state)
                }
                val result = requireNotNull(session.result)
                assertEquals(context, count, result.answeredCount)
                assertEquals(context, count, result.correctCount)
                assertNull(context, session.currentQuestion)
                for (sign in ComparisonSign.entries) {
                    if (inSession[sign.ordinal] == 0) sessionsWithout[sign.ordinal]++
                }
            }
            // Diagnostics only: no approved quotas, presence requirements or run limits exist.
            println("[T9] level=$level seeds=0..49 sessions=50 answers=${count * 50}")
            val symbols = listOf("<", "=", ">")
            for (sign in ComparisonSign.entries) {
                val index = sign.ordinal
                println(String.format(java.util.Locale.ROOT,
                    "[T9] level=%s sign=%s count=%d percent=%.2f%% sessionsWithout=%d/50 percentWithout=%.2f%%",
                    level, symbols[index], signCounts[index], signCounts[index] * 100.0 / (count * 50),
                    sessionsWithout[index], sessionsWithout[index] * 100.0 / 50))
            }
            println("[T9] level=$level maximumRun=$maximumRun")
        }
    }

    @Test fun untimedResultsCoverEveryCorrectCountAtEveryLevel() {
        // Approved fixed-set lengths and passing counts, independent of production settings.
        val cases = listOf(
            Triple(ComparisonLevel.TEST, 5, 3),
            Triple(ComparisonLevel.EASY, 15, 11),
            Triple(ComparisonLevel.NORMAL, 12, 9),
            Triple(ComparisonLevel.HARD, 10, 8)
        )
        for ((level, count, passingCorrect) in cases) {
            val questions = sets.getValue(level)
            for (correctCount in 0..count) {
                val context = "$level C=$correctCount/$count"
                val session = ComparisonGameSession(questions, ComparisonSessionMode.UNTIMED)
                repeat(count) { index ->
                    assertEquals(context, ComparisonGameSession.State.QUESTION, session.state)
                    assertNull(context, session.result)
                    val question = requireNotNull(session.currentQuestion)
                    val correct = index < correctCount
                    answer(session, correct)
                    assertEquals(context, index + 1, session.answeredCount)
                    assertEquals(context, minOf(index + 1, correctCount), session.correctCount)
                    assertEquals(context, correct, session.lastAnswerCorrect)
                    assertEquals(context, ComparisonGameSession.State.FEEDBACK, session.state)
                    assertTrue(context, question === session.currentQuestion)
                    assertNull(context, session.result)
                    session.finishFeedback()
                    assertEquals(context, if (index == count - 1)
                        ComparisonGameSession.State.FINISHED else ComparisonGameSession.State.QUESTION,
                        session.state)
                }
                val result = requireNotNull(session.result)
                assertEquals(context, count, result.answeredCount)
                assertEquals(context, correctCount, result.correctCount)
                assertEquals(context, correctCount >= passingCorrect, result.isSuccess)
                assertNull(context, session.currentQuestion)
            }
        }
    }

    @Test fun untimedGeneratedPrefixesRespectTheExistingAccuracyBoundaries() {
        val boundaries = listOf(
            ComparisonLevel.TEST to 3, ComparisonLevel.EASY to 11,
            ComparisonLevel.NORMAL to 9, ComparisonLevel.HARD to 8
        )
        for ((level, passingCorrect) in boundaries) {
            val fullSet = sets.getValue(level)
            val originalOrder = fullSet.toList()
            val settings = ComparisonSessionSettings.forLevel(level)
            assertEquals(settings.maximumAnswers, fullSet.size)
            for (correctCount in listOf(passingCorrect - 1, passingCorrect, settings.untimedQuestionCount)) {
                val session = ComparisonGameSession(fullSet, ComparisonSessionMode.UNTIMED)
                repeat(settings.untimedQuestionCount) { index ->
                    assertEquals(originalOrder[index], session.currentQuestion)
                    answer(session, index < correctCount)
                    assertNull(session.result)
                    session.finishFeedback()
                }
                assertEquals(ComparisonGameSession.State.FINISHED, session.state)
                assertEquals(settings.untimedQuestionCount, session.result?.answeredCount)
                assertEquals(correctCount, session.result?.correctCount)
                assertEquals(correctCount >= passingCorrect, requireNotNull(session.result).isSuccess)
                assertNull(session.currentQuestion)
                assertEquals(originalOrder, fullSet)
            }
            // Starting timed play from the same set still exposes its complete original length/order.
            val timed = ComparisonGameSession(fullSet)
            originalOrder.forEach { question ->
                assertEquals(question, timed.currentQuestion)
                answer(timed, true)
                timed.finishFeedback()
            }
            assertEquals(settings.maximumAnswers, timed.result?.answeredCount)
        }
    }
}
