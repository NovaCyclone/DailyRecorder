package com.example.dailyrecorder.ui

import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.graphics.Color
import android.view.View
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import com.example.dailyrecorder.security.SecurityStore

/**
 * Shared window setup for the two screens.
 *
 * The app draws edge-to-edge (required for recent target SDKs) and adds the
 * status-bar inset to the colored app bar and the navigation-bar / IME inset to
 * the root, so no content is hidden behind the system bars.
 *
 * It is also the single place where the app lock and module locks are applied:
 * [SecurityGate] covers the content before it is drawn and opens the PIN page.
 */
abstract class BaseActivity : AppCompatActivity() {

    private var securityPinPending = false

    private val securityPinLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        securityPinPending = false
        SecurityGate.onPinResult(this, result.resultCode)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep java.text date formatting in sync with the app-only language.
        LanguageHelper.syncDefaultLocale(this)
        if (SecurityStore.hasPin(this)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                setRecentsScreenshotEnabled(false)
            }
        }
    }

    override fun setContentView(view: View) {
        super.setContentView(view)
        // Secondary gray text follows the "备选深色" from the appearance screen.
        MutedTextStyler.install(view, this)
        SecurityGate.attach(this)
    }

    override fun setContentView(layoutResID: Int) {
        super.setContentView(layoutResID)
        findViewById<View>(android.R.id.content)?.let { root ->
            MutedTextStyler.install(root, this)
        }
        SecurityGate.attach(this)
    }

    override fun onResume() {
        super.onResume()
        if (SecurityStore.hasPin(this)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        SecurityGate.refresh(this)
        // Subclasses re-apply their own colors during onResume; refresh after
        // they have finished so tagged muted text keeps the latest alt-dark color.
        window.decorView.post {
            if (!isFinishing && !isDestroyed) {
                MutedTextStyler.refresh(window.decorView, this)
            }
        }
    }

    internal fun launchSecurityPin(intent: Intent) {
        if (securityPinPending) return
        securityPinPending = true
        securityPinLauncher.launch(intent)
    }

    internal fun isSecurityPinPending(): Boolean = securityPinPending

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
