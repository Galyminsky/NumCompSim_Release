package me.proton.jobforandroid.compositionofnumbers.domain.usecases

import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonLevel
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonSign
import kotlin.random.Random

object ComparisonSignPlanner {
    fun plan(level: ComparisonLevel, random: Random): List<ComparisonSign> {
        val (lessCount, equalCount, greaterCount) = when (level) {
            ComparisonLevel.TEST -> {
                val less = if (random.nextBoolean()) 11 else 10
                Triple(less, 3, 21 - less)
            }
            ComparisonLevel.EASY -> Triple(20, 5, 20)
            ComparisonLevel.NORMAL -> Triple(12, 12, 12)
            ComparisonLevel.HARD -> Triple(10, 10, 10)
        }
        val signs = mutableListOf<ComparisonSign>()
        for (sign in ComparisonSign.entries) {
            val count = when (sign) {
                ComparisonSign.LESS -> lessCount
                ComparisonSign.EQUAL -> equalCount
                ComparisonSign.GREATER -> greaterCount
            }
            repeat(count) { signs.add(sign) }
        }
        signs.shuffle(random)
        val remaining = IntArray(ComparisonSign.entries.size) { index ->
            signs.count { it.ordinal == index }
        }
        val ordered = ArrayList<ComparisonSign>(signs.size)
        var last = -1
        var run = 0
        repeat(signs.size) {
            // Keep the shuffled preference, skipping choices that would strand the suffix.
            val index = signs.indexOfFirst { sign ->
                val nextRun = if (sign.ordinal == last) run + 1 else 1
                if (nextRun > 3) false else {
                    remaining[sign.ordinal]--
                    val possible = canComplete(remaining, sign.ordinal, nextRun)
                    remaining[sign.ordinal]++
                    possible
                }
            }
            check(index >= 0) { "Cannot satisfy comparison sign quotas with maximum run 3" }
            val sign = signs.removeAt(index)
            remaining[sign.ordinal]--
            run = if (sign.ordinal == last) run + 1 else 1
            last = sign.ordinal
            ordered.add(sign)
        }
        return ordered
    }

    /** Capacity of each sign in the remaining gaps, including the unfinished prefix run. */
    internal fun canComplete(remaining: IntArray, last: Int, run: Int): Boolean {
        val total = remaining.sum()
        return remaining.indices.all { sign ->
            remaining[sign] <= 3 * (total - remaining[sign] + 1) - (if (sign == last) run else 0)
        }
    }
}
