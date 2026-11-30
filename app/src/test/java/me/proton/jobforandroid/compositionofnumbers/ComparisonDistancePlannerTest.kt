package me.proton.jobforandroid.compositionofnumbers

import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonLevel
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonSign
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.ComparisonDistance
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.ComparisonDistancePlanner
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.ComparisonSignPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ComparisonDistancePlannerTest {
    private fun signs(level: ComparisonLevel) = ComparisonSignPlanner.plan(level, Random(42))
    private fun plan(level: ComparisonLevel, seed: Int) =
        ComparisonDistancePlanner.plan(level, signs(level), Random(seed))

    @Test fun allLevelsHaveCorrectSizeAndCategoryQuotas() {
        for (level in ComparisonLevel.entries) {
            val signs = signs(level)
            val categories = plan(level, 20261111)
            assertEquals(signs.size, categories.size)
            for (index in signs.indices) {
                if (level == ComparisonLevel.TEST || signs[index] == ComparisonSign.EQUAL) assertNull(categories[index])
                else assertTrue(categories[index] != null)
            }
            when (level) {
                ComparisonLevel.TEST -> assertTrue(categories.all { it == null })
                ComparisonLevel.EASY -> {
                    assertEquals(45, categories.size)
                    assertEquals(12, categories.count { it == ComparisonDistance.CLOSE })
                    assertEquals(14, categories.count { it == ComparisonDistance.MEDIUM })
                    assertEquals(14, categories.count { it == ComparisonDistance.FAR })
                    assertEquals(40, categories.count { it != null })
                    assertEquals(5, categories.count { it == null })
                }
                ComparisonLevel.NORMAL -> {
                    assertEquals(36, categories.size)
                    assertEquals(7, categories.count { it == ComparisonDistance.CLOSE })
                    assertEquals(setOf(8, 9), setOf(
                        categories.count { it == ComparisonDistance.MEDIUM },
                        categories.count { it == ComparisonDistance.FAR }
                    ))
                }
                ComparisonLevel.HARD -> {
                    assertEquals(30, categories.size)
                    assertEquals(6, categories.count { it == ComparisonDistance.CLOSE })
                    assertEquals(7, categories.count { it == ComparisonDistance.MEDIUM })
                    assertEquals(7, categories.count { it == ComparisonDistance.FAR })
                }
            }
        }
    }

    @Test fun sameSeedReproducesAssignments() {
        for (level in ComparisonLevel.entries) {
            assertEquals(plan(level, 77), plan(level, 77))
        }
    }

    @Test fun differentSeedsChangeOrderWithoutChangingFixedQuotas() {
        for (level in listOf(ComparisonLevel.EASY, ComparisonLevel.NORMAL, ComparisonLevel.HARD)) {
            val plans = (1..10).map { plan(level, it) }
            assertTrue(plans.toSet().size > 1)
            val closeCount = if (level == ComparisonLevel.EASY) 12 else if (level == ComparisonLevel.NORMAL) 7 else 6
            for (categories in plans) {
                assertEquals(closeCount, categories.count { it == ComparisonDistance.CLOSE })
                assertEquals(signs(level).count { it != ComparisonSign.EQUAL }, categories.count { it != null })
                if (level == ComparisonLevel.EASY) {
                    assertEquals(14, categories.count { it == ComparisonDistance.MEDIUM })
                    assertEquals(14, categories.count { it == ComparisonDistance.FAR })
                }
            }
            assertNotEquals(plans.first(), plans.last())
        }
    }

    @Test fun bothRoundingVariantsStillOccurForNormal() {
        for ((level, expected) in listOf(
            ComparisonLevel.NORMAL to setOf(8, 9)
        )) {
            val mediumCounts = (0..100).map { seed ->
                plan(level, seed).count { it == ComparisonDistance.MEDIUM }
            }.toSet()
            assertEquals(expected, mediumCounts)
        }
    }

    @Test fun lessAndGreaterOrientationsDoNotAffectAssignments() {
        for (level in ComparisonLevel.entries) {
            val original = signs(level)
            val reversed = original.map { sign -> when (sign) {
                ComparisonSign.LESS -> ComparisonSign.GREATER
                ComparisonSign.GREATER -> ComparisonSign.LESS
                ComparisonSign.EQUAL -> ComparisonSign.EQUAL
            } }
            assertEquals(
                ComparisonDistancePlanner.plan(level, original, Random(123)),
                ComparisonDistancePlanner.plan(level, reversed, Random(123))
            )
        }
    }

    @Test fun assignmentsAreNotFixedBlocksOrCycles() {
        for (level in listOf(ComparisonLevel.EASY, ComparisonLevel.NORMAL, ComparisonLevel.HARD)) {
            val assignments = plan(level, 20261111).filterNotNull()
            val blocks = ComparisonDistance.entries.flatMap { category ->
                List(assignments.count { it == category }) { category }
            }
            val cycle = List(assignments.size) { ComparisonDistance.entries[it % 3] }
            assertNotEquals(blocks, assignments)
            assertNotEquals(cycle, assignments)
        }
    }

    @Test fun rejectsIncompleteSignPlans() {
        assertThrows(IllegalArgumentException::class.java) {
            ComparisonDistancePlanner.plan(ComparisonLevel.EASY,
                List(45) { ComparisonSign.LESS }, Random(1))
        }
    }

    @Test fun acceptsBothTestVariantsAndRejectsOldOrIncorrectQuotas() {
        fun signs(less: Int, equal: Int, greater: Int) = List(less) { ComparisonSign.LESS } +
            List(equal) { ComparisonSign.EQUAL } + List(greater) { ComparisonSign.GREATER }
        for (less in listOf(10, 11)) {
            val assignments = ComparisonDistancePlanner.plan(ComparisonLevel.TEST, signs(less, 3, 21 - less), Random(1))
            assertEquals(24, assignments.size)
            assertTrue(assignments.all { it == null })
        }
        for ((level, invalid) in listOf(
            ComparisonLevel.TEST to signs(8, 8, 8),
            ComparisonLevel.TEST to signs(9, 3, 12),
            ComparisonLevel.EASY to signs(15, 15, 15),
            ComparisonLevel.EASY to signs(19, 5, 21),
            ComparisonLevel.NORMAL to signs(11, 12, 13),
            ComparisonLevel.HARD to signs(9, 10, 11),
            ComparisonLevel.EASY to signs(20, 5, 19)
        )) assertThrows(IllegalArgumentException::class.java) {
            ComparisonDistancePlanner.plan(level, invalid, Random(1))
        }
    }
}
