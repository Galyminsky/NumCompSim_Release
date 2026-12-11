package me.proton.jobforandroid.compositionofnumbers.presentation

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.navigation.fragment.findNavController
import me.proton.jobforandroid.compositionofnumbers.R
import me.proton.jobforandroid.compositionofnumbers.data.EquationProgressStore
import me.proton.jobforandroid.compositionofnumbers.data.AppSettingsStore
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Equation
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationGameSession
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationLevel
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationSessionMode
import java.util.Locale

class EquationsGameFragment : Fragment(R.layout.ncs_v2_equations_game) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val args = requireArguments()
        if (!args.containsKey(AppSettingsStore.TIMER_ENABLED_ARGUMENT)) {
            args.putBoolean(AppSettingsStore.TIMER_ENABLED_ARGUMENT, AppSettingsStore(requireContext()).isTimerEnabled())
        }
    }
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
        // The decor already excludes bars on older Android versions. Apply only the
        // part intersecting this screen, including edge-to-edge and display cutouts.
        fun fitWindow() {
            val root = view as ConstraintLayout
            val bars = ViewCompat.getRootWindowInsets(root)?.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            ) ?: Insets.NONE
            val location = IntArray(2).also(root::getLocationInWindow)
            val decor = requireActivity().window.decorView
            configureEquationsGameLayout(root, root.width, root.height, Insets.of(
                (bars.left - location[0]).coerceAtLeast(0),
                (bars.top - location[1]).coerceAtLeast(0),
                (location[0] + root.width - decor.width + bars.right).coerceAtLeast(0),
                (location[1] + root.height - decor.height + bars.bottom).coerceAtLeast(0)
            ))
        }
        view.doOnLayout { fitWindow() }
        view.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) fitWindow()
        }
        ViewCompat.setOnApplyWindowInsetsListener(view) { _, insets ->
            view.doOnLayout { fitWindow() }
            insets
        }
        sounds = UiSoundPool(requireContext(), this, R.raw.answer_correct, R.raw.answer_wrong, R.raw.key_press)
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
            setAutoSizeTextTypeUniformWithConfiguration(14, when (model.level) {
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
            setText(if (answered) R.string.equations_submit_after_answer else R.string.equations_submit)
            isEnabled = model.canEdit
            alpha = if (isEnabled) 1f else 0.4f
        }
        root.findViewById<TextView>(R.id.equations_statistics).text =
            getString(R.string.equations_statistics, model.answeredCount, model.correctCount)
        root.findViewById<TextView>(R.id.equations_goal).text =
            getString(R.string.equations_goal, model.settings.minimumAnswers, model.settings.accuracyPercent)
        if (model.sessionMode == EquationSessionMode.UNTIMED) {
            val questionCount = model.settings.untimedQuestionCount
            val completedLabel = getString(R.string.ncs_v2_arithmetic_completed)
            root.findViewById<TextView>(R.id.equations_time_label).text = completedLabel
            root.findViewById<TextView>(R.id.equations_time).text =
                getString(R.string.equations_result_count, model.answeredCount, questionCount)
            root.findViewById<ProgressBar>(R.id.equations_time_progress).apply {
                progress = model.answeredCount * max / questionCount
                contentDescription = completedLabel
            }
        } else {
            val seconds = (remaining + 999) / 1000
            root.findViewById<TextView>(R.id.equations_time).text = String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
            val duration = model.settings.durationSeconds * 1000L
            root.findViewById<ProgressBar>(R.id.equations_time_progress).progress =
                ((duration - remaining).coerceIn(0L, duration) * 1000 / duration).toInt()
        }
        root.findViewById<TextView>(R.id.equations_feedback).apply {
            visibility = if (model.state == EquationGameSession.State.FINISHED && !answered && model.errorMessage == null)
                View.INVISIBLE else View.VISIBLE
            val correct = model.lastAnswerCorrect == true
            val solution = model.feedbackSolution
            text = when {
                model.errorMessage != null -> getString(requireNotNull(model.errorMessage))
                answered && solution != null -> getString(if (correct)
                    R.string.equations_feedback_correct_value else R.string.equations_feedback_wrong_value, solution)
                answered -> getString(if (correct) R.string.equations_feedback_correct else R.string.equations_feedback_wrong)
                else -> getString(R.string.equations_support)
            }
            setTextColor(requireContext().getColor(when {
                model.errorMessage != null -> R.color.ncs_v2_error
                answered && !correct -> R.color.ncs_v2_warm_ink
                else -> R.color.ncs_v2_primary
            }))
        }
        root.findViewById<TextView>(R.id.equations_feedback_indicator).apply {
            visibility = if (answered && model.errorMessage == null) View.VISIBLE else View.GONE
            val correct = model.lastAnswerCorrect == true
            text = getString(if (correct) R.string.ncs_v2_checkmark else R.string.equations_feedback_wrong_symbol)
            setBackgroundResource(if (correct) R.drawable.ncs_v2_indicator_success else R.drawable.ncs_v2_indicator_attention)
            setTextColor(requireContext().getColor(if (correct) R.color.ncs_v2_success else R.color.ncs_v2_warm_ink))
        }
        if (model.resultReady) showResult()
        val feedbackRemaining = model.feedbackRemainingMs
        val timedTick = model.sessionMode == EquationSessionMode.TIMED && remaining > 0
        if (schedule && isResumed && (timedTick || feedbackRemaining > 0)) {
            handler.postDelayed(update, minOf(
                if (timedTick) (remaining - 1) % 1000 + 1 else Long.MAX_VALUE,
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
            putBoolean(AppSettingsStore.TIMER_ENABLED_ARGUMENT, model.sessionMode == EquationSessionMode.TIMED)
            putString("newlyUnlocked", model.newlyUnlocked)
            putBoolean("progressSaved", progress.isSuccess)
        })
    }
}

/** Screen-specific compact constraints, based on the actual window rather than display size.
 * No target drops below 48dp; an insufficient window remains a geometry-test failure.
 */
internal fun configureEquationsGameLayout(
    root: ConstraintLayout, width: Int, height: Int, insets: Insets
) {
    val density = root.resources.displayMetrics.density
    fun dp(value: Int) = (value * density + 0.5f).toInt()
    val compact = (height - insets.top - insets.bottom) / density < 800
    val narrow = (width - insets.left - insets.right) / density < 360
    val horizontal = dp(if (compact || narrow) 16 else 24)
    val vertical = dp(if (compact) 12 else 24)
    root.setPadding(horizontal + insets.left, vertical + insets.top,
        horizontal + insets.right, vertical + insets.bottom)
    // Bound the context to the space left by Back; allow wrapping instead of overflow.
    val navigation = root.findViewById<LinearLayout>(R.id.equations_navigation)
    (navigation.getChildAt(1).layoutParams as LinearLayout.LayoutParams).weight = 0f
    root.findViewById<TextView>(R.id.equations_context).apply {
        layoutParams = (layoutParams as LinearLayout.LayoutParams).apply {
            this.width = 0
            weight = 1f
            marginStart = dp(12)
        }
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
    }
    fun topMargin(id: Int, regular: Int, small: Int = 8) {
        val child = root.findViewById<View>(id)
        val params = child.layoutParams as ConstraintLayout.LayoutParams
        val margin = dp(if (compact) small else regular)
        if (params.topMargin != margin) {
            params.topMargin = margin
            child.layoutParams = params
        }
    }
    topMargin(R.id.equations_heading, 16)
    topMargin(R.id.equations_expression, 12)
    topMargin(R.id.equations_answer_label, 28)
    topMargin(R.id.equations_answer, 12)
    topMargin(R.id.equations_keyboard, 12)
    topMargin(R.id.equations_submit, 12)
    topMargin(R.id.equations_feedback_row, 12)
    fun text(id: Int, regular: Float, small: Float) {
        root.findViewById<TextView>(id).textSize = if (compact) small else regular
    }
    text(R.id.equations_heading, 30f, 22f)
    text(R.id.equations_statistics, 20f, 16f)
    text(R.id.equations_goal, 14f, 12f)
    text(R.id.equations_time, 30f, 24f)
    root.findViewById<TextView>(R.id.equations_heading).minHeight = dp(if (compact) 32 else 44)
    root.findViewById<TextView>(R.id.equations_answer).minHeight = dp(if (compact) 48 else 60)
    val expression = root.findViewById<View>(R.id.equations_expression)
    val params = expression.layoutParams as ConstraintLayout.LayoutParams
    val maximum = dp(if (compact) 72 else 108)
    if (params.matchConstraintMaxHeight != maximum) {
        params.matchConstraintMaxHeight = maximum
        expression.layoutParams = params
    }
    val sparkles = root.findViewById<View>(R.id.equations_sparkles)
    val illustrationParams = sparkles.layoutParams as ConstraintLayout.LayoutParams
    val illustrationMaximum = dp(if (compact) 48 else 66)
    if (illustrationParams.matchConstraintMaxWidth != illustrationMaximum) {
        illustrationParams.matchConstraintMaxWidth = illustrationMaximum
        sparkles.layoutParams = illustrationParams
    }
}
