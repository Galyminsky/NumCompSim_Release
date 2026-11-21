package me.proton.jobforandroid.compositionofnumbers.domain.entity

enum class EquationLevel { TEST, EASY, NORMAL, HARD }

/** An unevaluated tree. Invalid integer arithmetic returns null, never an arithmetic exception. */
sealed class EquationExpression {
    data class Number(val value: Int) : EquationExpression()
    object X : EquationExpression()
    data class Binary(val left: EquationExpression, val operation: Operation,
                      val right: EquationExpression) : EquationExpression()
    data class Group(val expression: EquationExpression) : EquationExpression()
    enum class Operation { ADD, SUBTRACT, MULTIPLY, DIVIDE }

    fun evaluate(x: Int, maximum: Int = Int.MAX_VALUE): Int? {
        val value: Long = when (this) {
            is Number -> this.value.toLong()
            X -> x.toLong()
            is Group -> return expression.evaluate(x, maximum)
            is Binary -> {
                val a = left.evaluate(x, maximum)?.toLong() ?: return null
                val b = right.evaluate(x, maximum)?.toLong() ?: return null
                when (operation) {
                    Operation.ADD -> a + b
                    Operation.SUBTRACT -> a - b
                    Operation.MULTIPLY -> a * b
                    Operation.DIVIDE -> if (b == 0L || a % b != 0L) return null else a / b
                }
            }
        }
        return if (value in 0L..maximum.toLong()) value.toInt() else null
    }
}

data class Equation(val level: EquationLevel, val template: EquationTemplate,
                    val left: EquationExpression, val right: EquationExpression)

/** Closed NORMAL/HARD catalogues; elementary forms are shared by TEST and EASY. */
enum class EquationTemplate {
    X_PLUS_A, A_PLUS_X, X_MINUS_A, A_MINUS_X, ADD_RESULT, SUBTRACT_RESULT,
    X_TIMES_A, A_TIMES_X, MULTIPLY_RESULT, X_DIV_A, A_DIV_X, DIVIDE_RESULT,
    NORMAL_1, NORMAL_2, NORMAL_3, NORMAL_4, NORMAL_5, NORMAL_6, NORMAL_7, NORMAL_8,
    HARD_1, HARD_2, HARD_3, HARD_4, HARD_5, HARD_6, HARD_7, HARD_8;

    fun equation(level: EquationLevel, a: Int, b: Int, result: Int, c: Int = 0): Equation {
        val sides = sides(EquationExpression.Number(a), EquationExpression.Number(b),
            EquationExpression.Number(c), EquationExpression.Number(result))
        return Equation(level, this, sides.first, sides.second)
    }

    internal fun sides(a: EquationExpression, b: EquationExpression, c: EquationExpression,
                       result: EquationExpression): Pair<EquationExpression, EquationExpression> {
        val x = EquationExpression.X
        fun add(l: EquationExpression, r: EquationExpression) =
            EquationExpression.Binary(l, EquationExpression.Operation.ADD, r)
        fun sub(l: EquationExpression, r: EquationExpression) =
            EquationExpression.Binary(l, EquationExpression.Operation.SUBTRACT, r)
        fun mul(l: EquationExpression, r: EquationExpression) =
            EquationExpression.Binary(l, EquationExpression.Operation.MULTIPLY, r)
        fun div(l: EquationExpression, r: EquationExpression) =
            EquationExpression.Binary(l, EquationExpression.Operation.DIVIDE, r)
        fun group(e: EquationExpression) = EquationExpression.Group(e)
        val left = when (this) {
            X_PLUS_A -> add(x, a)
            A_PLUS_X -> add(a, x)
            X_MINUS_A -> sub(x, a)
            A_MINUS_X -> sub(a, x)
            ADD_RESULT -> add(a, b)
            SUBTRACT_RESULT -> sub(a, b)
            X_TIMES_A -> mul(x, a)
            A_TIMES_X -> mul(a, x)
            MULTIPLY_RESULT -> mul(a, b)
            X_DIV_A -> div(x, a)
            A_DIV_X -> div(a, x)
            DIVIDE_RESULT -> div(a, b)
            NORMAL_1 -> add(mul(a, x), b)
            NORMAL_2 -> sub(mul(a, x), b)
            NORMAL_3 -> add(div(x, a), b)
            NORMAL_4 -> sub(div(x, a), b)
            NORMAL_5 -> add(div(a, x), b)
            NORMAL_6 -> sub(div(a, x), b)
            NORMAL_7 -> sub(a, mul(x, b))
            NORMAL_8 -> sub(a, div(x, b))
            HARD_1 -> sub(mul(a, group(add(x, b))), c)
            HARD_2 -> add(mul(a, group(sub(x, b))), c)
            HARD_3 -> add(mul(a, group(sub(b, x))), c)
            HARD_4 -> div(mul(a, group(add(x, b))), c)
            HARD_5 -> add(div(a, group(add(x, b))), c)
            HARD_6 -> add(div(a, group(sub(b, x))), c)
            HARD_7 -> sub(div(group(add(a, b)), x), c)
            HARD_8 -> add(div(group(sub(a, b)), x), c)
        }
        val right = when (this) {
            ADD_RESULT, SUBTRACT_RESULT, MULTIPLY_RESULT, DIVIDE_RESULT -> x
            else -> result
        }
        return left to right
    }
}
