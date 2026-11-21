package me.proton.jobforandroid.compositionofnumbers.domain.entity

import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.Binary
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.Group
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.Number
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.Operation
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.X
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationTemplate.*

object EquationValidator {
    /** History is supplied in presentation order, oldest first; no cross-session policy is inferred. */
    fun isValid(equation: Equation, previous: List<Equation> = emptyList()): Boolean {
        if (solutions(equation).size != 1) return false
        if (previous.takeLast(6).any { key(it, false) == key(equation, false) }) return false
        val lastTwo = previous.takeLast(2)
        return lastTwo.size < 2 || !lastTwo.all { key(it, true) == key(equation, true) }
    }

    /** Enumerates the entire permitted integer domain, including ambiguous equations. */
    fun solutions(equation: Equation): List<Int> {
        if (!allowed(equation.level, equation.template)) return emptyList()
        val values = parameters(equation) ?: return emptyList()
        if (values.any { (slot, value) -> value !in 0..(if (slot == -4) 1000 else 100) }) return emptyList()
        val maximumX = if (equation.level == EquationLevel.TEST) 20 else 100
        return (0..maximumX).filter { x -> validAt(equation, values, x) }
    }

    private fun allowed(level: EquationLevel, template: EquationTemplate): Boolean = when (level) {
        EquationLevel.TEST -> template in setOf(X_PLUS_A, A_PLUS_X, X_MINUS_A, A_MINUS_X)
        EquationLevel.EASY -> template.ordinal < NORMAL_1.ordinal
        EquationLevel.NORMAL -> template in NORMAL_1..NORMAL_8
        EquationLevel.HARD -> template in HARD_1..HARD_8
    }

    // Negative constants are private pattern slots, not parsed mathematical text.
    private fun parameters(equation: Equation): Map<Int, Int>? {
        val pattern = equation.template.sides(Number(-1), Number(-2), Number(-3), Number(-4))
        val values = mutableMapOf<Int, Int>()
        fun match(actual: EquationExpression, expected: EquationExpression): Boolean = when (expected) {
            is Number -> if (actual is Number) {
                val old = values[expected.value]
                values[expected.value] = actual.value
                old == null || old == actual.value
            } else false
            X -> actual === X
            is Group -> actual is Group && match(actual.expression, expected.expression)
            is Binary -> actual is Binary && actual.operation == expected.operation &&
                match(actual.left, expected.left) && match(actual.right, expected.right)
        }
        return if (match(equation.left, pattern.first) && match(equation.right, pattern.second)) values else null
    }

    private fun validAt(e: Equation, p: Map<Int, Int>, x: Int): Boolean {
        val a = p[-1] ?: 0
        val b = p[-2] ?: 0
        val c = p[-3] ?: 0
        if (e.level == EquationLevel.TEST) {
            return p.values.all { it in 0..20 } &&
                equalAt(e, x, 20)
        }
        if (e.level == EquationLevel.EASY) {
            val expression = e.left as? Binary ?: return false
            val l = expression.left.evaluate(x) ?: return false
            val r = expression.right.evaluate(x) ?: return false
            val result = expression.evaluate(x) ?: return false
            val ranges = when (expression.operation) {
                Operation.ADD, Operation.SUBTRACT -> l in 0..100 && r in 0..100 && result in 0..100
                Operation.MULTIPLY -> l in 1..10 && r in 1..10
                Operation.DIVIDE -> l in 0..100 && r in 1..10 && result in 0..10
            }
            return ranges && equalAt(e, x, 100)
        }
        val constraints = when (e.template) {
            NORMAL_1, NORMAL_2 -> a >= 1 && b >= 1
            NORMAL_3, NORMAL_4 -> a >= 2 && b >= 1
            NORMAL_5, NORMAL_6 -> x >= 1 && a >= 1 && b >= 1
            NORMAL_7, NORMAL_8 -> b >= 2
            HARD_1 -> a >= 2 && b >= 1 && c >= 1 && c != a * b
            HARD_2 -> a >= 2 && b >= 1 && c >= 1 && c != a * b && x >= b
            HARD_3 -> a >= 2 && b >= 1 && c >= 1 && b >= x
            HARD_4 -> a >= 2 && b >= 1 && c >= 2 && a != c
            HARD_5 -> a >= 1 && b >= 1 && c >= 1 && x + b >= 2
            HARD_6 -> a >= 1 && c >= 1 && b - x >= 2
            HARD_7 -> a >= 1 && b >= 1 && c >= 1 && x >= 2
            HARD_8 -> a > b && b >= 1 && c >= 1 && x >= 2
            else -> false
        }
        return constraints && equalAt(e, x, 1000)
    }

    private fun equalAt(e: Equation, x: Int, maximum: Int): Boolean {
        val left = e.left.evaluate(x, maximum) ?: return false
        val right = e.right.evaluate(x, maximum) ?: return false
        return left == right
    }

    private fun key(e: Equation, structure: Boolean): String {
        fun part(expression: EquationExpression): String = when (expression) {
            is Number -> if (structure) "n" else "n${expression.value};"
            X -> "x"
            is Group -> if (structure) "g(${part(expression.expression)})" else part(expression.expression)
            is Binary -> {
                val operands = listOf(part(expression.left), part(expression.right))
                val ordered = if (!structure && expression.operation in setOf(Operation.ADD, Operation.MULTIPLY))
                    operands.sorted() else operands
                "${expression.operation}(${ordered[0]},${ordered[1]})"
            }
        }
        val sides = listOf(part(e.left), part(e.right))
        return (if (structure) sides else sides.sorted()).joinToString("=")
    }
}
