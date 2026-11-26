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
import me.proton.jobforandroid.compositionofnumbers.R
import me.proton.jobforandroid.compositionofnumbers.domain.entity.GameResult
import me.proton.jobforandroid.compositionofnumbers.domain.entity.GameSettings
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Level
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Question
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.GenerateQuestionUseCase
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.GetGameSettingsUseCase
import me.proton.jobforandroid.compositionofnumbers.domain.repository.GameRepository

class GameViewModel(
    private val application: Application,
    val level: Level,
    val operation: Question.Operation = Question.Operation.ADDITION,
    repository: GameRepository,
    private val savedState: SavedStateHandle,
    private val nowMs: () -> Long = { SystemClock.elapsedRealtime() }
) : ViewModel() {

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
    private val _percentOfRightAnswers = MutableLiveData<Int>()
    val percentOfRightAnswers: LiveData<Int>
        get() = _percentOfRightAnswers
    private val _progressAnswers = MutableLiveData<String>()
    val progressAnswers: LiveData<String>
        get() = _progressAnswers
    private val _correctAnswers = MutableLiveData<Int>()
    val correctAnswers: LiveData<Int>
        get() = _correctAnswers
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
    private val _minPercent = MutableLiveData<Int>()
    val minPercent: LiveData<Int>
        get() = _minPercent
    private val _gameResult = MutableLiveData<GameResult>()
    val gameResult: LiveData<GameResult>
        get() = _gameResult
    private var countOfRightAnswers = 0
    private var countOfQuestions = 0
    private var gameFinished = false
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
        val snapshot = savedState.get<Bundle>(SNAPSHOT)
        if (snapshot != null) {
            restore(snapshot)
        } else {
            deadlineElapsedMs = nowMs() + gameSettings.gameTimeInSeconds * MILLIS_IN_SECONDS
            generateQuestion()
        }
        updateProgress()
        if (gameFinished || nowMs() >= deadlineElapsedMs) {
            gameFinished = false
            finishGame()
        } else {
            persist()
            startTimer()
        }
    }

    fun chooseAnswer(displayedQuestion: Question, number: Int): Boolean {
        val nowElapsedMs = nowMs()
        if (feedbackRemainingMs > 0L) return false
        if (!canAcceptArithmeticAnswer(
                displayedQuestion, _question.value, gameFinished, nowElapsedMs, deadlineElapsedMs
            )) {
            if (!gameFinished && nowElapsedMs >= deadlineElapsedMs) finishGame()
            return false
        }
        if (number !in displayedQuestion.options) return false
        checkAnswer(number)
        feedbackQuestion = displayedQuestion
        selectedOptionIndex = displayedQuestion.options.indexOf(number)
        feedbackEndMs = nowElapsedMs + FEEDBACK_MS
        updateProgress()
        generateQuestion()
        persist()
        return true
    }

    fun finishIfTimeExpired() {
        if (!gameFinished && nowMs() >= deadlineElapsedMs) finishGame()
    }

    fun clearFeedback() {
        if (feedbackRemainingMs > 0L) return
        feedbackQuestion = null
        selectedOptionIndex = -1
        feedbackEndMs = 0L
        persist()
    }

    private fun updateProgress() {
        val percent = calculatePercentOfRightAnswers(countOfRightAnswers, countOfQuestions)
        _percentOfRightAnswers.value = percent
        _correctAnswers.value = countOfRightAnswers
        val localizedResources = ContextCompat.getContextForLanguage(application).resources
        _progressAnswers.value = String.format(
            localizedResources.configuration.locales[0],
            localizedResources.getString(R.string.progress_answers),
            countOfRightAnswers,
            gameSettings.minCountOfRightAnswers
        )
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
        _minPercent.value = gameSettings.minPercentOfRightAnswers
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
            Question.Operation.ADDITION -> generateQuestionUseCase(gameSettings.maxSumValue)
            Question.Operation.SUBTRACTION -> generateQuestionUseCase.generateSubtraction(level)
            Question.Operation.MULTIPLICATION -> generateQuestionUseCase.generateMultiplication(level)
            Question.Operation.DIVISION -> generateQuestionUseCase.generateDivision(level)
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
            putInt("version", 1)
            putString("level", level.name)
            putString("operation", operation.name)
            putInt("correct", countOfRightAnswers)
            putInt("answered", countOfQuestions)
            putLong("deadline", deadlineElapsedMs)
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
            require(snapshot.getInt("version") == 1)
            require(snapshot.getString("level") == level.name && snapshot.getString("operation") == operation.name)
            val answered = snapshot.getInt("answered", -1)
            val correct = snapshot.getInt("correct", -1)
            val deadline = snapshot.getLong("deadline", -1L)
            require(answered >= 0 && correct in 0..answered && deadline >= 0L)
            val current = decodeArithmeticQuestion(requireNotNull(snapshot.getIntArray("question")))
            require(current.operation == operation)
            val feedback = snapshot.getIntArray("feedbackQuestion")?.let(::decodeArithmeticQuestion)
            val selected = snapshot.getInt("selected", -1)
            val feedbackEnd = snapshot.getLong("feedbackEnd")
            require(feedbackEnd >= 0L)
            require(if (feedback == null) selected == -1 && feedbackEnd == 0L else
                feedback.operation == operation && selected in feedback.options.indices && answered > 0)
            countOfQuestions = answered
            countOfRightAnswers = correct
            deadlineElapsedMs = deadline
            _question.value = current
            feedbackQuestion = feedback
            selectedOptionIndex = selected
            feedbackEndMs = feedbackEnd
            gameFinished = snapshot.getBoolean("finished")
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

/** An answer belongs to the current question and must arrive strictly before the deadline. */
internal fun canAcceptArithmeticAnswer(
    displayedQuestion: Question,
    currentQuestion: Question?,
    gameFinished: Boolean,
    nowElapsedMs: Long,
    deadlineElapsedMs: Long
): Boolean = !gameFinished && displayedQuestion === currentQuestion && nowElapsedMs < deadlineElapsedMs
