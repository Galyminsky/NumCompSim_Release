package me.proton.jobforandroid.compositionofnumbers

import me.proton.jobforandroid.compositionofnumbers.data.GameRepositoryImpl
import me.proton.jobforandroid.compositionofnumbers.domain.entity.GameSettings
import me.proton.jobforandroid.compositionofnumbers.domain.entity.GameResult
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Level
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Question
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ArithmeticHistory
import me.proton.jobforandroid.compositionofnumbers.domain.repository.GameRepository
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.GenerateQuestionUseCase
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.GetGameSettingsUseCase
import me.proton.jobforandroid.compositionofnumbers.presentation.calculatePercentOfRightAnswers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class GameRepositoryTest {
    private val getSettings = GetGameSettingsUseCase(GameRepositoryImpl)
    private val generateQuestion = GenerateQuestionUseCase(GameRepositoryImpl)

    @Test
    fun gameResultRetainsOperationAndDefaultsToAddition() {
        for (level in Level.entries) {
            val settings = getSettings(level)
            val addition = GameResult(false, 0, 0, settings)
            val subtraction = GameResult(true, 3, 3, settings, Question.Operation.SUBTRACTION)
            val multiplication = GameResult(true, 3, 3, settings, Question.Operation.MULTIPLICATION)
            val division = GameResult(true, 3, 3, settings, Question.Operation.DIVISION)
            assertEquals(Question.Operation.ADDITION, addition.operation)
            assertEquals(Question.Operation.SUBTRACTION, subtraction.operation)
            assertEquals(Question.Operation.MULTIPLICATION, multiplication.operation)
            assertEquals(Question.Operation.DIVISION, division.operation)
            assertEquals(settings, addition.gameSettings)
            assertEquals(settings, subtraction.gameSettings)
            assertEquals(settings, multiplication.gameSettings)
            assertEquals(settings, division.gameSettings)
            assertEquals(3, subtraction.countOfRightAnswers)
            assertEquals(3, multiplication.countOfRightAnswers)
            assertEquals(3, division.countOfRightAnswers)
        }
    }

    @Test
    fun questionComputesCorrectAnswerAtRangeBoundaries() {
        assertEquals(0, Question(0, 0, listOf(0, 1, 2, 3, 4, 5)).rightAnswer)
        assertEquals(10, Question(10, 0, listOf(10, 0, 1, 2, 3, 4)).rightAnswer)
        assertEquals(0, Question(10, 10, listOf(0, 1, 2, 3, 4, 5)).rightAnswer)
        val addition = Question(10, 3, listOf(7))
        assertEquals(Question.Operation.ADDITION, addition.operation)
        assertEquals(Question.UnknownPosition.SECOND_OPERAND, addition.unknownPosition)
        assertEquals(3, addition.firstOperand)
        assertEquals(7, addition.secondOperand)
        assertEquals(10, addition.result)
        val missingResult = Question(10, 3, listOf(7), Question.Operation.SUBTRACTION,
            Question.UnknownPosition.RESULT)
        assertEquals(10, missingResult.firstOperand)
        assertEquals(3, missingResult.secondOperand)
        assertEquals(7, missingResult.result)
        assertEquals(7, missingResult.rightAnswer)
        val missingSubtrahend = Question(10, 3, listOf(7), Question.Operation.SUBTRACTION,
            Question.UnknownPosition.SECOND_OPERAND)
        assertEquals(10, missingSubtrahend.firstOperand)
        assertEquals(7, missingSubtrahend.secondOperand)
        assertEquals(3, missingSubtrahend.result)
        assertEquals(7, missingSubtrahend.rightAnswer)
    }

    @Test
    fun generateUseCasePassesAdditionLevelAndPreservesOtherOperationArguments() {
        val calls = mutableListOf<Pair<Int, Int>>()
        val additionCalls = mutableListOf<Pair<Level, Int>>()
        val subtractionCalls = mutableListOf<Pair<Level, Int>>()
        val historyCalls = mutableListOf<ArithmeticHistory?>()
        val repository = object : GameRepository {
            override fun getGameSettings(level: Level): GameSettings = GameRepositoryImpl.getGameSettings(level)
            override fun generateQuestion(level: Level, countOfOptions: Int, history: ArithmeticHistory?): Question {
                historyCalls.add(history)
                additionCalls += level to countOfOptions
                return Question(0, 0, listOf(0, 1, 2, 3, 4, 5))
            }
            override fun generateSubtractionQuestion(level: Level, countOfOptions: Int, history: ArithmeticHistory?): Question {
                historyCalls.add(history)
                subtractionCalls += level to countOfOptions
                return Question(0, 0, listOf(0, 1, 2, 3, 4, 5),
                    Question.Operation.SUBTRACTION, Question.UnknownPosition.RESULT)
            }
            override fun generateMultiplicationQuestion(level: Level, countOfOptions: Int, history: ArithmeticHistory?): Question {
                historyCalls.add(history)
                calls += level.ordinal to countOfOptions
                return Question(1, 1, listOf(1, 0, 2, 3, 4, 5),
                    Question.Operation.MULTIPLICATION, Question.UnknownPosition.RESULT, 1)
            }
            override fun generateDivisionQuestion(level: Level, countOfOptions: Int, history: ArithmeticHistory?): Question {
                historyCalls.add(history)
                calls += level.ordinal to countOfOptions
                return Question(1, 1, listOf(1, 0, 2, 3, 4, 5),
                    Question.Operation.DIVISION, Question.UnknownPosition.RESULT, divisionQuotient = 1)
            }
        }
        val useCase = GenerateQuestionUseCase(repository)
        for (level in Level.entries) {
            assertEquals(6, useCase(level).options.size)
        }
        assertEquals(Level.entries.map { it to 6 }, additionCalls)
        assertTrue(calls.isEmpty())
        for (level in Level.entries) {
            assertEquals(Question.Operation.SUBTRACTION, useCase.generateSubtraction(level).operation)
        }
        assertEquals(Level.entries.map { it to 6 }, subtractionCalls)
        assertTrue(calls.isEmpty())
        for (level in Level.entries) {
            assertEquals(Question.Operation.MULTIPLICATION, useCase.generateMultiplication(level).operation)
        }
        assertEquals(listOf(0 to 6, 1 to 6, 2 to 6, 3 to 6), calls)
        calls.clear()
        for (level in Level.entries) {
            assertEquals(Question.Operation.DIVISION, useCase.generateDivision(level).operation)
        }
        assertEquals(listOf(0 to 6, 1 to 6, 2 to 6, 3 to 6), calls)
        assertTrue(historyCalls.all { it == null })
        for (operation in Question.Operation.entries) {
            val history = ArithmeticHistory(Level.TEST, operation)
            when (operation) {
                Question.Operation.ADDITION -> useCase(Level.TEST, history)
                Question.Operation.SUBTRACTION -> useCase.generateSubtraction(Level.TEST, history)
                Question.Operation.MULTIPLICATION -> useCase.generateMultiplication(Level.TEST, history)
                Question.Operation.DIVISION -> useCase.generateDivision(Level.TEST, history)
            }
            assertTrue(historyCalls.last() === history)
        }
    }

    @Test
    fun divisionQuestionsStayExactAndRespectAllLevelBoundsAndFormats() {
        val limits = mapOf(Level.TEST to 3, Level.EASY to 5,
            Level.NORMAL to 10, Level.HARD to 12)
        for ((level, limit) in limits) {
            val seen = mutableSetOf<Question.UnknownPosition>()
            repeat(500) {
                val question = generateQuestion.generateDivision(level)
                seen += question.unknownPosition
                assertEquals(Question.Operation.DIVISION, question.operation)
                assertTrue(question.firstOperand in 1..limit * limit)
                assertTrue(question.secondOperand in 1..limit)
                assertTrue(question.result in 1..limit)
                assertEquals(question.firstOperand, question.secondOperand * question.result)
                assertEquals(0, question.firstOperand % question.secondOperand)
                assertEquals(question.firstOperand / question.secondOperand, question.result)
                assertEquals(if (question.unknownPosition == Question.UnknownPosition.RESULT)
                    question.result else question.secondOperand, question.rightAnswer)
                assertTrue(question.rightAnswer > 0)
                assertEquals(6, question.options.size)
                assertEquals(6, question.options.toSet().size)
                assertEquals(1, question.options.count { it == question.rightAnswer })
                assertTrue(question.options.all { it in 0..limit * limit })
            }
            assertEquals(Question.UnknownPosition.entries.toSet(), seen)
        }
    }

    @Test
    fun divisionModelCoversEveryPairAndRejectsZeroInexactAndOverflow() {
        for (limit in listOf(3, 5, 10, 12)) {
            for (divisor in 1..limit) for (quotient in 1..limit) {
                for (position in Question.UnknownPosition.entries) {
                    val question = Question(divisor * quotient, divisor, emptyList(),
                        Question.Operation.DIVISION, position, divisionQuotient = quotient)
                    assertEquals(divisor * quotient, question.firstOperand)
                    assertEquals(divisor, question.secondOperand)
                    assertEquals(quotient, question.result)
                    assertEquals(if (position == Question.UnknownPosition.RESULT) quotient else divisor,
                        question.rightAnswer)
                }
            }
        }
        for ((dividend, divisor, quotient) in listOf(Triple(0, 1, 0), Triple(1, 0, 1),
            Triple(7, 2, 3), Triple(Int.MAX_VALUE, Int.MAX_VALUE, 2))) {
            assertThrows(IllegalArgumentException::class.java) {
                Question(dividend, divisor, emptyList(), Question.Operation.DIVISION,
                    Question.UnknownPosition.RESULT, divisionQuotient = quotient)
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            Question(1, 1, emptyList(), Question.Operation.DIVISION, Question.UnknownPosition.RESULT)
        }
        assertThrows(IllegalArgumentException::class.java) {
            GameRepositoryImpl.generateDivisionQuestion(Level.TEST, 11)
        }
        assertThrows(IllegalArgumentException::class.java) {
            GameRepositoryImpl.generateDivisionQuestion(Level.HARD, 0)
        }
    }

    @Test
    fun divisionFormatsAreApproximatelyBalancedAndZeroCanOnlyBeWrong() {
        for (level in Level.entries) {
            var resultFormats = 0
            var zeroWrongSeen = false
            repeat(1000) {
                val question = generateQuestion.generateDivision(level)
                if (question.unknownPosition == Question.UnknownPosition.RESULT) resultFormats++
                if (0 in question.options) zeroWrongSeen = true
                assertTrue(question.rightAnswer != 0)
            }
            assertTrue("$level: result formats=$resultFormats", resultFormats in 400..600)
            assertTrue("$level: zero never appeared as a wrong option", zeroWrongSeen)
        }
    }

    @Test
    fun divisionCategoriesPartitionAllOrderedPairsAndEveryPairIsReachableInBothFormats() {
        // Divisor/quotient use the same expected positive pair domain as factors in 05.3.
        for ((level, maximum) in multiplicationFactorLimits) {
            val expected = buildSet {
                for (divisor in 1..maximum) for (quotient in 1..maximum) add(divisor to quotient)
            }
            val categories = expected.groupBy { (divisor, quotient) -> multiplicationCategory(divisor, quotient) }
            assertEquals(setOf("ONE", "BASIC"), categories.keys)
            val rolls = mapOf("ONE" to 0, "BASIC" to multiplicationOnePercentages.getValue(level))
            for (missingResult in listOf(false, true)) {
                val allSeen = mutableSetOf<Pair<Int, Int>>()
                for ((category, pairs) in categories) {
                    val seen = mutableSetOf<Pair<Int, Int>>()
                    for (index in pairs.indices) {
                        val question = GameRepositoryImpl.generateDivisionQuestion(level, 6,
                            subtractionDraws(rolls.getValue(category), index, pairs.size, missingResult))
                        val dividend = question.firstOperand
                        val divisor = question.secondOperand
                        val quotient = question.result
                        assertEquals(Question.Operation.DIVISION, question.operation)
                        assertEquals(if (missingResult) Question.UnknownPosition.RESULT
                            else Question.UnknownPosition.SECOND_OPERAND, question.unknownPosition)
                        assertTrue(divisor in 1..maximum && quotient in 1..maximum)
                        assertTrue(dividend in 1..maximum * maximum)
                        assertEquals(divisor * quotient, dividend)
                        assertEquals(0, dividend % divisor)
                        assertEquals(quotient, dividend / divisor)
                        assertEquals(if (missingResult) quotient else divisor, question.rightAnswer)
                        assertEquals(category, multiplicationCategory(divisor, quotient))
                        assertEquals(6, question.options.size)
                        assertEquals(6, question.options.toSet().size)
                        assertEquals(1, question.options.count { it == question.rightAnswer })
                        assertTrue(question.options.all { it in 0..maximum * maximum })
                        assertTrue("$level/$category/$missingResult repeats an indexed pair", seen.add(divisor to quotient))
                    }
                    assertEquals("$level/$category/$missingResult", pairs.toSet(), seen)
                    allSeen.addAll(seen)
                }
                assertEquals(expected, allSeen)
                for (value in 1..maximum) {
                    assertTrue("Division by one must remain available", (1 to value) in allSeen)
                    assertTrue("Unit quotients must remain available", (value to 1) in allSeen)
                }
            }
        }
    }

    @Test
    fun divisionPercentageBoundariesMatchEveryLevelInBothFormats() {
        for ((level, maximum) in multiplicationFactorLimits) {
            val onePercent = multiplicationOnePercentages.getValue(level)
            val sizes = mapOf("ONE" to (2 * maximum - 1), "BASIC" to (maximum - 1) * (maximum - 1))
            for (missingResult in listOf(false, true)) {
                val counts = mutableMapOf("ONE" to 0, "BASIC" to 0)
                for (roll in 0 until 100) {
                    val expected = if (roll < onePercent) "ONE" else "BASIC"
                    val question = GameRepositoryImpl.generateDivisionQuestion(level, 6,
                        subtractionDraws(roll, 0, sizes.getValue(expected), missingResult))
                    val actual = multiplicationCategory(question.secondOperand, question.result)
                    assertEquals("$level/$missingResult roll=$roll", expected, actual)
                    counts[actual] = counts.getValue(actual) + 1
                }
                assertEquals(mapOf("ONE" to onePercent, "BASIC" to 100 - onePercent), counts)
            }
        }
    }

    @Test
    fun divisionCategoryAndFormatFrequenciesStayWithinTwoPointsForTwentyThousandQuestionsPerLevel() {
        for ((level, maximum) in multiplicationFactorLimits) {
            val random = Random(5400 + level.ordinal)
            val counts = mutableMapOf("ONE" to 0, "BASIC" to 0)
            var missingResults = 0
            repeat(20_000) {
                val question = GameRepositoryImpl.generateDivisionQuestion(level, 6, random)
                val dividend = question.firstOperand
                val divisor = question.secondOperand
                val quotient = question.result
                assertTrue(divisor in 1..maximum && quotient in 1..maximum)
                assertEquals(0, dividend % divisor)
                assertEquals(quotient, dividend / divisor)
                val category = multiplicationCategory(divisor, quotient)
                counts[category] = counts.getValue(category) + 1
                if (question.unknownPosition == Question.UnknownPosition.RESULT) missingResults++
            }
            val onePercent = multiplicationOnePercentages.getValue(level)
            for ((category, expectedPercent) in mapOf("ONE" to onePercent, "BASIC" to 100 - onePercent)) {
                assertEquals("$level/$category: count=${counts.getValue(category)} of 20000",
                    expectedPercent.toDouble(), counts.getValue(category) * 100.0 / 20_000, 2.0)
            }
            assertEquals("$level: missing results=$missingResults of 20000",
                50.0, missingResults * 100.0 / 20_000, 2.0)
        }
    }

    @Test
    fun multiplicationQuestionsRespectBothFormatsAndAllLevelBounds() {
        val factorLimits = mapOf(Level.TEST to 3, Level.EASY to 5,
            Level.NORMAL to 10, Level.HARD to 12)
        for ((level, maxFactor) in factorLimits) {
            val maxProduct = maxFactor * maxFactor
            val formats = mutableSetOf<Question.UnknownPosition>()
            repeat(200) {
                val question = generateQuestion.generateMultiplication(level)
                formats += question.unknownPosition
                assertEquals(Question.Operation.MULTIPLICATION, question.operation)
                assertTrue(question.firstOperand in 1..maxFactor)
                assertTrue(question.secondOperand in 1..maxFactor)
                assertEquals(question.firstOperand * question.secondOperand, question.result)
                assertTrue(question.result in 1..maxProduct)
                assertEquals(if (question.unknownPosition == Question.UnknownPosition.RESULT)
                    question.result else question.secondOperand, question.rightAnswer)
                assertTrue(question.rightAnswer > 0)
                assertEquals(6, question.options.size)
                assertEquals(6, question.options.toSet().size)
                assertEquals(1, question.options.count { it == question.rightAnswer })
                assertTrue(question.options.all { it in 0..maxProduct })
            }
            assertEquals(Question.UnknownPosition.entries.toSet(), formats)
        }
    }

    @Test
    fun multiplicationModelCoversEveryFactorPairAndRejectsInvalidProducts() {
        for (maxFactor in listOf(3, 5, 10, 12)) {
            for (first in 1..maxFactor) for (second in 1..maxFactor) {
                val product = first * second
                for (position in Question.UnknownPosition.entries) {
                    val question = Question(product, first, emptyList(),
                        Question.Operation.MULTIPLICATION, position, second)
                    assertEquals(first, question.firstOperand)
                    assertEquals(second, question.secondOperand)
                    assertEquals(product, question.result)
                    assertEquals(if (position == Question.UnknownPosition.RESULT) product else second,
                        question.rightAnswer)
                }
            }
        }
        for ((product, first, second) in listOf(Triple(0, 0, 1), Triple(0, 1, 0),
            Triple(7, 2, 3), Triple(Int.MAX_VALUE, Int.MAX_VALUE, 2))) {
            assertThrows(IllegalArgumentException::class.java) {
                Question(product, first, emptyList(), Question.Operation.MULTIPLICATION,
                    Question.UnknownPosition.RESULT, second)
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            Question(1, 1, emptyList(), Question.Operation.MULTIPLICATION,
                Question.UnknownPosition.RESULT)
        }
        assertThrows(IllegalArgumentException::class.java) {
            GameRepositoryImpl.generateMultiplicationQuestion(Level.TEST, 11)
        }
        assertThrows(IllegalArgumentException::class.java) {
            GameRepositoryImpl.generateMultiplicationQuestion(Level.HARD, 0)
        }
    }

    @Test
    fun multiplicationFormatsAreApproximatelyBalancedAndZeroCanBeWrong() {
        for (level in Level.entries) {
            var resultFormats = 0
            var zeroWrongSeen = false
            repeat(1000) {
                val question = generateQuestion.generateMultiplication(level)
                if (question.unknownPosition == Question.UnknownPosition.RESULT) resultFormats++
                if (0 in question.options) zeroWrongSeen = true
            }
            assertTrue("$level: result formats=$resultFormats", resultFormats in 400..600)
            assertTrue("$level: zero never appeared as a wrong option", zeroWrongSeen)
        }
    }

    @Test
    fun multiplicationCategoriesPartitionAllOrderedPairsAndEveryPairIsReachableInBothFormats() {
        for ((level, maximum) in multiplicationFactorLimits) {
            val expected = buildSet {
                for (first in 1..maximum) for (second in 1..maximum) add(first to second)
            }
            val categories = expected.groupBy { (first, second) -> multiplicationCategory(first, second) }
            assertEquals(setOf("ONE", "BASIC"), categories.keys)
            val rolls = mapOf("ONE" to 0, "BASIC" to multiplicationOnePercentages.getValue(level))
            for (missingResult in listOf(false, true)) {
                val allSeen = mutableSetOf<Pair<Int, Int>>()
                for ((category, pairs) in categories) {
                    val seen = mutableSetOf<Pair<Int, Int>>()
                    for (index in pairs.indices) {
                        // Reuse the bounded category/pair and independent format draws from 05.2.
                        val question = GameRepositoryImpl.generateMultiplicationQuestion(level, 6,
                            subtractionDraws(rolls.getValue(category), index, pairs.size, missingResult))
                        val first = question.firstOperand
                        val second = question.secondOperand
                        assertTrue(first in 1..maximum && second in 1..maximum)
                        assertEquals(category, multiplicationCategory(first, second))
                        assertEquals(Question.Operation.MULTIPLICATION, question.operation)
                        assertEquals(if (missingResult) Question.UnknownPosition.RESULT
                            else Question.UnknownPosition.SECOND_OPERAND, question.unknownPosition)
                        assertEquals(first * second, question.result)
                        assertEquals(if (missingResult) first * second else second, question.rightAnswer)
                        assertEquals(6, question.options.size)
                        assertEquals(6, question.options.toSet().size)
                        assertEquals(1, question.options.count { it == question.rightAnswer })
                        assertTrue(question.options.all { it in 0..maximum * maximum })
                        assertTrue("$level/$category/$missingResult repeats an indexed pair", seen.add(first to second))
                    }
                    assertEquals("$level/$category/$missingResult", pairs.toSet(), seen)
                    allSeen.addAll(seen)
                }
                assertEquals(expected, allSeen)
                for ((first, second) in allSeen) assertTrue((second to first) in allSeen)
            }
        }
    }

    @Test
    fun multiplicationPercentageBoundariesMatchEveryLevelInBothFormats() {
        for ((level, maximum) in multiplicationFactorLimits) {
            val onePercent = multiplicationOnePercentages.getValue(level)
            val sizes = mapOf("ONE" to (2 * maximum - 1), "BASIC" to (maximum - 1) * (maximum - 1))
            for (missingResult in listOf(false, true)) {
                val counts = mutableMapOf("ONE" to 0, "BASIC" to 0)
                for (roll in 0 until 100) {
                    val expected = if (roll < onePercent) "ONE" else "BASIC"
                    val question = GameRepositoryImpl.generateMultiplicationQuestion(level, 6,
                        subtractionDraws(roll, 0, sizes.getValue(expected), missingResult))
                    val actual = multiplicationCategory(question.firstOperand, question.secondOperand)
                    assertEquals("$level/$missingResult roll=$roll", expected, actual)
                    counts[actual] = counts.getValue(actual) + 1
                }
                assertEquals(mapOf("ONE" to onePercent, "BASIC" to 100 - onePercent), counts)
            }
        }
    }

    @Test
    fun multiplicationCategoryAndFormatFrequenciesStayWithinTwoPointsForTwentyThousandQuestionsPerLevel() {
        for ((level, maximum) in multiplicationFactorLimits) {
            val random = Random(5300 + level.ordinal)
            val counts = mutableMapOf("ONE" to 0, "BASIC" to 0)
            var missingResults = 0
            repeat(20_000) {
                val question = GameRepositoryImpl.generateMultiplicationQuestion(level, 6, random)
                assertTrue(question.firstOperand in 1..maximum && question.secondOperand in 1..maximum)
                val category = multiplicationCategory(question.firstOperand, question.secondOperand)
                counts[category] = counts.getValue(category) + 1
                if (question.unknownPosition == Question.UnknownPosition.RESULT) missingResults++
            }
            val onePercent = multiplicationOnePercentages.getValue(level)
            for ((category, expectedPercent) in mapOf("ONE" to onePercent, "BASIC" to 100 - onePercent)) {
                assertEquals("$level/$category: count=${counts.getValue(category)} of 20000",
                    expectedPercent.toDouble(), counts.getValue(category) * 100.0 / 20_000, 2.0)
            }
            assertEquals("$level: missing results=$missingResults of 20000",
                50.0, missingResults * 100.0 / 20_000, 2.0)
        }
    }

    private val multiplicationFactorLimits = mapOf(
        Level.TEST to 3, Level.EASY to 5, Level.NORMAL to 10, Level.HARD to 12
    )

    private val multiplicationOnePercentages = mapOf(
        Level.TEST to 40, Level.EASY to 25, Level.NORMAL to 15, Level.HARD to 10
    )

    private fun multiplicationCategory(first: Int, second: Int): String {
        assertTrue("Zero/negative factors are forbidden: $first*$second", first > 0 && second > 0)
        val one = first == 1 || second == 1
        val basic = first > 1 && second > 1
        assertEquals("Categories must be exhaustive and exclusive: $first*$second",
            1, listOf(one, basic).count { it })
        return if (one) "ONE" else "BASIC"
    }

    @Test
    fun accuracyTruncationRespectsEachLevelThresholdBoundary() {
        val cases = listOf(
            Triple(Level.TEST, 3 to 6, 2 to 6),
            Triple(Level.EASY, 7 to 10, 6 to 10),
            Triple(Level.NORMAL, 8 to 10, 7 to 10),
            Triple(Level.HARD, 9 to 10, 8 to 10)
        )
        for ((level, atThreshold, belowThreshold) in cases) {
            val settings = getSettings(level)
            val target = settings.minPercentOfRightAnswers
            assertEquals(target, calculatePercentOfRightAnswers(atThreshold.first, atThreshold.second))
            assertTrue(calculatePercentOfRightAnswers(belowThreshold.first, belowThreshold.second) < target)
        }
        assertEquals(66, calculatePercentOfRightAnswers(2, 3))
    }

    @Test
    fun countAndAccuracyThresholdsHaveIndependentBoundaryCases() {
        val cases = listOf(
            Triple(Level.TEST, 3 to 6, 3 to 7),
            Triple(Level.EASY, 10 to 14, 10 to 15),
            Triple(Level.NORMAL, 20 to 25, 20 to 26),
            Triple(Level.HARD, 30 to 33, 30 to 34)
        )
        for ((level, bothMet, countOnly) in cases) {
            val settings = getSettings(level)
            assertEquals(settings.minCountOfRightAnswers, bothMet.first)
            assertTrue(calculatePercentOfRightAnswers(bothMet.first, bothMet.second) >= settings.minPercentOfRightAnswers)
            assertEquals(settings.minCountOfRightAnswers, countOnly.first)
            assertTrue(calculatePercentOfRightAnswers(countOnly.first, countOnly.second) < settings.minPercentOfRightAnswers)
            val accuracyOnlyCount = settings.minCountOfRightAnswers - 1
            assertEquals(100, calculatePercentOfRightAnswers(accuracyOnlyCount, accuracyOnlyCount))
        }
    }

    @Test
    fun accuracyHandlesNoAnswersAndAllCorrectOrWrong() {
        assertEquals(0, calculatePercentOfRightAnswers(0, 0))
        assertEquals(0, calculatePercentOfRightAnswers(0, 10))
        assertEquals(100, calculatePercentOfRightAnswers(10, 10))
    }

    @Test
    fun settingsMatchEveryLevel() {
        assertEquals(GameSettings(10, 3, 50, 8, 6), getSettings(Level.TEST))
        assertEquals(GameSettings(10, 10, 70, 60, 14), getSettings(Level.EASY))
        assertEquals(GameSettings(20, 20, 80, 60, 25), getSettings(Level.NORMAL))
        assertEquals(GameSettings(30, 30, 90, 90, 33), getSettings(Level.HARD))
    }

    @Test
    fun questionsRespectEveryLevelRangeAndContainOneCorrectOption() {
        for (level in Level.entries) {
            val maximum = getSettings(level).maxSumValue
            repeat(100) {
                val question = generateQuestion(level)
                assertEquals(Question.Operation.ADDITION, question.operation)
                assertEquals(Question.UnknownPosition.SECOND_OPERAND, question.unknownPosition)
                assertTrue("$level: sum=${question.sum}", question.sum in 0..maximum)
                assertTrue("$level: visible=${question.visibleNumber}", question.visibleNumber in 0..question.sum)
                assertTrue("$level: answer=${question.rightAnswer}", question.rightAnswer in 0..question.sum)
                assertEquals(question.sum, question.visibleNumber + question.rightAnswer)
                assertEquals(question.firstOperand + question.secondOperand, question.result)
                assertEquals(question.secondOperand, question.rightAnswer)
                assertEquals(6, question.options.size)
                assertEquals(6, question.options.toSet().size)
                assertEquals(1, question.options.count { it == question.rightAnswer })
                assertTrue(question.options.all { it in 0..maximum })
            }
        }
    }

    @Test
    fun subtractionQuestionsCoverBothFormatsAndStayWithinEveryLevelRange() {
        for (level in Level.entries) {
            val maximum = getSettings(level).maxSumValue
            val seen = mutableSetOf<Question.UnknownPosition>()
            repeat(200) {
                val question = generateQuestion.generateSubtraction(level)
                seen += question.unknownPosition
                assertEquals(Question.Operation.SUBTRACTION, question.operation)
                assertTrue(question.firstOperand in 0..maximum)
                assertTrue(question.secondOperand in 0..maximum)
                assertTrue(question.result in 0..maximum)
                assertTrue(question.firstOperand >= question.secondOperand)
                assertEquals(question.firstOperand - question.secondOperand, question.result)
                assertTrue(question.rightAnswer in 0..maximum)
                val expected = if (question.unknownPosition == Question.UnknownPosition.RESULT) {
                    question.result
                } else {
                    question.secondOperand
                }
                assertEquals(expected, question.rightAnswer)
                assertEquals(6, question.options.size)
                assertEquals(6, question.options.toSet().size)
                assertEquals(1, question.options.count { it == question.rightAnswer })
                assertTrue(question.options.all { it in 0..maximum })
            }
            assertEquals(Question.UnknownPosition.entries.toSet(), seen)
        }
    }

    @Test
    fun allValidEquationsAtEachLevelBoundaryResolveTheMissingValue() {
        for (level in Level.entries) {
            val maximum = getSettings(level).maxSumValue
            for (left in 0..maximum) {
                for (right in 0..left) {
                    val addition = Question(left, right, emptyList())
                    assertEquals(left, addition.result)
                    assertEquals(left - right, addition.rightAnswer)
                    assertEquals(left, addition.firstOperand + addition.secondOperand)

                    val missingResult = Question(left, right, emptyList(),
                        Question.Operation.SUBTRACTION, Question.UnknownPosition.RESULT)
                    assertEquals(left - right, missingResult.rightAnswer)
                    assertEquals(left - right, missingResult.result)

                    val missingSubtrahend = Question(left, left - right, emptyList(),
                        Question.Operation.SUBTRACTION, Question.UnknownPosition.SECOND_OPERAND)
                    assertEquals(right, missingSubtrahend.rightAnswer)
                    assertEquals(right, missingSubtrahend.secondOperand)
                    assertEquals(left - right, missingSubtrahend.result)
                }
            }
        }
    }

    @Test
    fun repeatedSubtractionGenerationUsesBothFormatsApproximatelyEqually() {
        for (level in Level.entries) {
            var missingResults = 0
            repeat(1000) {
                val question = generateQuestion.generateSubtraction(level)
                if (question.unknownPosition == Question.UnknownPosition.RESULT) missingResults++
            }
            assertTrue("$level: missing results=$missingResults", missingResults in 400..600)
        }
    }

    @Test
    fun subtractionAllowsZeroAndMaximumBoundaryCases() {
        val zeroResult = Question(0, 0, listOf(0), Question.Operation.SUBTRACTION,
            Question.UnknownPosition.RESULT)
        val zeroSubtrahend = Question(0, 0, listOf(0), Question.Operation.SUBTRACTION,
            Question.UnknownPosition.SECOND_OPERAND)
        assertEquals(0, zeroResult.result)
        assertEquals(0, zeroSubtrahend.secondOperand)
        val maximum = Question(30, 0, listOf(30), Question.Operation.SUBTRACTION,
            Question.UnknownPosition.RESULT)
        assertEquals(30, maximum.rightAnswer)
        for (level in Level.entries) {
            val limit = getSettings(level).maxSumValue
            val question = GameRepositoryImpl.generateSubtractionQuestion(level, limit + 1)
            assertEquals((0..limit).toSet(), question.options.toSet())
            assertEquals(limit + 1, question.options.size)
            val singleOption = GameRepositoryImpl.generateSubtractionQuestion(level, 1)
            assertEquals(listOf(singleOption.rightAnswer), singleOption.options)
        }
    }

    @Test
    fun subtractionRejectsInvalidOptionCountsForEveryLevel() {
        for (level in Level.entries) for (count in listOf(0, getSettings(level).maxSumValue + 2)) {
            assertThrows(IllegalArgumentException::class.java) {
                GameRepositoryImpl.generateSubtractionQuestion(level, count)
            }
        }
    }

    @Test
    fun subtractionCategoriesPartitionAllAllowedPairsAndEveryPairIsReachableInBothFormats() {
        for (level in Level.entries) {
            val maximum = getSettings(level).maxSumValue
            val expected = buildSet {
                for (minuend in 0..maximum) for (subtrahend in 0..maximum) {
                    if (subtrahend <= minuend) add(minuend to subtrahend)
                }
            }
            val categories = expected.groupBy { (minuend, subtrahend) ->
                subtractionCategory(minuend, subtrahend, minuend - subtrahend)
            }
            assertEquals(setOf("ZERO", "ONE", "BASIC"), categories.keys)
            val rolls = additionPercentages.getValue(level).let { (zero, one, _) ->
                mapOf("ZERO" to 0, "ONE" to zero, "BASIC" to zero + one)
            }
            for (missingResult in listOf(false, true)) {
                val allSeen = mutableSetOf<Pair<Int, Int>>()
                for ((category, pairs) in categories) {
                    val seen = mutableSetOf<Pair<Int, Int>>()
                    for (index in pairs.indices) {
                        val question = GameRepositoryImpl.generateSubtractionQuestion(level, 6,
                            subtractionDraws(rolls.getValue(category), index, pairs.size, missingResult))
                        val a = question.firstOperand
                        val b = question.secondOperand
                        val c = question.result
                        assertEquals(Question.Operation.SUBTRACTION, question.operation)
                        assertEquals(if (missingResult) Question.UnknownPosition.RESULT
                            else Question.UnknownPosition.SECOND_OPERAND, question.unknownPosition)
                        assertTrue(a in 0..maximum && b in 0..a && c in 0..maximum)
                        assertEquals(a - b, c)
                        assertEquals(if (missingResult) c else b, question.rightAnswer)
                        assertEquals(category, subtractionCategory(a, b, c))
                        assertEquals(6, question.options.size)
                        assertEquals(6, question.options.toSet().size)
                        assertEquals(1, question.options.count { it == question.rightAnswer })
                        assertTrue(question.options.all { it in 0..maximum })
                        assertTrue("$level/$category/$missingResult repeated an indexed pair", seen.add(a to b))
                    }
                    assertEquals("$level/$category/$missingResult", pairs.toSet(), seen)
                    allSeen.addAll(seen)
                }
                assertEquals(expected, allSeen)
            }
        }
    }

    @Test
    fun subtractionPercentageBoundariesUseLevelAndPreserveZeroPriorityInBothFormats() {
        assertEquals(getSettings(Level.TEST).maxSumValue, getSettings(Level.EASY).maxSumValue)
        for (level in Level.entries) {
            val maximum = getSettings(level).maxSumValue
            val categorySizes = buildList {
                for (a in 0..maximum) for (b in 0..a) add(subtractionCategory(a, b, a - b))
            }.groupingBy { it }.eachCount()
            val (zero, one, basic) = additionPercentages.getValue(level)
            for (missingResult in listOf(false, true)) {
                val counts = mutableMapOf("ZERO" to 0, "ONE" to 0, "BASIC" to 0)
                for (roll in 0 until 100) {
                    val expected = when {
                        roll < zero -> "ZERO"
                        roll < zero + one -> "ONE"
                        else -> "BASIC"
                    }
                    val question = GameRepositoryImpl.generateSubtractionQuestion(level, 6,
                        subtractionDraws(roll, 0, categorySizes.getValue(expected), missingResult))
                    val actual = subtractionCategory(question.firstOperand, question.secondOperand, question.result)
                    assertEquals("$level/$missingResult roll=$roll", expected, actual)
                    counts[actual] = counts.getValue(actual) + 1
                }
                assertEquals(mapOf("ZERO" to zero, "ONE" to one, "BASIC" to basic), counts)
            }
        }
    }

    @Test
    fun subtractionCategoryAndFormatFrequenciesStayWithinTwoPointsForTwentyThousandQuestionsPerLevel() {
        for (level in Level.entries) {
            val random = Random(5200 + level.ordinal)
            val counts = mutableMapOf("ZERO" to 0, "ONE" to 0, "BASIC" to 0)
            var missingResults = 0
            repeat(20_000) {
                val question = GameRepositoryImpl.generateSubtractionQuestion(level, 6, random)
                val category = subtractionCategory(question.firstOperand, question.secondOperand, question.result)
                counts[category] = counts.getValue(category) + 1
                if (question.unknownPosition == Question.UnknownPosition.RESULT) missingResults++
            }
            val (zero, one, basic) = additionPercentages.getValue(level)
            for ((category, expectedPercent) in mapOf("ZERO" to zero, "ONE" to one, "BASIC" to basic)) {
                assertEquals("$level/$category: count=${counts.getValue(category)} of 20000",
                    expectedPercent.toDouble(), counts.getValue(category) * 100.0 / 20_000, 2.0)
            }
            assertEquals("$level: missing results=$missingResults of 20000",
                50.0, missingResults * 100.0 / 20_000, 2.0)
        }
    }

    private fun subtractionCategory(minuend: Int, subtrahend: Int, difference: Int): String {
        val zero = minuend == 0 || subtrahend == 0 || difference == 0
        val one = !zero && (minuend == 1 || subtrahend == 1 || difference == 1)
        val basic = minuend > 1 && subtrahend > 1 && difference > 1
        assertEquals("Categories must be exclusive for $minuend-$subtrahend=$difference",
            1, listOf(zero, one, basic).count { it })
        return when {
            zero -> "ZERO"
            one -> "ONE"
            else -> "BASIC"
        }
    }

    private fun subtractionDraws(categoryRoll: Int, pairIndex: Int, expectedPairCount: Int,
                                 missingResult: Boolean): Random = object : Random() {
        private val pairDraws = additionDraws(categoryRoll, pairIndex, expectedPairCount)
        override fun nextBits(bitCount: Int): Int = error("Subtraction must use bounded pair draws and a format draw")
        override fun nextInt(until: Int): Int = pairDraws.nextInt(until)
        override fun nextBoolean(): Boolean = missingResult
    }

    @Test
    fun additionPreservesSingleOptionAndFullOptionRangeSupport() {
        for (level in Level.entries) {
            val maximum = getSettings(level).maxSumValue
            val singleOption = GameRepositoryImpl.generateQuestion(level, 1)
            assertEquals(listOf(singleOption.rightAnswer), singleOption.options)
            val fullOptions = GameRepositoryImpl.generateQuestion(level, maximum + 1)
            assertEquals((0..maximum).toSet(), fullOptions.options.toSet())
            assertEquals(maximum + 1, fullOptions.options.size)
        }
    }

    @Test
    fun additionCategoriesPartitionAllAllowedOrderedPairsAndEveryPairIsReachable() {
        for (level in Level.entries) {
            val maximum = getSettings(level).maxSumValue
            val expected = buildSet {
                for (first in 0..maximum) for (second in 0..maximum) {
                    if (first + second <= maximum) add(first to second)
                }
            }
            // Predicates below are independent of the repository's private category enum/pools.
            val categories = expected.groupBy { (first, second) -> additionCategory(first, second) }
            assertEquals(setOf("ZERO", "ONE", "BASIC"), categories.keys)
            val rolls = additionPercentages.getValue(level).let { (zero, one, _) ->
                mapOf("ZERO" to 0, "ONE" to zero, "BASIC" to zero + one)
            }
            val allSeen = mutableSetOf<Pair<Int, Int>>()
            for ((category, pairs) in categories) {
                val seen = mutableSetOf<Pair<Int, Int>>()
                // Exhaust every uniform index once: no coupon-collector/flaky coverage check.
                for (index in pairs.indices) {
                    val question = GameRepositoryImpl.generateQuestion(level, 6,
                        additionDraws(rolls.getValue(category), index, pairs.size))
                    val pair = question.firstOperand to question.secondOperand
                    assertEquals(category, additionCategory(pair.first, pair.second))
                    assertTrue(question.result in 0..maximum)
                    assertEquals(pair.first + pair.second, question.result)
                    assertEquals(pair.second, question.rightAnswer)
                    assertEquals(Question.Operation.ADDITION, question.operation)
                    assertEquals(Question.UnknownPosition.SECOND_OPERAND, question.unknownPosition)
                    assertEquals(6, question.options.size)
                    assertEquals(6, question.options.toSet().size)
                    assertEquals(1, question.options.count { it == pair.second })
                    assertTrue(question.options.all { it in 0..maximum })
                    assertTrue("$level/$category index=$index returned the same pair twice", seen.add(pair))
                }
                assertEquals("$level/$category", pairs.toSet(), seen)
                allSeen.addAll(seen)
            }
            assertEquals(expected, allSeen)
        }
    }

    @Test
    fun additionPercentageBoundariesUseLevelEvenWhenMaximumsMatch() {
        assertEquals(getSettings(Level.TEST).maxSumValue, getSettings(Level.EASY).maxSumValue)
        for (level in Level.entries) {
            val counts = mutableMapOf("ZERO" to 0, "ONE" to 0, "BASIC" to 0)
            val maximum = getSettings(level).maxSumValue
            val categorySizes = buildList {
                for (first in 0..maximum) for (second in 0..(maximum - first)) {
                    add(additionCategory(first, second))
                }
            }.groupingBy { it }.eachCount()
            val (zero, one, basic) = additionPercentages.getValue(level)
            for (roll in 0 until 100) {
                val expected = when {
                    roll < zero -> "ZERO"
                    roll < zero + one -> "ONE"
                    else -> "BASIC"
                }
                val question = GameRepositoryImpl.generateQuestion(level, 6,
                    additionDraws(roll, 0, categorySizes.getValue(expected)))
                val actual = additionCategory(question.firstOperand, question.secondOperand)
                assertEquals("$level roll=$roll", expected, actual)
                counts[actual] = counts.getValue(actual) + 1
            }
            assertEquals(mapOf("ZERO" to zero, "ONE" to one, "BASIC" to basic), counts)
        }
    }

    @Test
    fun additionCategoryFrequenciesStayWithinTwoPercentagePointsForTwentyThousandQuestionsPerLevel() {
        for (level in Level.entries) {
            val random = Random(5100 + level.ordinal)
            val counts = mutableMapOf("ZERO" to 0, "ONE" to 0, "BASIC" to 0)
            repeat(20_000) {
                val question = GameRepositoryImpl.generateQuestion(level, 6, random)
                val category = additionCategory(question.firstOperand, question.secondOperand)
                counts[category] = counts.getValue(category) + 1
            }
            val (zero, one, basic) = additionPercentages.getValue(level)
            for ((category, expectedPercent) in mapOf("ZERO" to zero, "ONE" to one, "BASIC" to basic)) {
                val actualPercent = counts.getValue(category) * 100.0 / 20_000
                assertEquals("$level/$category: count=${counts.getValue(category)} of 20000",
                    expectedPercent.toDouble(), actualPercent, 2.0)
            }
        }
    }

    @Test
    fun additionRejectsInvalidOptionCountsForEveryLevel() {
        for (level in Level.entries) for (count in listOf(0, getSettings(level).maxSumValue + 2)) {
            val error = assertThrows(IllegalArgumentException::class.java) {
                GameRepositoryImpl.generateQuestion(level, count)
            }
            assertTrue(error.message?.contains("countOfOptions") == true)
        }
    }

    private val additionPercentages = mapOf(
        Level.TEST to Triple(30, 30, 40),
        Level.EASY to Triple(15, 20, 65),
        Level.NORMAL to Triple(10, 15, 75),
        Level.HARD to Triple(5, 10, 85)
    )

    private fun additionCategory(first: Int, second: Int): String {
        val zero = first == 0 || second == 0
        val one = first > 0 && second > 0 && (first == 1 || second == 1)
        val basic = first > 1 && second > 1
        assertEquals("Categories must be exhaustive and mutually exclusive for ($first,$second)",
            1, listOf(zero, one, basic).count { it })
        return when {
            zero -> "ZERO"
            one -> "ONE"
            else -> "BASIC"
        }
    }

    private fun additionDraws(categoryRoll: Int, pairIndex: Int, expectedPairCount: Int): Random = object : Random() {
        private var draw = 0
        override fun nextBits(bitCount: Int): Int = error("Addition selection must use bounded draws")
        override fun nextInt(until: Int): Int = when (draw++) {
            0 -> {
                assertEquals(100, until)
                categoryRoll
            }
            1 -> {
                assertEquals("Uniform draw must cover every allowed ordered pair", expectedPairCount, until)
                pairIndex
            }
            else -> error("Unexpected addition selection draw")
        }
    }
}
