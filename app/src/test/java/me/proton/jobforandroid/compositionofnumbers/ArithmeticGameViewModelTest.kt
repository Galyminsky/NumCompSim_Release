package me.proton.jobforandroid.compositionofnumbers

import me.proton.jobforandroid.compositionofnumbers.data.GameRepositoryImpl
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ArithmeticSessionMode
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Level
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Question
import me.proton.jobforandroid.compositionofnumbers.presentation.calculatePercentOfRightAnswers
import me.proton.jobforandroid.compositionofnumbers.presentation.canAcceptArithmeticAnswer
import org.junit.Assert.*
import org.junit.Test

/** Pure decisions only. Actual ViewModel/Bundle/timer scenarios live in ArithmeticSavedStateInstrumentedTest. */
class ArithmeticGameViewModelTest {
    @Test fun acceptanceKeepsIdentityAndFinishedGuardsInBothModes() {
        val question = Question(8, 5, listOf(0, 1, 2, 3, 4, 5))
        for (mode in ArithmeticSessionMode.entries) for (now in listOf(999L, 1_000L, 86_400_000L)) {
            assertEquals(mode == ArithmeticSessionMode.UNTIMED || now < 1_000,
                canAcceptArithmeticAnswer(question, question, false, now, 1_000, mode))
            assertFalse(canAcceptArithmeticAnswer(question, question, true, now, 1_000, mode))
            assertFalse(canAcceptArithmeticAnswer(question, question.copy(), false, now, 1_000, mode))
            assertFalse(canAcceptArithmeticAnswer(question, null, false, now, 1_000, mode))
        }
    }

    @Test fun configuredUntimedBoundariesRetainCountAndAccuracyRequirements() {
        val cases = listOf(Triple(Level.TEST, 6, 3), Triple(Level.EASY, 14, 10),
            Triple(Level.NORMAL, 25, 20), Triple(Level.HARD, 33, 30))
        for ((level, count, passing) in cases) {
            val settings = GameRepositoryImpl.getGameSettings(level)
            assertEquals(count, settings.untimedQuestionCount)
            assertTrue(passing >= settings.minCountOfRightAnswers)
            assertTrue(calculatePercentOfRightAnswers(passing, count) >= settings.minPercentOfRightAnswers)
            assertTrue(passing - 1 < settings.minCountOfRightAnswers ||
                calculatePercentOfRightAnswers(passing - 1, count) < settings.minPercentOfRightAnswers)
        }
    }
}
