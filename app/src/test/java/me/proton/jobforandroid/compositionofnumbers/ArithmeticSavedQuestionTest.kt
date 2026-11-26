package me.proton.jobforandroid.compositionofnumbers

import me.proton.jobforandroid.compositionofnumbers.domain.entity.Question
import me.proton.jobforandroid.compositionofnumbers.presentation.decodeArithmeticQuestion
import me.proton.jobforandroid.compositionofnumbers.presentation.encodeArithmeticQuestion
import org.junit.Assert.*
import org.junit.Test

class ArithmeticSavedQuestionTest {
    @Test fun allOperationsAndPositionsPreserveDisplayedOptionsAndAnswer() {
        val questions = listOf(
            Question(9, 4, listOf(0, 5, 2, 3, 8, 9)),
            Question(9, 4, listOf(0, 5, 2, 3, 8, 9), Question.Operation.SUBTRACTION),
            Question(9, 4, listOf(0, 5, 2, 3, 8, 9), Question.Operation.SUBTRACTION, Question.UnknownPosition.RESULT)
        ) + Question.UnknownPosition.entries.flatMap { position ->
            listOf(
                Question(12, 3, listOf(0, 4, 12, 3, 8, 9), Question.Operation.MULTIPLICATION, position, 4),
                Question(12, 3, listOf(0, 4, 12, 3, 8, 9), Question.Operation.DIVISION, position, divisionQuotient = 4)
            )
        }
        questions.forEach { original ->
            val encoded = encodeArithmeticQuestion(original)
            val restored = decodeArithmeticQuestion(encoded.copyOf())
            assertEquals(original, restored)
            assertEquals(original.rightAnswer, restored.rightAnswer)
            assertNotSame(original, restored)
            encoded[6] = 100
            assertEquals(original.options, restored.options)
        }
    }

    @Test fun malformedTransportCannotProducePlayableQuestions() {
        val valid = encodeArithmeticQuestion(Question(9, 4, listOf(0, 5, 2, 3, 8, 9)))
        val invalid = listOf(
            valid.copyOf(11),
            valid.copyOf().apply { this[2] = 100 },
            valid.copyOf().apply { this[3] = -1 },
            valid.copyOf().apply { this[6] = 5 }, // duplicate option
            valid.copyOf().apply { this[7] = 6 }, // no correct option
            valid.copyOf().apply { this[1] = 10 }
        )
        invalid.forEach { record ->
            assertThrows(IllegalArgumentException::class.java) { decodeArithmeticQuestion(record) }
        }
    }
}
