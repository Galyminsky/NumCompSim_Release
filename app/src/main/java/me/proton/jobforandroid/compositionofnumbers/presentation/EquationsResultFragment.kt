package me.proton.jobforandroid.compositionofnumbers.presentation

import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import me.proton.jobforandroid.compositionofnumbers.R
import me.proton.jobforandroid.compositionofnumbers.data.AppSettingsStore
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationGameSession
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationLevel

/** Like ComparisonResultFragment: one layout, two presentations, and a fresh owner on replay. */
class EquationsResultFragment : Fragment(R.layout.ncs_v2_equations_result) {
    private var sounds: UiSoundPool? = null
    private var soundTriggered = false
    private var navigating = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        navigating = false
        val args = requireArguments()
        val timerEnabled = args.getBoolean(AppSettingsStore.TIMER_ENABLED_ARGUMENT, true)
        val level = EquationLevel.valueOf(requireNotNull(args.getString("level")))
        val result = EquationGameSession.Result(level, args.getInt("answeredCount"), args.getInt("correctCount"))
        val settings = EquationGameSession.settingsFor(level)
        val success = result.isSuccess // The Domain predicate alone chooses the positive/negative result.
        val minimumMet = result.answeredCount >= settings.minimumAnswers
        val accuracyMet = result.answeredCount > 0 && result.correctCount.toLong() * 100 >=
            result.answeredCount.toLong() * settings.accuracyPercent
        val percent = if (result.answeredCount == 0) 0 else (result.correctCount.toLong() * 100 / result.answeredCount).toInt()
        val sound = if (success) R.raw.game_win else R.raw.game_lose
        sounds = UiSoundPool(requireContext(), this, sound, R.raw.key_press)
        soundTriggered = soundTriggered || savedInstanceState?.getBoolean("equationsResultSound") == true
        if (!soundTriggered) { soundTriggered = true; sounds?.play(sound) }
        view.findViewById<TextView>(R.id.equations_result_level).setText(levelLabel(level))
        view.findViewById<TextView>(R.id.equations_result_heading).setText(
            if (success) R.string.equations_result_success else R.string.equations_result_failure)
        val newlyUnlocked = EquationLevel.values().firstOrNull { it.name == args.getString("newlyUnlocked") }
        val summary = if (success) {
            (if (timerEnabled) getString(R.string.equations_result_success_summary, percent, result.answeredCount)
                else getString(R.string.ncs_v2_arithmetic_result_untimed_success_description)) +
                if (newlyUnlocked != null) "\n" + getString(R.string.equations_result_unlocked, getString(levelLabel(newlyUnlocked))) else ""
        } else if (!timerEnabled) {
            getString(R.string.ncs_v2_arithmetic_result_untimed_failure_description, equationsUntimedGoal(level))
        } else getString(when {
            !minimumMet && !accuracyMet -> R.string.equations_result_both_missing
            !minimumMet -> R.string.equations_result_count_missing
            else -> R.string.equations_result_accuracy_summary
        }, settings.minimumAnswers, settings.accuracyPercent, result.answeredCount)
        view.findViewById<TextView>(R.id.equations_result_summary).text = summary
        view.findViewById<ImageView>(R.id.equations_result_raccoon).setImageResource(
            if (success) R.drawable.raccoon_success else R.drawable.raccoon_failure)
        view.findViewById<ImageView>(R.id.equations_result_friend).apply {
            setImageResource(if (success) R.drawable.raccoon_happy else R.drawable.raccoon_thinking)
            scaleX = if (success) -1f else 1f
        }
        view.findViewById<View>(R.id.equations_result_criteria).setBackgroundResource(
            if (success) R.drawable.ncs_v2_fractions_result_success else R.drawable.ncs_v2_result_negative_outline)
        view.findViewById<TextView>(R.id.equations_result_count).text = getString(
            R.string.equations_result_count_display, result.correctCount, result.answeredCount)
        view.findViewById<TextView>(R.id.equations_result_accuracy).text = getString(R.string.fractions_percent, percent)
        view.findViewById<TextView>(R.id.equations_result_count_status).text = getString(
            if (minimumMet) R.string.equations_result_minimum_with_correct else R.string.equations_result_minimum,
            settings.minimumAnswers, getString(if (minimumMet)
                R.string.equations_minimum_met_status else R.string.fractions_goal_missed), result.correctCount)
        view.findViewById<TextView>(R.id.equations_result_accuracy_status).text = if (!timerEnabled && !accuracyMet) {
            getString(R.string.ncs_v2_arithmetic_result_untimed_accuracy_target, settings.accuracyPercent)
        } else getString(
            R.string.equations_result_accuracy_status, settings.accuracyPercent, getString(if (accuracyMet)
                R.string.fractions_goal_reached else R.string.fractions_goal_missed))
        for ((id, reached) in listOf(R.id.equations_result_count_indicator to minimumMet,
            R.id.equations_result_accuracy_indicator to accuracyMet)) {
            view.findViewById<TextView>(id).apply {
                text = getString(if (reached) R.string.ncs_v2_checkmark else R.string.ncs_v2_exclamation)
                setBackgroundResource(if (reached) R.drawable.ncs_v2_indicator_success else R.drawable.ncs_v2_indicator_attention)
            }
        }
        view.findViewById<View>(R.id.equations_result_save_error).visibility =
            if (args.getBoolean("progressSaved", true)) View.GONE else View.VISIBLE
        view.findViewById<TextView>(R.id.equations_result_repeat).apply {
            setText(if (success) R.string.equations_result_repeat_success else R.string.fractions_repeat)
            setOnClickListener {
                val nav = findNavController()
                if (!navigating && nav.currentDestination?.id == R.id.equationsResultFragment) {
                    navigating = true
                    sounds?.play(R.raw.key_press)
                    nav.navigate(R.id.action_equationsResultFragment_to_equationsRulesFragment,
                        Bundle().apply {
                            putString("level", level.name)
                            putBoolean(AppSettingsStore.TIMER_ENABLED_ARGUMENT, requireArguments().getBoolean(AppSettingsStore.TIMER_ENABLED_ARGUMENT, true))
                        })
                }
            }
        }
        view.findViewById<View>(R.id.equations_result_choose_level).setOnClickListener {
            val nav = findNavController()
            if (!navigating && nav.currentDestination?.id == R.id.equationsResultFragment) {
                navigating = true
                sounds?.play(R.raw.key_press)
                nav.popBackStack(R.id.equationsLevelFragment, false)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("equationsResultSound", soundTriggered)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroyView() {
        sounds?.release()
        sounds = null
        super.onDestroyView()
    }

    private fun levelLabel(level: EquationLevel): Int = when (level) {
        EquationLevel.TEST -> R.string.ncs_v2_test_level
        EquationLevel.EASY -> R.string.ncs_v2_easy_level
        EquationLevel.NORMAL -> R.string.ncs_v2_medium_level
        EquationLevel.HARD -> R.string.ncs_v2_hard_level
    }
}
