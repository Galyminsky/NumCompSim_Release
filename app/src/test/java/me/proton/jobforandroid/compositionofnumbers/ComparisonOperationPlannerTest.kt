package me.proton.jobforandroid.compositionofnumbers

import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonOperation
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonLevel
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonQuestion
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonSide
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.ComparisonBasicSessionGenerator
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.ComparisonOperationGroup
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.ComparisonOperationPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.random.Random

class ComparisonOperationPlannerTest {
    @Test fun normalHasExactlyNineOfEachOperation() {
        val plan = ComparisonOperationPlanner.planNormal(Random(20261111))
        assertEquals(36, plan.size)
        assertEquals(ComparisonOperation.entries.toSet(), plan.toSet())
        for (operation in ComparisonOperation.entries) {
            assertEquals(9, plan.count { it == operation })
        }
    }

    @Test fun hardHasExactlyTenOfEachGroup() {
        val plan = ComparisonOperationPlanner.planHard(Random(20261111))
        assertEquals(30, plan.size)
        assertEquals(ComparisonOperationGroup.entries.toSet(), plan.toSet())
        for (group in ComparisonOperationGroup.entries) {
            assertEquals(10, plan.count { it == group })
        }
    }

    @Test fun sameSeedReproducesBothPlans() {
        assertEquals(
            ComparisonOperationPlanner.planNormal(Random(42)),
            ComparisonOperationPlanner.planNormal(Random(42))
        )
        assertEquals(
            ComparisonOperationPlanner.planHard(Random(42)),
            ComparisonOperationPlanner.planHard(Random(42))
        )
    }

    @Test fun differentSeedsProduceDiverseSequencesWithUnchangedQuotas() {
        val normalPlans = (1..5).map { ComparisonOperationPlanner.planNormal(Random(it)) }
        val hardPlans = (1..5).map { ComparisonOperationPlanner.planHard(Random(it)) }
        assertTrue(normalPlans.toSet().size > 1)
        assertTrue(hardPlans.toSet().size > 1)
        for (plan in normalPlans) {
            assertEquals(36, plan.size)
            for (operation in ComparisonOperation.entries) {
                assertEquals(9, plan.count { it == operation })
            }
        }
        for (plan in hardPlans) {
            assertEquals(30, plan.size)
            for (group in ComparisonOperationGroup.entries) {
                assertEquals(10, plan.count { it == group })
            }
        }
    }

    @Test fun plansAreNotFixedCyclesOrUnshuffledBlocks() {
        val normal = ComparisonOperationPlanner.planNormal(Random(20261111))
        val hard = ComparisonOperationPlanner.planHard(Random(20261111))
        assertNotEquals(List(36) { ComparisonOperation.entries[it % 4] }, normal)
        assertNotEquals(ComparisonOperation.entries.flatMap { op -> List(9) { op } }, normal)
        assertNotEquals(List(30) { ComparisonOperationGroup.entries[it % 3] }, hard)
        assertNotEquals(ComparisonOperationGroup.entries.flatMap { group -> List(10) { group } }, hard)
    }

    @Test fun readyQuestionShuffleLimitsFinalSignRunsAndPreservesEveryQuestionAndGroupRound() {
        for (level in listOf(ComparisonLevel.NORMAL, ComparisonLevel.HARD)) {
            val input = ComparisonBasicSessionGenerator.generate(level, Random(17)).sortedBy { it.correctSign.ordinal }
            assertTrue(input.windowed(4).any { run -> run.all { it.correctSign == run.first().correctSign } })
            val results = HashSet<List<ComparisonQuestion>>()
            for (seed in 0..20) {
                val ordered = ComparisonOperationPlanner.shuffleReadyQuestions(input, Random(seed))
                assertEquals(ordered, ComparisonOperationPlanner.shuffleReadyQuestions(input, Random(seed)))
                assertEquals(input.groupingBy { it }.eachCount(), ordered.groupingBy { it }.eachCount())
                assertTrue(ordered.all { question -> input.any { it === question } })
                assertTrue(ordered.windowed(4).none { run -> run.all { it.correctSign == run.first().correctSign } })
                val groups = ordered.map(::group)
                val groupCount = if (level == ComparisonLevel.NORMAL) 4 else 3
                assertTrue(groups.chunked(groupCount).all { it.size == groupCount && it.toSet().size == groupCount })
                assertTrue(groups.zipWithNext().none { (a, b) -> a == b })
                results.add(ordered)
            }
            assertTrue(results.size > 1)
        }
    }

    @Test fun impossibleSignRunConstraintFailsExplicitlyWithoutRelaxation() {
        // One round of four different operations, all with the same correct sign.
        val expressions = listOf(
            ComparisonSide.Expression(2, ComparisonOperation.ADDITION, 3),
            ComparisonSide.Expression(8, ComparisonOperation.SUBTRACTION, 3),
            ComparisonSide.Expression(2, ComparisonOperation.MULTIPLICATION, 3),
            ComparisonSide.Expression(12, ComparisonOperation.DIVISION, 3)
        )
        val input = expressions.map { ComparisonQuestion(ComparisonLevel.NORMAL, it, ComparisonSide.Number(it.value + 1)) }
        assertThrows(IllegalStateException::class.java) {
            ComparisonOperationPlanner.shuffleReadyQuestions(input, Random(1))
        }
    }

    @Test fun constantRandomBitsDoNotRequireRandomRetries() {
        for (level in listOf(ComparisonLevel.NORMAL, ComparisonLevel.HARD)) {
            val input = ComparisonBasicSessionGenerator.generate(level, Random(19))
            val constant = object : Random() { override fun nextBits(bitCount: Int) = 0 }
            val ordered = ComparisonOperationPlanner.shuffleReadyQuestions(input, constant)
            assertEquals(input.toSet(), ordered.toSet())
            assertTrue(ordered.windowed(4).none { run -> run.all { it.correctSign == run.first().correctSign } })
        }
    }

    private fun group(question: ComparisonQuestion): String {
        val expressions = listOf(question.left, question.right).filterIsInstance<ComparisonSide.Expression>()
        if (question.level == ComparisonLevel.NORMAL) return expressions.single().operation.name
        return when (expressions.count { it.operation == ComparisonOperation.ADDITION ||
            it.operation == ComparisonOperation.SUBTRACTION }) {
            2 -> "ARITHMETIC"
            0 -> "TABULAR"
            else -> "MIXED"
        }
    }
}
