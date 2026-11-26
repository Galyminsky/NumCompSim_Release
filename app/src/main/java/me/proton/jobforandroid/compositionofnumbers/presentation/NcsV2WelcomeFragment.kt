package me.proton.jobforandroid.compositionofnumbers.presentation

import android.app.Dialog
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.LeadingMarginSpan
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import me.proton.jobforandroid.compositionofnumbers.R
import me.proton.jobforandroid.compositionofnumbers.data.AppSettingsStore
import me.proton.jobforandroid.compositionofnumbers.databinding.NcsV2WelcomeBinding

class NcsV2WelcomeFragment : Fragment() {
    private var _binding: NcsV2WelcomeBinding? = null
    private val binding get() = _binding!!
    private var sounds: UiSoundPool? = null
    private var documentDialog: Dialog? = null
    private val settings by lazy { AppSettingsStore(requireContext()) }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = NcsV2WelcomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        sounds = UiSoundPool(requireContext(), R.raw.key_press)
        binding.ncsV2ChooseLessonButton.installButtonPressAnimation()
        binding.ncsV2ChooseLessonButton.setOnClickListener {
            val navController = findNavController()
            if (navController.currentDestination?.id == R.id.ncsV2WelcomeFragment) {
                sounds?.play(R.raw.key_press)
                navController.navigate(R.id.action_ncsV2WelcomeFragment_to_mainHubFragment)
            }
        }
        binding.ncsV2DocumentsButton.setOnClickListener { showDocuments() }
        binding.ncsV2LanguageButton.setOnClickListener {
            sounds?.play(R.raw.key_press)
            LanguageSelectionDialogFragment.showIfAbsent(parentFragmentManager)
        }
    }

    override fun onResume() {
        super.onResume()
        val welcomeView = binding.root
        // Wait until FragmentManager has finished dispatching its lifecycle callbacks.
        welcomeView.post {
            if (_binding?.root === welcomeView && isResumed &&
                !settings.hasExplicitLanguageChoice()) {
                LanguageSelectionDialogFragment.showIfAbsent(parentFragmentManager)
            }
        }
    }

    private fun showDocuments() {
        if (documentDialog?.isShowing == true) return
        sounds?.play(R.raw.key_press)
        val context = requireContext()
        val dialog = Dialog(context)
        val dialogContent = requireNotNull(dialog.window).decorView.findViewById<ViewGroup>(android.R.id.content)
        val dialogView = layoutInflater.inflate(R.layout.ncs_v2_documents_dialog, requireNotNull(dialogContent), false)
        val privacyTab = dialogView.findViewById<TextView>(R.id.ncs_v2_privacy_tab)
        val termsTab = dialogView.findViewById<TextView>(R.id.ncs_v2_terms_tab)
        val bodyView = dialogView.findViewById<TextView>(R.id.ncs_v2_document_body)
        val scrollView = dialogView.findViewById<ScrollView>(R.id.ncs_v2_document_scroll)
        fun selectDocument(bodyRes: Int) {
            val body = getString(bodyRes)
            val formatted = SpannableString(body)
            val indent = (12 * context.resources.displayMetrics.density).toInt()
            val lines = body.split("\n")
            val sectionHeaderIndices = lines.indices.filter { i ->
                lines[i].trim().matches(Regex("^\\d+\\..*"))
            }
            val lastSectionHeaderIndex = sectionHeaderIndices.lastOrNull() ?: -1

            var currentOffset = 0
            for (i in lines.indices) {
                val line = lines[i]
                val lineLength = line.length
                if (line.isNotBlank()) {
                    val isSectionHeader = i in sectionHeaderIndices
                    val isContactLine = lastSectionHeaderIndex != -1 && i > lastSectionHeaderIndex
                    val isHeaderOrTitle = i == 0 || i == 1 || isSectionHeader || isContactLine

                    if (isSectionHeader || isContactLine) {
                        formatted.setSpan(
                            StyleSpan(Typeface.BOLD),
                            currentOffset,
                            currentOffset + lineLength,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                    }

                    if (!isHeaderOrTitle) {
                        formatted.setSpan(
                            LeadingMarginSpan.Standard(indent, 0),
                            currentOffset,
                            currentOffset + lineLength,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                    }
                }
                currentOffset += lineLength + 1
            }
            bodyView.text = formatted
            val privacySelected = bodyRes == R.string.privacy_policy_full_text
            privacyTab.setBackgroundResource(if (privacySelected) R.drawable.ncs_v2_selected_outline else android.R.color.transparent)
            termsTab.setBackgroundResource(if (privacySelected) android.R.color.transparent else R.drawable.ncs_v2_selected_outline)
            privacyTab.setTextColor(ContextCompat.getColor(context, if (privacySelected) R.color.ncs_v2_primary else R.color.ncs_v2_muted))
            termsTab.setTextColor(ContextCompat.getColor(context, if (privacySelected) R.color.ncs_v2_muted else R.color.ncs_v2_primary))
            scrollView.scrollTo(0, 0)
        }
        privacyTab.setOnClickListener { sounds?.play(R.raw.key_press); selectDocument(R.string.privacy_policy_full_text) }
        termsTab.setOnClickListener { sounds?.play(R.raw.key_press); selectDocument(R.string.terms_and_conditions_full_text) }
        selectDocument(R.string.privacy_policy_full_text)
        dialog.apply {
            setContentView(dialogView)
            window?.setBackgroundDrawable(android.graphics.Color.TRANSPARENT.toDrawable())
            setOnDismissListener { documentDialog = null }
        }
        dialogView.findViewById<TextView>(R.id.ncs_v2_document_close_button)
            .setOnClickListener { sounds?.play(R.raw.key_press); dialog.dismiss() }
        documentDialog = dialog
        dialog.show()
        dialog.window?.setLayout(
            (binding.root.width * 0.92f).toInt(),
            (binding.root.height * 0.85f).toInt()
        )
    }

    override fun onDestroyView() {
        documentDialog?.dismiss()
        documentDialog = null
        binding.ncsV2ChooseLessonButton.cancelButtonPressAnimation()
        sounds?.release()
        sounds = null
        super.onDestroyView()
        _binding = null
    }
}
