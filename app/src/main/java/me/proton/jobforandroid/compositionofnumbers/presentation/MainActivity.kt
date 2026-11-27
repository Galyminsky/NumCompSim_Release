package me.proton.jobforandroid.compositionofnumbers.presentation

import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.FrameLayout
import androidx.annotation.MainThread
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.core.view.WindowCompat
import com.google.firebase.analytics.FirebaseAnalytics
import me.proton.jobforandroid.compositionofnumbers.R
import com.google.android.gms.games.PlayGamesSdk
import me.proton.jobforandroid.compositionofnumbers.data.GameRepositoryImpl
import me.proton.jobforandroid.compositionofnumbers.domain.repository.GameRepository

class MainActivity : AppCompatActivity() {
    val gameRepository: GameRepository = GameRepositoryImpl
    private lateinit var analytics: FirebaseAnalytics
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        awaitInitialLanguageBeforeDrawing()
        applyDefaultLanguageIfNeeded()
        setContentView(R.layout.activity_main)
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = true
        if (Build.VERSION.SDK_INT >= 35) {
            val statusProtection = View(this).apply {
                setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.ncs_v2_paper))
                isClickable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                setOnApplyWindowInsetsListener { view, insets ->
                    val statusHeight = insets.getInsets(WindowInsets.Type.statusBars()).top
                    if (view.layoutParams.height != statusHeight) {
                        view.layoutParams = (view.layoutParams as FrameLayout.LayoutParams).apply {
                            height = statusHeight
                        }
                    }
                    insets
                }
            }
            (window.decorView as FrameLayout).addView(
                statusProtection,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    0,
                    Gravity.TOP
                )
            )
            statusProtection.requestApplyInsets()
        }
        analytics = FirebaseAnalytics.getInstance(this)
        PlayGamesSdk.initialize(this)
    }

    private fun awaitInitialLanguageBeforeDrawing() {
        if (!AppCompatDelegate.getApplicationLocales().isEmpty) return
        val decor = window.decorView
        // Keep the first frame in the app language while Android 13+ finishes migration
        // and delivers its locale configuration. Fragment/state restoration proceeds normally.
        decor.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val selected = AppCompatDelegate.getApplicationLocales()
                if (selected.isEmpty ||
                    resources.configuration.locales[0].language != selected[0]?.language) {
                    return false
                }
                decor.viewTreeObserver.removeOnPreDrawListener(this)
                return true
            }
        })
    }

    private fun applyDefaultLanguageIfNeeded() {
        if (!AppCompatDelegate.getApplicationLocales().isEmpty) return
        if (Build.VERSION.SDK_INT >= 33) {
            // AppCompat 1.8 marks this component enabled AFTER migrating its legacy store.
            // Do not replace a pending kk/en migration with the Russian default.
            val metadataService = ComponentName(
                this, "androidx.appcompat.app.AppLocalesMetadataHolderService"
            )
            if (packageManager.getComponentEnabledSetting(metadataService) !=
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                window.decorView.postDelayed({
                    if (!isDestroyed && !isFinishing) applyDefaultLanguageIfNeeded()
                }, 16L)
                return
            }
        }
        // On API 29–32 AppCompat has already restored its store in attachBaseContext.
        setApplicationLanguage("ru")
    }

    /** Call on the main thread after onCreate; AppCompat applies and stores the choice. */
    @MainThread
    fun setApplicationLanguage(languageTag: String) {
        require(languageTag in setOf("ru", "kk", "en")) {
            "Unsupported application language: $languageTag"
        }
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(languageTag))
    }
}
