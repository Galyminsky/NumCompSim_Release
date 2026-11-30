package me.proton.jobforandroid.compositionofnumbers.domain.usecases

import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonLevel
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonSign
import kotlin.random.Random

object ComparisonDistancePlanner {
    /** One assignment per sign position; null denotes EQUAL or the TEST level. */
    fun plan(
        level: ComparisonLevel,
        signs: List<ComparisonSign>,
        random: Random
    ): List<ComparisonDistance?> {
        val counts = Triple(signs.count { it == ComparisonSign.LESS },
            signs.count { it == ComparisonSign.EQUAL }, signs.count { it == ComparisonSign.GREATER })
        val valid = when (level) {
            ComparisonLevel.TEST -> counts == Triple(10, 3, 11) || counts == Triple(11, 3, 10)
            ComparisonLevel.EASY -> counts == Triple(20, 5, 20)
            ComparisonLevel.NORMAL -> counts == Triple(12, 12, 12)
            ComparisonLevel.HARD -> counts == Triple(10, 10, 10)
        }
        require(valid) {
            "Signs must satisfy the exact session quotas for the level"
        }
        if (level == ComparisonLevel.TEST) return List(signs.size) { null }

        val closeCount: Int
        val mediumCount: Int
        val farCount: Int
        when (level) {
            ComparisonLevel.EASY -> {
                closeCount = 12
                mediumCount = 14
                farCount = 14
            }
            ComparisonLevel.NORMAL -> {
                closeCount = 7
                mediumCount = if (random.nextBoolean()) 8 else 9
                farCount = 17 - mediumCount
            }
            ComparisonLevel.HARD -> {
                closeCount = 6
                mediumCount = 7
                farCount = 7
            }
            ComparisonLevel.TEST -> error("TEST has no distance categories")
        }

        val categories = mutableListOf<ComparisonDistance>().apply {
            repeat(closeCount) { add(ComparisonDistance.CLOSE) }
            repeat(mediumCount) { add(ComparisonDistance.MEDIUM) }
            repeat(farCount) { add(ComparisonDistance.FAR) }
            shuffle(random)
        }.iterator()
        return signs.map { sign ->
            if (sign == ComparisonSign.EQUAL) null else categories.next()
        }
    }
}
