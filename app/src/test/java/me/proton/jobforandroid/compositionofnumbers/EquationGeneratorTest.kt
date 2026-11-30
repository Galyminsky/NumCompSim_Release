package me.proton.jobforandroid.compositionofnumbers

import me.proton.jobforandroid.compositionofnumbers.domain.entity.Equation
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.Binary
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.Group
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.Number
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.Operation
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.X
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationLevel
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationTemplate
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationTemplate.*
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationValidator
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.EquationGenerator
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class EquationGeneratorTest {
    @Test fun oneHundredSeedsPerLevelWithTwentyConsecutiveQuestions() {
        for (level in EquationLevel.values()) {
            val seen = mutableSetOf<EquationTemplate>()
            repeat(100) { seed ->
                val random = Random(seed)
                val history = mutableListOf<Equation>()
                repeat(20) {
                    val snapshot = history.toList()
                    val equation = EquationGenerator.generate(level, random, history)
                    assertEquals(snapshot, history) // caller owns the history
                    assertEquals(level, equation.level)
                    assertTrue("level=$level seed=$seed index=$it", EquationValidator.isValid(equation, history))
                    val solutions = EquationValidator.solutions(equation)
                    assertEquals(1, solutions.size)
                    val x = solutions.single()
                    assertEquals(equation.left.evaluate(x), equation.right.evaluate(x))
                    assertFalse(history.takeLast(6).any { sameEquation(it, equation) })
                    if (history.size >= 2) {
                        assertFalse(history.takeLast(2).all { shape(it) == shape(equation) })
                    }
                    seen.add(equation.template)
                    history.add(equation)
                }
            }
            when (level) {
                EquationLevel.NORMAL -> assertEquals(normalTemplates.toSet(), seen)
                EquationLevel.HARD -> assertEquals(hardTemplates.toSet(), seen)
                else -> Unit
            }
        }
    }

    @Test fun eachApprovedTemplateCanBeRequestedWithoutEstablishingQuotas() {
        for ((level, templates) in listOf(
            EquationLevel.TEST to listOf(X_PLUS_A, A_PLUS_X, X_MINUS_A, A_MINUS_X),
            EquationLevel.EASY to listOf(X_PLUS_A, A_PLUS_X, X_MINUS_A, A_MINUS_X,
                ADD_RESULT, SUBTRACT_RESULT, X_TIMES_A, A_TIMES_X, MULTIPLY_RESULT,
                X_DIV_A, A_DIV_X, DIVIDE_RESULT),
            EquationLevel.NORMAL to normalTemplates,
            EquationLevel.HARD to hardTemplates
        )) {
            templates.forEachIndexed { index, template ->
                val equation = EquationGenerator.generate(level, Random(index), template = template)
                assertEquals(template, equation.template)
                assertTrue(EquationValidator.isValid(equation))
            }
        }
    }

    @Test fun sameSeedAndSameHistoryProduceTheSameSequence() {
        for (level in EquationLevel.values()) {
            val firstRandom = Random(8123)
            val secondRandom = Random(8123)
            val first = mutableListOf<Equation>()
            val second = mutableListOf<Equation>()
            repeat(40) {
                first.add(EquationGenerator.generate(level, firstRandom, first))
                second.add(EquationGenerator.generate(level, secondRandom, second))
            }
            assertEquals(first, second)
        }
    }

    @Test fun equalitySideAndCommutativePermutationsCannotReappear() {
        val level = EquationLevel.NORMAL
        val seed = 317
        val original = EquationGenerator.generate(level, Random(seed), template = NORMAL_1)
        val outer = original.left as Binary
        val product = outer.left as Binary
        val commuted = original.copy(left = outer.copy(left = product.copy(
            left = product.right, right = product.left)))
        val swapped = original.copy(left = original.right, right = original.left)
        for (permutation in listOf(commuted, swapped,
            commuted.copy(left = commuted.right, right = commuted.left))) {
            val history = listOf(permutation)
            assertFalse(EquationValidator.isValid(original, history))
            val generated = EquationGenerator.generate(level, Random(seed), history, NORMAL_1)
            assertTrue(EquationValidator.isValid(generated, history))
            assertFalse(sameEquation(original, generated))
        }
    }

    @Test fun aThirdIdenticalStructureIsImpossibleWhenTheTemplateIsRestricted() {
        val first = NORMAL_1.equation(EquationLevel.NORMAL, 2, 1, 7)
        val second = NORMAL_1.equation(EquationLevel.NORMAL, 3, 2, 14)
        val error = assertThrows(IllegalStateException::class.java) {
            EquationGenerator.generate(EquationLevel.NORMAL, Random(10), listOf(first, second),
                template = NORMAL_1, maxAttempts = 16)
        }
        assertTrue(error.message.orEmpty().contains("16 attempts"))
        // Unrestricted generation must select another structure rather than relax the rule.
        val next = EquationGenerator.generate(EquationLevel.NORMAL, Random(10), listOf(first, second))
        assertNotEquals(shape(second), shape(next))
        assertTrue(EquationValidator.isValid(next, listOf(first, second)))
    }

    @Test fun onlyTheLastSixEquationsBlockAnExactRepeat() {
        val level = EquationLevel.NORMAL
        val original = EquationGenerator.generate(level, Random(52), template = NORMAL_1)
        val filler = NORMAL_2.equation(level, 2, 1, 5)
        val inside = listOf(original) + List(5) { filler }
        val outside = listOf(original) + List(6) { filler }
        val blocked = EquationGenerator.generate(level, Random(52), inside, NORMAL_1)
        assertFalse(sameEquation(original, blocked))
        assertTrue(EquationValidator.isValid(blocked, inside))
        assertEquals(original, EquationGenerator.generate(level, Random(52), outside, NORMAL_1))
    }

    @Test fun attemptBudgetAndWrongLevelFailExplicitly() {
        assertThrows(IllegalStateException::class.java) {
            EquationGenerator.generate(EquationLevel.HARD, Random(1), maxAttempts = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            EquationGenerator.generate(EquationLevel.TEST, Random(1), template = HARD_1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            EquationGenerator.generate(EquationLevel.EASY, Random(1), maxAttempts = -1)
        }
    }

    @Test fun failedNumberCandidateRetriesTheSameSelectedTemplate() {
        var templateDraws = 0
        var xDraws = 0
        val random = object : Random() {
            override fun nextBits(bitCount: Int) = 0
            override fun nextInt(until: Int): Int = when (until) {
                8 -> { templateDraws++; 2 } // NORMAL_3
                101 -> if (xDraws++ == 0) 1 else 4 // x=1 has no allowed divisor; x=4 does.
                else -> 0
            }
            override fun nextInt(from: Int, until: Int) = from
        }
        val equation = EquationGenerator.generate(EquationLevel.NORMAL, random, maxAttempts = 2)
        assertEquals(NORMAL_3, equation.template)
        assertEquals(1, templateDraws)
        assertEquals(2, xDraws)
        assertTrue(EquationValidator.isValid(equation))
    }

    @Test fun exhaustedNumberSearchFailsWithoutSwitchingTemplates() {
        var templateDraws = 0
        var xDraws = 0
        val random = object : Random() {
            override fun nextBits(bitCount: Int) = 0
            override fun nextInt(until: Int): Int = when (until) {
                8 -> { templateDraws++; 2 }
                101 -> { xDraws++; 1 }
                else -> 0
            }
        }
        val error = assertThrows(IllegalStateException::class.java) {
            EquationGenerator.generate(EquationLevel.NORMAL, random, maxAttempts = 4)
        }
        assertEquals(1, templateDraws)
        assertEquals(4, xDraws)
        assertTrue(error.message.orEmpty().contains("template=NORMAL_3"))
    }

    @Test fun rejectedExactRepeatAlsoKeepsTheSelectedTemplate() {
        var templateDraws = 0
        var xDraws = 0
        var parameters = 0
        val random = object : Random() {
            override fun nextBits(bitCount: Int) = 0
            override fun nextInt(until: Int): Int = when (until) {
                8 -> { templateDraws++; 0 } // NORMAL_1
                101 -> 4 + xDraws++
                else -> 0
            }
            override fun nextInt(from: Int, until: Int) = if (parameters++ % 2 == 0) 2 else 1
        }
        val previous = NORMAL_1.equation(EquationLevel.NORMAL, 2, 1, 9)
        val equation = EquationGenerator.generate(EquationLevel.NORMAL, random, listOf(previous), maxAttempts = 2)
        assertEquals(NORMAL_1, equation.template)
        assertEquals(1, templateDraws)
        assertEquals(2, xDraws)
        assertTrue(EquationValidator.isValid(equation, listOf(previous)))
        assertFalse(sameEquation(previous, equation))
    }

    @Test fun testRetainsItsPerAttemptTemplateSelectionAndCanonicalHistory() {
        var templateDraws = 0
        val random = object : Random() {
            override fun nextBits(bitCount: Int) = 0
            override fun nextInt(until: Int) = if (until == 4) templateDraws++ else 0
            override fun nextInt(from: Int, until: Int) = from
        }
        val previous = X_PLUS_A.equation(EquationLevel.TEST, 0, 0, 0)
        val equation = EquationGenerator.generate(EquationLevel.TEST, random, listOf(previous), maxAttempts = 3)
        assertEquals(3, templateDraws)
        assertEquals(X_MINUS_A, equation.template)
        assertTrue(EquationValidator.isValid(equation, listOf(previous)))
    }

    @Test fun easyGroupBoundaryAndAllSixIndicesSelectTheExpectedTemplate() {
        for (roll in 0 until 100) for (index in 0 until 6) {
            var selectionDraws = 0
            val random = object : Random() {
                override fun nextBits(bitCount: Int) = 0
                override fun nextInt(until: Int): Int = when (selectionDraws++) {
                    0 -> { assertEquals(100, until); roll }
                    1 -> { assertEquals(6, until); index }
                    else -> if (until == 101) 6 else 0
                }
                override fun nextInt(from: Int, until: Int) = from
            }
            val expected = if (roll < 70) easyArithmeticTemplates[index] else easyTabularTemplates[index]
            val equation = EquationGenerator.generate(EquationLevel.EASY, random)
            assertEquals(expected, equation.template)
            assertTrue(EquationValidator.isValid(equation))
        }
    }

    @Test fun everyBalancedTemplateCanYieldToTheExistingThirdStructureRestriction() {
        for ((level, templates) in listOf(EquationLevel.EASY to (easyArithmeticTemplates + easyTabularTemplates),
            EquationLevel.NORMAL to normalTemplates, EquationLevel.HARD to hardTemplates)) {
            for (template in templates) {
                val random = Random(700 + template.ordinal)
                val first = EquationGenerator.generate(level, random, template = template)
                val second = EquationGenerator.generate(level, random, listOf(first), template)
                val previous = listOf(first, second)
                val next = EquationGenerator.generate(level, random, previous)
                assertNotEquals(shape(second), shape(next))
                assertTrue(EquationValidator.isValid(next, previous))
            }
        }
    }

    @Test(timeout = 3600000) fun testSixtyThousandQuestionsPreserveTheExistingAlgorithmAndHistory() =
        assertSixtyThousandQuestions(EquationLevel.TEST)

    @Test(timeout = 3600000) fun easySixtyThousandQuestionsMeetGroupAndTemplateTargets() =
        assertSixtyThousandQuestions(EquationLevel.EASY)

    @Test(timeout = 3600000) fun normalSixtyThousandQuestionsMeetTemplateTargets() =
        assertSixtyThousandQuestions(EquationLevel.NORMAL)

    @Test(timeout = 3600000) fun hardSixtyThousandQuestionsMeetTemplateTargets() =
        assertSixtyThousandQuestions(EquationLevel.HARD)

    private fun assertSixtyThousandQuestions(level: EquationLevel) {
        val random = Random(70000 + level.ordinal)
        val history = ArrayList<Equation>(6)
        val counts = mutableMapOf<EquationTemplate, Int>()
        repeat(60000) { index ->
            val equation = try { EquationGenerator.generate(level, random, history) }
            catch (failure: IllegalStateException) { throw AssertionError("$level index=$index", failure) }
            val context = "$level index=$index template=${equation.template}"
            assertEquals(level, equation.level)
            val solutions = EquationValidator.solutions(equation)
            assertEquals(context, 1, solutions.size)
            val x = solutions.single()
            assertEquals(context, equation.left.evaluate(x), equation.right.evaluate(x))
            assertFalse(context, history.any { sameEquation(it, equation) })
            if (history.size >= 2) assertFalse(context, history.takeLast(2).all { shape(it) == shape(equation) })
            counts[equation.template] = (counts[equation.template] ?: 0) + 1
            history.add(equation)
            if (history.size > 6) history.removeAt(0)
        }
        assertEquals(60000, counts.values.sum())
        when (level) {
            EquationLevel.TEST -> assertEquals(setOf(X_PLUS_A, A_PLUS_X, X_MINUS_A, A_MINUS_X), counts.keys)
            EquationLevel.EASY -> {
                val arithmeticCount = easyArithmeticTemplates.sumOf { counts[it] ?: 0 }
                val tabularCount = easyTabularTemplates.sumOf { counts[it] ?: 0 }
                assertEquals(70.0, arithmeticCount / 600.0, 2.0)
                assertEquals(30.0, tabularCount / 600.0, 2.0)
                for (group in listOf(easyArithmeticTemplates, easyTabularTemplates)) {
                    val total = group.sumOf { counts[it] ?: 0 }
                    for (template in group) {
                        assertEquals("$level/$template within group", 100.0 / 6,
                            100.0 * (counts[template] ?: 0) / total, 2.0)
                        assertEquals("$level/$template overall", if (template in easyArithmeticTemplates) 70.0 / 6 else 5.0,
                            (counts[template] ?: 0) / 600.0, 2.0)
                    }
                }
            }
            EquationLevel.NORMAL, EquationLevel.HARD -> {
                val templates = if (level == EquationLevel.NORMAL) normalTemplates else hardTemplates
                assertEquals(templates.toSet(), counts.keys)
                for (template in templates) assertEquals("$level/$template", 12.5, (counts[template] ?: 0) / 600.0, 2.0)
            }
        }
        println("Equation templates level=$level n=60000 counts=$counts percentages=${counts.mapValues { it.value / 600.0 }}")
    }

    // Independent tree comparison: commutative operands and equality sides may swap;
    // associativity and arbitrary algebraic equivalence are deliberately not introduced.
    private fun sameEquation(first: Equation, second: Equation): Boolean {
        fun same(a: EquationExpression, b: EquationExpression): Boolean {
            if (a is Group) return same(a.expression, b)
            if (b is Group) return same(a, b.expression)
            return when (a) {
                is Number -> b is Number && a.value == b.value
                X -> b === X
                is Binary -> b is Binary && a.operation == b.operation && (
                    (same(a.left, b.left) && same(a.right, b.right)) ||
                        (a.operation in setOf(Operation.ADD, Operation.MULTIPLY) &&
                            same(a.left, b.right) && same(a.right, b.left)))
                is Group -> false // unwrapped above
            }
        }
        return (same(first.left, second.left) && same(first.right, second.right)) ||
            (same(first.left, second.right) && same(first.right, second.left))
    }

    private fun shape(equation: Equation): Pair<EquationExpression, EquationExpression> {
        fun erase(e: EquationExpression): EquationExpression = when (e) {
            is Number -> Number(0)
            X -> X
            is Binary -> e.copy(left = erase(e.left), right = erase(e.right))
            is Group -> Group(erase(e.expression))
        }
        return erase(equation.left) to erase(equation.right)
    }

    private val normalTemplates = listOf(NORMAL_1, NORMAL_2, NORMAL_3, NORMAL_4,
        NORMAL_5, NORMAL_6, NORMAL_7, NORMAL_8)
    private val hardTemplates = listOf(HARD_1, HARD_2, HARD_3, HARD_4,
        HARD_5, HARD_6, HARD_7, HARD_8)
    private val easyArithmeticTemplates = listOf(X_PLUS_A, A_PLUS_X, X_MINUS_A, A_MINUS_X, ADD_RESULT, SUBTRACT_RESULT)
    private val easyTabularTemplates = listOf(X_TIMES_A, A_TIMES_X, MULTIPLY_RESULT, X_DIV_A, A_DIV_X, DIVIDE_RESULT)
}
