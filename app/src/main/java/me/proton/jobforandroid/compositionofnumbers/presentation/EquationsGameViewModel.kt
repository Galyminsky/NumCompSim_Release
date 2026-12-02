package me.proton.jobforandroid.compositionofnumbers.presentation

import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import me.proton.jobforandroid.compositionofnumbers.data.EquationProgressStore
import me.proton.jobforandroid.compositionofnumbers.data.AppSettingsStore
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
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationSessionMode
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationValidator
import kotlin.random.Random

/** Fragment-scoped owner. All UI/clock events must be delivered on the same thread.
 * Saved seed and accepted events replay the existing Domain APIs after process recreation.
 */
class EquationsGameViewModel @JvmOverloads constructor(
    private val saved: SavedStateHandle,
    sessionMode: EquationSessionMode = saved.get<EquationSessionMode>(SESSION_MODE_ARGUMENT)
        ?: if (saved.get<Boolean>(AppSettingsStore.TIMER_ENABLED_ARGUMENT) != false) EquationSessionMode.TIMED else EquationSessionMode.UNTIMED,
    private val nowMs: () -> Long = { SystemClock.elapsedRealtime() }
) : ViewModel() {
    var sessionMode: EquationSessionMode = sessionMode
        private set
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
            if (restoring) {
                val version = saved.get<Int>("equationsVersion")
                require(version == 2 || version == 3)
                sessionMode = if (version == 3) EquationSessionMode.valueOf(requireNotNull(saved.get<String>("equationsMode")))
                    else EquationSessionMode.TIMED
            }
            seed = if (restoring) requireNotNull(saved.get<Long>("equationsSeed")) else
                saved.get<Long>("equationsSeed") ?: Random.nextLong()
            session = EquationGameSession.start(level, Random(seed), sessionMode = sessionMode).getOrThrow()
            if (restoring) {
                val recorded = requireNotNull(saved.get<IntArray>("equationsAnswers"))
                issuedNext = requireNotNull(saved.get<Int>("equationsIssuedNext"))
                require(issuedNext >= 0 && issuedNext <= recorded.size && recorded.size <= issuedNext + 1)
                if (sessionMode == EquationSessionMode.UNTIMED) require(recorded.size <= settings.untimedQuestionCount && issuedNext < settings.untimedQuestionCount)
                recorded.forEachIndexed { index, value ->
                    val current = requireNotNull(session?.currentQuestion)
                    check(requireNotNull(session).answer(current, value))
                    if (index < issuedNext) requireNotNull(session).nextQuestion(current).getOrThrow()
                }
                answers.addAll(recorded.toList())
                deadline = if (sessionMode == EquationSessionMode.TIMED) requireNotNull(saved.get<Long>("equationsDeadline")) else 0L
                require(deadline >= 0)
                input = saved.get<String>("equationsInput") ?: ""
                require(input.isEmpty() || (input.all { it in '0'..'9' } && input.toIntOrNull() != null))
                // Old snapshots waited for manual Next. Finish that feedback immediately.
                feedbackEnd = saved.get<Long>("equationsFeedbackEnd") ?: 0L
                require(feedbackEnd >= 0)
            } else if (sessionMode == EquationSessionMode.TIMED) {
                val now = nowMs()
                val duration = settings.durationSeconds * 1000L
                require(now >= 0 && now <= Long.MAX_VALUE - duration)
                deadline = now + duration // First generation is complete before starting the clock.
            } else {
                require(nowMs() in 0..Long.MAX_VALUE - 500L) // Only feedback needs a clock in untimed play.
            }
            question = session?.currentQuestion
            if (saved.get<Boolean>("equationsFinished") == true) {
                if (sessionMode == EquationSessionMode.TIMED) session?.expireTime()
                else {
                    require(feedbackEnd == 0L)
                    check(requireNotNull(session).finishFeedback(requireNotNull(question)))
                }
            }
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
            if (!restoring) {
                saved["equationsVersion"] = 3
                saved["equationsMode"] = sessionMode.name
            }
            saved["equationsError"] = if (restoring) "restore" else "generation"
        }
    }

    /** The absolute monotonic deadline includes time in the background and the ANSWERED state. */
    fun refresh(): Long {
        val game = session ?: return 0L
        val remaining = if (sessionMode == EquationSessionMode.TIMED) (deadline - nowMs()).coerceAtLeast(0L) else 0L
        if (sessionMode == EquationSessionMode.TIMED && remaining == 0L && game.state != EquationGameSession.State.FINISHED) {
            game.expireTime()
            persist()
        }
        if ((sessionMode == EquationSessionMode.UNTIMED || remaining > 0L) && game.state == EquationGameSession.State.ANSWERED &&
            feedbackRemainingMs == 0L && errorMessage == null) {
            if (game.finishFeedback(requireNotNull(question))) {
                feedbackEnd = 0L
                persist()
                return 0L
            }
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
        if (sessionMode == EquationSessionMode.UNTIMED && nowMs() !in 0..Long.MAX_VALUE - 500L) return false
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
        saved["equationsVersion"] = 3
        saved["equationsMode"] = sessionMode.name
        saved["equationsSeed"] = seed
        saved["equationsAnswers"] = answers.toIntArray()
        saved["equationsIssuedNext"] = issuedNext
        if (sessionMode == EquationSessionMode.TIMED) saved["equationsDeadline"] = deadline
        else saved.remove<Long>("equationsDeadline")
        saved["equationsInput"] = input
        saved["equationsFinished"] = state == EquationGameSession.State.FINISHED
        saved["equationsFeedbackEnd"] = feedbackEnd
    }

    companion object { const val SESSION_MODE_ARGUMENT = "sessionMode" }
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
