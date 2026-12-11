package me.proton.jobforandroid.compositionofnumbers.presentation

import android.os.Bundle
import android.graphics.Color
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.View
import android.widget.TextView
import android.widget.ImageView
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import me.proton.jobforandroid.compositionofnumbers.R
import me.proton.jobforandroid.compositionofnumbers.data.AppSettingsStore
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationGameSession
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationLevel

class EquationsRulesFragment : Fragment(R.layout.ncs_v2_equations_rules) {
    private var sounds: UiSoundPool? = null
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        bindExistingLogoNavigation(view, R.id.equationsRulesFragment) { sounds?.play(R.raw.key_press) }
        sounds = UiSoundPool(requireContext(), this, R.raw.key_press)
        val level = EquationLevel.values().firstOrNull { it.name == arguments?.getString("level") }
            ?: EquationLevel.TEST
        val (label, example, body) = when (level) {
            EquationLevel.TEST -> Triple(R.string.equations_rules_label_test, R.string.equations_rules_example_test, R.string.equations_rules_test)
            EquationLevel.EASY -> Triple(R.string.equations_rules_label_easy, R.string.equations_rules_example_easy, R.string.equations_rules_easy)
            EquationLevel.NORMAL -> Triple(R.string.equations_rules_label_normal, R.string.equations_rules_example_normal, R.string.equations_rules_normal)
            EquationLevel.HARD -> Triple(R.string.equations_rules_label_hard, R.string.equations_rules_example_hard, R.string.equations_rules_hard)
        }
        val settings = EquationGameSession.settingsFor(level)
        val storedTimerEnabled = AppSettingsStore(requireContext()).isTimerEnabled()
        val timerEnabled = arguments?.getBoolean(AppSettingsStore.TIMER_ENABLED_ARGUMENT, storedTimerEnabled)
            ?: storedTimerEnabled
        view.findViewById<TextView>(R.id.equations_rules_heading).setText(when (level) {
            EquationLevel.TEST -> R.string.equations_rules_title_test
            EquationLevel.EASY -> R.string.equations_rules_title_easy
            EquationLevel.NORMAL -> R.string.equations_rules_title_normal
            EquationLevel.HARD -> R.string.equations_rules_title_hard
        })
        view.findViewById<TextView>(R.id.equations_rules_intro_text).setText(when (level) {
            EquationLevel.TEST -> R.string.equations_rules_intro
            EquationLevel.EASY -> R.string.equations_rules_intro_easy
            EquationLevel.NORMAL -> if (timerEnabled) R.string.equations_rules_intro_normal
                else R.string.equations_rules_intro_normal_untimed
            EquationLevel.HARD -> if (timerEnabled) R.string.equations_rules_intro_hard
                else R.string.equations_rules_intro_hard_untimed
        })
        view.findViewById<ImageView>(R.id.equations_rules_decoration).setImageResource(when (level) {
            EquationLevel.TEST -> R.drawable.decor_equation_add
            EquationLevel.EASY -> R.drawable.decor_equation_subtract
            EquationLevel.NORMAL -> R.drawable.decor_equation_solution
            EquationLevel.HARD -> R.drawable.decor_algebra_expression
        })
        view.findViewById<TextView>(R.id.equations_rules_level).setText(label)
        view.findViewById<TextView>(R.id.equations_rules_example).setTextSize(
            TypedValue.COMPLEX_UNIT_PX, resources.getDimension(
                if (level == EquationLevel.HARD) R.dimen.ncs_v2_text_28 else R.dimen.ncs_v2_text_32))
        showMath(view, R.id.equations_rules_example, example)
        showMath(view, R.id.equations_rules_body, body)
        view.findViewById<TextView>(R.id.equations_rules_goal).text = if (timerEnabled) {
            getString(R.string.equations_rules_goal,
                settings.durationSeconds, settings.minimumAnswers, settings.accuracyPercent)
        } else {
            equationsUntimedGoal(level)
        }
        view.findViewById<View>(R.id.equations_rules_back).setOnClickListener {
            if (findNavController().currentDestination?.id == R.id.equationsRulesFragment) {
                sounds?.play(R.raw.key_press)
                findNavController().popBackStack()
            }
        }
        view.findViewById<View>(R.id.equations_start).setOnClickListener {
            val nav = findNavController()
            if (nav.currentDestination?.id == R.id.equationsRulesFragment) {
                sounds?.play(R.raw.key_press)
                nav.navigate(R.id.action_equationsRulesFragment_to_equationsGameFragment,
                    Bundle().apply {
                        putString("level", level.name)
                        if (requireArguments().containsKey(AppSettingsStore.TIMER_ENABLED_ARGUMENT)) {
                            putBoolean(AppSettingsStore.TIMER_ENABLED_ARGUMENT, requireArguments().getBoolean(AppSettingsStore.TIMER_ENABLED_ARGUMENT))
                        }
                    })
            }
        }
    }

    private fun showMath(root: View, viewId: Int, textId: Int) {
        val text = getString(textId)
        root.findViewById<TextView>(viewId).text = SpannableString(text).apply {
            text.forEachIndexed { index, symbol ->
                if (symbol == 'x') setSpan(ForegroundColorSpan(Color.rgb(0x68, 0x51, 0xD8)),
                    index, index + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    override fun onDestroyView() {
        sounds?.release()
        sounds = null
        super.onDestroyView()
    }
}
