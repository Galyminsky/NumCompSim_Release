package me.proton.jobforandroid.compositionofnumbers.presentation

import android.os.Bundle
import android.view.View
import androidx.databinding.DataBindingUtil
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import me.proton.jobforandroid.compositionofnumbers.R
import me.proton.jobforandroid.compositionofnumbers.data.AppSettingsStore
import me.proton.jobforandroid.compositionofnumbers.data.EquationProgressStore
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationLevel
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationGameSession
import me.proton.jobforandroid.compositionofnumbers.databinding.NcsV2LevelItemBinding

class EquationsLevelFragment : Fragment(R.layout.ncs_v2_equations_level) {
    private var selectedLevel = EquationLevel.TEST
    private var sounds: UiSoundPool? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        sounds = UiSoundPool(requireContext(), this, R.raw.key_press)
        selectedLevel = EquationLevel.values().firstOrNull {
            it.name == savedInstanceState?.getString("equationsSelectedLevel")
        } ?: selectedLevel
        view.findViewById<View>(R.id.equations_back).setOnClickListener {
            if (findNavController().currentDestination?.id == R.id.equationsLevelFragment) {
                sounds?.play(R.raw.key_press)
                findNavController().popBackStack()
            }
        }
        view.findViewById<View>(R.id.equations_rules_action).setOnClickListener {
            if (findNavController().currentDestination?.id == R.id.equationsLevelFragment &&
                EquationProgressStore(requireContext()).isUnlocked(selectedLevel)) {
                sounds?.play(R.raw.key_press)
                findNavController().navigate(R.id.action_equationsLevelFragment_to_equationsRulesFragment,
                    Bundle().apply { putString("level", selectedLevel.name) })
            }
        }
        renderLevels()
    }

    override fun onResume() {
        super.onResume()
        renderLevels()
    }

    private fun renderLevels() {
        val root = view ?: return
        val store = EquationProgressStore(requireContext())
        val timerEnabled = AppSettingsStore(requireContext()).isTimerEnabled()
        if (!store.isUnlocked(selectedLevel)) selectedLevel = EquationLevel.TEST
        val rows = listOf(
            Triple(EquationLevel.TEST, R.id.equations_level_test, R.string.equations_test_detail),
            Triple(EquationLevel.EASY, R.id.equations_level_easy, R.string.equations_easy_detail),
            Triple(EquationLevel.NORMAL, R.id.equations_level_normal, R.string.equations_normal_detail),
            Triple(EquationLevel.HARD, R.id.equations_level_hard, R.string.equations_hard_detail)
        )
        val labels = intArrayOf(R.string.ncs_v2_test_level, R.string.ncs_v2_easy_level,
            R.string.ncs_v2_medium_level, R.string.ncs_v2_hard_level)
        rows.forEachIndexed { index, (level, id, detail) ->
            val row = root.findViewById<View>(id)
            val unlocked = store.isUnlocked(level)
            val selected = unlocked && selectedLevel == level
            val detailText = if (timerEnabled) getString(detail) else equationsUntimedGoal(level)
            row.isEnabled = unlocked
            row.isClickable = unlocked
            row.isFocusable = unlocked
            row.alpha = if (unlocked) 1f else 0.72f
            requireNotNull(DataBindingUtil.bind<NcsV2LevelItemBinding>(row)).apply {
                title = getString(labels[index])
                description = detailText
                marker = listOf("≈", "•", "••", "•••")[index]
                showDescription = true
                enabled = unlocked
                locked = !unlocked
                this.selected = selected
                executePendingBindings()
            }
            row.contentDescription = getString(R.string.equations_level_description, getString(labels[index]),
                detailText, getString(if (!unlocked) R.string.equations_locked else
                    if (selected) R.string.equations_selected else R.string.equations_available))
            row.setOnClickListener(if (!unlocked) null else View.OnClickListener {
                if (EquationProgressStore(requireContext()).isUnlocked(level)) {
                    selectedLevel = level
                    renderLevels()
                    val nav = findNavController()
                    if (nav.currentDestination?.id == R.id.equationsLevelFragment) {
                        sounds?.play(R.raw.key_press)
                        nav.navigate(R.id.action_equationsLevelFragment_to_equationsRulesFragment,
                            Bundle().apply { putString("level", level.name) })
                    }
                }
            })
            // setOnClickListener can make a view clickable; enforce the locked state last.
            row.isClickable = unlocked
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("equationsSelectedLevel", selectedLevel.name)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroyView() {
        sounds?.release()
        sounds = null
        super.onDestroyView()
    }
}

/** Shared UI projection for level descriptions and the existing rules requirement field. */
internal fun Fragment.equationsUntimedGoal(level: EquationLevel): String {
    val settings = EquationGameSession.settingsFor(level)
    val total = settings.untimedQuestionCount
    val minimumCorrect = (total * settings.accuracyPercent + 99) / 100
    return getString(R.string.ncs_v2_arithmetic_untimed_goal, minimumCorrect, total)
}
