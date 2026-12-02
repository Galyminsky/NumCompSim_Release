package me.proton.jobforandroid.compositionofnumbers

import me.proton.jobforandroid.compositionofnumbers.data.ComparisonSessionDataSource
import me.proton.jobforandroid.compositionofnumbers.domain.entity.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** Pure domain replay only; actual Fragment/Bundle/Parcel scenarios live in ComparisonGameLifecycleInstrumentedTest. */
class ComparisonSavedStateTest {
    @Test fun domainReplayPreservesCountersQuestionAndPendingFeedbackForBothModes() {
        for (level in ComparisonLevel.entries) for (mode in ComparisonSessionMode.entries) {
            val questions = ComparisonSessionDataSource().generateQuestions(level, Random(3404))
            val first = ComparisonGameSession(questions, mode)
            val replayed = ComparisonGameSession(questions, mode)
            for (session in listOf(first, replayed)) {
                session.answer(questions[0].correctSign)
                session.finishFeedback()
                val wrong = ComparisonSign.entries.first { it != questions[1].correctSign }
                session.answer(wrong)
            }
            assertEquals(2, replayed.answeredCount)
            assertEquals(1, replayed.correctCount)
            assertEquals(ComparisonGameSession.State.FEEDBACK, replayed.state)
            assertEquals(first.currentQuestion, replayed.currentQuestion)
            assertEquals(first.lastAnswerCorrect, replayed.lastAnswerCorrect)
            assertNull(replayed.result)
            assertThrows(IllegalStateException::class.java) { replayed.answer(ComparisonSign.LESS) }
            replayed.finishFeedback()
            assertEquals(ComparisonGameSession.State.QUESTION, replayed.state)
            assertEquals(questions[2], replayed.currentQuestion)
            assertEquals(2, replayed.answeredCount)
        }
    }

    @Test fun untimedFinalFeedbackAndExpiryRemainIndependentOfAndroidScheduling() {
        for (level in ComparisonLevel.entries) {
            val questions = ComparisonSessionDataSource().generateQuestions(level, Random(3404))
            val session = ComparisonGameSession(questions, ComparisonSessionMode.UNTIMED)
            val limit = ComparisonSessionSettings.forLevel(level).untimedQuestionCount
            repeat(limit) { index ->
                session.expireTime()
                assertEquals(ComparisonGameSession.State.QUESTION, session.state)
                session.answer(questions[index].correctSign)
                assertNull(session.result)
                session.expireTime()
                assertEquals(ComparisonGameSession.State.FEEDBACK, session.state)
                session.finishFeedback()
            }
            assertEquals(limit, session.result?.answeredCount)
            assertTrue(requireNotNull(session.result).isSuccess)
            assertNull(session.currentQuestion)
            assertThrows(IllegalStateException::class.java) { session.answer(ComparisonSign.LESS) }
        }
    }
}
