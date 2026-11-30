package me.proton.jobforandroid.compositionofnumbers.domain.entity

/** One game's presented facts only. Repository reads this object but never records into it. */
class ArithmeticHistory(val level: Level, val operation: Question.Operation) {
    val depth: Int = when (level) {
        Level.TEST -> 2
        Level.EASY -> 3
        Level.NORMAL, Level.HARD -> 4
    }

    private data class Entry(val first: Int, val second: Int, val answer: Int)
    private val entries = ArrayList<Entry>()
    private var lastPresented: Question? = null
    val size: Int get() = entries.size

    /** Inputs are operands, except DIVISION uses (divisor, quotient). No answer options needed. */
    fun permits(first: Int, second: Int, answer: Int): Boolean {
        val candidate = entry(first, second, answer)
        return entries.none { it.first == candidate.first && it.second == candidate.second } &&
            !(entries.size >= 2 && entries[entries.lastIndex].answer == answer &&
                entries[entries.lastIndex - 1].answer == answer)
    }

    fun permits(question: Question): Boolean {
        require(question.operation == operation)
        val value = fromQuestion(question)
        return permits(value.first, value.second, value.answer)
    }

    /** Duplicate render notifications of the same presented object are deliberately idempotent. */
    fun recordPresented(question: Question): Boolean {
        require(question.operation == operation)
        if (lastPresented === question) return false
        val value = fromQuestion(question)
        check(permits(value.first, value.second, value.answer)) { "Presented arithmetic question violates history" }
        entries.add(value)
        if (entries.size > depth) entries.removeAt(0)
        lastPresented = question
        return true
    }

    fun wasPresented(question: Question): Boolean = lastPresented === question

    /** Reattach identity after transport; do not register an already presented question again. */
    fun attachRestoredPresented(question: Question) {
        require(question.operation == operation && entries.lastOrNull() == fromQuestion(question))
        lastPresented = question
    }

    fun snapshot(): IntArray = intArrayOf(1) + entries.flatMap { listOf(it.first, it.second, it.answer) }.toIntArray()

    private fun fromQuestion(q: Question): Entry = if (operation == Question.Operation.DIVISION)
        entry(q.secondOperand, q.result, q.rightAnswer) else entry(q.firstOperand, q.secondOperand, q.rightAnswer)

    private fun entry(first: Int, second: Int, answer: Int): Entry {
        val maximum = when (level) { Level.TEST, Level.EASY -> 10; Level.NORMAL -> 20; Level.HARD -> 30 }
        when (operation) {
            Question.Operation.ADDITION -> require(first >= 0 && second >= 0 &&
                first.toLong() + second <= maximum && (answer == first || answer == second))
            Question.Operation.SUBTRACTION -> require(first in 0..maximum && second in 0..first &&
                (answer == second || answer == first - second))
            Question.Operation.MULTIPLICATION -> require(first in 1..level.maxFactor && second in 1..level.maxFactor &&
                (answer == first || answer == second || answer == first * second))
            Question.Operation.DIVISION -> require(first in 1..level.maxFactor && second in 1..level.maxFactor &&
                (answer == first || answer == second))
        }
        val commutative = operation == Question.Operation.ADDITION || operation == Question.Operation.MULTIPLICATION
        return if (commutative) Entry(minOf(first, second), maxOf(first, second), answer) else Entry(first, second, answer)
    }

    companion object {
        fun restore(level: Level, operation: Question.Operation, snapshot: IntArray): ArithmeticHistory {
            require(snapshot.isNotEmpty() && snapshot[0] == 1 && (snapshot.size - 1) % 3 == 0)
            val history = ArithmeticHistory(level, operation)
            require((snapshot.size - 1) / 3 <= history.depth)
            for (index in 1 until snapshot.size step 3) {
                val value = history.entry(snapshot[index], snapshot[index + 1], snapshot[index + 2])
                require(value.first == snapshot[index] && value.second == snapshot[index + 1])
                require(history.permits(value.first, value.second, value.answer))
                history.entries.add(value)
            }
            return history
        }
    }
}
