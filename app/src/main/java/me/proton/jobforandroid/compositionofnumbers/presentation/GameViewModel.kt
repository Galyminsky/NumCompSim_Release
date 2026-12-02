package me.proton.jobforandroid.compositionofnumbers.presentation

import android.app.Application
import android.os.CountDownTimer
import android.os.Bundle
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.SavedStateHandle
import me.proton.jobforandroid.compositionofnumbers.domain.entity.GameResult
import me.proton.jobforandroid.compositionofnumbers.domain.entity.GameSettings
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Level
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Question
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ArithmeticHistory
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ArithmeticSessionMode
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.GenerateQuestionUseCase
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.GetGameSettingsUseCase
import me.proton.jobforandroid.compositionofnumbers.domain.repository.GameRepository

class GameViewModel(
    private val application: Application,
    val level: Level,
    val operation: Question.Operation = Question.Operation.ADDITION,
    repository: GameRepository,
    private val savedState: SavedStateHandle,
    private val nowMs: () -> Long = { SystemClock.elapsedRealtime() },
    sessionMode: ArithmeticSessionMode = ArithmeticSessionMode.TIMED
) : ViewModel() {
    var sessionMode: ArithmeticSessionMode = sessionMode
        private set

    private lateinit var gameSettings: GameSettings
    private val generateQuestionUseCase = GenerateQuestionUseCase(repository)
    private val getGameSettingsUseCase = GetGameSettingsUseCase(repository)
    private var timer: CountDownTimer? = null
    private var deadlineElapsedMs = 0L
    private val _formattedTime = MutableLiveData<String>()
    val formattedTime: LiveData<String>
        get() = _formattedTime
    private val _question = MutableLiveData<Question>()
    val question: LiveData<Question>
        get() = _question
    private val _correctAnswers = MutableLiveData<Int>()
    val correctAnswers: LiveData<Int>
        get() = _correctAnswers
    private val _answeredQuestions = MutableLiveData<Int>()
    val answeredQuestions: LiveData<Int>
        get() = _answeredQuestions
    val untimedQuestionCount: Int
        get() = gameSettings.untimedQuestionCount
    val requiredAnswers: Int
        get() = gameSettings.minCountOfRightAnswers
    val maxSumValue: Int
        get() = gameSettings.maxSumValue
    private val _timeUrgent = MutableLiveData<Boolean>(false)
    val timeUrgent: LiveData<Boolean>
        get() = _timeUrgent
    private val _enoughCount = MutableLiveData<Boolean>()
    val enoughCount: LiveData<Boolean>
        get() = _enoughCount
    private val _enoughPercent = MutableLiveData<Boolean>()
    val enoughPercent: LiveData<Boolean>
        get() = _enoughPercent
    private val _gameResult = MutableLiveData<GameResult>()
    val gameResult: LiveData<GameResult>
        get() = _gameResult
    private var countOfRightAnswers = 0
    private var countOfQuestions = 0
    private var gameFinished = false
    private var history = ArithmeticHistory(level, operation)
    var feedbackQuestion: Question? = null
        private set
    var selectedOptionIndex: Int = -1
        private set
    private var feedbackEndMs = 0L
    val feedbackRemainingMs: Long get() = (feedbackEndMs - nowMs()).coerceAtLeast(0L)

    init {
        startGame()
    }

    private fun startGame() {
        getGameSettings()
        if (sessionMode == ArithmeticSessionMode.UNTIMED) require(gameSettings.untimedQuestionCount > 0)
        val snapshot = savedState.get<Bundle>(SNAPSHOT)
        if (snapshot != null) {
            restore(snapshot)
        } else {
            if (sessionMode == ArithmeticSessionMode.TIMED) {
                deadlineElapsedMs = nowMs() + gameSettings.gameTimeInSeconds * MILLIS_IN_SECONDS
            }
            generateQuestion()
        }
        updateProgress()
        if (!gameFinished && answerLimitReached() && feedbackRemainingMs == 0L) {
            clearFeedback()
            return
        }
        if (gameFinished || timeExpired()) {
            gameFinished = false
            finishGame()
        } else {
            persist()
            if (sessionMode == ArithmeticSessionMode.TIMED) startTimer()
        }
    }

    fun chooseAnswer(displayedQuestion: Question, number: Int): Boolean {
        val nowElapsedMs = nowMs()
        if (feedbackRemainingMs > 0L) return false
        if (sessionMode == ArithmeticSessionMode.UNTIMED && feedbackQuestion != null) clearFeedback()
        if (!canAcceptArithmeticAnswer(
                displayedQuestion, _question.value, gameFinished, nowElapsedMs, deadlineElapsedMs, sessionMode
            )) {
            if (!gameFinished && timeExpired()) finishGame()
            return false
        }
        if (number !in displayedQuestion.options) return false
        if (feedbackQuestion != null) clearFeedback()
        if (!markQuestionPresented(displayedQuestion)) return false
        checkAnswer(number)
        feedbackQuestion = displayedQuestion
        selectedOptionIndex = displayedQuestion.options.indexOf(number)
        feedbackEndMs = nowElapsedMs + FEEDBACK_MS
        updateProgress()
        if (!answerLimitReached()) generateQuestion()
        persist()
        return true
    }

    fun finishIfTimeExpired() {
        if (!gameFinished && timeExpired()) finishGame()
    }

    private fun timeExpired(): Boolean = sessionMode == ArithmeticSessionMode.TIMED && nowMs() >= deadlineElapsedMs

    private fun answerLimitReached(): Boolean = sessionMode == ArithmeticSessionMode.UNTIMED &&
        countOfQuestions >= gameSettings.untimedQuestionCount

    /** Called by the existing feedback callback; the final untimed answer has no prefetched successor. */
    fun clearFeedback() {
        if (feedbackRemainingMs > 0L) return
        feedbackQuestion = null
        selectedOptionIndex = -1
        feedbackEndMs = 0L
        if (answerLimitReached()) {
            finishGame()
            return
        }
        persist()
    }

    /** Presentation event only: prefetched questions during feedback are not registered. */
    fun markQuestionPresented(renderedQuestion: Question): Boolean {
        if (gameFinished || answerLimitReached() || timeExpired() || question.value !== renderedQuestion ||
            feedbackQuestion != null) return false
        if (history.recordPresented(renderedQuestion)) persist()
        return true
    }

    private fun updateProgress() {
        val percent = calculatePercentOfRightAnswers(countOfRightAnswers, countOfQuestions)
        _answeredQuestions.value = countOfQuestions
        _correctAnswers.value = countOfRightAnswers
        _enoughCount.value = countOfRightAnswers >= gameSettings.minCountOfRightAnswers
        _enoughPercent.value = percent >= gameSettings.minPercentOfRightAnswers
    }

    private fun checkAnswer(number: Int) {
        val rightAnswer = question.value?.rightAnswer
        if (number == rightAnswer) {
            countOfRightAnswers++
        }
        countOfQuestions++
    }

    private fun getGameSettings() {
        this.gameSettings = getGameSettingsUseCase(level)
    }

    private fun startTimer() {
        timer = object : CountDownTimer(
            (deadlineElapsedMs - nowMs()).coerceAtLeast(0L),
            MILLIS_IN_SECONDS
        ) {
            override fun onTick(millisUntilFinished: Long) {
                _formattedTime.value = formatTime(millisUntilFinished)
                _timeUrgent.value = millisUntilFinished <= 10 * MILLIS_IN_SECONDS
            }
            override fun onFinish() {
                finishGame()
            }
        }
        timer?.start()
    }

    private fun generateQuestion() {
        _question.value = when (operation) {
            Question.Operation.ADDITION -> generateQuestionUseCase(level, history)
            Question.Operation.SUBTRACTION -> generateQuestionUseCase.generateSubtraction(level, history)
            Question.Operation.MULTIPLICATION -> generateQuestionUseCase.generateMultiplication(level, history)
            Question.Operation.DIVISION -> generateQuestionUseCase.generateDivision(level, history)
        }
    }

    private fun formatTime(millisUntilFinished: Long): String {
        val seconds = millisUntilFinished / MILLIS_IN_SECONDS
        val minutes = seconds / SECONDS_IN_MINUTES
        val leftSeconds = seconds - (minutes * SECONDS_IN_MINUTES)
        val locale = ContextCompat.getContextForLanguage(application).resources.configuration.locales[0]
        return String.format(locale, "%02d:%02d", minutes, leftSeconds)
    }

    private fun finishGame() {
        if (gameFinished) return
        gameFinished = true
        timer?.cancel()
        persist()
        _gameResult.value = GameResult(
            enoughCount.value == true && enoughPercent.value == true,
            countOfRightAnswers,
            countOfQuestions,
            gameSettings,
            operation
        )
    }

    override fun onCleared() {
        timer?.cancel()
    }

    private fun persist() {
        savedState[SNAPSHOT] = Bundle().apply {
            putInt("version", 3)
            putString("mode", sessionMode.name)
            putIntArray("history", history.snapshot())
            putBoolean("currentPresented", feedbackQuestion == null && question.value?.let(history::wasPresented) == true)
            putString("level", level.name)
            putString("operation", operation.name)
            putInt("correct", countOfRightAnswers)
            putInt("answered", countOfQuestions)
            if (sessionMode == ArithmeticSessionMode.TIMED) putLong("deadline", deadlineElapsedMs)
            putBoolean("finished", gameFinished)
            question.value?.let { putIntArray("question", encodeArithmeticQuestion(it)) }
            feedbackQuestion?.let { putIntArray("feedbackQuestion", encodeArithmeticQuestion(it)) }
            putInt("selected", selectedOptionIndex)
            putLong("feedbackEnd", feedbackEndMs)
        }
    }

    private fun restore(snapshot: Bundle) {
        // Invalid snapshots must never grant a fresh timed attempt.
        try {
            val version = snapshot.getInt("version")
            require(version in 1..3)
            val mode = if (version >= 3) ArithmeticSessionMode.valueOf(requireNotNull(snapshot.getString("mode")))
                else ArithmeticSessionMode.TIMED
            require(snapshot.getString("level") == level.name && snapshot.getString("operation") == operation.name)
            val answered = snapshot.getInt("answered", -1)
            val correct = snapshot.getInt("correct", -1)
            val deadline = if (mode == ArithmeticSessionMode.TIMED) snapshot.getLong("deadline", -1L) else 0L
            require(answered >= 0 && correct in 0..answered && deadline >= 0L)
            if (mode == ArithmeticSessionMode.UNTIMED) require(answered <= gameSettings.untimedQuestionCount)
            val current = decodeArithmeticQuestion(requireNotNull(snapshot.getIntArray("question")))
            require(current.operation == operation)
            val feedback = snapshot.getIntArray("feedbackQuestion")?.let(::decodeArithmeticQuestion)
            val selected = snapshot.getInt("selected", -1)
            val feedbackEnd = snapshot.getLong("feedbackEnd")
            require(feedbackEnd >= 0L)
            require(if (feedback == null) selected == -1 && feedbackEnd == 0L else
                feedback.operation == operation && selected in feedback.options.indices && answered > 0)
            val restoredHistory = if (version >= 2)
                ArithmeticHistory.restore(level, operation, requireNotNull(snapshot.getIntArray("history")))
            else ArithmeticHistory(level, operation).apply {
                // Approved legacy migration: only the visible question is known; never invent a past.
                recordPresented(feedback ?: current)
            }
            val currentPresented = if (version >= 2) snapshot.getBoolean("currentPresented") else feedback == null
            require(!currentPresented || feedback == null)
            require(restoredHistory.size.toLong() <= answered.toLong() + (if (currentPresented) 1L else 0L))
            if (currentPresented) restoredHistory.attachRestoredPresented(current)
            else if (feedback != null) restoredHistory.attachRestoredPresented(feedback)
            val finalUntimedFeedback = mode == ArithmeticSessionMode.UNTIMED &&
                answered == gameSettings.untimedQuestionCount && feedback != null
            if (finalUntimedFeedback) require(current == feedback)
            if (version >= 2 && !currentPresented && !finalUntimedFeedback) require(restoredHistory.permits(current))
            if (mode == ArithmeticSessionMode.UNTIMED && snapshot.getBoolean("finished")) {
                require(answered == gameSettings.untimedQuestionCount && feedback == null)
            }
            sessionMode = mode
            history = restoredHistory
            countOfQuestions = answered
            countOfRightAnswers = correct
            deadlineElapsedMs = deadline
            _question.value = if (finalUntimedFeedback) feedback else current
            feedbackQuestion = feedback
            selectedOptionIndex = selected
            feedbackEndMs = feedbackEnd
            gameFinished = snapshot.getBoolean("finished")
            // A legacy pending question was never displayed, so it may be replaced if now forbidden.
            if (version == 1 && !currentPresented && !gameFinished && !history.permits(current)) generateQuestion()
        } catch (_: IllegalArgumentException) {
            gameFinished = true
        }
    }

    companion object {
        private const val MILLIS_IN_SECONDS = 1000L
        private const val SECONDS_IN_MINUTES = 60
        private const val SNAPSHOT = "arithmeticSession"
        private const val FEEDBACK_MS = 500L
    }
}

/** Primitive transport preserves option order without introducing a Parcelable domain contract. */
internal fun encodeArithmeticQuestion(question: Question): IntArray = intArrayOf(
    question.sum, question.visibleNumber, question.operation.ordinal, question.unknownPosition.ordinal,
    question.multiplicationSecondOperand ?: -1, question.divisionQuotient ?: -1
) + question.options

internal fun decodeArithmeticQuestion(values: IntArray): Question {
    require(values.size == 12)
    val operation = requireNotNull(Question.Operation.entries.getOrNull(values[2]))
    val position = requireNotNull(Question.UnknownPosition.entries.getOrNull(values[3]))
    val question = Question(values[0], values[1], values.drop(6), operation, position,
        values[4].takeUnless { it == -1 }, values[5].takeUnless { it == -1 })
    require(question.sum >= 0 && question.visibleNumber in 0..question.sum)
    require(question.options.all { it >= 0 } && question.options.distinct().size == 6)
    require(question.options.count { it == question.rightAnswer } == 1)
    return question
}

internal fun calculatePercentOfRightAnswers(countOfRightAnswers: Int, countOfQuestions: Int): Int {
    if (countOfQuestions == 0) {
        return 0
    }
    return (countOfRightAnswers.toLong() * 100 / countOfQuestions).toInt()
}

/** Identity and completion guards apply to both modes; only timed answers have a deadline. */
internal fun canAcceptArithmeticAnswer(
    displayedQuestion: Question,
    currentQuestion: Question?,
    gameFinished: Boolean,
    nowElapsedMs: Long,
    deadlineElapsedMs: Long,
    sessionMode: ArithmeticSessionMode = ArithmeticSessionMode.TIMED
): Boolean = !gameFinished && displayedQuestion === currentQuestion &&
    (sessionMode == ArithmeticSessionMode.UNTIMED || nowElapsedMs < deadlineElapsedMs)
