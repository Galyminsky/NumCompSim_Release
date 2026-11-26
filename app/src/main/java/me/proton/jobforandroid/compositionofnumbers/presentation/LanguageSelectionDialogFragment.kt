package me.proton.jobforandroid.compositionofnumbers.presentation

import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager
import me.proton.jobforandroid.compositionofnumbers.R
import me.proton.jobforandroid.compositionofnumbers.data.AppSettingsStore

class LanguageSelectionDialogFragment : DialogFragment() {
    private val settings by lazy { AppSettingsStore(requireContext()) }
    private var requiresExplicitChoice = false
    private var selectionInProgress = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NO_TITLE, 0)
        requiresExplicitChoice = savedInstanceState
            ?.takeIf { it.containsKey(REQUIRES_EXPLICIT_CHOICE) }
            ?.getBoolean(REQUIRES_EXPLICIT_CHOICE)
            ?: !settings.hasExplicitLanguageChoice()
        isCancelable = !requiresExplicitChoice
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(REQUIRES_EXPLICIT_CHOICE, requiresExplicitChoice)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.ncs_v2_language_dialog, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // A process snapshot may still contain the mandatory dialog after confirmation.
        if (requiresExplicitChoice && settings.hasExplicitLanguageChoice()) {
            dismiss()
            return
        }
        val currentLanguage = AppCompatDelegate.getApplicationLocales()[0]?.language ?: "ru"
        listOf(
            R.id.ncs_v2_language_ru to "ru",
            R.id.ncs_v2_language_kk to "kk",
            R.id.ncs_v2_language_en to "en"
        ).forEach { (buttonId, languageTag) ->
            view.findViewById<TextView>(buttonId).apply {
                isSelected = languageTag == currentLanguage
                setBackgroundResource(
                    if (isSelected) R.drawable.ncs_v2_primary_button
                    else R.drawable.ncs_v2_secondary_button
                )
                setTextColor(ContextCompat.getColor(
                    context, if (isSelected) R.color.ncs_v2_surface else R.color.ncs_v2_primary
                ))
                setOnClickListener {
                    if (selectionInProgress || parentFragmentManager.isStateSaved) {
                        return@setOnClickListener
                    }
                    val activity = requireActivity() as MainActivity
                    val selected = AppCompatDelegate.getApplicationLocales()[0]?.language ?: "ru"
                    if (!settings.confirmLanguageChoice()) return@setOnClickListener
                    selectionInProgress = true
                    // Remove synchronously so locale recreation cannot restore this dialog.
                    dismissNow()
                    if (languageTag != selected) activity.setApplicationLanguage(languageTag)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        dialog?.setCanceledOnTouchOutside(isCancelable)
        val hostContent = requireActivity().findViewById<View>(android.R.id.content)
        val hostWidth = hostContent.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        dialog?.window?.apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            // Same horizontal proportion as the existing documents dialog.
            setLayout((hostWidth * 0.92f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    companion object {
        private const val TAG = "languageSelection"
        private const val REQUIRES_EXPLICIT_CHOICE = "requiresExplicitLanguageChoice"

        fun showIfAbsent(manager: FragmentManager) {
            if (!manager.isStateSaved && manager.findFragmentByTag(TAG) == null) {
                LanguageSelectionDialogFragment().showNow(manager, TAG)
            }
        }
    }
}
