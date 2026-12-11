package me.proton.jobforandroid.compositionofnumbers.presentation

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import me.proton.jobforandroid.compositionofnumbers.R
import me.proton.jobforandroid.compositionofnumbers.data.AppSettingsStore
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ArithmeticSessionMode
import me.proton.jobforandroid.compositionofnumbers.databinding.NcsV2GameBinding
import me.proton.jobforandroid.compositionofnumbers.domain.entity.GameResult
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Level
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Question

class GameFragment : Fragment() {
    private val args by navArgs<GameFragmentArgs>()
    private val viewModelFactory by lazy {
        GameViewModelFactory(
            args.level,
            requireActivity().application,
            (requireActivity() as MainActivity).gameRepository,
            Question.Operation.valueOf(args.operation)
        )
    }
    private val viewModel by lazy {
        ViewModelProvider(
            this, viewModelFactory)[GameViewModel::class.java]
    }
    private var _binding: NcsV2GameBinding? = null
    private val binding: NcsV2GameBinding
        get() = _binding ?: throw RuntimeException("NcsV2GameBinding == null")
    private var showingFeedback = false
    private var sounds: UiSoundPool? = null
    private var queuedQuestion: Question? = null
    private val showNextQuestion = Runnable { advanceAfterFeedback() }

    private fun advanceAfterFeedback() {
        if (viewModel.gameResult.value != null ||
            findNavController().currentDestination?.id != R.id.gameFragment) return
        if (viewModel.feedbackRemainingMs > 0L) {
            _binding?.root?.postDelayed(showNextQuestion, viewModel.feedbackRemainingMs)
            return
        }
        viewModel.clearFeedback()
        _binding?.let { gameBinding ->
            displayQuestion(queuedQuestion ?: viewModel.question.value)
            gameBinding.feedbackVisible = false
            gameBinding.selectedOptionIndex = -1
            answerViews().forEach { it.scaleX = 1f; it.scaleY = 1f }
        }
        queuedQuestion = null
        showingFeedback = false
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = NcsV2GameBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        sounds = UiSoundPool(requireContext(), this, R.raw.key_press, R.raw.answer_correct, R.raw.answer_wrong)
        binding.ncsV2GameBackButton.installButtonPressAnimation()
        binding.viewModel = viewModel
        binding.lifecycleOwner = viewLifecycleOwner
        binding.ncsV2ArithmeticGameTitle.setText(when (viewModel.level) {
            Level.TEST -> R.string.ncs_v2_missing_number_question
            Level.EASY -> R.string.ncs_v2_arithmetic_question_easy
            Level.NORMAL -> R.string.ncs_v2_arithmetic_question_normal
            Level.HARD -> R.string.ncs_v2_arithmetic_question_hard
        })
        binding.levelContext = getString(
            R.string.ncs_v2_game_level_context,
            getString(levelNameResId(viewModel.level)),
            if (viewModel.operation == Question.Operation.MULTIPLICATION ||
                viewModel.operation == Question.Operation.DIVISION) {
                getString(R.string.ncs_v2_level_range, 1, viewModel.level.maxFactor)
            } else {
                getString(R.string.ncs_v2_level_range, 0, viewModel.maxSumValue)
            }
        )
        displayQuestion(viewModel.question.value)
        binding.selectedOptionIndex = -1
        binding.feedbackVisible = false
        binding.feedbackCorrect = false
        restoreFeedback()
        bindAnswerClicks()
        binding.ncsV2GameBackButton.setOnClickListener {
            val navController = findNavController()
            if (navController.currentDestination?.id == R.id.gameFragment) {
                sounds?.play(R.raw.key_press)
                navController.popBackStack()
            }
        }
        observeViewModel()
    }

    private fun levelNameResId(level: Level): Int = when (level) {
        Level.TEST -> R.string.ncs_v2_test_level
        Level.EASY -> R.string.ncs_v2_easy_level
        Level.NORMAL -> R.string.ncs_v2_medium_level
        Level.HARD -> R.string.ncs_v2_hard_level
    }

    private fun bindAnswerClicks() {
        binding.ncsV2GameAnswer1.root.setOnClickListener { chooseAnswer(0) }
        binding.ncsV2GameAnswer2.root.setOnClickListener { chooseAnswer(1) }
        binding.ncsV2GameAnswer3.root.setOnClickListener { chooseAnswer(2) }
        binding.ncsV2GameAnswer4.root.setOnClickListener { chooseAnswer(3) }
        binding.ncsV2GameAnswer5.root.setOnClickListener { chooseAnswer(4) }
        binding.ncsV2GameAnswer6.root.setOnClickListener { chooseAnswer(5) }
    }

    private fun answerViews(): List<View> = listOf(
        binding.ncsV2GameAnswer1.root, binding.ncsV2GameAnswer2.root,
        binding.ncsV2GameAnswer3.root, binding.ncsV2GameAnswer4.root,
        binding.ncsV2GameAnswer5.root, binding.ncsV2GameAnswer6.root
    )

    private fun chooseAnswer(optionIndex: Int) {
        if (showingFeedback || viewModel.gameResult.value != null ||
            findNavController().currentDestination?.id != R.id.gameFragment) return
        val question = binding.displayedQuestion ?: return
        val answer = question.options.getOrNull(optionIndex) ?: return
        showingFeedback = true
        if (!viewModel.chooseAnswer(question, answer)) {
            showingFeedback = false
            return
        }
        sounds?.play(if (answer == question.rightAnswer) R.raw.answer_correct else R.raw.answer_wrong)
        answerViews()[optionIndex].animate()
            .scaleX(0.96f).scaleY(0.96f)
            .setDuration(ANIMATION_HALF_MS)
            .withEndAction {
                if (_binding != null) {
                    val selected = answerViews()[optionIndex]
                    selected.animate().scaleX(1f).scaleY(1f)
                        .setDuration(ANIMATION_HALF_MS).start()
                }
            }.start()
        binding.selectedOptionIndex = optionIndex
        binding.feedbackCorrect = answer == question.rightAnswer
        binding.feedbackVisible = true
        binding.root.postDelayed(showNextQuestion, viewModel.feedbackRemainingMs)
    }

    private fun restoreFeedback() {
        binding.root.removeCallbacks(showNextQuestion)
        val feedback = viewModel.feedbackQuestion
        if (feedback != null && viewModel.feedbackRemainingMs > 0L) {
            showingFeedback = true
            queuedQuestion = viewModel.question.value
            displayQuestion(feedback)
            binding.selectedOptionIndex = viewModel.selectedOptionIndex
            binding.feedbackCorrect = feedback.options[viewModel.selectedOptionIndex] == feedback.rightAnswer
            binding.feedbackVisible = true
            binding.root.postDelayed(showNextQuestion, viewModel.feedbackRemainingMs)
        } else {
            viewModel.clearFeedback()
            showingFeedback = false
            queuedQuestion = null
            displayQuestion(viewModel.question.value)
            binding.selectedOptionIndex = -1
            binding.feedbackVisible = false
        }
    }

    private fun observeViewModel() {
        // Keep a deferred result in the ViewModel until this view can navigate.
        viewLifecycleOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                viewModel.finishIfTimeExpired()
                restoreFeedback()
                viewModel.gameResult.value?.let { launchGameFinishedFragment(it) }
            }
        })
        viewModel.question.observe(viewLifecycleOwner) { question ->
            if (showingFeedback) {
                queuedQuestion = question
            } else {
                displayQuestion(question)
            }
        }
        viewModel.gameResult.observe(viewLifecycleOwner) {
            binding.root.removeCallbacks(showNextQuestion)
            answerViews().forEach { answer -> answer.animate().cancel() }
            launchGameFinishedFragment(it)
        }
    }

    private fun displayQuestion(question: Question?) {
        binding.displayedQuestion = question
        if (question != null && viewLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            viewModel.markQuestionPresented(question)
        }
    }

    override fun onDestroyView() {
        binding.ncsV2GameBackButton.cancelButtonPressAnimation()
        answerViews().forEach { answer ->
            answer.animate().cancel()
            answer.scaleX = 1f
            answer.scaleY = 1f
        }
        sounds?.release()
        sounds = null
        binding.root.removeCallbacks(showNextQuestion)
        queuedQuestion = null
        showingFeedback = false
        super.onDestroyView()
        _binding = null
    }

    private fun launchGameFinishedFragment(gameResult: GameResult) {
        if (_binding == null ||
            !viewLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
            parentFragmentManager.isStateSaved) return
        if (findNavController().currentDestination?.id != R.id.gameFragment) return
        val direction = GameFragmentDirections.actionGameFragmentToGameFinishedFragment(gameResult, args.level)
        findNavController().navigate(direction.actionId, direction.arguments.apply {
            putBoolean(AppSettingsStore.TIMER_ENABLED_ARGUMENT, viewModel.sessionMode == ArithmeticSessionMode.TIMED)
        })
    }

    companion object {
        private const val ANIMATION_HALF_MS = 60L
    }
}

