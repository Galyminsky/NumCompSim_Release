package me.proton.jobforandroid.compositionofnumbers.presentation

import android.app.Dialog
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.text.SpannableString
import android.text.Spanned
import android.text.style.LeadingMarginSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentDialog
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatDelegate
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.graphics.Insets
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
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
        sounds = UiSoundPool(requireContext(), this, R.raw.key_press)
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
        val languageLabel = when (AppCompatDelegate.getApplicationLocales()[0]?.language) {
            "kk" -> R.string.ncs_v2_language_kazakh
            "en" -> R.string.ncs_v2_language_english
            else -> R.string.ncs_v2_language_russian
        }
        binding.ncsV2LanguageIcon.text = getString(languageLabel).substringBefore(' ')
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
        val dialog = ComponentDialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val dialogContent = requireNotNull(dialog.window).decorView.findViewById<ViewGroup>(android.R.id.content)
        val dialogView = layoutInflater.inflate(R.layout.ncs_v2_documents_dialog, requireNotNull(dialogContent), false)
        val privacyLink = dialogView.findViewById<TextView>(R.id.ncs_v2_privacy_tab)
        val termsLink = dialogView.findViewById<TextView>(R.id.ncs_v2_terms_tab)
        val aboutContent = dialogView.findViewById<View>(R.id.ncs_v2_about_content)
        val soundIcon = dialogView.findViewById<ImageView>(R.id.ncs_v2_about_sound_icon)
        fun updateSoundIcon() {
            val enabled = settings.isSoundEnabled()
            soundIcon.setImageResource(if (enabled) R.drawable.ic_sound_on else R.drawable.ic_sound_off)
            soundIcon.contentDescription = getString(if (enabled)
                R.string.ncs_v2_sound_on_description else R.string.ncs_v2_sound_off_description)
        }
        soundIcon.setOnClickListener {
            if (!settings.setSoundEnabled(!settings.isSoundEnabled())) {
                Log.w("NcsV2WelcomeFragment", "Sound setting changed in memory but could not be saved to disk")
            }
            updateSoundIcon()
        }
        val aboutBrand = getString(R.string.ncs_v2_about_brand)
        val firstBrandPart = getString(R.string.ncs_v2_schetenot_first)
        val secondBrandPart = getString(R.string.ncs_v2_schetenot_second)
        dialogView.findViewById<TextView>(R.id.ncs_v2_about_brand).text = SpannableString(aboutBrand).apply {
            val start = aboutBrand.indexOf(firstBrandPart + secondBrandPart)
            if (start >= 0) {
                val split = start + firstBrandPart.length
                setSpan(ForegroundColorSpan(context.getColor(R.color.ncs_v2_primary)),
                    start, split, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(context.getColor(R.color.ncs_v2_orange)),
                    split, split + secondBrandPart.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        val packageInfo = if (Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        dialogView.findViewById<TextView>(R.id.ncs_v2_about_version).text =
            getString(R.string.ncs_v2_about_version, packageInfo.versionName.orEmpty())
        val backButton = dialogView.findViewById<View>(R.id.ncs_v2_document_back_button)
        val bodyView = dialogView.findViewById<TextView>(R.id.ncs_v2_document_body)
        val scrollView = dialogView.findViewById<ScrollView>(R.id.ncs_v2_document_scroll)
        val host = binding.root
        var showingDocument = false
        var aboutScrollY = 0
        fun showAbout() {
            showingDocument = false
            aboutContent.visibility = View.VISIBLE
            updateSoundIcon()
            soundIcon.visibility = View.VISIBLE
            bodyView.visibility = View.GONE
            backButton.visibility = View.GONE
            ViewCompat.setAccessibilityPaneTitle(dialogView, getString(R.string.ncs_v2_about_title))
            scrollView.post { scrollView.scrollTo(0, aboutScrollY) }
        }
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
            if (!showingDocument) aboutScrollY = scrollView.scrollY
            showingDocument = true
            aboutContent.visibility = View.GONE
            soundIcon.visibility = View.GONE
            bodyView.visibility = View.VISIBLE
            backButton.visibility = View.VISIBLE
            ViewCompat.setAccessibilityPaneTitle(dialogView, getString(if (bodyRes == R.string.privacy_policy_full_text)
                R.string.ncs_v2_privacy_policy_title else R.string.ncs_v2_terms_title))
            scrollView.post { scrollView.scrollTo(0, 0) }
        }
        privacyLink.setOnClickListener { sounds?.play(R.raw.key_press); selectDocument(R.string.privacy_policy_full_text) }
        termsLink.setOnClickListener { sounds?.play(R.raw.key_press); selectDocument(R.string.terms_and_conditions_full_text) }
        backButton.setOnClickListener { sounds?.play(R.raw.key_press); showAbout() }
        dialog.onBackPressedDispatcher.addCallback(dialog, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (showingDocument) showAbout() else dialog.dismiss()
            }
        })
        fun fitDialog() {
            if (!dialog.isShowing || host.width <= 0 || host.height <= 0) return
            val decor = activity?.window?.decorView ?: return
            val insets = ViewCompat.getRootWindowInsets(host)?.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            ) ?: Insets.NONE
            val location = IntArray(2).also(host::getLocationInWindow)
            val available = Rect(location[0], location[1], location[0] + host.width, location[1] + host.height)
            if (!available.intersect(insets.left, insets.top, decor.width - insets.right, decor.height - insets.bottom)) return
            // 370 of the reference screen's 402 units; keep the popup readable on tablets.
            val referenceWidth = (370 * resources.displayMetrics.density).toInt()
            val width = minOf((available.width() * (370f / 402f)).toInt(), referenceWidth)
                .coerceAtLeast(1)
            val verticalGap = resources.getDimensionPixelSize(R.dimen.ncs_v2_space_16)
            val panel = dialogView as ConstraintLayout
            val maximumHeight = (available.height() - verticalGap * 2).coerceAtLeast(1)
            if (panel.maxHeight != maximumHeight) panel.maxHeight = maximumHeight
            dialog.window?.let { window ->
                if (window.attributes.width != width || window.attributes.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
                    window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
                }
            }
        }
        val layoutListener = View.OnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (r - l != oldR - oldL || b - t != oldB - oldT) fitDialog()
        }
        dialog.apply {
            setContentView(dialogView)
            window?.setBackgroundDrawable(android.graphics.Color.TRANSPARENT.toDrawable())
            setOnDismissListener {
                host.removeOnLayoutChangeListener(layoutListener)
                if (documentDialog === dialog) documentDialog = null
            }
        }
        dialogView.findViewById<TextView>(R.id.ncs_v2_document_close_button)
            .setOnClickListener { sounds?.play(R.raw.key_press); dialog.dismiss() }
        documentDialog = dialog
        showAbout()
        dialog.show()
        host.addOnLayoutChangeListener(layoutListener)
        ViewCompat.setOnApplyWindowInsetsListener(dialogView) { _, insets ->
            fitDialog()
            insets
        }
        fitDialog()
        ViewCompat.requestApplyInsets(dialogView)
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
