package me.proton.jobforandroid.compositionofnumbers

import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonCanonicalKey
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonLevel
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonOperation
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonQuestion
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonQuestionValidator
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonSide
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonSign
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.ComparisonBasicSessionGenerator
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.ComparisonDistance
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.ComparisonDistanceClassifier
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.ComparisonDistancePlanner
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.ComparisonSignPlanner
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.ComparisonDifficulty
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.ComparisonDifficultyClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ComparisonBasicSessionGeneratorTest {
    private fun generate(level: ComparisonLevel, seed: Int) =
        ComparisonBasicSessionGenerator.generate(level, Random(seed))

    private fun assertSession(level: ComparisonLevel, questions: List<ComparisonQuestion>) {
        val (size, equalCount, lessCount) = when (level) {
            ComparisonLevel.TEST -> Triple(24, 3, 10..11)
            ComparisonLevel.EASY -> Triple(45, 5, 20..20)
            ComparisonLevel.NORMAL -> Triple(36, 12, 12..12)
            ComparisonLevel.HARD -> Triple(30, 10, 10..10)
        }
        assertEquals(size, questions.size)
        assertTrue(questions.all { it.level == level && ComparisonQuestionValidator.isValid(it) })
        val less = questions.count { it.correctSign == ComparisonSign.LESS }
        assertEquals(equalCount, questions.count { it.correctSign == ComparisonSign.EQUAL })
        assertTrue(less in lessCount)
        assertEquals(size - equalCount - less, questions.count { it.correctSign == ComparisonSign.GREATER })
        assertTrue(questions.windowed(4).none { run -> run.all { it.correctSign == run.first().correctSign } })
        if (level == ComparisonLevel.NORMAL || level == ComparisonLevel.HARD) {
            val groups = questions.map { question ->
                val expressions = listOf(question.left, question.right).filterIsInstance<ComparisonSide.Expression>()
                if (level == ComparisonLevel.NORMAL) expressions.single().operation.name else {
                    val arithmetic = expressions.count { it.operation == ComparisonOperation.ADDITION ||
                        it.operation == ComparisonOperation.SUBTRACTION }
                    when (arithmetic) { 2 -> "ARITHMETIC"; 0 -> "TABULAR"; else -> "MIXED" }
                }
            }
            val groupCount = if (level == ComparisonLevel.NORMAL) 4 else 3
            assertTrue(groups.chunked(groupCount).all { it.size == groupCount && it.toSet().size == groupCount })
            assertTrue(groups.zipWithNext().none { (a, b) -> a == b })
        }
        val keys = questions.map(ComparisonCanonicalKey::of)
        assertEquals(questions.size, keys.toSet().size)
        val reversedKeys = questions.map { question ->
            ComparisonCanonicalKey.of(ComparisonQuestion(level, question.right, question.left))
        }
        assertEquals(keys, reversedKeys)
        for (question in questions) {
            val left = independentValue(question.left)
            val right = independentValue(question.right)
            assertEquals(left, question.leftValue.toLong())
            assertEquals(right, question.rightValue.toLong())
            val sign = when {
                left < right -> ComparisonSign.LESS
                left > right -> ComparisonSign.GREATER
                else -> ComparisonSign.EQUAL
            }
            assertEquals(sign, question.correctSign)
        }
    }

    private fun independentValue(side: ComparisonSide): Long = when (side) {
        is ComparisonSide.Number -> side.value.toLong()
        is ComparisonSide.Expression -> {
            val first = side.firstOperand.toLong()
            val second = side.secondOperand.toLong()
            when (side.operation) {
                ComparisonOperation.ADDITION -> first + second
                ComparisonOperation.SUBTRACTION -> first - second
                ComparisonOperation.MULTIPLICATION -> first * second
                ComparisonOperation.DIVISION -> {
                    assertTrue(second > 0 && first % second == 0L)
                    first / second
                }
            }
        }
    }

    private fun assertTestSession(questions: List<ComparisonQuestion>) {
        assertSession(ComparisonLevel.TEST, questions)
        assertTrue(questions.all { question ->
            question.left is ComparisonSide.Number && question.right is ComparisonSide.Number &&
                question.leftValue in 0..10 && question.rightValue in 0..10 &&
                ComparisonDistanceClassifier.classify(question) == null
        })
    }

    @Test fun testSessionIsCompleteValidBalancedAndUnique() {
        assertTestSession(generate(ComparisonLevel.TEST, 20261111))
    }

    private fun assertEasySession(questions: List<ComparisonQuestion>) {
        assertSession(ComparisonLevel.EASY, questions)
        val unequal = questions.filter { it.correctSign != ComparisonSign.EQUAL }
        assertEquals(40, unequal.size)
        assertEquals(12, unequal.count { ComparisonDistanceClassifier.classify(it) == ComparisonDistance.CLOSE })
        val medium = unequal.count { ComparisonDistanceClassifier.classify(it) == ComparisonDistance.MEDIUM }
        val far = unequal.count { ComparisonDistanceClassifier.classify(it) == ComparisonDistance.FAR }
        assertEquals(14, medium)
        assertEquals(14, far)
        assertTrue(questions.count { it.leftValue in 10..99 && it.rightValue in 10..99 } > questions.size / 2)
        assertTrue(questions.all { it.leftValue in 0..100 && it.rightValue in 0..100 })
    }

    @Test fun easySessionHasExactDistancesAndMostlyTwoDigitNumbers() {
        assertEasySession(generate(ComparisonLevel.EASY, 20261111))
    }

    @Test fun sameSeedReproducesCompleteSessionsAndDifferentSeedsChangeThem() {
        for (level in ComparisonLevel.entries) {
            assertEquals(generate(level, 42), generate(level, 42))
            assertNotEquals(generate(level, 42), generate(level, 43))
        }
    }

    @Test fun testAndEasyGeneratorsFollowSignAndDistancePlansForTheSameSeed() {
        val testVariants = HashSet<Int>()
        for (level in listOf(ComparisonLevel.TEST, ComparisonLevel.EASY)) for (seed in 0..100) {
            val random = Random(seed)
            val signs = ComparisonSignPlanner.plan(level, random)
            val distances = ComparisonDistancePlanner.plan(level, signs, random)
            val questions = generate(level, seed)
            assertEquals(signs, questions.map { it.correctSign })
            assertEquals(distances, questions.map { ComparisonDistanceClassifier.classify(it) })
            if (level == ComparisonLevel.TEST) testVariants.add(questions.count { it.correctSign == ComparisonSign.LESS })
        }
        assertEquals(setOf(10, 11), testVariants)
    }

    private fun assertNormalSession(questions: List<ComparisonQuestion>) {
        assertSession(ComparisonLevel.NORMAL, questions)
        assertTrue(questions.any { it.left is ComparisonSide.Expression })
        assertTrue(questions.any { it.right is ComparisonSide.Expression })
        val expressions = questions.map { question ->
            val expression = (question.left as? ComparisonSide.Expression)
                ?: question.right as ComparisonSide.Expression
            val number = (question.left as? ComparisonSide.Number)
                ?: question.right as ComparisonSide.Number
            val allowedNumber = if (expression.operation == ComparisonOperation.DIVISION) 2..18 else 2..100
            assertTrue(number.value in allowedNumber)
            assertTrue(expression.firstOperand > 0 && expression.secondOperand > 0 && expression.value > 0)
            when (expression.operation) {
                ComparisonOperation.ADDITION -> assertTrue(expression.value in 20..100)
                ComparisonOperation.SUBTRACTION ->
                    assertTrue(expression.firstOperand <= 100 && expression.value >= 2)
                ComparisonOperation.MULTIPLICATION ->
                    assertTrue(expression.firstOperand in 2..9 && expression.secondOperand in 2..9)
                ComparisonOperation.DIVISION ->
                    assertTrue(expression.secondOperand in 2..9 && expression.value in 2..9 &&
                        expression.firstOperand % expression.secondOperand == 0)
            }
            expression
        }
        for (operation in ComparisonOperation.entries) {
            assertEquals(9, expressions.count { it.operation == operation })
        }
        assertEquals(22, expressions.count {
            ComparisonDifficultyClassifier.classify(ComparisonLevel.NORMAL, it) == ComparisonDifficulty.COMPLEX
        })
        assertEquals(14, expressions.count {
            ComparisonDifficultyClassifier.classify(ComparisonLevel.NORMAL, it) == ComparisonDifficulty.ORDINARY
        })
        val unequal = questions.filter { it.correctSign != ComparisonSign.EQUAL }
        assertEquals(24, unequal.size)
        assertEquals(7, unequal.count { ComparisonDistanceClassifier.classify(it) == ComparisonDistance.CLOSE })
        assertEquals(setOf(8, 9), setOf(
            unequal.count { ComparisonDistanceClassifier.classify(it) == ComparisonDistance.MEDIUM },
            unequal.count { ComparisonDistanceClassifier.classify(it) == ComparisonDistance.FAR }
        ))
        assertTrue(questions.filter { it.correctSign == ComparisonSign.EQUAL }
            .all { ComparisonDistanceClassifier.classify(it) == null })
    }

    @Test fun normalSessionMeetsAllQuotasAndRanges() {
        assertNormalSession(generate(ComparisonLevel.NORMAL, 20261111))
    }

    private fun assertHardSession(questions: List<ComparisonQuestion>) {
        assertSession(ComparisonLevel.HARD, questions)
        val operations = questions.map { question ->
            val left = question.left as ComparisonSide.Expression
            val right = question.right as ComparisonSide.Expression
            assertNotEquals("HARD must compare structurally different expressions", left, right)
            val leftArithmetic = left.operation == ComparisonOperation.ADDITION ||
                left.operation == ComparisonOperation.SUBTRACTION
            val rightArithmetic = right.operation == ComparisonOperation.ADDITION ||
                right.operation == ComparisonOperation.SUBTRACTION
            for (expression in listOf(left, right)) {
                assertTrue(expression.firstOperand > 0 && expression.secondOperand > 0 && expression.value > 0)
                when (expression.operation) {
                    ComparisonOperation.ADDITION -> assertTrue(expression.value <= 1000)
                    ComparisonOperation.SUBTRACTION -> assertTrue(expression.firstOperand <= 1000)
                    ComparisonOperation.MULTIPLICATION -> assertTrue(
                        expression.firstOperand in 2..10 && expression.secondOperand in 2..10)
                    ComparisonOperation.DIVISION -> assertTrue(
                        expression.secondOperand in 2..10 && expression.value in 2..10 &&
                            expression.firstOperand % expression.secondOperand == 0)
                }
            }
            if (leftArithmetic && rightArithmetic) {
                for (expression in listOf(left, right)) {
                    when (expression.operation) {
                        ComparisonOperation.ADDITION -> assertTrue(
                            (expression.firstOperand in 100..999 || expression.secondOperand in 100..999) &&
                                expression.value in 100..1000)
                        ComparisonOperation.SUBTRACTION -> assertTrue(
                            expression.firstOperand in 100..1000 && expression.value in 100..999)
                        else -> error("Arithmetic group contains a tabular operation")
                    }
                }
            } else if (leftArithmetic != rightArithmetic) {
                val arithmetic = if (leftArithmetic) left else right
                val tabular = if (leftArithmetic) right else left
                val range = if (tabular.operation == ComparisonOperation.MULTIPLICATION) 2..100 else 2..20
                assertTrue(arithmetic.value in range)
            }
            when {
                leftArithmetic && rightArithmetic -> "ARITHMETIC"
                !leftArithmetic && !rightArithmetic -> "TABULAR"
                else -> "MIXED"
            }
        }
        assertEquals(10, operations.count { it == "ARITHMETIC" })
        assertEquals(10, operations.count { it == "TABULAR" })
        assertEquals(10, operations.count { it == "MIXED" })
        val expressions = questions.flatMap { listOf(
            it.left as ComparisonSide.Expression,
            it.right as ComparisonSide.Expression
        ) }
        assertEquals(60, expressions.size)
        assertEquals(42, expressions.count {
            ComparisonDifficultyClassifier.classify(ComparisonLevel.HARD, it) == ComparisonDifficulty.COMPLEX
        })
        assertEquals(18, expressions.count {
            ComparisonDifficultyClassifier.classify(ComparisonLevel.HARD, it) == ComparisonDifficulty.ORDINARY
        })
        val unequal = questions.filter { it.correctSign != ComparisonSign.EQUAL }
        assertEquals(20, unequal.size)
        assertEquals(6, unequal.count { ComparisonDistanceClassifier.classify(it) == ComparisonDistance.CLOSE })
        assertEquals(7, unequal.count { ComparisonDistanceClassifier.classify(it) == ComparisonDistance.MEDIUM })
        assertEquals(7, unequal.count { ComparisonDistanceClassifier.classify(it) == ComparisonDistance.FAR })
        assertTrue(questions.filter { it.correctSign == ComparisonSign.EQUAL }
            .all { ComparisonDistanceClassifier.classify(it) == null })
    }

    @Test fun hardSessionMeetsAllQuotasAndRanges() {
        assertHardSession(generate(ComparisonLevel.HARD, 20261111))
    }

    @Test fun hardStillContainsTenEqualitiesBetweenDifferentExpressions() {
        val questions = generate(ComparisonLevel.HARD, 42)
        assertHardSession(questions)
        val equalities = questions.filter { it.correctSign == ComparisonSign.EQUAL }
        assertEquals(10, equalities.size)
        for (question in equalities) {
            assertNotEquals(question.left, question.right)
            assertEquals(independentValue(question.left), independentValue(question.right))
        }
    }

    private fun assertTwoThousandSeeds(level: ComparisonLevel) {
        val orders = HashSet<List<ComparisonSign>>()
        for (seed in 0 until 2000) {
            try {
                val questions = generate(level, seed)
                assertEquals(questions, generate(level, seed))
                orders.add(questions.map { it.correctSign })
                when (level) {
                    ComparisonLevel.TEST -> assertTestSession(questions)
                    ComparisonLevel.EASY -> assertEasySession(questions)
                    ComparisonLevel.NORMAL -> assertNormalSession(questions)
                    ComparisonLevel.HARD -> assertHardSession(questions)
                }
            } catch (failure: AssertionError) {
                throw AssertionError("level=$level seed=$seed: ${failure.message}", failure)
            } catch (failure: RuntimeException) {
                throw AssertionError("level=$level seed=$seed: ${failure.message}", failure)
            }
        }
        assertTrue(orders.size > 1)
        assertTrue(orders.any { order -> order.indices.any { order[it] != order[it % 3] } })
    }

    @Test(timeout = 3600000) fun testGeneratesTwoThousandCompleteSessions() =
        assertTwoThousandSeeds(ComparisonLevel.TEST)

    @Test(timeout = 3600000) fun easyGeneratesTwoThousandCompleteSessions() =
        assertTwoThousandSeeds(ComparisonLevel.EASY)

    @Test(timeout = 3600000) fun normalGeneratesTwoThousandCompleteSessions() =
        assertTwoThousandSeeds(ComparisonLevel.NORMAL)

    @Test(timeout = 3600000) fun hardGeneratesTwoThousandCompleteSessions() =
        assertTwoThousandSeeds(ComparisonLevel.HARD)
}
