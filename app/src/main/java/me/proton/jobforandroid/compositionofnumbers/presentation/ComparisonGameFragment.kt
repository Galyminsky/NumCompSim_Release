package me.proton.jobforandroid.compositionofnumbers.presentation

import android.os.Bundle
import android.os.BadParcelableException
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextPaint
import android.util.TypedValue
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.BundleCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.navigation.fragment.findNavController
import androidx.navigation.navOptions
import me.proton.jobforandroid.compositionofnumbers.R
import me.proton.jobforandroid.compositionofnumbers.data.ComparisonSessionDataSource
import me.proton.jobforandroid.compositionofnumbers.data.AppSettingsStore
import me.proton.jobforandroid.compositionofnumbers.databinding.NcsV2ComparisonGameBinding
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonGameSession
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonLevel
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonOperation
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonQuestion
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonQuestionValidator
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonSessionSettings
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonSessionMode
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonSide
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonSign
import java.util.Locale
import kotlin.math.ceil

class ComparisonGameFragment : Fragment() {
    private var _binding: NcsV2ComparisonGameBinding? = null
    private val binding get() = _binding!!
    private var session: ComparisonGameSession? = null
    // Resolve a fresh launch once; restored sessions carry their own mode.
    private val sessionMode: ComparisonSessionMode by lazy {
        arguments?.let { BundleCompat.getSerializable(it, SESSION_MODE_ARGUMENT, ComparisonSessionMode::class.java) }
            ?: if (arguments?.getBoolean(AppSettingsStore.TIMER_ENABLED_ARGUMENT,
                    AppSettingsStore(requireContext()).isTimerEnabled()) != false) ComparisonSessionMode.TIMED else ComparisonSessionMode.UNTIMED
    }
    private var questions: List<ComparisonQuestion>? = null
    private val answerHistory = ArrayList<ComparisonSign>()
    private var selectedSign: ComparisonSign? = null
    private var feedbackEndUptimeMs = 0L
    private var expressionTextSizePx = 0f
    private var deadlineElapsedMs = 0L
    private var stoppedRemainingMs: Long? = null
    private var resultNavigationStarted = false
    private var restoreFailed = false
    private var restoreExitStarted = false
    private var sounds: UiSoundPool? = null
    private val callbackHandler = Handler(Looper.getMainLooper())
    private var finishFeedback: Runnable? = null
    private var updateTimer: Runnable? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = NcsV2ComparisonGameBinding.inflate(inflater, container, false)
        val gameBinding = binding
        finishFeedback = Runnable {
            if (_binding === gameBinding) advanceAfterFeedback()
        }
        updateTimer = Runnable { renderTimer(gameBinding) }
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        sounds = UiSoundPool(requireContext(), this, R.raw.key_press, R.raw.answer_correct, R.raw.answer_wrong)
        binding.ncsV2ComparisonGameBackButton.installButtonPressAnimation()
        val level = requireNotNull(BundleCompat.getSerializable(requireArguments(), LEVEL_ARGUMENT, ComparisonLevel::class.java))
        binding.ncsV2ComparisonGameTitle.setText(when (level) {
            ComparisonLevel.TEST -> R.string.ncs_v2_comparison_question_test
            ComparisonLevel.EASY -> R.string.ncs_v2_comparison_question_easy
            ComparisonLevel.NORMAL -> R.string.ncs_v2_comparison_game_question
            ComparisonLevel.HARD -> R.string.ncs_v2_comparison_question_hard
        })
        val levelName = when (level) {
            ComparisonLevel.TEST -> R.string.ncs_v2_test_level
            ComparisonLevel.EASY -> R.string.ncs_v2_easy_level
            ComparisonLevel.NORMAL -> R.string.ncs_v2_medium_level
            ComparisonLevel.HARD -> R.string.ncs_v2_hard_level
        }
        binding.ncsV2ComparisonGameContext.text = getString(
            R.string.ncs_v2_game_level_context,
            getString(levelName),
            getString(R.string.ncs_v2_hub_comparison)
        )
        if (!restoreFailed && session == null && savedInstanceState == null) {
            try {
                val generated = ComparisonSessionDataSource().generateQuestions(level)
                val generatedSession = ComparisonGameSession(generated, sessionMode)
                questions = generated
                session = generatedSession
            } catch (_: IllegalStateException) {
                restoreFailed = true
            }
        }
        if (restoreFailed || (session == null && savedInstanceState != null && !restoreSession(level, savedInstanceState))) {
            answerButtons().forEach { it.isEnabled = false }
            viewLifecycleOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
                override fun onResume(owner: LifecycleOwner) { returnAfterRestoreFailure() }
            })
            returnAfterRestoreFailure()
            return
        }
        val gameSession = requireNotNull(session)
        val settings = ComparisonSessionSettings.forLevel(gameSession.level)
        binding.ncsV2ComparisonGameMinimum.text = getString(
            R.string.ncs_v2_comparison_game_minimum, settings.minimumAnswers
        )
        if (gameSession.sessionMode == ComparisonSessionMode.TIMED && deadlineElapsedMs == 0L) {
            deadlineElapsedMs = SystemClock.elapsedRealtime() +
                settings.durationSeconds * 1000L
        }
        // Retry completion after returning from the background or recreating the view.
        viewLifecycleOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                expireIfNeeded(gameSession)
                if (gameSession.state == ComparisonGameSession.State.FINISHED) {
                    navigateToResult(gameSession)
                }
            }
        })
        expireIfNeeded(gameSession)
        if (gameSession.state == ComparisonGameSession.State.FINISHED) {
            navigateToResult(gameSession)
            return
        }
        expressionTextSizePx = binding.ncsV2ComparisonExpressionLeft.textSize
        val expressionBinding = binding
        expressionBinding.ncsV2ComparisonExpressionCard.addOnLayoutChangeListener {
                _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) fitExpressionWidth(expressionBinding)
        }
        when (gameSession.state) {
            ComparisonGameSession.State.QUESTION -> renderQuestion(requireNotNull(gameSession.currentQuestion))
            ComparisonGameSession.State.FEEDBACK -> {
                renderFeedback(requireNotNull(gameSession.currentQuestion), requireNotNull(selectedSign))
                scheduleFeedbackEnd()
            }
            ComparisonGameSession.State.FINISHED -> Unit // Handled by the early return above.
        }
        if (resultNavigationStarted) return
        renderTimer(binding)
        binding.ncsV2ComparisonLessButton.setOnClickListener { answer(ComparisonSign.LESS) }
        binding.ncsV2ComparisonEqualButton.setOnClickListener { answer(ComparisonSign.EQUAL) }
        binding.ncsV2ComparisonGreaterButton.setOnClickListener { answer(ComparisonSign.GREATER) }
        binding.ncsV2ComparisonGameBackButton.setOnClickListener {
            val navController = findNavController()
            if (navController.currentDestination?.id == R.id.comparisonGameFragment) {
                sounds?.play(R.raw.key_press)
                navController.popBackStack()
            }
        }
    }

    private fun answer(sign: ComparisonSign) {
        if (restoreFailed) return
        val gameSession = requireNotNull(session)
        if (expireIfNeeded(gameSession)) {
            answerButtons().forEach { it.isEnabled = false }
            renderTimer(binding)
            return
        }
        if (gameSession.state != ComparisonGameSession.State.QUESTION ||
            findNavController().currentDestination?.id != R.id.comparisonGameFragment) return
        val question = requireNotNull(gameSession.currentQuestion)
        gameSession.answer(sign)
        sounds?.play(if (gameSession.lastAnswerCorrect == true) R.raw.answer_correct else R.raw.answer_wrong)
        val selectedButton = answerButtons()[sign.ordinal]
        selectedButton.animate().scaleX(0.96f).scaleY(0.96f)
            .setDuration(ANIMATION_HALF_MS)
            .withEndAction {
                if (_binding != null) {
                    selectedButton.animate().scaleX(1f).scaleY(1f)
                        .setDuration(ANIMATION_HALF_MS).start()
                }
            }.start()
        answerHistory.add(sign)
        selectedSign = sign
        feedbackEndUptimeMs = SystemClock.uptimeMillis() + FEEDBACK_MS
        renderFeedback(question, sign)
        scheduleFeedbackEnd()
    }

    private fun renderQuestion(question: ComparisonQuestion) {
        binding.ncsV2ComparisonGameIllustration.setImageResource(R.drawable.raccoon_timer)
        renderExpression(question, getString(R.string.ncs_v2_math_question_mark))
        answerButtons().forEach { button ->
            button.isActivated = false
            button.setBackgroundResource(R.drawable.ncs_v2_answer_card)
            button.setTextColor(requireContext().getColor(R.color.ncs_v2_ink))
            button.isEnabled = true
        }
        binding.ncsV2ComparisonCorrectIndicator.visibility = View.GONE
        binding.ncsV2ComparisonFeedbackText.setText(when (requireNotNull(session).level) {
            ComparisonLevel.TEST, ComparisonLevel.EASY -> R.string.ncs_v2_comparison_game_hint_numbers
            else -> R.string.ncs_v2_comparison_game_hint
        })
        binding.ncsV2ComparisonFeedbackText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        binding.ncsV2ComparisonFeedbackText.setTextColor(requireContext().getColor(R.color.ncs_v2_primary))
        renderStats()
    }

    private fun renderFeedback(question: ComparisonQuestion, sign: ComparisonSign) {
        binding.ncsV2ComparisonGameIllustration.setImageResource(R.drawable.raccoon_thinking)
        val correctSign = question.correctSign
        renderExpression(question, signSymbol(correctSign))
        answerButtons().forEachIndexed { index, button ->
            val buttonSign = ComparisonSign.entries[index]
            button.isEnabled = false
            button.isActivated = false
            if (buttonSign == sign && sign == correctSign) {
                button.setBackgroundResource(R.drawable.ncs_v2_answer_correct)
                button.setTextColor(requireContext().getColor(R.color.ncs_v2_ink))
            } else if (buttonSign == sign) {
                button.setBackgroundResource(R.drawable.ncs_v2_answer_wrong)
                button.setTextColor(requireContext().getColor(R.color.ncs_v2_error))
            } else if (buttonSign == correctSign) {
                button.setBackgroundResource(R.drawable.ncs_v2_answer_correct)
                button.setTextColor(requireContext().getColor(R.color.ncs_v2_ink))
            }
        }
        val correct = requireNotNull(requireNotNull(session).lastAnswerCorrect)
        binding.ncsV2ComparisonCorrectIndicator.apply {
            visibility = View.VISIBLE
            setText(if (correct) R.string.ncs_v2_checkmark else R.string.ncs_v2_comparison_feedback_wrong_symbol)
            setBackgroundResource(if (correct) R.drawable.ncs_v2_indicator_success else R.drawable.ncs_v2_indicator_attention)
            setTextColor(requireContext().getColor(if (correct) R.color.ncs_v2_success else R.color.ncs_v2_warm_ink))
        }
        val relation = "${question.left.value} ${signSymbol(correctSign)} ${question.right.value}"
        val expression = listOf(question.left, question.right)
            .filterIsInstance<ComparisonSide.Expression>()
            .firstOrNull()
        val feedbackText = when {
            !correct -> String.format(
                resources.configuration.locales[0],
                getString(R.string.ncs_v2_comparison_feedback_wrong),
                relation
            )
            expression != null -> String.format(
                resources.configuration.locales[0],
                getString(R.string.ncs_v2_comparison_feedback_correct_expression),
                "${formatSide(expression)} = ${expression.value}",
                relation
            )
            else -> getString(R.string.ncs_v2_comparison_feedback_correct_number)
        }
        binding.ncsV2ComparisonFeedbackText.apply {
            text = feedbackText
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTextColor(requireContext().getColor(if (correct) R.color.ncs_v2_success else R.color.ncs_v2_warm_ink))
        }
        renderStats()
    }

    private fun renderExpression(question: ComparisonQuestion, sign: String) {
        val gameBinding = binding
        val left = formatSide(question.left)
        val right = formatSide(question.right)
        val leftView = gameBinding.ncsV2ComparisonExpressionLeft
        val signView = gameBinding.ncsV2ComparisonExpressionSign
        val rightView = gameBinding.ncsV2ComparisonExpressionRight
        leftView.text = left
        signView.text = sign
        rightView.text = right
        gameBinding.ncsV2ComparisonExpressionCard.contentDescription = "$left $sign $right"
        fitExpressionWidth(gameBinding)
    }

    private fun fitExpressionWidth(gameBinding: NcsV2ComparisonGameBinding) {
        if (_binding !== gameBinding) return
        val card = gameBinding.ncsV2ComparisonExpressionCard
        val row = gameBinding.ncsV2ComparisonExpressionRow
        if (card.width == 0) return // The layout listener fits the first expression.
        val parts = listOf(gameBinding.ncsV2ComparisonExpressionLeft,
            gameBinding.ncsV2ComparisonExpressionSign, gameBinding.ncsV2ComparisonExpressionRight)
        val rowMargins = row.layoutParams as ViewGroup.MarginLayoutParams
        val textWidth = card.width - card.paddingLeft - card.paddingRight -
            rowMargins.marginStart - rowMargins.marginEnd - row.paddingLeft - row.paddingRight -
            parts.sumOf {
                val margins = it.layoutParams as ViewGroup.MarginLayoutParams
                margins.marginStart + margins.marginEnd + it.compoundPaddingLeft + it.compoundPaddingRight
            }
        if (textWidth <= 0) return
        val paints = parts.map { TextPaint(it.paint) }
        fun measuredWidth(size: Float): Int = parts.indices.sumOf { index ->
            paints[index].textSize = size
            ceil(paints[index].measureText(parts[index].text.toString()).toDouble()).toInt()
        }
        var size = expressionTextSizePx
        if (measuredWidth(size) > textWidth) {
            // One size for the complete group; keep the existing base and no font-size floor.
            var fitting = 0f
            var overflowing = size
            repeat(16) {
                val candidate = (fitting + overflowing) / 2f
                if (measuredWidth(candidate) <= textWidth) fitting = candidate else overflowing = candidate
            }
            size = fitting
        }
        parts.forEach {
            if (it.textSize != size) it.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        }
    }

    private fun renderStats() {
        val gameSession = requireNotNull(session)
        val answered = resources.getQuantityString(
            R.plurals.ncs_v2_comparison_answered_count,
            gameSession.answeredCount,
            gameSession.answeredCount
        )
        val correct = resources.getQuantityString(
            R.plurals.ncs_v2_comparison_correct_count,
            gameSession.correctCount,
            gameSession.correctCount
        )
        binding.ncsV2ComparisonGameStatsValue.text = getString(
            R.string.ncs_v2_comparison_statistics_format, answered, correct
        )
        renderProgress(gameSession)
        if (gameSession.sessionMode == ComparisonSessionMode.UNTIMED) {
            binding.ncsV2ComparisonGameTimeLabel.setText(R.string.ncs_v2_arithmetic_completed)
            binding.ncsV2ComparisonGameTimeValue.text = getString(
                R.string.equations_result_count,
                gameSession.answeredCount,
                ComparisonSessionSettings.forLevel(gameSession.level).answerLimit(gameSession.sessionMode)
            )
        }
    }

    private fun renderProgress(gameSession: ComparisonGameSession) {
        val gameBinding = binding
        val track = gameBinding.ncsV2ComparisonProgressTrack
        val fill = gameBinding.ncsV2ComparisonProgressFill
        val total = if (gameSession.sessionMode == ComparisonSessionMode.UNTIMED) {
            ComparisonSessionSettings.forLevel(gameSession.level).answerLimit(gameSession.sessionMode)
        } else {
            requireNotNull(questions).size
        }
        val answered = gameSession.answeredCount
        fill.layoutParams = fill.layoutParams.apply {
            width = track.width * answered / total
        }
        if (track.width == 0) track.post {
            if (_binding === gameBinding) {
                fill.layoutParams = fill.layoutParams.apply {
                    width = track.width * requireNotNull(session).answeredCount / total
                }
            }
        }
    }

    private fun answerButtons(gameBinding: NcsV2ComparisonGameBinding = binding) = listOf(
        gameBinding.ncsV2ComparisonLessButton,
        gameBinding.ncsV2ComparisonEqualButton,
        gameBinding.ncsV2ComparisonGreaterButton
    )

    private fun signSymbol(sign: ComparisonSign): String = getString(when (sign) {
        ComparisonSign.LESS -> R.string.ncs_v2_comparison_less_sign
        ComparisonSign.EQUAL -> R.string.ncs_v2_math_equals
        ComparisonSign.GREATER -> R.string.ncs_v2_comparison_rules_example_sign
    })

    private fun scheduleFeedbackEnd() {
        val remaining = feedbackEndUptimeMs - SystemClock.uptimeMillis()
        if (remaining <= 0L) advanceAfterFeedback()
        else if (_binding != null) {
            finishFeedback?.let { callbackHandler.postDelayed(it, remaining) }
        }
    }

    private fun advanceAfterFeedback() {
        val gameSession = session ?: return
        if (gameSession.state != ComparisonGameSession.State.FEEDBACK) return
        expireIfNeeded(gameSession)
        gameSession.finishFeedback()
        feedbackEndUptimeMs = 0L
        if (gameSession.state == ComparisonGameSession.State.QUESTION) {
            selectedSign = null
            _binding?.let { renderQuestion(requireNotNull(gameSession.currentQuestion)) }
        }
        _binding?.let { renderTimer(it) }
        if (gameSession.state == ComparisonGameSession.State.FINISHED) {
            navigateToResult(gameSession)
        }
    }

    private fun expireIfNeeded(gameSession: ComparisonGameSession): Boolean {
        if (gameSession.sessionMode == ComparisonSessionMode.UNTIMED) return false
        if (SystemClock.elapsedRealtime() < deadlineElapsedMs) return false
        gameSession.expireTime()
        return true
    }

    private fun renderTimer(gameBinding: NcsV2ComparisonGameBinding) {
        if (_binding !== gameBinding) return
        val gameSession = session ?: return
        if (gameSession.sessionMode == ComparisonSessionMode.UNTIMED) return
        val remainingMs = stoppedRemainingMs
            ?: (deadlineElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        val remainingSeconds = (remainingMs + 999L) / 1000L
        gameBinding.ncsV2ComparisonGameTimeValue.text = String.format(
            Locale.ROOT, "%02d:%02d", remainingSeconds / 60, remainingSeconds % 60
        )
        updateTimer?.let { callbackHandler.removeCallbacks(it) }
        if (remainingMs == 0L) {
            gameSession.expireTime()
            if (gameSession.state == ComparisonGameSession.State.FINISHED) {
                answerButtons(gameBinding).forEach { it.isEnabled = false }
            }
        } else if (gameSession.state != ComparisonGameSession.State.FINISHED) {
            updateTimer?.let { callbackHandler.postDelayed(it, (remainingMs - 1L) % 1000L + 1L) }
        }
        if (gameSession.state == ComparisonGameSession.State.FINISHED) {
            stoppedRemainingMs = remainingMs
            navigateToResult(gameSession)
        }
    }

    private fun navigateToResult(gameSession: ComparisonGameSession) {
        if (_binding == null ||
            !viewLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
            parentFragmentManager.isStateSaved) return
        if (resultNavigationStarted || gameSession.state != ComparisonGameSession.State.FINISHED) return
        val navController = findNavController()
        if (navController.currentDestination?.id != R.id.comparisonGameFragment) return
        val result = requireNotNull(gameSession.result)
        resultNavigationStarted = true
        navController.navigate(
            R.id.action_comparisonGameFragment_to_comparisonResultFragment,
            Bundle().apply {
                putSerializable("level", result.level)
                putInt("answeredCount", result.answeredCount)
                putInt("correctCount", result.correctCount)
                putBoolean(AppSettingsStore.TIMER_ENABLED_ARGUMENT, gameSession.sessionMode == ComparisonSessionMode.TIMED)
            }
        )
    }

    private fun formatSide(side: ComparisonSide): String = when (side) {
        is ComparisonSide.Number -> side.value.toString()
        is ComparisonSide.Expression -> {
            val operation = when (side.operation) {
                ComparisonOperation.ADDITION -> R.string.ncs_v2_math_plus
                ComparisonOperation.SUBTRACTION -> R.string.ncs_v2_math_minus
                ComparisonOperation.MULTIPLICATION -> R.string.ncs_v2_math_multiply
                ComparisonOperation.DIVISION -> R.string.ncs_v2_math_divide
            }
            "${side.firstOperand} ${getString(operation)} ${side.secondOperand}"
        }
    }

    @Suppress("DEPRECATION")
    private fun restoreSession(level: ComparisonLevel, state: Bundle): Boolean {
        if (restoreFailed) return false
        try {
            val failureMarker = state.get(RESTORE_FAILED_KEY)
            require(failureMarker == null || failureMarker is Boolean) { "Invalid restore failure marker" }
            require(failureMarker != true) { "Session restoration previously failed" }
            val mode = if (state.containsKey(VERSION_KEY)) {
                require(state.get(VERSION_KEY) is Int && state.get(VERSION_KEY) == 1) { "Unsupported comparison snapshot version" }
                ComparisonSessionMode.valueOf(requireNotNull(state.get(MODE_KEY) as? String))
            } else {
                require(!state.containsKey(MODE_KEY)) { "Mode without snapshot version" }
                ComparisonSessionMode.TIMED
            }
            val settings = ComparisonSessionSettings.forLevel(level)
            val savedQuestions = requireNotNull(state.get(QUESTIONS_KEY) as? ArrayList<*>)
            require(savedQuestions.size == settings.maximumAnswers) { "Incomplete question set" }
            val restoredQuestions = savedQuestions.map { encoded ->
                val values = requireNotNull(encoded as? IntArray)
                require(values.size == 8) { "Invalid question encoding" }
                ComparisonQuestion(level, decodeSide(values, 0), decodeSide(values, 4)).also {
                    require(ComparisonQuestionValidator.isValid(it)) { "Invalid saved question" }
                }
            }
            val savedPhase = ComparisonGameSession.State.valueOf(requireNotNull(state.get(PHASE_KEY) as? String))
            val savedAnswers = requireNotNull(state.get(ANSWERS_KEY) as? IntArray)
            require(savedAnswers.size <= settings.answerLimit(mode)) { "Too many saved answers" }
            val restoredAnswers = savedAnswers.map { ordinal -> requireNotNull(ComparisonSign.entries.getOrNull(ordinal)) }
            val restoredDeadline = if (mode == ComparisonSessionMode.TIMED) {
                requireNotNull(state.get(DEADLINE_KEY) as? Long).also {
                    require(it in 1L..Long.MAX_VALUE - 1000L) { "Invalid deadline" }
                }
            } else {
                require(!state.containsKey(DEADLINE_KEY) && !state.containsKey(STOPPED_REMAINING_KEY)) { "Untimed snapshot contains timer state" }
                0L
            }
            val restoredFeedbackEnd = requireNotNull(state.get(FEEDBACK_END_KEY) as? Long)
            require(if (savedPhase == ComparisonGameSession.State.FEEDBACK)
                restoredAnswers.isNotEmpty() && restoredFeedbackEnd >= FEEDBACK_MS else restoredFeedbackEnd == 0L) { "Invalid feedback state" }
            val restoredRemaining = if (state.containsKey(STOPPED_REMAINING_KEY)) {
                requireNotNull(state.get(STOPPED_REMAINING_KEY) as? Long).also {
                    require(savedPhase == ComparisonGameSession.State.FINISHED && it in 0L..settings.durationSeconds * 1000L)
                }
            } else null
            val restoredSession = ComparisonGameSession(restoredQuestions, mode)
            restoredAnswers.forEachIndexed { index, sign ->
                restoredSession.answer(sign)
                val last = index == restoredAnswers.lastIndex
                if (!last || savedPhase != ComparisonGameSession.State.FEEDBACK) {
                    if (mode == ComparisonSessionMode.TIMED && last && savedPhase == ComparisonGameSession.State.FINISHED &&
                        SystemClock.elapsedRealtime() >= restoredDeadline) restoredSession.expireTime()
                    restoredSession.finishFeedback()
                }
            }
            if (savedPhase == ComparisonGameSession.State.FINISHED &&
                restoredSession.state != ComparisonGameSession.State.FINISHED) restoredSession.expireTime()
            require(restoredSession.state == savedPhase) { "Inconsistent comparison phase" }
            // Publish only the fully validated replay; failed restoration must not expose a partial session.
            questions = restoredQuestions
            answerHistory.clear()
            answerHistory.addAll(restoredAnswers)
            selectedSign = if (savedPhase == ComparisonGameSession.State.QUESTION) null else restoredAnswers.lastOrNull()
            deadlineElapsedMs = restoredDeadline
            feedbackEndUptimeMs = restoredFeedbackEnd
            stoppedRemainingMs = restoredRemaining
            session = restoredSession
            return true
        } catch (failure: RuntimeException) {
            if (failure !is BadParcelableException && failure !is IllegalArgumentException &&
                failure !is IllegalStateException && failure !is ClassCastException && failure !is IndexOutOfBoundsException) throw failure
            Log.w("ComparisonGameFragment", "Could not restore comparison session", failure)
            restoreFailed = true
            session = null
            questions = null
            answerHistory.clear()
            selectedSign = null
            deadlineElapsedMs = 0L
            feedbackEndUptimeMs = 0L
            stoppedRemainingMs = null
            finishFeedback?.let { callbackHandler.removeCallbacks(it) }
            updateTimer?.let { callbackHandler.removeCallbacks(it) }
            return false
        }
    }

    private fun returnAfterRestoreFailure() {
        if (!restoreFailed || restoreExitStarted || _binding == null ||
            !viewLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || parentFragmentManager.isStateSaved) return
        val nav = findNavController()
        if (nav.currentDestination?.id != R.id.comparisonGameFragment) return
        restoreExitStarted = true
        if (!nav.popBackStack(R.id.comparisonLevelFragment, false)) {
            nav.navigate(R.id.comparisonLevelFragment, null, navOptions {
                popUpTo(R.id.comparisonGameFragment) { inclusive = true }
                launchSingleTop = true
            })
        }
    }

    private fun decodeSide(encoded: IntArray, offset: Int): ComparisonSide {
        require(encoded[offset] == 0 || encoded[offset] == 1) { "Invalid side tag" }
        return if (encoded[offset] == 0) {
            require(encoded[offset + 2] == 0 && encoded[offset + 3] == 0) { "Invalid number encoding" }
            ComparisonSide.Number(encoded[offset + 1])
        } else ComparisonSide.Expression(
            encoded[offset + 1],
            requireNotNull(ComparisonOperation.entries.getOrNull(encoded[offset + 2])),
            encoded[offset + 3]
        )
    }

    private fun encodeSide(side: ComparisonSide): IntArray = when (side) {
        is ComparisonSide.Number -> intArrayOf(0, side.value, 0, 0)
        is ComparisonSide.Expression -> intArrayOf(
            1, side.firstOperand, side.operation.ordinal, side.secondOperand
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (restoreFailed) {
            outState.putBoolean(RESTORE_FAILED_KEY, true)
            super.onSaveInstanceState(outState)
            return
        }
        session?.let { gameSession ->
            outState.putInt(VERSION_KEY, 1)
            outState.putString(MODE_KEY, gameSession.sessionMode.name)
            outState.putSerializable(QUESTIONS_KEY, ArrayList(requireNotNull(questions).map {
                encodeSide(it.left) + encodeSide(it.right)
            }))
            outState.putIntArray(ANSWERS_KEY, answerHistory.map { it.ordinal }.toIntArray())
            outState.putString(PHASE_KEY, gameSession.state.name)
            if (gameSession.sessionMode == ComparisonSessionMode.TIMED) outState.putLong(DEADLINE_KEY, deadlineElapsedMs)
            outState.putLong(FEEDBACK_END_KEY, feedbackEndUptimeMs)
            stoppedRemainingMs?.let { outState.putLong(STOPPED_REMAINING_KEY, it) }
        }
        super.onSaveInstanceState(outState)
    }

    override fun onDestroyView() {
        binding.ncsV2ComparisonGameBackButton.cancelButtonPressAnimation()
        answerButtons().forEach { button ->
            button.animate().cancel()
            button.scaleX = 1f
            button.scaleY = 1f
        }
        sounds?.release()
        sounds = null
        finishFeedback?.let { callbackHandler.removeCallbacks(it) }
        updateTimer?.let { callbackHandler.removeCallbacks(it) }
        finishFeedback = null
        updateTimer = null
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val LEVEL_ARGUMENT = "level"
        private const val VERSION_KEY = "comparison_version"
        private const val MODE_KEY = "comparison_mode"
        private const val RESTORE_FAILED_KEY = "comparison_restore_failed"
        const val SESSION_MODE_ARGUMENT = "sessionMode"
        private const val FEEDBACK_MS = 500L
        private const val ANIMATION_HALF_MS = 60L
        private const val QUESTIONS_KEY = "comparison_questions"
        private const val ANSWERS_KEY = "comparison_answers"
        private const val PHASE_KEY = "comparison_phase"
        private const val DEADLINE_KEY = "comparison_deadline"
        private const val FEEDBACK_END_KEY = "comparison_feedback_end"
        private const val STOPPED_REMAINING_KEY = "comparison_stopped_remaining"
    }
}
