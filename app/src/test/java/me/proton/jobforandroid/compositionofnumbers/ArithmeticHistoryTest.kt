package me.proton.jobforandroid.compositionofnumbers

import me.proton.jobforandroid.compositionofnumbers.data.GameRepositoryImpl
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ArithmeticHistory
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Level
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Question
import me.proton.jobforandroid.compositionofnumbers.presentation.decodeArithmeticQuestion
import me.proton.jobforandroid.compositionofnumbers.presentation.encodeArithmeticQuestion
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class ArithmeticHistoryTest {
    @Test fun depthIsPerLevelAndTheOldestPresentedFactExpires() {
        for ((level, depth) in mapOf(Level.TEST to 2, Level.EASY to 3, Level.NORMAL to 4, Level.HARD to 4)) {
            val history = ArithmeticHistory(level, Question.Operation.ADDITION)
            assertEquals(depth, history.depth)
            val first = q(Question.Operation.ADDITION, 0, 0)
            history.recordPresented(first)
            for (value in 1 until depth) history.recordPresented(q(Question.Operation.ADDITION, 0, value))
            assertFalse(history.permits(first))
            history.recordPresented(q(Question.Operation.ADDITION, 0, depth))
            assertTrue(history.permits(first))
            assertEquals(depth, history.size)
        }
    }

    @Test fun commutativeFactsIgnoreOrientationAndAllFactsIgnoreUnknownPosition() {
        for (operation in Question.Operation.entries) {
            val history = ArithmeticHistory(Level.TEST, operation)
            val shown = q(operation, if (operation == Question.Operation.SUBTRACTION) 5 else 2, 3)
            history.recordPresented(shown)
            if (operation == Question.Operation.ADDITION || operation == Question.Operation.MULTIPLICATION) {
                assertFalse(history.permits(q(operation, 3, 2)))
            }
            if (operation != Question.Operation.ADDITION) {
                assertFalse(history.permits(q(operation, shownFact(shown).first, shownFact(shown).second,
                    Question.UnknownPosition.RESULT)))
            }
        }
        val subtraction = ArithmeticHistory(Level.TEST, Question.Operation.SUBTRACTION)
        subtraction.recordPresented(q(Question.Operation.SUBTRACTION, 5, 2))
        assertTrue(subtraction.permits(q(Question.Operation.SUBTRACTION, 5, 3)))
        val division = ArithmeticHistory(Level.TEST, Question.Operation.DIVISION)
        division.recordPresented(q(Question.Operation.DIVISION, 2, 3))
        assertTrue(division.permits(q(Question.Operation.DIVISION, 3, 2)))
    }

    @Test fun twoEqualAnswersOnDifferentFactsForbidAThirdEqualAnswer() {
        val history = ArithmeticHistory(Level.TEST, Question.Operation.ADDITION)
        history.recordPresented(q(Question.Operation.ADDITION, 2, 1))
        history.recordPresented(q(Question.Operation.ADDITION, 3, 1))
        assertFalse(history.permits(q(Question.Operation.ADDITION, 4, 1)))
        assertTrue(history.permits(q(Question.Operation.ADDITION, 1, 4)))
    }

    @Test fun exhaustedOneCategoryUsesBasicWithoutRelaxingEitherConstraint() {
        for (missingResult in listOf(false, true)) {
            val history = ArithmeticHistory(Level.TEST, Question.Operation.MULTIPLICATION)
            history.recordPresented(q(Question.Operation.MULTIPLICATION, 2, 1))
            history.recordPresented(q(Question.Operation.MULTIPLICATION, 3, 1))
            val before = history.snapshot()
            val next = generate(Level.TEST, Question.Operation.MULTIPLICATION, history, draws(0, missingResult))
            assertTrue(next.firstOperand > 1 && next.secondOperand > 1)
            assertTrue(history.permits(next))
            assertNotEquals(1, next.rightAnswer)
            // Generating a candidate must never register it as presented.
            assertArrayEquals(before, history.snapshot())
        }
        val division = ArithmeticHistory(Level.TEST, Question.Operation.DIVISION)
        division.recordPresented(q(Question.Operation.DIVISION, 2, 1, Question.UnknownPosition.RESULT))
        division.recordPresented(q(Question.Operation.DIVISION, 3, 1, Question.UnknownPosition.RESULT))
        val next = generate(Level.TEST, Question.Operation.DIVISION, division, draws(0, false))
        assertTrue(next.secondOperand > 1 && next.result > 1)
        assertTrue(division.permits(next))
    }

    @Test fun restorePreservesTailAndAnswersWithoutReregisteringTheCurrentQuestion() {
        for (operation in Question.Operation.entries) {
            val original = ArithmeticHistory(Level.EASY, operation)
            val random = Random(5500 + operation.ordinal)
            repeat(8) { original.recordPresented(generate(Level.EASY, operation, original, random)) }
            val current = generate(Level.EASY, operation, original, random)
            original.recordPresented(current)
            val snapshot = original.snapshot()
            val reconstructed = ArithmeticHistory.restore(Level.EASY, operation, snapshot.copyOf())
            val transportedCurrent = decodeArithmeticQuestion(encodeArithmeticQuestion(current))
            reconstructed.attachRestoredPresented(transportedCurrent)
            assertFalse(reconstructed.recordPresented(transportedCurrent))
            assertArrayEquals(snapshot, reconstructed.snapshot())
            val pending = generate(Level.EASY, operation, reconstructed, random)
            assertFalse(reconstructed.wasPresented(pending))
            assertArrayEquals(snapshot, reconstructed.snapshot())
            reconstructed.recordPresented(pending)
            assertTrue(reconstructed.wasPresented(pending))
            assertFalse(reconstructed.permits(pending))
            assertArrayEquals(snapshot, original.snapshot())
        }
    }

    @Test fun newGamesAndRepositoryCallsCannotLeakOrMutateHistory() {
        for (operation in Question.Operation.entries) {
            val first = ArithmeticHistory(Level.TEST, operation)
            val shown = generate(Level.TEST, operation, first, Random(17))
            first.recordPresented(shown)
            val second = ArithmeticHistory(Level.TEST, operation)
            assertEquals(0, second.size)
            assertTrue(second.permits(shown))
            val before = first.snapshot()
            repeat(8) { generate(Level.TEST, operation, first, Random(it)) }
            assertArrayEquals(before, first.snapshot())
            assertEquals(0, second.size)
        }
    }

    @Test fun invalidOrForeignHistoryIsRejectedInsteadOfSilentlyIgnored() {
        val h = ArithmeticHistory(Level.TEST, Question.Operation.ADDITION)
        assertThrows(IllegalArgumentException::class.java) {
            GameRepositoryImpl.generateDivisionQuestion(Level.TEST, 6, Random(1), h)
        }
        assertThrows(IllegalArgumentException::class.java) {
            GameRepositoryImpl.generateQuestion(Level.EASY, 6, Random(1), h)
        }
        for (bad in listOf(intArrayOf(), intArrayOf(9), intArrayOf(1, 0),
            intArrayOf(1, 0, 1, 1, 0, 1, 1), intArrayOf(1, 1, 0, 0))) {
            assertThrows(IllegalArgumentException::class.java) {
                ArithmeticHistory.restore(Level.TEST, Question.Operation.ADDITION, bad)
            }
        }
    }

    @Test fun everyLegalTwoQuestionTestHistoryHasASuccessorForEveryCategoryAndFormat() {
        for (operation in Question.Operation.entries) {
            val candidates = questions(Level.TEST, operation)
            val rolls = if (operation == Question.Operation.ADDITION || operation == Question.Operation.SUBTRACTION)
                listOf(0, 30, 60) else listOf(0, 40)
            for (first in candidates) for (second in candidates) {
                val history = ArithmeticHistory(Level.TEST, operation)
                history.recordPresented(first)
                if (!history.permits(second)) continue
                history.recordPresented(second)
                for (roll in rolls) for (missingResult in listOf(false, true)) {
                    val next = generate(Level.TEST, operation, history, draws(roll, missingResult))
                    assertTrue("$operation after $first / $second", history.permits(next))
                    assertTrue(next.options.distinct().size == 6 && next.options.count { it == next.rightAnswer } == 1)
                }
            }
        }
    }

    @Test fun constantRandomBitsStillTerminateOnEveryOperationAndLevel() {
        for (level in Level.entries) for (operation in Question.Operation.entries) {
            val history = ArithmeticHistory(level, operation)
            val random = object : Random() { override fun nextBits(bitCount: Int) = 0 }
            repeat(100) {
                val next = generate(level, operation, history, random)
                assertTrue(history.permits(next))
                history.recordPresented(next)
            }
        }
    }

    @Test fun twentyThousandPresentedQuestionsPerOperationAndLevelReportCategoryDriftAndObeyAllConstraints() {
        for (level in Level.entries) for (operation in Question.Operation.entries) {
            val history = ArithmeticHistory(level, operation)
            val random = ProposalRandom(55000 + level.ordinal * 10 + operation.ordinal)
            val weights = if (operation == Question.Operation.ADDITION || operation == Question.Operation.SUBTRACTION)
                when (level) {
                    Level.TEST -> listOf(30, 30, 40); Level.EASY -> listOf(15, 20, 65)
                    Level.NORMAL -> listOf(10, 15, 75); Level.HARD -> listOf(5, 10, 85)
                } else when (level) {
                    Level.TEST -> listOf(40, 60); Level.EASY -> listOf(25, 75)
                    Level.NORMAL -> listOf(15, 85); Level.HARD -> listOf(10, 90)
                }
            val proposed = IntArray(weights.size)
            val observed = IntArray(weights.size)
            val candidates = questions(level, operation).groupBy(::category)
            val tail = ArrayList<String>()
            var lastAnswer: Int? = null
            var streak = 0
            var fallbackCount = 0
            var resultFormats = 0
            repeat(20_000) {
                random.proposal = null
                val next = generate(level, operation, history, random)
                val roll = requireNotNull(random.proposal)
                var end = 0
                val proposalCategory = weights.indices.first { end += weights[it]; roll < end }
                val actualCategory = category(next)
                proposed[proposalCategory]++
                observed[actualCategory]++
                if (next.unknownPosition == Question.UnknownPosition.RESULT) resultFormats++
                if (proposalCategory != actualCategory) {
                    fallbackCount++
                    assertTrue("$level/$operation fallback from a nonempty category", candidates.getValue(proposalCategory)
                        .none { it.unknownPosition == next.unknownPosition && history.permits(it) })
                }
                val key = key(next)
                assertFalse("$level/$operation repeats $key", key in tail)
                if (lastAnswer == next.rightAnswer) streak++ else { lastAnswer = next.rightAnswer; streak = 1 }
                assertTrue("$level/$operation third equal answer", streak <= 2)
                assertTrue(history.permits(next))
                history.recordPresented(next)
                tail.add(key)
                if (tail.size > history.depth) tail.removeAt(0)
            }
            for (i in weights.indices) {
                assertEquals("$level/$operation proposal category=$i", weights[i].toDouble(), proposed[i] / 200.0, 2.0)
                // Only explicit category exhaustion may move output away from the sampled weights.
                assertTrue(abs(observed[i] - proposed[i]) <= fallbackCount)
            }
            assertEquals(20_000, observed.sum())
            if (operation != Question.Operation.ADDITION) assertEquals(50.0, resultFormats / 200.0, 2.0)
            println("Arithmetic history $level/$operation n=20000 proposed=${proposed.toList()} " +
                "observed=${observed.toList()} percentages=${observed.map { it / 200.0 }} " +
                "fallback=$fallbackCount resultFormats=$resultFormats")
        }
    }

    private fun generate(level: Level, op: Question.Operation, h: ArithmeticHistory, random: Random): Question = when (op) {
        Question.Operation.ADDITION -> GameRepositoryImpl.generateQuestion(level, 6, random, h)
        Question.Operation.SUBTRACTION -> GameRepositoryImpl.generateSubtractionQuestion(level, 6, random, h)
        Question.Operation.MULTIPLICATION -> GameRepositoryImpl.generateMultiplicationQuestion(level, 6, random, h)
        Question.Operation.DIVISION -> GameRepositoryImpl.generateDivisionQuestion(level, 6, random, h)
    }

    private fun q(op: Question.Operation, a: Int, b: Int,
                  position: Question.UnknownPosition = Question.UnknownPosition.SECOND_OPERAND): Question = when (op) {
        Question.Operation.ADDITION -> Question(a + b, a, emptyList())
        Question.Operation.SUBTRACTION -> Question(a, if (position == Question.UnknownPosition.RESULT) b else a - b,
            emptyList(), op, position)
        Question.Operation.MULTIPLICATION -> Question(a * b, a, emptyList(), op, position, b)
        Question.Operation.DIVISION -> Question(a * b, a, emptyList(), op, position, divisionQuotient = b)
    }

    private fun questions(level: Level, op: Question.Operation): List<Question> = buildList {
        val max = if (op == Question.Operation.ADDITION || op == Question.Operation.SUBTRACTION)
            when (level) { Level.TEST, Level.EASY -> 10; Level.NORMAL -> 20; Level.HARD -> 30 }
            else when (level) { Level.TEST -> 3; Level.EASY -> 5; Level.NORMAL -> 10; Level.HARD -> 12 }
        for (a in 0..max) for (b in 0..max) {
            val valid = when (op) {
                Question.Operation.ADDITION -> a + b <= max
                Question.Operation.SUBTRACTION -> b <= a
                else -> a > 0 && b > 0
            }
            if (valid) {
                add(q(op, a, b))
                if (op != Question.Operation.ADDITION) add(q(op, a, b, Question.UnknownPosition.RESULT))
            }
        }
    }

    private fun shownFact(q: Question): Pair<Int, Int> = if (q.operation == Question.Operation.DIVISION)
        q.secondOperand to q.result else q.firstOperand to q.secondOperand

    private fun key(q: Question): String {
        val (a, b) = shownFact(q)
        return if (q.operation == Question.Operation.ADDITION || q.operation == Question.Operation.MULTIPLICATION)
            "${minOf(a, b)}:${maxOf(a, b)}" else "$a:$b"
    }

    private fun category(q: Question): Int = when (q.operation) {
        Question.Operation.ADDITION -> if (q.firstOperand == 0 || q.secondOperand == 0) 0
            else if (q.firstOperand == 1 || q.secondOperand == 1) 1 else 2
        Question.Operation.SUBTRACTION -> if (q.firstOperand == 0 || q.secondOperand == 0 || q.result == 0) 0
            else if (q.firstOperand == 1 || q.secondOperand == 1 || q.result == 1) 1 else 2
        Question.Operation.MULTIPLICATION -> if (q.firstOperand == 1 || q.secondOperand == 1) 0 else 1
        Question.Operation.DIVISION -> if (q.secondOperand == 1 || q.result == 1) 0 else 1
    }

    private fun draws(roll: Int, result: Boolean): Random = object : Random() {
        private var first = true
        override fun nextBits(bitCount: Int) = 0
        override fun nextInt(until: Int): Int = if (first) { first = false; assertEquals(100, until); roll } else 0
        override fun nextBoolean() = result
    }

    private class ProposalRandom(seed: Int) : Random() {
        private val delegate = Random(seed)
        var proposal: Int? = null
        override fun nextBits(bitCount: Int) = delegate.nextBits(bitCount)
        override fun nextInt(until: Int): Int {
            val value = delegate.nextInt(until)
            if (proposal == null) { assertEquals(100, until); proposal = value }
            return value
        }
    }
}
