package me.proton.jobforandroid.compositionofnumbers.data

import me.proton.jobforandroid.compositionofnumbers.domain.entity.GameSettings
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Level
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Question
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ArithmeticHistory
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

    override fun generateQuestion(level: Level, countOfOptions: Int, history: ArithmeticHistory?): Question =
        generateQuestion(level, countOfOptions, Random.Default, history)

    /** Controls only addition selection; answer options retain their existing implementation. */
    internal fun generateQuestion(level: Level, countOfOptions: Int, random: Random, history: ArithmeticHistory? = null): Question {
        validateHistory(history, level, Question.Operation.ADDITION)
        val maxSumValue = getGameSettings(level).maxSumValue
        validateRange(maxSumValue, countOfOptions)

        val (first, second) = selectAdditionPair(level, random) { (a, b) -> history?.permits(a, b, b) != false }
        return Question(first + second, first, generateOptions(maxSumValue, countOfOptions, second))
    }

    private fun selectAdditionPair(level: Level, random: Random, accepts: (Pair<Int, Int>) -> Boolean): Pair<Int, Int> {
        val (zeroPercent, onePercent) = when (level) {
            Level.TEST -> 30 to 30
            Level.EASY -> 15 to 20
            Level.NORMAL -> 10 to 15
            Level.HARD -> 5 to 10
        }
        val pools = additionPairsByLevel.getValue(level)
        return selectPair(listOf(zeroPercent to pools.getValue(AdditionCategory.ZERO),
            onePercent to pools.getValue(AdditionCategory.ONE),
            (100 - zeroPercent - onePercent) to pools.getValue(AdditionCategory.BASIC)), random, accepts)
    }

    override fun generateSubtractionQuestion(level: Level, countOfOptions: Int, history: ArithmeticHistory?): Question =
        generateSubtractionQuestion(level, countOfOptions, Random.Default, history)

    internal fun generateSubtractionQuestion(level: Level, countOfOptions: Int, random: Random, history: ArithmeticHistory? = null): Question {
        validateHistory(history, level, Question.Operation.SUBTRACTION)
        val maxValue = getGameSettings(level).maxSumValue
        validateRange(maxValue, countOfOptions)
        // Bijection: addition (b, c) -> subtraction (a=b+c, b), with result c.
        // For nonnegative b/c, zero or one in a cannot introduce a new category:
        // a=0 implies b=c=0; a=1 implies a zero in b/c. ZERO keeps priority.
        val unknownPosition = if (random.nextBoolean()) {
            Question.UnknownPosition.RESULT
        } else {
            Question.UnknownPosition.SECOND_OPERAND
        }
        val (subtrahend, difference) = selectAdditionPair(level, random) { (b, c) ->
            history?.permits(b + c, b, if (unknownPosition == Question.UnknownPosition.RESULT) c else b) != false
        }
        val minuend = subtrahend + difference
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

    override fun generateMultiplicationQuestion(level: Level, countOfOptions: Int, history: ArithmeticHistory?): Question =
        generateMultiplicationQuestion(level, countOfOptions, Random.Default, history)

    internal fun generateMultiplicationQuestion(level: Level, countOfOptions: Int, random: Random, history: ArithmeticHistory? = null): Question {
        validateHistory(history, level, Question.Operation.MULTIPLICATION)
        val maxFactor = level.maxFactor
        val maxProduct = (maxFactor.toLong() * maxFactor.toLong()).also {
            require(it <= Int.MAX_VALUE)
        }.toInt()
        validateRange(maxProduct, countOfOptions)
        val unknownPosition = if (random.nextBoolean()) {
            Question.UnknownPosition.RESULT
        } else {
            Question.UnknownPosition.SECOND_OPERAND
        }
        val (first, second) = selectMultiplicationPair(level, random) { (a, b) ->
            history?.permits(a, b, if (unknownPosition == Question.UnknownPosition.RESULT) a * b else b) != false
        }
        val product = (first.toLong() * second.toLong()).also { require(it <= Int.MAX_VALUE) }.toInt()
        val rightAnswer = if (unknownPosition == Question.UnknownPosition.RESULT) product else second
        return Question(
            product, first, generateOptions(maxProduct, countOfOptions, rightAnswer),
            Question.Operation.MULTIPLICATION, unknownPosition, second
        )
    }

    // The same positive ordered pair represents factors or (divisor, quotient).
    private fun selectMultiplicationPair(level: Level, random: Random, accepts: (Pair<Int, Int>) -> Boolean): Pair<Int, Int> {
        val onePercent = when (level) {
            Level.TEST -> 40
            Level.EASY -> 25
            Level.NORMAL -> 15
            Level.HARD -> 10
        }
        val (onePairs, basicPairs) = multiplicationPairsByLevel.getValue(level)
        return selectPair(listOf(onePercent to onePairs, (100 - onePercent) to basicPairs), random, accepts)
    }

    override fun generateDivisionQuestion(level: Level, countOfOptions: Int, history: ArithmeticHistory?): Question =
        generateDivisionQuestion(level, countOfOptions, Random.Default, history)

    internal fun generateDivisionQuestion(level: Level, countOfOptions: Int, random: Random, history: ArithmeticHistory? = null): Question {
        validateHistory(history, level, Question.Operation.DIVISION)
        val maxDivisorAndQuotient = level.maxFactor
        val maxDividend = maxDivisorAndQuotient * maxDivisorAndQuotient
        validateRange(maxDividend, countOfOptions)
        val unknownPosition = if (random.nextBoolean()) {
            Question.UnknownPosition.RESULT
        } else {
            Question.UnknownPosition.SECOND_OPERAND
        }
        val (divisor, quotient) = selectMultiplicationPair(level, random) { (b, c) ->
            history?.permits(b, c, if (unknownPosition == Question.UnknownPosition.RESULT) c else b) != false
        }
        val dividend = divisor * quotient
        val rightAnswer = if (unknownPosition == Question.UnknownPosition.RESULT) quotient else divisor
        return Question(
            dividend, divisor, generateOptions(maxDividend, countOfOptions, rightAnswer),
            Question.Operation.DIVISION, unknownPosition, divisionQuotient = quotient
        )
    }

    private fun validateHistory(history: ArithmeticHistory?, level: Level, operation: Question.Operation) {
        require(history == null || history.level == level && history.operation == operation)
    }

    /** Bounded catalogue scan; options are built only once after a permitted pair is selected. */
    private fun selectPair(categories: List<Pair<Int, List<Pair<Int, Int>>>>, random: Random,
                           accepts: (Pair<Int, Int>) -> Boolean): Pair<Int, Int> {
        fun weightedIndex(pools: List<Pair<Int, List<Pair<Int, Int>>>>): Int {
            var ticket = random.nextInt(pools.sumOf { it.first })
            return pools.indices.first { index -> ticket -= pools[index].first; ticket < 0 }
        }
        val preferred = weightedIndex(categories)
        val allowed = categories[preferred].second.filter(accepts)
        if (allowed.isNotEmpty()) return allowed.random(random)
        val alternatives = categories.filterIndexed { index, _ -> index != preferred }
            .map { (weight, pairs) -> weight to pairs.filter(accepts) }.filter { it.second.isNotEmpty() }
        check(alternatives.isNotEmpty()) { "Arithmetic generation conflict: no fact satisfies history and answer constraints" }
        val fallback = if (alternatives.size == 1) alternatives.single() else alternatives[weightedIndex(alternatives)]
        return fallback.second.random(random)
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
                   8,
                   untimedQuestionCount = 6
                       )
            }
            Level.EASY -> {
                GameSettings (
                    10,
                    10,
                    70,
                    60,
                    untimedQuestionCount = 14
                )
            }
            Level.NORMAL -> {
                GameSettings (
                    20,
                    20,
                    80,
                    60,
                    untimedQuestionCount = 25
                )
            }
            Level.HARD -> {
                GameSettings (
                    30,
                    30,
                    90,
                    90,
                    untimedQuestionCount = 33
                )
            }
        }
    }

}
