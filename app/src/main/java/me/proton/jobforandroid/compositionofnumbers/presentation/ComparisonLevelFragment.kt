package me.proton.jobforandroid.compositionofnumbers.presentation

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import me.proton.jobforandroid.compositionofnumbers.R
import me.proton.jobforandroid.compositionofnumbers.data.AppSettingsStore
import me.proton.jobforandroid.compositionofnumbers.databinding.NcsV2ComparisonLevelBinding
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonLevel
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonSessionMode
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ComparisonSessionSettings

class ComparisonLevelFragment : Fragment() {
    private var _binding: NcsV2ComparisonLevelBinding? = null
    private val binding get() = _binding!!
    private var selectedLevel: ComparisonLevel? = null
    private var sounds: UiSoundPool? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = NcsV2ComparisonLevelBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        sounds = UiSoundPool(requireContext(), this, R.raw.key_press)
        binding.ncsV2ComparisonLevelStartButton.installButtonPressAnimation()
        binding.ncsV2ComparisonLevelBackButton.installButtonPressAnimation()
        savedInstanceState?.getString(SELECTED_LEVEL_KEY)?.let {
            selectedLevel = ComparisonLevel.valueOf(it)
        }
        binding.selectedLevel = selectedLevel
        bindUntimedDescriptions()
        binding.ncsV2ComparisonTestLevel.root.setOnClickListener { selectLevel(ComparisonLevel.TEST) }
        binding.ncsV2ComparisonEasyLevel.root.setOnClickListener { selectLevel(ComparisonLevel.EASY) }
        binding.ncsV2ComparisonNormalLevel.root.setOnClickListener { selectLevel(ComparisonLevel.NORMAL) }
        binding.ncsV2ComparisonHardLevel.root.setOnClickListener { selectLevel(ComparisonLevel.HARD) }
        binding.ncsV2ComparisonLevelStartButton.setOnClickListener {
            val level = selectedLevel ?: return@setOnClickListener
            val navController = findNavController()
            if (navController.currentDestination?.id == R.id.comparisonLevelFragment) {
                sounds?.play(R.raw.key_press)
                navController.navigate(
                    R.id.action_comparisonLevelFragment_to_comparisonGameFragment,
                    Bundle().apply { putSerializable("level", level) }
                )
            }
        }
        binding.ncsV2ComparisonLevelBackButton.setOnClickListener {
            val navController = findNavController()
            if (navController.currentDestination?.id == R.id.comparisonLevelFragment) {
                sounds?.play(R.raw.key_press)
                navController.popBackStack()
            }
        }
    }

    private fun selectLevel(level: ComparisonLevel) {
        sounds?.play(R.raw.key_press)
        selectedLevel = level
        binding.selectedLevel = level
        bindUntimedDescriptions()
    }

    private fun bindUntimedDescriptions() {
        if (AppSettingsStore(requireContext()).isTimerEnabled()) return
        // Apply the parent's static TIMED descriptions before overriding its child bindings.
        binding.executePendingBindings()
        binding.ncsV2ComparisonTestLevel.description = untimedGoal(ComparisonLevel.TEST)
        binding.ncsV2ComparisonEasyLevel.description = untimedGoal(ComparisonLevel.EASY)
        binding.ncsV2ComparisonNormalLevel.description = untimedGoal(ComparisonLevel.NORMAL)
        binding.ncsV2ComparisonHardLevel.description = untimedGoal(ComparisonLevel.HARD)
    }

    private fun untimedGoal(level: ComparisonLevel): String {
        val settings = ComparisonSessionSettings.forLevel(level)
        val total = settings.answerLimit(ComparisonSessionMode.UNTIMED)
        val minimumCorrect = (total * settings.requiredAccuracyPercent + 99) / 100
        // Configured totals end in бес (-тен), екі (-ден), or он (-нан).
        val goalRes = when (total % 10) {
            2 -> R.string.ncs_v2_comparison_untimed_goal_from_den
            0 -> R.string.ncs_v2_comparison_untimed_goal_from_nan
            else -> R.string.ncs_v2_arithmetic_untimed_goal
        }
        return getString(goalRes, minimumCorrect, total)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        selectedLevel?.let { outState.putString(SELECTED_LEVEL_KEY, it.name) }
        super.onSaveInstanceState(outState)
    }

    override fun onDestroyView() {
        binding.ncsV2ComparisonLevelStartButton.cancelButtonPressAnimation()
        binding.ncsV2ComparisonLevelBackButton.cancelButtonPressAnimation()
        sounds?.release()
        sounds = null
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val SELECTED_LEVEL_KEY = "comparison_selected_level"
    }
}
