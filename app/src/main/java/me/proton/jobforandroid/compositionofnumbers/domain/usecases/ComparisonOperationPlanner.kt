package me.proton.jobforandroid.compositionofnumbers.domain.usecases

import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonOperation
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonLevel
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonQuestion
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonSide
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonSign
import kotlin.random.Random

enum class ComparisonOperationGroup { ARITHMETIC, TABULAR, MIXED }

object ComparisonOperationPlanner {
    fun planNormal(random: Random): List<ComparisonOperation> =
        mutableListOf<ComparisonOperation>().apply {
            for (operation in ComparisonOperation.entries) {
                repeat(9) { add(operation) }
            }
            shuffle(random)
        }

    fun planHard(random: Random): List<ComparisonOperationGroup> =
        mutableListOf<ComparisonOperationGroup>().apply {
            for (group in ComparisonOperationGroup.entries) {
                repeat(10) { add(group) }
            }
            shuffle(random)
        }

    /** Reorders completed questions without changing any question or session quota. */
    internal fun shuffleReadyQuestions(
        questions: List<ComparisonQuestion>, random: Random
    ): List<ComparisonQuestion> {
        require(questions.isNotEmpty())
        val level = questions.first().level
        require(level == ComparisonLevel.NORMAL || level == ComparisonLevel.HARD)
        require(questions.all { it.level == level })
        val groups = questions.groupBy { question ->
            if (level == ComparisonLevel.NORMAL) {
                listOf(question.left, question.right)
                    .filterIsInstance<ComparisonSide.Expression>().single().operation.name
            } else {
                val left = question.left as ComparisonSide.Expression
                val right = question.right as ComparisonSide.Expression
                val leftArithmetic = left.operation == ComparisonOperation.ADDITION ||
                    left.operation == ComparisonOperation.SUBTRACTION
                val rightArithmetic = right.operation == ComparisonOperation.ADDITION ||
                    right.operation == ComparisonOperation.SUBTRACTION
                when {
                    leftArithmetic && rightArithmetic -> ComparisonOperationGroup.ARITHMETIC.name
                    !leftArithmetic && !rightArithmetic -> ComparisonOperationGroup.TABULAR.name
                    else -> ComparisonOperationGroup.MIXED.name
                }
            }
        }.values.map { it.shuffled(random) }
        check(groups.size == if (level == ComparisonLevel.NORMAL) 4 else 3)
        val rounds = groups.first().size
        check(groups.all { it.size == rounds })

        val signCount = ComparisonSign.entries.size
        val buckets = groups.flatMap { group ->
            ComparisonSign.entries.map { sign -> group.filter { it.correctSign == sign } }
        }
        val remaining = IntArray(buckets.size) { buckets[it].size }
        val remainingSigns = IntArray(signCount) { sign -> questions.count { it.correctSign.ordinal == sign } }
        val choices = List(questions.size) { buckets.indices.shuffled(random) }
        val orderedBuckets = ArrayList<Int>(questions.size)
        val failed = HashSet<List<Int>>()
        val allGroups = (1 shl groups.size) - 1

        // Exact finite search over group/sign counts, not retries of whole permutations.
        // Every step consumes one question; failed states are never explored twice.
        fun append(usedGroups: Int, previousGroup: Int, lastSign: Int, run: Int): Boolean {
            if (orderedBuckets.size == questions.size) return true
            val mask = if (usedGroups == allGroups) 0 else usedGroups
            val state = remaining.toList() + listOf(mask, previousGroup, lastSign, run)
            if (state in failed) return false
            for (bucket in choices[orderedBuckets.size]) {
                val group = bucket / signCount
                val sign = bucket % signCount
                val nextRun = if (sign == lastSign) run + 1 else 1
                if (remaining[bucket] == 0 || (mask and (1 shl group)) != 0 ||
                    group == previousGroup || nextRun > 3) continue
                remaining[bucket]--
                remainingSigns[sign]--
                if (ComparisonSignPlanner.canComplete(remainingSigns, sign, nextRun)) {
                    orderedBuckets.add(bucket)
                    if (append(mask or (1 shl group), group, sign, nextRun)) return true
                    orderedBuckets.removeAt(orderedBuckets.lastIndex)
                }
                remaining[bucket]++
                remainingSigns[sign]++
            }
            failed.add(state)
            return false
        }
        check(ComparisonSignPlanner.canComplete(remainingSigns, -1, 0) && append(0, -1, -1, 0)) {
            "Cannot satisfy comparison sign runs and operation-group ordering together"
        }
        val consumed = IntArray(buckets.size)
        return orderedBuckets.map { bucket -> buckets[bucket][consumed[bucket]++] }
    }
}
