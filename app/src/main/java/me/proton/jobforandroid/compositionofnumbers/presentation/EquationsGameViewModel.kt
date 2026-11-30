package me.proton.jobforandroid.compositionofnumbers.presentation

import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import me.proton.jobforandroid.compositionofnumbers.data.EquationProgressStore
import me.proton.jobforandroid.compositionofnumbers.R
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Equation
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.Binary
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.Group
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.Number
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.Operation
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationExpression.X
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationGameSession
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationLevel
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationValidator
import kotlin.random.Random

/** Fragment-scoped owner. All UI/clock events must be delivered on the same thread.
 * Saved seed and accepted events replay the existing Domain APIs after process recreation.
 */
class EquationsGameViewModel @JvmOverloads constructor(
    private val saved: SavedStateHandle,
    private val nowMs: () -> Long = { SystemClock.elapsedRealtime() }
) : ViewModel() {
    val level = EquationLevel.values().firstOrNull { it.name == saved.get<String>("level") } ?: EquationLevel.TEST
    val settings = EquationGameSession.settingsFor(level)
    private var session: EquationGameSession? = null
    private var issuedNext = 0
    private val answers = ArrayList<Int>()
    private var seed = 0L
    private var deadline = 0L
    private var feedbackEnd = 0L
    var question: Equation? = null
        private set
    var input = ""
        private set
    var errorMessage: Int? = null
        private set

    val answeredCount: Int get() = session?.answeredCount ?: 0
    val correctCount: Int get() = session?.correctCount ?: 0
    val state: EquationGameSession.State? get() = session?.state
    val lastAnswerCorrect: Boolean? get() = session?.lastAnswerCorrect
    val result: EquationGameSession.Result? get() = session?.result
    val canEdit: Boolean get() = errorMessage == null && state == EquationGameSession.State.QUESTION
    val feedbackRemainingMs: Long get() = (feedbackEnd - nowMs()).coerceAtLeast(0L)
    val resultReady: Boolean get() = result != null && feedbackRemainingMs == 0L
    val resultNavigated: Boolean get() = saved.get<Boolean>("equationsResultNavigated") == true
    val feedbackSolution: Int? get() = if (lastAnswerCorrect != null)
        question?.let { EquationValidator.solutions(it).singleOrNull() } else null

    init { initialize() }

    private fun initialize() {
        val restoring = saved.contains("equationsVersion")
        try {
            require(EquationLevel.values().any { it.name == saved.get<String>("level") })
            if (restoring) require(saved.get<Int>("equationsVersion") == 2)
            seed = if (restoring) requireNotNull(saved.get<Long>("equationsSeed")) else
                saved.get<Long>("equationsSeed") ?: Random.nextLong()
            session = EquationGameSession.start(level, Random(seed)).getOrThrow()
            if (restoring) {
                val recorded = requireNotNull(saved.get<IntArray>("equationsAnswers"))
                issuedNext = requireNotNull(saved.get<Int>("equationsIssuedNext"))
                require(issuedNext >= 0 && issuedNext <= recorded.size && recorded.size <= issuedNext + 1)
                recorded.forEachIndexed { index, value ->
                    val current = requireNotNull(session?.currentQuestion)
                    check(requireNotNull(session).answer(current, value))
                    if (index < issuedNext) requireNotNull(session).nextQuestion(current).getOrThrow()
                }
                answers.addAll(recorded.toList())
                deadline = requireNotNull(saved.get<Long>("equationsDeadline"))
                require(deadline >= 0)
                input = saved.get<String>("equationsInput") ?: ""
                require(input.isEmpty() || (input.all { it in '0'..'9' } && input.toIntOrNull() != null))
                // Old snapshots waited for manual Next. Finish that feedback immediately.
                feedbackEnd = saved.get<Long>("equationsFeedbackEnd") ?: 0L
                require(feedbackEnd >= 0)
            } else {
                val now = nowMs()
                val duration = settings.durationSeconds * 1000L
                require(now >= 0 && now <= Long.MAX_VALUE - duration)
                deadline = now + duration // First generation is complete before starting the clock.
            }
            question = session?.currentQuestion
            if (saved.get<Boolean>("equationsFinished") == true) session?.expireTime()
            saved.get<String>("equationsError")?.let {
                errorMessage = if (it == "generation") R.string.equations_generation_error else R.string.equations_restore_error
            }
            persist()
            refresh()
        } catch (_: Exception) {
            session = null
            question = null
            errorMessage = if (restoring) R.string.equations_restore_error else R.string.equations_generation_error
            // Keep incompatible versions incompatible on every later recreation too.
            if (!restoring) saved["equationsVersion"] = 2
            saved["equationsError"] = if (restoring) "restore" else "generation"
        }
    }

    /** The absolute monotonic deadline includes time in the background and the ANSWERED state. */
    fun refresh(): Long {
        val game = session ?: return 0L
        val remaining = (deadline - nowMs()).coerceAtLeast(0L)
        if (remaining == 0L && game.state != EquationGameSession.State.FINISHED) {
            game.expireTime()
            persist()
        }
        if (remaining > 0L && game.state == EquationGameSession.State.ANSWERED &&
            feedbackRemainingMs == 0L && errorMessage == null) {
            advance()
            return refresh()
        }
        return if (game.state == EquationGameSession.State.FINISHED) 0L else remaining
    }

    fun digit(digit: Int): Boolean {
        refresh()
        if (!canEdit || digit !in 0..9) return false
        val next = input + digit
        if (next.toIntOrNull() == null) return false
        input = next
        persist()
        return true
    }

    fun delete(): Boolean {
        refresh()
        if (!canEdit || input.isEmpty()) return false
        input = input.dropLast(1)
        persist()
        return true
    }

    fun clearInput(): Boolean {
        refresh()
        if (!canEdit) return false
        input = ""
        persist()
        return true
    }

    fun submit(rendered: Equation): Boolean {
        refresh()
        if (!canEdit || question !== rendered) return false
        val value = input.toIntOrNull() ?: return false
        if (session?.answer(rendered, value) != true) return false
        answers.add(value)
        feedbackEnd = nowMs() + 500L // Same feedback interval as arithmetic/comparison/fractions.
        persist()
        return true
    }

    private fun advance() {
        val rendered = question ?: return
        val next = requireNotNull(session).nextQuestion(rendered)
        if (next.isFailure) {
            errorMessage = R.string.equations_generation_error
            saved["equationsError"] = "generation"
            persist()
            return
        }
        issuedNext++
        question = next.getOrThrow()
        input = ""
        feedbackEnd = 0L
        persist()
    }

    /** Reuses the existing store with the actual finished Domain session, never a fabricated result. */
    fun recordProgress(store: EquationProgressStore): kotlin.Result<EquationLevel> {
        if (!resultReady) return kotlin.Result.failure(IllegalStateException("Session has not completed feedback"))
        if (saved.get<Boolean>("equationsProgressHandled") == true) return kotlin.Result.success(store.highestUnlocked())
        val previous = store.highestUnlocked()
        val outcome = store.recordCompletion(requireNotNull(session))
        outcome.onSuccess { highest ->
            saved["equationsProgressHandled"] = true
            if (highest.ordinal > previous.ordinal) saved["equationsNewlyUnlocked"] = highest.name
        }
        return outcome
    }

    val newlyUnlocked: String get() = saved.get<String>("equationsNewlyUnlocked") ?: ""

    fun markResultNavigated(): Boolean {
        if (!resultReady || resultNavigated) return false
        saved["equationsResultNavigated"] = true
        return true
    }

    private fun persist() {
        saved["equationsVersion"] = 2
        saved["equationsSeed"] = seed
        saved["equationsAnswers"] = answers.toIntArray()
        saved["equationsIssuedNext"] = issuedNext
        saved["equationsDeadline"] = deadline
        saved["equationsInput"] = input
        saved["equationsFinished"] = state == EquationGameSession.State.FINISHED
        saved["equationsFeedbackEnd"] = feedbackEnd
    }
}

/** Presentation only: preserves explicit parentheses; no parsing or mathematical evaluation. */
internal fun formatEquation(equation: Equation): String {
    fun text(expression: EquationExpression): String = when (expression) {
        is Number -> expression.value.toString()
        X -> "x"
        is Group -> "(${text(expression.expression)})"
        is Binary -> {
            val sign = when (expression.operation) {
                Operation.ADD -> "+"
                Operation.SUBTRACT -> "−"
                Operation.MULTIPLY -> "×"
                Operation.DIVIDE -> "÷"
            }
            "${text(expression.left)} $sign ${text(expression.right)}"
        }
    }
    return "${text(equation.left)} = ${text(equation.right)}"
}
