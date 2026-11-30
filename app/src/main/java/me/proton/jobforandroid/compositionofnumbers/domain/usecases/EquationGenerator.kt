package me.proton.jobforandroid.compositionofnumbers.domain.usecases

import me.proton.jobforandroid.compositionofnumbers.domain.entity.Equation
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.Binary
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.Group
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.Number
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.X
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationLevel
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationTemplate
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationTemplate.*
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationValidator
import kotlin.random.Random

/** Produces one question; the caller owns Random and the chronological presentation history. */
object EquationGenerator {
    /** A requested template restricts this call only; it does not establish session quotas.
     * Exhaustion means the bounded search failed, not a proof that the whole domain is empty.
     */
    fun generate(
        level: EquationLevel,
        random: Random = Random.Default,
        previous: List<Equation> = emptyList(),
        template: EquationTemplate? = null,
        maxAttempts: Int = 4096
    ): Equation {
        require(maxAttempts >= 0) { "maxAttempts must be nonnegative" }
        val templates = when (level) {
            EquationLevel.TEST -> listOf(X_PLUS_A, A_PLUS_X, X_MINUS_A, A_MINUS_X)
            EquationLevel.EASY -> EquationTemplate.values().filter { it.ordinal < NORMAL_1.ordinal }
            EquationLevel.NORMAL -> EquationTemplate.values().filter { it in NORMAL_1..NORMAL_8 }
            EquationLevel.HARD -> EquationTemplate.values().filter { it in HARD_1..HARD_8 }
        }
        require(template == null || template in templates) { "Template does not belong to $level" }
        val history = previous.takeLast(6)
        // TEST retains its original per-attempt template draw and Random consumption.
        val selectedTemplate = template ?: if (level == EquationLevel.TEST) null else
            selectTemplate(level, templates, history, random)
        repeat(maxAttempts) {
            val selected = selectedTemplate ?: templates.random(random)
            val x = random.nextInt(if (level == EquationLevel.TEST) 21 else 101)
            val candidate = candidate(level, selected, x, random) ?: return@repeat
            // This is the only acceptance gate, including uniqueness and both history rules.
            if (EquationValidator.isValid(candidate, history)) return candidate
        }
        throw IllegalStateException("No valid $level equation found in $maxAttempts attempts (template=$selectedTemplate)")
    }

    private fun selectTemplate(level: EquationLevel, templates: List<EquationTemplate>,
                               history: List<Equation>, random: Random): EquationTemplate {
        val lastTwo = history.takeLast(2)
        val eligible = if (lastTwo.size < 2) templates else templates.filter { t ->
            val pattern = t.equation(level, 0, 0, 0)
            !lastTwo.all { sameStructure(it.left, pattern.left) && sameStructure(it.right, pattern.right) }
        }
        val pool = if (level == EquationLevel.EASY) {
            if (random.nextInt(100) < 70) eligible.filter { it in X_PLUS_A..SUBTRACT_RESULT }
            else eligible.filter { it in X_TIMES_A..DIVIDE_RESULT }
        } else eligible
        check(pool.isNotEmpty()) { "No $level template satisfies the structure history" }
        return pool.random(random)
    }

    // Exact structural comparison for template eligibility: numbers disappear, order and groups remain.
    // Mathematical acceptance and the six-question history still belong solely to EquationValidator.
    private fun sameStructure(actual: EquationExpression, pattern: EquationExpression): Boolean = when (pattern) {
        is Number -> actual is Number
        X -> actual === X
        is Group -> actual is Group && sameStructure(actual.expression, pattern.expression)
        is Binary -> actual is Binary && actual.operation == pattern.operation &&
            sameStructure(actual.left, pattern.left) && sameStructure(actual.right, pattern.right)
    }

    private fun candidate(level: EquationLevel, t: EquationTemplate, x: Int, random: Random): Equation? {
        fun pick(low: Int, high: Int): Int? =
            if (low > high) null else random.nextInt(low, high + 1)
        fun divisor(low: Int, high: Int, number: Int, excluded: Int? = null): Int? =
            (low..high).filter { it != excluded && number % it == 0 }.randomOrNull(random)
        var a = 0
        var b = 0
        var c = 0
        val maximum = if (level == EquationLevel.TEST) 20 else 100
        when (t) {
            X_PLUS_A, A_PLUS_X -> a = pick(0, maximum - x) ?: return null
            X_MINUS_A -> a = pick(0, x) ?: return null
            A_MINUS_X -> a = pick(x, maximum) ?: return null
            ADD_RESULT -> {
                a = pick(0, x) ?: return null
                b = x - a
            }
            SUBTRACT_RESULT -> {
                b = pick(0, 100 - x) ?: return null
                a = x + b
            }
            X_TIMES_A, A_TIMES_X -> {
                if (x !in 1..10) return null
                a = pick(1, 10) ?: return null
            }
            MULTIPLY_RESULT -> {
                a = (1..10).filter { x % it == 0 && x / it in 1..10 }.randomOrNull(random) ?: return null
                b = x / a
            }
            X_DIV_A -> a = (1..10).filter { x % it == 0 && x / it <= 10 }.randomOrNull(random) ?: return null
            A_DIV_X -> {
                if (x !in 1..10) return null
                a = x * (pick(1, 10) ?: return null)
            }
            DIVIDE_RESULT -> {
                if (x !in 0..10) return null
                b = pick(1, 10) ?: return null
                a = x * b
            }
            NORMAL_1, NORMAL_2 -> {
                a = pick(1, 100) ?: return null
                b = pick(1, 100) ?: return null
            }
            NORMAL_3, NORMAL_4 -> {
                a = divisor(2, 100, x) ?: return null
                b = pick(1, if (t == NORMAL_4) x / a else 100) ?: return null
            }
            NORMAL_5, NORMAL_6 -> {
                if (x < 1) return null
                val quotient = pick(1, 100 / x) ?: return null
                a = x * quotient
                b = pick(1, if (t == NORMAL_6) quotient else 100) ?: return null
            }
            NORMAL_7 -> {
                b = pick(2, if (x == 0) 100 else minOf(100, 100 / x)) ?: return null
                a = pick(x * b, 100) ?: return null
            }
            NORMAL_8 -> {
                b = divisor(2, 100, x) ?: return null
                a = pick(x / b, 100) ?: return null
            }
            HARD_1, HARD_2, HARD_3 -> {
                a = pick(2, 100) ?: return null
                b = when (t) {
                    HARD_2 -> pick(1, x)
                    HARD_3 -> pick(maxOf(1, x), 100)
                    else -> pick(1, 100)
                } ?: return null
                c = pick(1, 100) ?: return null
            }
            HARD_4 -> {
                a = pick(2, 100) ?: return null
                b = pick(1, 100) ?: return null
                c = divisor(2, 100, a * (x + b), a) ?: return null
            }
            HARD_5 -> {
                b = pick(maxOf(1, 2 - x), 100 - x) ?: return null
                a = (x + b) * (pick(1, 100 / (x + b)) ?: return null)
                c = pick(1, 100) ?: return null
            }
            HARD_6 -> {
                val denominator = pick(2, 100 - x) ?: return null
                b = x + denominator
                a = denominator * (pick(1, 100 / denominator) ?: return null)
                c = pick(1, 100) ?: return null
            }
            HARD_7 -> {
                if (x < 2) return null
                val quotient = pick(1, 200 / x) ?: return null
                val sum = x * quotient
                a = pick(maxOf(1, sum - 100), minOf(100, sum - 1)) ?: return null
                b = sum - a
                c = pick(1, minOf(100, quotient)) ?: return null
            }
            HARD_8 -> {
                if (x < 2) return null
                val difference = x * (pick(1, 99 / x) ?: return null)
                b = pick(1, 100 - difference) ?: return null
                a = b + difference
                c = pick(1, 100) ?: return null
            }
        }
        val draft = t.equation(level, a, b, 0, c)
        if (draft.right === X) {
            return if (draft.left.evaluate(x) == x) draft else null
        }
        val result = draft.left.evaluate(x, if (level == EquationLevel.TEST) 20 else
            if (level == EquationLevel.EASY) 100 else 1000) ?: return null
        return draft.copy(right = Number(result))
    }
}
