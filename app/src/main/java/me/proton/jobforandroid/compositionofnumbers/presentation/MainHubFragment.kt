package me.proton.jobforandroid.compositionofnumbers.presentation

import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ToggleButton
import androidx.annotation.IdRes
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.navigation.fragment.findNavController
import androidx.navigation.navOptions
import me.proton.jobforandroid.compositionofnumbers.R
import me.proton.jobforandroid.compositionofnumbers.data.AppSettingsStore
import me.proton.jobforandroid.compositionofnumbers.databinding.NcsV2MainHubBinding

class MainHubFragment : Fragment() {
    private var _binding: NcsV2MainHubBinding? = null
    private val binding get() = _binding!!
    private var sounds: UiSoundPool? = null
    private val settings by lazy { AppSettingsStore(requireContext()) }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = NcsV2MainHubBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        bindExistingLogoNavigation(view, R.id.mainHubFragment) { sounds?.play(R.raw.key_press) }
        // Reuse the same native elevation as the existing hub cards.
        view.findViewById<View>(R.id.ncs_v2_hub_timer_card).elevation = binding.ncsV2HubArithmeticCard.elevation
        sounds = UiSoundPool(requireContext(), this, R.raw.key_press)
        binding.ncsV2HubArithmeticCard.setOnClickListener {
            val navController = findNavController()
            if (navController.currentDestination?.id == R.id.mainHubFragment) {
                sounds?.play(R.raw.key_press)
                navController.navigate(R.id.action_mainHubFragment_to_ncsV2LessonSelectionFragment)
            }
        }
        binding.ncsV2HubComparisonCard.setOnClickListener {
            val navController = findNavController()
            if (navController.currentDestination?.id == R.id.mainHubFragment) {
                sounds?.play(R.raw.key_press)
                navController.navigate(R.id.action_mainHubFragment_to_comparisonRulesFragment)
            }
        }
        binding.ncsV2HubFractionsCard.setOnClickListener {
            val navController = findNavController()
            if (navController.currentDestination?.id == R.id.mainHubFragment) {
                sounds?.play(R.raw.key_press)
                navController.navigate(MainHubFragmentDirections.actionMainHubFragmentToFractionsLevelFragment())
            }
        }
        binding.ncsV2HubEquationsCard.setOnClickListener {
            val navController = findNavController()
            if (navController.currentDestination?.id == R.id.mainHubFragment) {
                sounds?.play(R.raw.key_press)
                navController.navigate(R.id.action_mainHubFragment_to_equationsLevelFragment)
            }
        }
    }

    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)
        // Preferences own the mode, including after Android restores the view hierarchy.
        val timerToggle = binding.root.findViewById<ToggleButton>(R.id.ncs_v2_timer_toggle)
        timerToggle.isChecked = settings.isTimerEnabled()
        timerToggle.setOnCheckedChangeListener { _, enabled ->
            if (!settings.setTimerEnabled(enabled)) {
                Log.w("MainHubFragment", "Timer setting changed in memory but could not be saved to disk")
            }
        }
        timerToggle.setOnClickListener { sounds?.play(R.raw.key_press) }
    }

    override fun onDestroyView() {
        binding.root.findViewById<ToggleButton>(R.id.ncs_v2_timer_toggle).apply {
            setOnCheckedChangeListener(null)
            setOnClickListener(null)
        }
        sounds?.release()
        sounds = null
        super.onDestroyView()
        _binding = null
    }
}

/** Only existing logo images on explicitly bound, non-game screens participate. */
internal fun Fragment.bindExistingLogoNavigation(
    root: View,
    @IdRes destinationId: Int,
    onNavigate: () -> Unit = {}
) {
    val logo = root.findViewById<View>(R.id.ncs_v2_brand_logo)
    val owner = viewLifecycleOwner
    var navigationInProgress = false
    logo.contentDescription = getString(
        if (destinationId == R.id.mainHubFragment) R.string.ncs_v2_logo_open_welcome
        else R.string.ncs_v2_logo_return_to_hub
    )
    logo.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
    logo.isFocusable = true
    logo.defaultFocusHighlightEnabled = false
    logo.setOnClickListener {
        if (navigationInProgress || view !== root ||
            !owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
            parentFragmentManager.isStateSaved) return@setOnClickListener
        val nav = findNavController()
        if (nav.currentDestination?.id != destinationId) return@setOnClickListener
        navigationInProgress = true
        onNavigate()
        if (destinationId == R.id.mainHubFragment) {
            nav.navigate(R.id.ncsV2WelcomeFragment, null, navOptions {
                popUpTo(R.id.mainHubFragment) { inclusive = true }
                launchSingleTop = true
            })
        } else if (!nav.popBackStack(R.id.mainHubFragment, false)) {
            navigationInProgress = false
        }
    }
}
