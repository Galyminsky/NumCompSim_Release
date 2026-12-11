package me.proton.jobforandroid.compositionofnumbers.presentation

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.databinding.DataBindingUtil
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import me.proton.jobforandroid.compositionofnumbers.R
import me.proton.jobforandroid.compositionofnumbers.data.AppSettingsStore
import me.proton.jobforandroid.compositionofnumbers.databinding.NcsV2LevelItemBinding
import me.proton.jobforandroid.compositionofnumbers.domain.entity.FractionGameSession
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.FractionSessionGenerator.Level

/** Only the chosen level belongs to this screen; the game is created after the rules. */
class FractionsLevelFragment : Fragment() {
    private var sounds: UiSoundPool? = null
    var selectedLevel: String? = null
        private set

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val root = inflater.inflate(R.layout.ncs_v2_fractions_level, container, false)
        val rows = mapOf(
            "TEST" to root.findViewById<View>(R.id.fractions_level_test),
            "EASY" to root.findViewById<View>(R.id.fractions_level_easy),
            "NORMAL" to root.findViewById<View>(R.id.fractions_level_normal),
            "HARD" to root.findViewById<View>(R.id.fractions_level_hard)
        )
        selectedLevel = savedInstanceState?.getString("selectedLevel") ?: selectedLevel
        val labels = intArrayOf(R.string.fractions_test, R.string.fractions_easy, R.string.fractions_normal, R.string.fractions_hard)
        val details = intArrayOf(R.string.fractions_test_range, R.string.fractions_easy_range, R.string.fractions_normal_range, R.string.fractions_hard_range)
        val timerEnabled = AppSettingsStore(requireContext()).isTimerEnabled()
        val markers = intArrayOf(R.string.ncs_v2_level_marker_test, R.string.ncs_v2_level_marker_easy,
            R.string.ncs_v2_level_marker_medium, R.string.ncs_v2_level_marker_hard)
        val cards = rows.mapValues { (_, row) -> requireNotNull(DataBindingUtil.bind<NcsV2LevelItemBinding>(row)) }
        rows.entries.forEachIndexed { index, (level, row) ->
            cards.getValue(level).apply {
                title = getString(labels[index])
                description = if (timerEnabled) getString(details[index]) else fractionsUntimedGoal(level)
                marker = getString(markers[index])
                showDescription = true
                enabled = true
                locked = false
                selected = selectedLevel == level
                executePendingBindings()
            }
            row.setOnClickListener {
                sounds?.play(R.raw.key_press)
                selectedLevel = level
                cards.forEach { (candidate, card) ->
                    card.selected = candidate == level
                    card.executePendingBindings()
                }
                root.findViewById<View>(R.id.fractions_rules_action).isEnabled = true
            }
        }
        root.findViewById<View>(R.id.fractions_rules_action).apply {
            isEnabled = selectedLevel != null
            setOnClickListener {
                val level = selectedLevel ?: return@setOnClickListener
                val nav = findNavController()
                if (nav.currentDestination?.id == R.id.fractionsLevelFragment) {
                    sounds?.play(R.raw.key_press)
                    nav.navigate(FractionsLevelFragmentDirections.actionFractionsLevelFragmentToFractionsRulesFragment(level))
                }
            }
        }
        root.findViewById<View>(R.id.fractions_back).setOnClickListener {
            val nav = findNavController()
            if (nav.currentDestination?.id == R.id.fractionsLevelFragment) {
                sounds?.play(R.raw.key_press)
                nav.popBackStack()
            }
        }
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        sounds = UiSoundPool(requireContext(), this, R.raw.key_press)
    }

    override fun onDestroyView() {
        sounds?.release()
        sounds = null
        super.onDestroyView()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        selectedLevel?.let { outState.putString("selectedLevel", it) }
    }
}

/** The same fixed-set passing goal is shown on level cards and their existing rules text. */
internal fun Fragment.fractionsUntimedGoal(level: String): String {
    val settings = FractionGameSession.settingsFor(Level.valueOf(level))
    val total = settings.questionCount
    val minimumCorrect = (total * settings.accuracyPercent + 99) / 100
    // Configured totals end in сегіз/екі (-ден), он (-нан), or бес (-тен).
    val goalRes = when (total % 10) {
        2, 8 -> R.string.ncs_v2_comparison_untimed_goal_from_den
        0 -> R.string.ncs_v2_comparison_untimed_goal_from_nan
        else -> R.string.ncs_v2_arithmetic_untimed_goal
    }
    return getString(goalRes, minimumCorrect, total)
}
