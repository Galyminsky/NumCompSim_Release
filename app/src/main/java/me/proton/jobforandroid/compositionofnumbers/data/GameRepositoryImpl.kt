package me.proton.jobforandroid.compositionofnumbers.data

import me.proton.jobforandroid.compositionofnumbers.domain.entity.GameSettings
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Level
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Question
import me.proton.jobforandroid.compositionofnumbers.domain.repository.GameRepository
import kotlin.random.Random

object GameRepositoryImpl: GameRepository  {

    private enum class AdditionCategory { ZERO, ONE, BASIC }

    // Ordered pairs: (a, b) and (b, a) remain separate candidates. No session history.
    private val additionPairsByLevel by lazy {
        Level.entries.associateWith { level ->
            val maximum = getGameSettings(level).maxSumValue
            buildList {
                for (first in 0..maximum) {
                    for (second in 0..(maximum - first)) add(first to second)
                }
            }.groupBy { (first, second) ->
                when {
                    first == 0 || second == 0 -> AdditionCategory.ZERO
                    first == 1 || second == 1 -> AdditionCategory.ONE
                    else -> AdditionCategory.BASIC
                }
            }
        }
    }

    override fun generateQuestion(level: Level, countOfOptions: Int): Question =
        generateQuestion(level, countOfOptions, Random.Default)

    /** Controls only addition selection; answer options retain their existing implementation. */
    internal fun generateQuestion(level: Level, countOfOptions: Int, random: Random): Question {
        val maxSumValue = getGameSettings(level).maxSumValue
        validateRange(maxSumValue, countOfOptions)

        val (first, second) = selectAdditionPair(level, random)
        return Question(first + second, first, generateOptions(maxSumValue, countOfOptions, second))
    }

    private fun selectAdditionPair(level: Level, random: Random): Pair<Int, Int> {
        val (zeroPercent, onePercent) = when (level) {
            Level.TEST -> 30 to 30
            Level.EASY -> 15 to 20
            Level.NORMAL -> 10 to 15
            Level.HARD -> 5 to 10
        }
        val roll = random.nextInt(100)
        val category = when {
            roll < zeroPercent -> AdditionCategory.ZERO
            roll < zeroPercent + onePercent -> AdditionCategory.ONE
            else -> AdditionCategory.BASIC
        }
        return additionPairsByLevel.getValue(level).getValue(category).random(random)
    }

    override fun generateSubtractionQuestion(level: Level, countOfOptions: Int): Question =
        generateSubtractionQuestion(level, countOfOptions, Random.Default)

    internal fun generateSubtractionQuestion(level: Level, countOfOptions: Int, random: Random): Question {
        val maxValue = getGameSettings(level).maxSumValue
        validateRange(maxValue, countOfOptions)
        // Bijection: addition (b, c) -> subtraction (a=b+c, b), with result c.
        // For nonnegative b/c, zero or one in a cannot introduce a new category:
        // a=0 implies b=c=0; a=1 implies a zero in b/c. ZERO keeps priority.
        val (subtrahend, difference) = selectAdditionPair(level, random)
        val minuend = subtrahend + difference
        val unknownPosition = if (random.nextBoolean()) {
            Question.UnknownPosition.RESULT
        } else {
            Question.UnknownPosition.SECOND_OPERAND
        }
        val visibleNumber = if (unknownPosition == Question.UnknownPosition.RESULT) {
            subtrahend
        } else {
            difference
        }
        val rightAnswer = minuend - visibleNumber
        return Question(
            minuend, visibleNumber, generateOptions(maxValue, countOfOptions, rightAnswer),
            Question.Operation.SUBTRACTION, unknownPosition
        )
    }

    private val multiplicationPairsByLevel by lazy {
        Level.entries.associateWith { level ->
            buildList {
                for (first in 1..level.maxFactor) {
                    for (second in 1..level.maxFactor) add(first to second)
                }
            }.partition { (first, second) -> first == 1 || second == 1 }
        }
    }

    override fun generateMultiplicationQuestion(level: Level, countOfOptions: Int): Question =
        generateMultiplicationQuestion(level, countOfOptions, Random.Default)

    internal fun generateMultiplicationQuestion(level: Level, countOfOptions: Int, random: Random): Question {
        val maxFactor = level.maxFactor
        val maxProduct = (maxFactor.toLong() * maxFactor.toLong()).also {
            require(it <= Int.MAX_VALUE)
        }.toInt()
        validateRange(maxProduct, countOfOptions)
        val (first, second) = selectMultiplicationPair(level, random)
        val product = (first.toLong() * second.toLong()).also {
            require(it <= Int.MAX_VALUE)
        }.toInt()
        val unknownPosition = if (random.nextBoolean()) {
            Question.UnknownPosition.RESULT
        } else {
            Question.UnknownPosition.SECOND_OPERAND
        }
        val rightAnswer = if (unknownPosition == Question.UnknownPosition.RESULT) product else second
        return Question(
            product, first, generateOptions(maxProduct, countOfOptions, rightAnswer),
            Question.Operation.MULTIPLICATION, unknownPosition, second
        )
    }

    // The same positive ordered pair represents factors or (divisor, quotient).
    private fun selectMultiplicationPair(level: Level, random: Random): Pair<Int, Int> {
        val onePercent = when (level) {
            Level.TEST -> 40
            Level.EASY -> 25
            Level.NORMAL -> 15
            Level.HARD -> 10
        }
        val (onePairs, basicPairs) = multiplicationPairsByLevel.getValue(level)
        val pairs = if (random.nextInt(100) < onePercent) onePairs else basicPairs
        return pairs.random(random)
    }

    override fun generateDivisionQuestion(level: Level, countOfOptions: Int): Question =
        generateDivisionQuestion(level, countOfOptions, Random.Default)

    internal fun generateDivisionQuestion(level: Level, countOfOptions: Int, random: Random): Question {
        val maxDivisorAndQuotient = level.maxFactor
        val maxDividend = maxDivisorAndQuotient * maxDivisorAndQuotient
        validateRange(maxDividend, countOfOptions)
        val (divisor, quotient) = selectMultiplicationPair(level, random)
        val dividend = divisor * quotient
        val unknownPosition = if (random.nextBoolean()) {
            Question.UnknownPosition.RESULT
        } else {
            Question.UnknownPosition.SECOND_OPERAND
        }
        val rightAnswer = if (unknownPosition == Question.UnknownPosition.RESULT) quotient else divisor
        return Question(
            dividend, divisor, generateOptions(maxDividend, countOfOptions, rightAnswer),
            Question.Operation.DIVISION, unknownPosition, divisionQuotient = quotient
        )
    }

    private fun validateRange(maxSumValue: Int, countOfOptions: Int) {
        require(maxSumValue >= 5) {
            "maxSumValue must be at least 5 to provide six unique options"
        }
        require(maxSumValue < Int.MAX_VALUE) {
            "maxSumValue must be less than Int.MAX_VALUE to avoid upper-bound overflow"
        }
        require(countOfOptions in 1..(maxSumValue + 1)) {
            "countOfOptions must be between 1 and maxSumValue + 1"
        }
    }

    private fun generateOptions(maxSumValue: Int, countOfOptions: Int, rightAnswer: Int): List<Int> {
        val selectedWrongIndices = HashSet<Long>()
        val wrongCandidateCount = maxSumValue.toLong()
        for (index in wrongCandidateCount - (countOfOptions - 1) until wrongCandidateCount) {
            val candidate = Random.nextLong(index + 1)
            selectedWrongIndices.add(if (candidate in selectedWrongIndices) index else candidate)
        }
        val options = selectedWrongIndices.map { index ->
            (if (index >= rightAnswer.toLong()) index + 1 else index).toInt()
        }.toMutableList()
        options.add(rightAnswer)
        options.shuffle()
        return options
    }

    override fun getGameSettings(level: Level): GameSettings {
        return when (level) {
            Level.TEST -> {
               GameSettings (
                   10,
                   3,
                   50,
                   8
                       )
            }
            Level.EASY -> {
                GameSettings (
                    10,
                    10,
                    70,
                    60
                )
            }
            Level.NORMAL -> {
                GameSettings (
                    20,
                    20,
                    80,
                    60
                )
            }
            Level.HARD -> {
                GameSettings (
                    30,
                    30,
                    90,
                    90
                )
            }
        }
    }

}
