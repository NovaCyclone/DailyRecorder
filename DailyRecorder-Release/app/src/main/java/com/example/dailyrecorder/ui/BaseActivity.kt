package com.example.dailyrecorder.ui

import android.content.res.Configuration
import android.os.Bundle
import android.graphics.Color
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding

/**
 * Shared window setup for the two screens.
 *
 * The app draws edge-to-edge (required for recent target SDKs) and adds the
 * status-bar inset to the colored app bar and the navigation-bar / IME inset to
 * the root, so no content is hidden behind the system bars.
 */
abstract class BaseActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep java.text date formatting in sync with the app-only language.
        LanguageHelper.syncDefaultLocale(this)
    }

    override fun setContentView(view: View) {
        super.setContentView(view)
        // Secondary gray text follows the "备选深色" from the appearance screen.
        MutedTextStyler.install(view, this)
    }

    override fun setContentView(layoutResID: Int) {
        super.setContentView(layoutResID)
        findViewById<View>(android.R.id.content)?.let { root ->
            MutedTextStyler.install(root, this)
        }
    }

    override fun onResume() {
        super.onResume()
        // Subclasses re-apply their own colors during onResume; refresh after
        // they have finished so tagged muted text keeps the latest alt-dark color.
        window.decorView.post {
            if (!isFinishing && !isDestroyed) {
                MutedTextStyler.refresh(window.decorView, this)
            }
        }
    }

    @Suppress("DEPRECATION")
    protected fun applyEdgeToEdge(root: View, appBar: View, handleIme: Boolean = false) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT

        val nightMode = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, window.decorView).apply {
            // The app bar is always dark, so the status bar icons stay light.
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = !nightMode
        }

        val initialAppBarPaddingTop = appBar.paddingTop
        val initialRootPaddingBottom = root.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val systemBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val imeBottom = if (handleIme) {
                insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            } else {
                0
            }

            appBar.updatePadding(top = initialAppBarPaddingTop + systemBars.top)
            root.updatePadding(
                bottom = initialRootPaddingBottom + maxOf(systemBars.bottom, imeBottom)
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }
}
