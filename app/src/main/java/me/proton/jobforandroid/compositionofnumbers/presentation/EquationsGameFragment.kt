package me.proton.jobforandroid.compositionofnumbers.presentation

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.navigation.fragment.findNavController
import me.proton.jobforandroid.compositionofnumbers.R
import me.proton.jobforandroid.compositionofnumbers.data.EquationProgressStore
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Equation
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationGameSession
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationLevel
import java.util.Locale

class EquationsGameFragment : Fragment(R.layout.ncs_v2_equations_game) {
    private val model: EquationsGameViewModel by viewModels()
    private val handler = Handler(Looper.getMainLooper())
    private val update = Runnable { render() }
    private var displayed: Equation? = null
    private var sounds: UiSoundPool? = null
    private val keyIds = intArrayOf(R.id.equations_key_0, R.id.equations_key_1, R.id.equations_key_2,
        R.id.equations_key_3, R.id.equations_key_4, R.id.equations_key_5, R.id.equations_key_6,
        R.id.equations_key_7, R.id.equations_key_8, R.id.equations_key_9)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        sounds = UiSoundPool(requireContext(), R.raw.answer_correct, R.raw.answer_wrong, R.raw.key_press)
        keyIds.forEachIndexed { digit, id ->
            view.findViewById<View>(id).setOnClickListener {
                if (model.digit(digit)) sounds?.play(R.raw.key_press)
                render()
            }
        }
        view.findViewById<View>(R.id.equations_delete).setOnClickListener {
            if (model.canEdit) sounds?.play(R.raw.key_press)
            model.delete(); render()
        }
        view.findViewById<View>(R.id.equations_clear).setOnClickListener {
            if (model.canEdit) sounds?.play(R.raw.key_press)
            model.clearInput(); render()
        }
        view.findViewById<View>(R.id.equations_submit).setOnClickListener {
            val accepted = displayed?.let { model.submit(it) } == true
            if (accepted) sounds?.play(if (model.lastAnswerCorrect == true) R.raw.answer_correct else R.raw.answer_wrong)
            else if (model.canEdit) sounds?.play(R.raw.key_press)
            render()
        }
        view.findViewById<View>(R.id.equations_back).setOnClickListener {
            if (findNavController().currentDestination?.id == R.id.equationsGameFragment) {
                sounds?.play(R.raw.key_press)
                findNavController().popBackStack()
            }
        }
        render(schedule = false)
    }

    override fun onResume() {
        super.onResume()
        handler.post(update) // Navigate only after the view lifecycle has reached RESUMED.
    }

    override fun onPause() {
        handler.removeCallbacks(update)
        super.onPause()
    }

    override fun onDestroyView() {
        handler.removeCallbacks(update)
        sounds?.release()
        sounds = null
        displayed = null
        super.onDestroyView()
    }

    private fun render(schedule: Boolean = true) {
        handler.removeCallbacks(update)
        val root = view ?: return
        val remaining = model.refresh()
        displayed = model.question
        val levelLabel = when (model.level) {
            EquationLevel.TEST -> R.string.ncs_v2_test_level
            EquationLevel.EASY -> R.string.ncs_v2_easy_level
            EquationLevel.NORMAL -> R.string.ncs_v2_medium_level
            EquationLevel.HARD -> R.string.ncs_v2_hard_level
        }
        root.findViewById<TextView>(R.id.equations_context).apply {
            text = getString(R.string.equations_game_context, getString(levelLabel))
            textSize = 13f
        }
        root.findViewById<TextView>(R.id.equations_expression).apply {
            val formatted = model.question?.let { formatEquation(it) } ?: ""
            text = SpannableString(formatted).apply {
                formatted.forEachIndexed { index, symbol ->
                    if (symbol == 'x') setSpan(ForegroundColorSpan(requireContext().getColor(R.color.ncs_v2_primary)),
                        index, index + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            setAutoSizeTextTypeUniformWithConfiguration(18, when (model.level) {
                EquationLevel.TEST, EquationLevel.EASY -> 40
                EquationLevel.NORMAL -> 34
                EquationLevel.HARD -> 30
            }, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        }
        val answered = model.lastAnswerCorrect != null
        root.findViewById<TextView>(R.id.equations_answer).apply {
            text = model.input.ifEmpty { getString(R.string.ncs_v2_math_question_mark) }
            isSelected = answered && model.lastAnswerCorrect == true
            isActivated = answered && model.lastAnswerCorrect == false
            setTextColor(requireContext().getColor(if (isActivated) R.color.ncs_v2_error else R.color.ncs_v2_primary))
            contentDescription = getString(R.string.equations_answer_description, text)
        }
        for (id in keyIds + intArrayOf(R.id.equations_delete, R.id.equations_clear)) {
            root.findViewById<View>(id).apply {
                isEnabled = model.canEdit
                alpha = if (model.canEdit) 1f else 0.4f
            }
        }
        root.findViewById<TextView>(R.id.equations_submit).apply {
            setText(R.string.equations_submit)
            isEnabled = model.canEdit
            alpha = if (isEnabled) 1f else 0.4f
        }
        root.findViewById<TextView>(R.id.equations_statistics).text =
            getString(R.string.equations_statistics, model.answeredCount, model.correctCount)
        root.findViewById<TextView>(R.id.equations_goal).text =
            getString(R.string.equations_goal, model.settings.minimumAnswers, model.settings.accuracyPercent)
        val seconds = (remaining + 999) / 1000
        root.findViewById<TextView>(R.id.equations_time).text = String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
        val duration = model.settings.durationSeconds * 1000L
        root.findViewById<ProgressBar>(R.id.equations_time_progress).progress =
            ((duration - remaining).coerceIn(0L, duration) * 1000 / duration).toInt()
        root.findViewById<TextView>(R.id.equations_feedback).apply {
            visibility = if (model.state == EquationGameSession.State.FINISHED && !answered && model.errorMessage == null)
                View.INVISIBLE else View.VISIBLE
            val correct = model.lastAnswerCorrect == true
            text = when {
                model.errorMessage != null -> getString(requireNotNull(model.errorMessage))
                answered -> getString(if (correct) R.string.equations_feedback_correct else R.string.equations_feedback_wrong)
                else -> getString(R.string.equations_feedback_waiting)
            }
            setTextColor(requireContext().getColor(when {
                model.errorMessage != null -> R.color.ncs_v2_error
                answered && !correct -> R.color.ncs_v2_warm_ink
                else -> R.color.ncs_v2_muted
            }))
        }
        root.findViewById<TextView>(R.id.equations_feedback_indicator).apply {
            visibility = if (answered && model.errorMessage == null) View.VISIBLE else View.GONE
            val correct = model.lastAnswerCorrect == true
            text = if (correct) getString(R.string.ncs_v2_checkmark) else "!"
            setBackgroundResource(if (correct) R.drawable.ncs_v2_indicator_success else R.drawable.ncs_v2_indicator_attention)
            setTextColor(requireContext().getColor(if (correct) R.color.ncs_v2_success else R.color.ncs_v2_warm_ink))
        }
        if (model.resultReady) showResult()
        val feedbackRemaining = model.feedbackRemainingMs
        if (schedule && isResumed && (remaining > 0 || feedbackRemaining > 0)) {
            handler.postDelayed(update, minOf(
                if (remaining > 0) (remaining - 1) % 1000 + 1 else Long.MAX_VALUE,
                if (feedbackRemaining > 0) feedbackRemaining else Long.MAX_VALUE))
        }
    }

    private fun showResult() {
        if (view == null || !viewLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
            parentFragmentManager.isStateSaved) return
        val nav = findNavController()
        if (nav.currentDestination?.id != R.id.equationsGameFragment) return
        if (model.resultNavigated) {
            nav.popBackStack(R.id.equationsLevelFragment, false)
            return
        }
        val result = model.result ?: return
        val progress = model.recordProgress(EquationProgressStore(requireContext()))
        if (!model.markResultNavigated()) return
        nav.navigate(R.id.action_equationsGameFragment_to_equationsResultFragment, Bundle().apply {
            putString("level", result.level.name)
            putInt("answeredCount", result.answeredCount)
            putInt("correctCount", result.correctCount)
            putString("newlyUnlocked", model.newlyUnlocked)
            putBoolean("progressSaved", progress.isSuccess)
        })
    }
}
