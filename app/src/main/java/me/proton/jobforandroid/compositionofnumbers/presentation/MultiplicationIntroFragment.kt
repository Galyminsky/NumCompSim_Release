package me.proton.jobforandroid.compositionofnumbers.presentation

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import me.proton.jobforandroid.compositionofnumbers.R
import me.proton.jobforandroid.compositionofnumbers.databinding.NcsV2MultiplicationIntroBinding
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Question

class MultiplicationIntroFragment : Fragment() {
    private var _binding: NcsV2MultiplicationIntroBinding? = null
    private val binding get() = requireNotNull(_binding)
    private var sounds: UiSoundPool? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = NcsV2MultiplicationIntroBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        bindExistingLogoNavigation(view, R.id.multiplicationIntroFragment) { sounds?.play(R.raw.key_press) }
        sounds = UiSoundPool(requireContext(), this, R.raw.key_press)
        binding.ncsV2ReadyButton.installButtonPressAnimation()
        binding.ncsV2ReadyButton.setOnClickListener {
            val navController = findNavController()
            if (navController.currentDestination?.id != R.id.multiplicationIntroFragment) return@setOnClickListener
            sounds?.play(R.raw.key_press)
            navController.navigate(
                R.id.action_multiplicationIntroFragment_to_chooseLevelFragment2,
                Bundle().apply { putString("operation", Question.Operation.MULTIPLICATION.name) }
            )
        }
    }

    override fun onDestroyView() {
        binding.ncsV2ReadyButton.cancelButtonPressAnimation()
        sounds?.release()
        sounds = null
        super.onDestroyView()
        _binding = null
    }
}
