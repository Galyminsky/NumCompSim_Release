package me.proton.jobforandroid.compositionofnumbers.presentation

import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.widget.TextView
import android.widget.ImageView
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import me.proton.jobforandroid.compositionofnumbers.R
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationGameSession
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationLevel

class EquationsRulesFragment : Fragment(R.layout.ncs_v2_equations_rules) {
    private var sounds: UiSoundPool? = null
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        sounds = UiSoundPool(requireContext(), R.raw.key_press)
        val level = EquationLevel.values().firstOrNull { it.name == arguments?.getString("level") }
            ?: EquationLevel.TEST
        val (label, example, body) = when (level) {
            EquationLevel.TEST -> Triple(R.string.ncs_v2_test_level, R.string.equations_rules_example_test, R.string.equations_rules_test)
            EquationLevel.EASY -> Triple(R.string.ncs_v2_easy_level, R.string.equations_rules_example_easy, R.string.equations_rules_easy)
            EquationLevel.NORMAL -> Triple(R.string.ncs_v2_medium_level, R.string.equations_rules_example_normal, R.string.equations_rules_normal)
            EquationLevel.HARD -> Triple(R.string.ncs_v2_hard_level, R.string.equations_rules_example_hard, R.string.equations_rules_hard)
        }
        val settings = EquationGameSession.settingsFor(level)
        view.findViewById<ImageView>(R.id.equations_rules_decoration).setImageResource(when (level) {
            EquationLevel.TEST -> R.drawable.decor_equation_add
            EquationLevel.EASY -> R.drawable.decor_equation_subtract
            EquationLevel.NORMAL -> R.drawable.decor_equation_solution
            EquationLevel.HARD -> R.drawable.decor_algebra_expression
        })
        view.findViewById<TextView>(R.id.equations_rules_level).setText(label)
        showMath(view, R.id.equations_rules_example, example)
        showMath(view, R.id.equations_rules_body, body)
        val (work, solution) = when (level) {
            EquationLevel.TEST -> R.string.equations_rules_work_test to R.string.equations_rules_solution_test
            EquationLevel.EASY -> R.string.equations_rules_work_easy to R.string.equations_rules_solution_easy
            EquationLevel.NORMAL -> R.string.equations_rules_work_normal to R.string.equations_rules_solution_normal
            EquationLevel.HARD -> R.string.equations_rules_work_hard to R.string.equations_rules_solution_hard
        }
        showMath(view, R.id.equations_rules_work, work)
        showMath(view, R.id.equations_rules_solution, solution)
        view.findViewById<TextView>(R.id.equations_rules_goal).text = getString(R.string.equations_rules_goal,
            settings.durationSeconds, settings.minimumAnswers, settings.accuracyPercent)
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
                    Bundle().apply { putString("level", level.name) })
            }
        }
    }

    private fun showMath(root: View, viewId: Int, textId: Int) {
        val text = getString(textId)
        root.findViewById<TextView>(viewId).text = SpannableString(text).apply {
            text.forEachIndexed { index, symbol ->
                val color = when {
                    symbol == 'x' -> R.color.ncs_v2_operation_add
                    symbol.isDigit() -> R.color.ncs_v2_ink
                    symbol in "+−×÷=" -> R.color.ncs_v2_primary
                    else -> null
                }
                if (color != null) setSpan(ForegroundColorSpan(requireContext().getColor(color)),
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
