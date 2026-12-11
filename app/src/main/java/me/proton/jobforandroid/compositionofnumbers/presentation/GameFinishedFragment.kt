package me.proton.jobforandroid.compositionofnumbers.presentation

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import me.proton.jobforandroid.compositionofnumbers.R
import me.proton.jobforandroid.compositionofnumbers.data.AppSettingsStore
import me.proton.jobforandroid.compositionofnumbers.databinding.NcsV2ResultFailureBinding
import me.proton.jobforandroid.compositionofnumbers.databinding.NcsV2ResultSuccessBinding
import me.proton.jobforandroid.compositionofnumbers.domain.entity.GameResult
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Level
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.GetGameSettingsUseCase

internal enum class ArithmeticFailureReason { COUNT, ACCURACY, BOTH }

internal fun arithmeticFailureReason(result: GameResult): ArithmeticFailureReason {
    val settings = result.gameSettings
    val countMet = result.countOfRightAnswers >= settings.minCountOfRightAnswers
    val accuracyMet = calculatePercentOfRightAnswers(
        result.countOfRightAnswers, result.countOfQuestions
    ) >= settings.minPercentOfRightAnswers
    return when {
        !countMet && !accuracyMet -> ArithmeticFailureReason.BOTH
        !countMet -> ArithmeticFailureReason.COUNT
        !accuracyMet -> ArithmeticFailureReason.ACCURACY
        else -> error("A failed game result must have an unmet goal")
    }
}

class GameFinishedFragment : Fragment() {
    private val args by navArgs<GameFinishedFragmentArgs>()
    private var successBinding: NcsV2ResultSuccessBinding? = null
    private var failureBinding: NcsV2ResultFailureBinding? = null
    private var retryNavigationStarted = false
    private var sounds: UiSoundPool? = null
    private var resultSoundTriggered = false

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return if (args.gameResult.winner) {
            NcsV2ResultSuccessBinding.inflate(inflater, container, false)
                .also { successBinding = it }.root
        } else {
            NcsV2ResultFailureBinding.inflate(inflater, container, false)
                .also { failureBinding = it }.root
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val result = args.gameResult
        val timerEnabled = requireArguments().getBoolean(AppSettingsStore.TIMER_ENABLED_ARGUMENT, true)
        sounds = UiSoundPool(
            requireContext(), this, R.raw.key_press,
            if (result.winner) R.raw.game_win else R.raw.game_lose
        )
        resultSoundTriggered = resultSoundTriggered ||
            (savedInstanceState?.getBoolean(RESULT_SOUND_TRIGGERED) == true)
        if (!resultSoundTriggered) {
            resultSoundTriggered = true
            sounds?.play(if (result.winner) R.raw.game_win else R.raw.game_lose)
        }
        successBinding?.apply {
            if (!timerEnabled) {
                root.findViewById<TextView>(R.id.ncs_v2_result_success_description).setText(
                    R.string.ncs_v2_arithmetic_result_untimed_success_description
                )
            }
            ncsV2ResultPlayAgainButton.installButtonPressAnimation()
            ncsV2ResultChooseLevelButton.installButtonPressAnimation()
            gameResult = result
            levelLabel = getString(levelNameResId(args.level))
            correctAnswerText = result.countOfRightAnswers.toString()
            accuracyText = getString(
                R.string.ncs_v2_percentage,
                calculatePercentOfRightAnswers(result.countOfRightAnswers, result.countOfQuestions)
            )
            ncsV2ResultPlayAgainButton.setOnClickListener { playAgain() }
            ncsV2ResultChooseLevelButton.setOnClickListener { returnToLevel() }
        }
        failureBinding?.apply {
            ncsV2ResultFailureRetryButton.installButtonPressAnimation()
            ncsV2ResultFailureChooseLevelButton.installButtonPressAnimation()
            val requiredCount = result.gameSettings.minCountOfRightAnswers
            val requiredAccuracy = result.gameSettings.minPercentOfRightAnswers
            val accuracy = calculatePercentOfRightAnswers(
                result.countOfRightAnswers,
                result.countOfQuestions
            )
            val hasCountGoal = result.countOfRightAnswers >= requiredCount
            val hasAccuracyGoal = accuracy >= requiredAccuracy
            failureDescription = if (!timerEnabled) {
                val settings = GetGameSettingsUseCase((requireActivity() as MainActivity).gameRepository)(args.level)
                val goalRes = if (settings.untimedQuestionCount % 10 == 6) {
                    R.string.ncs_v2_arithmetic_untimed_goal_from_dan
                } else {
                    R.string.ncs_v2_arithmetic_untimed_goal
                }
                val goal = getString(goalRes, settings.minCountOfRightAnswers, settings.untimedQuestionCount)
                getString(R.string.ncs_v2_arithmetic_result_untimed_failure_description, goal)
            } else when (arithmeticFailureReason(result)) {
                ArithmeticFailureReason.COUNT -> getString(
                    if (accuracy == 100) R.string.ncs_v2_result_failure_count_perfect_description
                    else R.string.ncs_v2_result_failure_count_description,
                    requiredCount, result.countOfRightAnswers, requiredCount - result.countOfRightAnswers
                )
                ArithmeticFailureReason.ACCURACY -> getString(
                    R.string.ncs_v2_result_failure_accuracy_description,
                    requiredAccuracy, accuracy
                )
                ArithmeticFailureReason.BOTH -> resources.getQuantityString(
                    R.plurals.ncs_v2_result_failure_both_description,
                    requiredCount, requiredCount, requiredAccuracy
                )
            }
            levelLabel = getString(levelNameResId(args.level))
            correctAnswerText = result.countOfRightAnswers.toString()
            accuracyText = getString(R.string.ncs_v2_percentage, accuracy)
            countAchieved = hasCountGoal
            accuracyAchieved = hasAccuracyGoal
            countTargetText = if (hasCountGoal) {
                getString(R.string.ncs_v2_required_reached, requiredCount)
            } else if (!timerEnabled) {
                getString(R.string.ncs_v2_arithmetic_result_untimed_count_target, requiredCount)
            } else {
                getString(
                    R.string.ncs_v2_required_missing,
                    requiredCount,
                    requiredCount - result.countOfRightAnswers
                )
            }
            accuracyTargetText = if (hasAccuracyGoal) {
                getString(R.string.ncs_v2_accuracy_required_reached, requiredAccuracy)
            } else if (!timerEnabled) {
                getString(R.string.ncs_v2_arithmetic_result_untimed_accuracy_target, requiredAccuracy)
            } else {
                getString(
                    R.string.ncs_v2_accuracy_required_missing,
                    requiredAccuracy,
                    requiredAccuracy - accuracy
                )
            }
            ncsV2ResultFailureRetryButton.setOnClickListener { playAgain() }
            ncsV2ResultFailureChooseLevelButton.setOnClickListener { returnToLevel() }
        }
    }

    private fun levelNameResId(level: Level): Int = when (level) {
        Level.TEST -> R.string.ncs_v2_test_level
        Level.EASY -> R.string.ncs_v2_easy_level
        Level.NORMAL -> R.string.ncs_v2_medium_level
        Level.HARD -> R.string.ncs_v2_hard_level
    }

    private fun playAgain() {
        if (retryNavigationStarted) return
        val navController = findNavController()
        if (navController.currentDestination?.id != R.id.gameFinishedFragment) return
        val level = args.level
        sounds?.play(R.raw.key_press)
        retryNavigationStarted = true
        if (navController.popBackStack(R.id.chooseLevelFragment2, false)) {
            val direction = ChooseLevelFragmentDirections.actionChooseLevelFragment2ToGameFragment(level)
                .setOperation(args.gameResult.operation.name)
            navController.navigate(direction.actionId, direction.arguments.apply {
                putBoolean(AppSettingsStore.TIMER_ENABLED_ARGUMENT, requireArguments().getBoolean(AppSettingsStore.TIMER_ENABLED_ARGUMENT, true))
            })
        } else {
            retryNavigationStarted = false
        }
    }

    private fun returnToLevel() {
        if (retryNavigationStarted) return
        val navController = findNavController()
        if (navController.currentDestination?.id != R.id.gameFinishedFragment) return
        sounds?.play(R.raw.key_press)
        retryNavigationStarted = true
        navController.popBackStack()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(RESULT_SOUND_TRIGGERED, resultSoundTriggered)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroyView() {
        successBinding?.apply {
            ncsV2ResultPlayAgainButton.cancelButtonPressAnimation()
            ncsV2ResultChooseLevelButton.cancelButtonPressAnimation()
        }
        failureBinding?.apply {
            ncsV2ResultFailureRetryButton.cancelButtonPressAnimation()
            ncsV2ResultFailureChooseLevelButton.cancelButtonPressAnimation()
        }
        sounds?.release()
        sounds = null
        super.onDestroyView()
        successBinding = null
        failureBinding = null
    }

    companion object {
        private const val RESULT_SOUND_TRIGGERED = "ncs_v2_result_sound_triggered"
    }
}
