package me.proton.jobforandroid.compositionofnumbers

import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonLevel
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonSign
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.ComparisonSignPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ComparisonSignPlannerTest {
    private val counts = mapOf(
        ComparisonLevel.TEST to Triple(10, 3, 11),
        ComparisonLevel.EASY to Triple(20, 5, 20),
        ComparisonLevel.NORMAL to Triple(12, 12, 12),
        ComparisonLevel.HARD to Triple(10, 10, 10)
    )

    private fun quotas(plan: List<ComparisonSign>) = Triple(plan.count { it == ComparisonSign.LESS },
        plan.count { it == ComparisonSign.EQUAL }, plan.count { it == ComparisonSign.GREATER })

    private fun assertQuotas(level: ComparisonLevel, plan: List<ComparisonSign>) {
        val expected = counts.getValue(level)
        assertEquals(expected.first + expected.second + expected.third, plan.size)
        if (level == ComparisonLevel.TEST) assertTrue(quotas(plan) in setOf(Triple(10, 3, 11), Triple(11, 3, 10)))
        else assertEquals(expected, quotas(plan))
    }

    @Test fun everyLevelHasExactSizeAndSignQuotas() {
        for (level in counts.keys) {
            val plan = ComparisonSignPlanner.plan(level, Random(20261111))
            assertQuotas(level, plan)
        }
    }

    @Test fun sameSeedReproducesEachLevelPlan() {
        for (level in ComparisonLevel.entries) {
            assertEquals(
                ComparisonSignPlanner.plan(level, Random(42)),
                ComparisonSignPlanner.plan(level, Random(42))
            )
        }
    }

    @Test fun differentSeedsKeepQuotasAndCanChangeOrder() {
        for (level in counts.keys) {
            val plans = (1..5).map { seed -> ComparisonSignPlanner.plan(level, Random(seed)) }
            assertNotEquals(plans[0], plans[1])
            for (plan in plans) {
                assertQuotas(level, plan)
            }
        }
    }

    @Test fun outputIsNotAFixedCycleOrUnshuffledBlocks() {
        for (level in counts.keys) {
            val plan = ComparisonSignPlanner.plan(level, Random(20261111))
            val cycle = List(plan.size) { ComparisonSign.entries[it % 3] }
            val blocks = ComparisonSign.entries.flatMap { sign -> List(plan.count { it == sign }) { sign } }
            assertNotEquals(cycle, plan)
            assertNotEquals(blocks, plan)
        }
    }

    @Test fun testExtraInequalityCanGoToEitherSignAndIsSeedReproducible() {
        val variants = (0..100).map { seed ->
            val plan = ComparisonSignPlanner.plan(ComparisonLevel.TEST, Random(seed))
            assertQuotas(ComparisonLevel.TEST, plan)
            assertEquals(plan, ComparisonSignPlanner.plan(ComparisonLevel.TEST, Random(seed)))
            quotas(plan)
        }.toSet()
        assertEquals(setOf(Triple(10, 3, 11), Triple(11, 3, 10)), variants)
    }

    @Test fun twoThousandSeedsPreserveQuotasLimitRunsAndDoNotProduceAFixedCycle() {
        for (level in ComparisonLevel.entries) {
            val orders = HashSet<List<ComparisonSign>>()
            for (seed in 0 until 2000) {
                val plan = ComparisonSignPlanner.plan(level, Random(seed))
                assertQuotas(level, plan)
                assertTrue("$level seed=$seed", plan.windowed(4).none { run -> run.all { it == run.first() } })
                assertEquals(plan, ComparisonSignPlanner.plan(level, Random(seed)))
                orders.add(plan)
            }
            assertTrue(orders.size > 1)
            assertTrue(orders.any { plan -> plan.indices.any { plan[it] != plan[it % 3] } })
        }
    }
}
