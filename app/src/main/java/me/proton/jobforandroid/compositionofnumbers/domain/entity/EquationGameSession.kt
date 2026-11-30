package me.proton.jobforandroid.compositionofnumbers.domain.entity

import me.proton.jobforandroid.compositionofnumbers.domain.usecases.EquationGenerator
import kotlin.random.Random

enum class EquationSessionMode { TIMED, UNTIMED }

/** Single-owner session. The caller orders answer/next/expiry events; no clock or delay is owned here. */
class EquationGameSession private constructor(
    val level: EquationLevel,
    private val random: Random,
    private val maxGenerationAttempts: Int,
    val sessionMode: EquationSessionMode
) {
    enum class State { QUESTION, ANSWERED, FINISHED }

    data class Settings(
        val durationSeconds: Int,
        val minimumAnswers: Int,
        val accuracyPercent: Int = 80,
        val untimedQuestionCount: Int = 5
    )

    data class Result(val level: EquationLevel, val answeredCount: Int, val correctCount: Int) {
        val isSuccess: Boolean get() {
            val settings = settingsFor(level)
            return answeredCount >= settings.minimumAnswers &&
                correctCount.toLong() * 100 >= answeredCount.toLong() * settings.accuracyPercent
        }
    }

    val settings: Settings = settingsFor(level)
    var state: State = State.QUESTION
        private set
    var answeredCount: Int = 0
        private set
    var correctCount: Int = 0
        private set
    var lastAnswerCorrect: Boolean? = null
        private set

    private var displayed: Equation? = null
    private var solution: Int? = null
    private val history = ArrayList<Equation>(6)

    /** The accepted question remains visible until UI requests nextQuestion or signals expiry. */
    val currentQuestion: Equation? get() = if (state == State.FINISHED) null else displayed
    val result: Result? get() = if (state == State.FINISHED) Result(level, answeredCount, correctCount) else null

    /** null represents empty/malformed/out-of-Int input, parsed by the caller.
     * Every supplied Int is an answer: a wrong value is counted, not silently discarded.
     * Identity ties the event to the actual displayed question, including after a later exact repeat.
     */
    fun answer(question: Equation, value: Int?): Boolean {
        if (state != State.QUESTION || displayed !== question || value == null) return false
        val correct = value == solution
        answeredCount++
        if (correct) correctCount++
        lastAnswerCorrect = correct
        state = State.ANSWERED
        return true
    }

    /** No automatic advancement or feedback interval. Failure leaves the accepted answer intact,
     * and the UI can report the error or retry without counting that answer a second time.
     */
    fun nextQuestion(answeredQuestion: Equation): kotlin.Result<Equation> {
        if (state != State.ANSWERED || displayed !== answeredQuestion) {
            return kotlin.Result.failure(IllegalStateException("No matching answered question can advance"))
        }
        if (sessionMode == EquationSessionMode.UNTIMED && answeredCount >= settings.untimedQuestionCount) {
            return kotlin.Result.failure(IllegalStateException("Untimed question limit reached"))
        }
        return generateQuestion()
    }

    /** The caller signals completion of feedback; the final untimed answer never generates a successor. */
    fun finishFeedback(answeredQuestion: Equation): Boolean {
        if (sessionMode != EquationSessionMode.UNTIMED || state != State.ANSWERED ||
            displayed !== answeredQuestion || answeredCount < settings.untimedQuestionCount) return false
        state = State.FINISHED
        return true
    }

    fun expireTime() {
        if (sessionMode == EquationSessionMode.UNTIMED) return
        state = State.FINISHED
    }

    private fun generateQuestion(): kotlin.Result<Equation> {
        val question = try {
            EquationGenerator.generate(level, random, history, maxAttempts = maxGenerationAttempts)
        } catch (failure: IllegalStateException) {
            return kotlin.Result.failure(failure)
        }
        // Reuse the same mathematical oracle instead of solving the template again here.
        val answer = EquationValidator.solutions(question).singleOrNull()
            ?: return kotlin.Result.failure(IllegalStateException("Generated equation has no unique solution"))
        displayed = question
        solution = answer
        history.add(question)
        if (history.size > 6) history.removeAt(0)
        lastAnswerCorrect = null
        state = State.QUESTION
        return kotlin.Result.success(question)
    }

    companion object {
        fun settingsFor(level: EquationLevel): Settings = when (level) {
            EquationLevel.TEST -> Settings(90, 5)
            EquationLevel.EASY -> Settings(120, 4)
            EquationLevel.NORMAL -> Settings(180, 4)
            EquationLevel.HARD -> Settings(300, 3)
        }

        fun start(level: EquationLevel, random: Random = Random.Default,
                  maxGenerationAttempts: Int = 4096,
                  sessionMode: EquationSessionMode = EquationSessionMode.TIMED): kotlin.Result<EquationGameSession> {
            require(maxGenerationAttempts >= 0) { "maxGenerationAttempts must be nonnegative" }
            val session = EquationGameSession(level, random, maxGenerationAttempts, sessionMode)
            return session.generateQuestion().map { session }
        }
    }
}
