package com.example.dailyrecorder

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.ContextThemeWrapper
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import com.example.dailyrecorder.databinding.ActivityPinBinding
import com.example.dailyrecorder.security.SecurityModule
import com.example.dailyrecorder.security.SecurityPurpose
import com.example.dailyrecorder.security.SecuritySession
import com.example.dailyrecorder.security.SecurityStore
import com.example.dailyrecorder.security.SecurityWork
import com.example.dailyrecorder.security.Vault
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.ThemePalette

/**
 * Full-screen PIN entry used by the app lock, the module locks, locked diaries
 * and the hidden-diary reveal.  It marks the in-memory [SecuritySession] on
 * success; the calling activity owns the follow-up action.
 */
class PinActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_PURPOSE = "extra_purpose"
        private const val EXTRA_MODULE = "extra_module"
        private const val EXTRA_DATE = "extra_date"
        private const val EXTRA_TITLE_RES = "extra_title_res"

        fun createIntent(
            context: Context,
            purpose: SecurityPurpose,
            module: SecurityModule? = null,
            date: String = "",
            titleRes: Int = 0
        ): Intent = Intent(context, PinActivity::class.java).apply {
            putExtra(EXTRA_PURPOSE, purpose.name)
            putExtra(EXTRA_MODULE, module?.key)
            putExtra(EXTRA_DATE, date)
            putExtra(EXTRA_TITLE_RES, titleRes)
        }
    }

    private lateinit var binding: ActivityPinBinding
    private var purpose = SecurityPurpose.APP
    private var module: SecurityModule? = null
    private var date: String = ""
    private var verifying = false

    private val forgotLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            completeUnlock()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        binding = ActivityPinBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val nightMode = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !nightMode
            isAppearanceLightNavigationBars = !nightMode
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.pinScroll) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(binding.pinScroll)

        applyBackground()
        stylePinPage()

        purpose = runCatching {
            SecurityPurpose.valueOf(intent.getStringExtra(EXTRA_PURPOSE) ?: "")
        }.getOrDefault(SecurityPurpose.APP)
        module = SecurityModule.fromKey(intent.getStringExtra(EXTRA_MODULE))
        date = intent.getStringExtra(EXTRA_DATE).orEmpty()

        if (!SecurityStore.hasPin(this)) {
            Toast.makeText(this, R.string.security_pin_not_set, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        configureTexts()
        binding.pinInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                binding.pinError.visibility = android.view.View.INVISIBLE
                if (s?.length == 4) verify()
            }
        })
        binding.pinInput.setOnEditorActionListener { _, _, _ ->
            verify()
            true
        }
        binding.pinConfirm.setOnClickListener { verify() }
        binding.pinForgot.setOnClickListener {
            forgotLauncher.launch(Intent(this, ForgotPasswordActivity::class.java))
        }
        binding.pinCancel.setOnClickListener { cancel() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                cancel()
            }
        })

        binding.pinInput.post {
            binding.pinInput.requestFocus()
            val manager = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            manager?.showSoftInput(binding.pinInput, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    override fun onResume() {
        super.onResume()
        applyBackground()
        stylePinPage()
    }

    private fun applyBackground() {
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
    }

    private fun stylePinPage() {
        val cardColor = AppearanceCards.cardColor(this)
        val borderColor = AppearanceCards.borderColor(this)
        val content = AppearanceCards.contentColor(this)
        val secondary = AppearanceCards.mutedContentColor(this)
        binding.pinCard.setCardBackgroundColor(cardColor)
        binding.pinCard.setStrokeColor(borderColor)
        binding.pinTitle.setTextColor(content)
        binding.pinSubtitle.setTextColor(secondary)
        binding.pinError.setTextColor(secondary)
        binding.pinInput.setTextColor(content)
        binding.pinInputLayout.setHintTextColor(
            ColorStateList.valueOf(secondary)
        )
        binding.pinForgot.setTextColor(AppearanceColors.themeColor(this))
        binding.pinCancel.setTextColor(secondary)
        val theme = AppearanceColors.themeColor(this)
        binding.pinConfirm.backgroundTintList = ColorStateList.valueOf(theme)
        binding.pinConfirm.setTextColor(ThemePalette.contrastOn(theme))
    }

    private fun configureTexts() {
        val titleRes = intent.getIntExtra(EXTRA_TITLE_RES, 0)
        val title: CharSequence = when {
            purpose == SecurityPurpose.MODULE && module != null ->
                getString(
                    R.string.security_module_locked_title,
                    getString(module!!.titleRes)
                )
            titleRes != 0 -> getText(titleRes)
            purpose == SecurityPurpose.DIARY -> getText(R.string.security_diary_locked_title)
            purpose == SecurityPurpose.LONG_NOTE -> getText(R.string.security_long_note_locked_title)
            purpose == SecurityPurpose.HIDDEN -> getText(R.string.security_hidden_title)
            purpose == SecurityPurpose.CATEGORY -> getText(R.string.security_category_locked_title)
            purpose == SecurityPurpose.TRASH -> getText(R.string.security_trash_locked_title)
            else -> getText(R.string.security_app_locked_title)
        }
        binding.pinTitle.text = title
        binding.pinSubtitle.text = when (purpose) {
            SecurityPurpose.APP -> getString(R.string.security_app_locked_subtitle)
            SecurityPurpose.MODULE -> getString(
                R.string.security_module_locked_subtitle,
                module?.let { getString(it.titleRes) }.orEmpty()
            )
            SecurityPurpose.DIARY -> getString(R.string.security_diary_locked_subtitle)
            SecurityPurpose.LONG_NOTE -> getString(R.string.security_long_note_locked_subtitle)
            SecurityPurpose.HIDDEN -> getString(R.string.security_hidden_subtitle)
            SecurityPurpose.CATEGORY -> getString(R.string.security_category_locked_subtitle)
            SecurityPurpose.TRASH -> getString(R.string.security_trash_locked_subtitle)
        }
    }

    private fun verify() {
        if (verifying) return
        val pin = binding.pinInput.text?.toString().orEmpty()
        if (!SecurityStore.isValidPin(pin)) {
            showError(getString(R.string.security_pin_invalid))
            return
        }

        val remaining = SecurityStore.lockoutRemainingMillis(this)
        if (remaining > 0L) {
            showLockout(remaining)
            return
        }

        verifying = true
        binding.pinConfirm.isEnabled = false
        binding.pinInput.isEnabled = false
        showError(getString(R.string.security_verifying))

        val appContext = applicationContext
        SecurityWork.run({
            val ok = SecurityStore.verifyPin(appContext, pin)
            // Keep the portable (PIN-wrapped) copy current; it travels with the
            // manual backup and allows recovery on a replacement device.
            if (ok && !Vault.hasRecoveryFile(appContext)) {
                Vault.writeRecoveryKey(pin)
            }
            ok
        }) result@{ result ->
            if (isFinishing || isDestroyed) return@result
            verifying = false
            binding.pinConfirm.isEnabled = true
            binding.pinInput.isEnabled = true

            val ok = result.getOrDefault(false)
            if (!ok) {
                binding.pinInput.setText("")
                val lockout = SecurityStore.lockoutRemainingMillis(appContext)
                if (lockout > 0L) {
                    showLockout(lockout)
                } else {
                    showError(getString(R.string.security_wrong_pin))
                }
                binding.pinInput.requestFocus()
                return@result
            }

            completeUnlock()
        }
    }

    private fun completeUnlock() {
        when (purpose) {
            SecurityPurpose.APP -> SecuritySession.markAppUnlocked()
            SecurityPurpose.MODULE -> module?.let { SecuritySession.markModuleUnlocked(it) }
            SecurityPurpose.DIARY -> SecuritySession.markDiaryUnlocked(date)
            SecurityPurpose.LONG_NOTE -> date.toIntOrNull()?.let {
                SecuritySession.markLongNoteUnlocked(it)
            }
            SecurityPurpose.HIDDEN -> SecuritySession.revealDiaryHidden()
            SecurityPurpose.CATEGORY -> module?.let { unlocked ->
                SecuritySession.markCategoryUnlocked(unlocked, date)
            }
            SecurityPurpose.TRASH -> module?.let { unlocked ->
                SecuritySession.revealTrash(unlocked)
            }
        }
        setResult(RESULT_OK)
        finish()
    }

    private fun showLockout(remainingMillis: Long) {
        val seconds = ((remainingMillis + 999L) / 1000L).coerceAtLeast(1L)
        showError(getString(R.string.security_lockout, seconds))
    }

    private fun showError(message: String) {
        binding.pinError.text = message
        binding.pinError.visibility = android.view.View.VISIBLE
    }

    private fun cancel() {
        setResult(RESULT_CANCELED)
        if (purpose == SecurityPurpose.APP) {
            moveTaskToBack(true)
        }
        finish()
    }
}
