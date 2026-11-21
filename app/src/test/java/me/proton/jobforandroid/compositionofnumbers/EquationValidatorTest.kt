package me.proton.jobforandroid.compositionofnumbers

import me.proton.jobforandroid.compositionofnumbers.domain.entity.*
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.Binary
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.Group
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.Number
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.Operation
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.X
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationLevel.*
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationTemplate.*
import org.junit.Assert.*
import org.junit.Test

class EquationValidatorTest {
    private fun check(e: Equation, solution: Int) {
        assertTrue(e.toString(), EquationValidator.isValid(e))
        assertEquals(listOf(solution), EquationValidator.solutions(e))
        assertEquals(e.left.evaluate(solution), e.right.evaluate(solution))
    }

    private fun reject(e: Equation) = assertFalse(e.toString(), EquationValidator.isValid(e))

    @Test fun testHasExactlyFourFormsAndInclusiveBounds() {
        check(X_PLUS_A.equation(TEST, 0, 0, 0), 0)
        check(A_PLUS_X.equation(TEST, 0, 0, 20), 20)
        check(X_MINUS_A.equation(TEST, 20, 0, 0), 20)
        check(A_MINUS_X.equation(TEST, 20, 0, 20), 0)
        reject(X_PLUS_A.equation(TEST, 1, 0, 21))
        reject(A_MINUS_X.equation(TEST, 21, 0, 20))
        reject(X_MINUS_A.equation(TEST, -1, 0, 0))
        reject(X_PLUS_A.equation(TEST, 1, 0, 0)) // negative solution
        reject(ADD_RESULT.equation(TEST, 1, 2, 0))
        reject(X_TIMES_A.equation(TEST, 2, 0, 4))
    }

    @Test fun easySupportsAllOperationsAndUnknownInEachPosition() {
        check(X_PLUS_A.equation(EASY, 1, 0, 100), 99)
        check(A_PLUS_X.equation(EASY, 1, 0, 100), 99)
        check(ADD_RESULT.equation(EASY, 99, 1, 0), 100)
        check(X_MINUS_A.equation(EASY, 1, 0, 99), 100)
        check(A_MINUS_X.equation(EASY, 100, 0, 0), 100)
        check(SUBTRACT_RESULT.equation(EASY, 100, 100, 0), 0)
        check(X_TIMES_A.equation(EASY, 10, 0, 100), 10)
        check(A_TIMES_X.equation(EASY, 10, 0, 100), 10)
        check(MULTIPLY_RESULT.equation(EASY, 10, 10, 0), 100)
        check(X_DIV_A.equation(EASY, 10, 0, 10), 100)
        check(A_DIV_X.equation(EASY, 100, 0, 10), 10)
        check(DIVIDE_RESULT.equation(EASY, 0, 10, 0), 0)
        reject(ADD_RESULT.equation(EASY, 100, 1, 0))
        reject(MULTIPLY_RESULT.equation(EASY, 0, 10, 0))
        reject(MULTIPLY_RESULT.equation(EASY, 11, 2, 0))
        reject(DIVIDE_RESULT.equation(EASY, 101, 1, 0))
        reject(DIVIDE_RESULT.equation(EASY, 100, 1, 0)) // quotient > 10
        reject(DIVIDE_RESULT.equation(EASY, 0, 11, 0))
        reject(DIVIDE_RESULT.equation(EASY, 7, 2, 0))
        reject(DIVIDE_RESULT.equation(EASY, 0, 0, 0))
        reject(A_DIV_X.equation(EASY, 10, 0, 0))
    }

    @Test fun ambiguousAndDegenerateEquationsAreNotValidatedByOneSubstitution() {
        val ambiguous = A_DIV_X.equation(EASY, 0, 0, 0)
        assertEquals(0, ambiguous.left.evaluate(1))
        assertEquals((1..10).toList(), EquationValidator.solutions(ambiguous))
        reject(ambiguous)
        reject(A_TIMES_X.equation(EASY, 0, 0, 0))
        reject(NORMAL_1.equation(NORMAL, 0, 1, 1))
        reject(HARD_1.equation(HARD, 0, 1, 0, 1))
    }

    @Test fun everyNormalTemplateHasValidAndInvalidExamples() {
        val good = listOf(
            NORMAL_1.equation(NORMAL, 2, 1, 7) to 3,
            NORMAL_2.equation(NORMAL, 2, 1, 5) to 3,
            NORMAL_3.equation(NORMAL, 2, 1, 4) to 6,
            NORMAL_4.equation(NORMAL, 2, 1, 2) to 6,
            NORMAL_5.equation(NORMAL, 12, 1, 5) to 3,
            NORMAL_6.equation(NORMAL, 12, 1, 3) to 3,
            NORMAL_7.equation(NORMAL, 10, 2, 4) to 3,
            NORMAL_8.equation(NORMAL, 10, 2, 7) to 6
        )
        good.forEach { (e, x) -> check(e, x) }
        val bad = listOf(
            NORMAL_1.equation(NORMAL, 0, 1, 1),
            NORMAL_2.equation(NORMAL, 2, 0, 6),
            NORMAL_3.equation(NORMAL, 1, 1, 7),
            NORMAL_4.equation(NORMAL, 0, 1, 2),
            NORMAL_5.equation(NORMAL, 0, 1, 1),
            NORMAL_6.equation(NORMAL, 12, 0, 4),
            NORMAL_7.equation(NORMAL, 10, 1, 7),
            NORMAL_8.equation(NORMAL, 10, 0, 7)
        )
        bad.forEach(::reject)
        reject(NORMAL_5.equation(NORMAL, 7, 1, 3)) // fractional solution x=3.5
        reject(NORMAL_6.equation(NORMAL, 1, 1, 1)) // x=0.5
    }

    @Test fun everyHardTemplateHasValidAndInvalidExamples() {
        val good = listOf(
            HARD_1.equation(HARD, 3, 4, 24, 6) to 6,
            HARD_2.equation(HARD, 3, 2, 13, 1) to 6,
            HARD_3.equation(HARD, 3, 6, 13, 1) to 2,
            HARD_4.equation(HARD, 3, 2, 9, 2) to 4,
            HARD_5.equation(HARD, 12, 1, 5, 1) to 2,
            HARD_6.equation(HARD, 12, 5, 5, 1) to 2,
            HARD_7.equation(HARD, 6, 6, 3, 1) to 3,
            HARD_8.equation(HARD, 10, 2, 5, 1) to 2
        )
        good.forEach { (e, x) -> check(e, x) }
        val bad = listOf(
            HARD_1.equation(HARD, 3, 4, 18, 12), // direct cancellation
            HARD_2.equation(HARD, 3, 2, 18, 6),
            HARD_3.equation(HARD, 3, 6, 12, 0),
            HARD_4.equation(HARD, 2, 2, 6, 2),
            HARD_5.equation(HARD, 12, 0, 5, 1),
            HARD_6.equation(HARD, 12, 5, 13, 1), // denominator 1
            HARD_7.equation(HARD, 6, 6, 4, 0),
            HARD_8.equation(HARD, 10, 2, 4, 0)
        )
        bad.forEach(::reject)
        reject(HARD_1.equation(HARD, 3, 4, 30, 0))
        reject(HARD_2.equation(HARD, 3, 2, 12, 0))
        reject(HARD_4.equation(HARD, 3, 2, 18, 1))
        reject(HARD_4.equation(HARD, 3, 2, 18, 0))
        reject(HARD_5.equation(HARD, 12, 1, 13, 1)) // denominator 1
        reject(HARD_7.equation(HARD, 6, 6, 11, 1)) // x=1
        reject(HARD_8.equation(HARD, 2, 2, 1, 1))
        reject(HARD_5.equation(HARD, 7, 1, 3, 1)) // fractional solution x=2.5
        reject(HARD_6.equation(HARD, 7, 5, 3, 1))
    }

    @Test fun boundsApplyToEveryIntermediateNotOnlyTheFinalEquality() {
        check(NORMAL_1.equation(NORMAL, 10, 100, 1000), 90)
        check(NORMAL_1.equation(NORMAL, 1, 1, 1), 0)
        check(NORMAL_1.equation(NORMAL, 1, 1, 101), 100)
        reject(NORMAL_1.equation(NORMAL, 1, 1, 102)) // x=101
        reject(NORMAL_1.equation(NORMAL, 10, 100, 1001))
        reject(NORMAL_1.equation(NORMAL, 101, 1, 102))
        reject(NORMAL_2.equation(NORMAL, 100, 100, 1000)) // x=11; product 1100
        check(HARD_1.equation(HARD, 10, 1, 999, 1), 99)
        check(HARD_1.equation(HARD, 2, 2, 3, 1), 0)
        check(HARD_2.equation(HARD, 2, 1, 199, 1), 100)
        check(HARD_6.equation(HARD, 2, 2, 2, 1), 0)
        reject(HARD_1.equation(HARD, 10, 1, 1000, 100)) // x=109, product 1100
        reject(HARD_1.equation(HARD, 100, 1, 1000, 100)) // x=10, product 1100
        reject(HARD_1.equation(HARD, 101, 1, 100, 1))
        reject(HARD_2.equation(HARD, 2, 100, 0, 1)) // negative x-b
        reject(HARD_3.equation(HARD, 2, 1, 0, 1))
        reject(HARD_5.equation(HARD, 12, 1, -1, 1))
    }

    @Test fun expressionEvaluationRejectsInvalidArithmeticWithoutExceptions() {
        fun binary(a: Int, op: Operation, b: Int) = Binary(Number(a), op, Number(b))
        assertNull(binary(1, Operation.DIVIDE, 0).evaluate(0))
        assertNull(binary(0, Operation.DIVIDE, 0).evaluate(0))
        assertNull(binary(7, Operation.DIVIDE, 2).evaluate(0))
        assertNull(binary(1, Operation.SUBTRACT, 2).evaluate(0))
        assertNull(binary(Int.MAX_VALUE, Operation.ADD, 1).evaluate(0))
        assertNull(binary(Int.MAX_VALUE, Operation.MULTIPLY, Int.MAX_VALUE).evaluate(0))
        assertNull(Number(Int.MIN_VALUE).evaluate(0))
        assertNull(X.evaluate(-1))
        assertEquals(1000, binary(10, Operation.MULTIPLY, 100).evaluate(0, 1000))
        assertNull(binary(10, Operation.MULTIPLY, 101).evaluate(0, 1000))
        // Even if a later division would make the final result an integer, this is invalid.
        val nested = Binary(binary(3, Operation.DIVIDE, 2), Operation.MULTIPLY, Number(2))
        assertNull(nested.evaluate(0))
    }

    @Test fun declaredTemplateCannotHideDifferentTreesOrExtraUnknowns() {
        val e = NORMAL_1.equation(NORMAL, 2, 1, 7)
        reject(e.copy(level = HARD))
        reject(e.copy(template = NORMAL_2))
        reject(e.copy(left = Group(e.left))) // NORMAL cannot have brackets
        reject(e.copy(right = X))
        reject(e.copy(left = Binary(X, Operation.ADD, X)))
        val hard = HARD_1.equation(HARD, 3, 4, 24, 6)
        val outer = hard.left as Binary
        val product = outer.left as Binary
        reject(hard.copy(left = outer.copy(left = product.copy(right = (product.right as Group).expression))))
    }

    @Test fun explicitHistoryChecksCommutativityEqualitySidesWindowAndStructureRuns() {
        val e = X_PLUS_A.equation(TEST, 1, 0, 3)
        val commuted = A_PLUS_X.equation(TEST, 1, 0, 3)
        assertFalse(EquationValidator.isValid(e, listOf(commuted)))
        assertFalse(EquationValidator.isValid(e, listOf(e.copy(left = e.right, right = e.left))))
        val other = A_MINUS_X.equation(TEST, 10, 0, 2)
        assertFalse(EquationValidator.isValid(e, listOf(e) + List(5) { other }))
        assertTrue(EquationValidator.isValid(e, listOf(e) + List(6) { other }))
        val first = X_PLUS_A.equation(TEST, 2, 0, 5)
        val second = X_PLUS_A.equation(TEST, 3, 0, 7)
        assertFalse(EquationValidator.isValid(e, listOf(first, second)))
        assertTrue(EquationValidator.isValid(e, listOf(first, other)))
        assertTrue(EquationValidator.isValid(e, listOf(first)))
    }
}
