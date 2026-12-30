package com.example.dailyrecorder

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import com.example.dailyrecorder.data.DiaryRepository
import com.example.dailyrecorder.data.LongNoteRepository
import com.example.dailyrecorder.data.NoteCategoryStore
import com.example.dailyrecorder.databinding.ActivityPasswordSettingsBinding
import com.example.dailyrecorder.security.SecurityModule
import com.example.dailyrecorder.security.SecuritySession
import com.example.dailyrecorder.security.SecurityStore
import com.example.dailyrecorder.security.SecurityWork
import com.example.dailyrecorder.security.Vault
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.PinDialog
import com.example.dailyrecorder.ui.ThemeUi
import com.example.dailyrecorder.widget.ScheduleWidgetUpdater
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial

/**
 * The "密码" screen: one 4-digit PIN, an optional app launch lock and per-module
 * access gates.  The PIN is never used as the AES key; encrypted diary content
 * is protected by a Keystore-wrapped DEK.
 */
class PasswordSettingsActivity : BaseActivity() {

    private lateinit var binding: ActivityPasswordSettingsBinding
    private lateinit var repository: DiaryRepository
    private lateinit var longNoteRepository: LongNoteRepository
    private val moduleSwitches = linkedMapOf<SecurityModule, SwitchMaterial>()
    private val trashSwitches = linkedMapOf<SecurityModule, SwitchMaterial>()
    private var updatingUi = false
    private var restoreRunning = false
    private var trashChangeRunning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPasswordSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)
        repository = DiaryRepository.from(this)
        longNoteRepository = LongNoteRepository.from(this)

        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }

        setupModuleRows()
        setupTrashRows()
        binding.pinActionButton.setOnClickListener { setOrChangePin() }
        binding.removePinButton.setOnClickListener { removePin() }
        binding.restoreBackupPinButton.setOnClickListener { restoreFromBackup() }
        binding.recoveryQuestionsButton.setOnClickListener {
            startActivity(Intent(this, RecoveryQuestionsActivity::class.java))
        }
        binding.appLockSwitch.setOnCheckedChangeListener { _, checked ->
            if (updatingUi) return@setOnCheckedChangeListener
            if (!SecurityStore.hasPin(this)) {
                binding.appLockSwitch.isChecked = false
                requestSetPin()
                return@setOnCheckedChangeListener
            }
            SecurityStore.setAppLockEnabled(this, checked)
            if (checked) SecuritySession.markAppUnlocked()
        }

        // A normal entry from Settings verifies the PIN before this page is
        // started.  A task restored from Recents can bypass that click, so
        // refuse to show the page without the session flag.
        if (SecurityStore.hasPin(this) && !SecuritySession.isPasswordSettingsUnlocked()) {
            finish()
            return
        }

        applyAppearance()
        updateUi()
        applyBackground()
    }

    override fun onResume() {
        super.onResume()
        if (SecurityStore.hasPin(this) && !SecuritySession.isPasswordSettingsUnlocked()) {
            finish()
            return
        }
        applyAppearance()
        updateUi()
        applyBackground()
    }

    private fun applyBackground() {
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
    }

    private fun setupModuleRows() {
        SecurityModule.values().forEach { module ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, dp(10))
            }
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val title = TextView(this).apply {
                setText(module.titleRes)
                setTextColor(AppearanceCards.contentColor(this@PasswordSettingsActivity))
                textSize = 15f
            }
            val hint = TextView(this).apply {
                setText(module.descriptionRes)
                setTextColor(AppearanceCards.mutedContentColor(this@PasswordSettingsActivity))
                textSize = 12f
                setPadding(0, dp(3), 0, 0)
            }
            texts.addView(title)
            texts.addView(hint)
            val switch = SwitchMaterial(this).apply {
                isChecked = SecurityStore.isModuleLocked(this@PasswordSettingsActivity, module)
                contentDescription = getString(module.titleRes)
            }
            switch.setOnCheckedChangeListener { _, checked ->
                if (updatingUi) return@setOnCheckedChangeListener
                if (!SecurityStore.hasPin(this)) {
                    switch.isChecked = false
                    requestSetPin()
                    return@setOnCheckedChangeListener
                }
                SecurityStore.setModuleLocked(this, module, checked)
                if (module == SecurityModule.SCHEDULE) {
                    ScheduleWidgetUpdater.updateAll(this)
                }
            }
            row.addView(texts)
            row.addView(switch)
            binding.moduleContainer.addView(row)
            moduleSwitches[module] = switch
        }
    }

    private fun setupTrashRows() {
        val rows = listOf(
            Triple(
                SecurityModule.DIARY,
                R.string.security_trash_diary_title,
                R.string.security_trash_diary_hint
            ),
            Triple(
                SecurityModule.LONG_NOTE,
                R.string.security_trash_long_note_title,
                R.string.security_trash_long_note_hint
            )
        )
        rows.forEach { (module, titleRes, hintRes) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, dp(10))
            }
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                )
            }
            val title = TextView(this).apply {
                setText(titleRes)
                setTextColor(AppearanceCards.contentColor(this@PasswordSettingsActivity))
                textSize = 15f
            }
            val hint = TextView(this).apply {
                setText(hintRes)
                setTextColor(AppearanceCards.mutedContentColor(this@PasswordSettingsActivity))
                textSize = 12f
                setPadding(0, dp(3), 0, 0)
            }
            texts.addView(title)
            texts.addView(hint)
            val switch = SwitchMaterial(this).apply {
                isChecked = SecurityStore.isTrashEncrypted(this@PasswordSettingsActivity, module)
                contentDescription = getString(titleRes)
            }
            switch.setOnCheckedChangeListener { _, checked ->
                if (updatingUi) return@setOnCheckedChangeListener
                if (!SecurityStore.hasPin(this)) {
                    switch.isChecked = false
                    requestSetPin()
                    return@setOnCheckedChangeListener
                }
                changeTrashEncryption(module, checked)
            }
            row.addView(texts)
            row.addView(switch)
            binding.trashContainer.addView(row)
            trashSwitches[module] = switch
        }
    }

    private fun changeTrashEncryption(module: SecurityModule, encrypted: Boolean) {
        trashChangeRunning = true
        updateUi()
        val context = applicationContext
        SecurityWork.run(task = {
            if (module == SecurityModule.DIARY) {
                repository.migrateTrashEncryption(encrypted)
            } else {
                longNoteRepository.migrateTrashEncryption(encrypted)
            }
        }) result@{ result ->
            trashChangeRunning = false
            if (isFinishing || isDestroyed) return@result
            if (result.getOrDefault(false)) {
                SecurityStore.setTrashEncrypted(context, module, encrypted)
                toast(
                    if (encrypted) R.string.security_trash_enabled
                    else R.string.security_trash_disabled
                )
            } else {
                toast(R.string.security_trash_change_failed)
            }
            updateUi()
        }
    }

    private fun setOrChangePin() {
        // The page gate already verified the current PIN when one exists.
        PinDialog.requestNew(this) {
            SecuritySession.markPasswordSettingsUnlocked()
            updateUi()
            toast(R.string.security_pin_saved)
        }
    }

    private fun requestSetPin() {
        PinDialog.requestNew(this) {
            SecuritySession.markPasswordSettingsUnlocked()
            updateUi()
            toast(R.string.security_pin_saved)
        }
    }

    private fun restoreFromBackup() {
        if (restoreRunning) return
        val force = Vault.hasLocalKeyMaterial()
        if (force) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.security_restore_replace_title)
                .setMessage(R.string.security_restore_replace_message)
                .setPositiveButton(R.string.security_confirm) { _, _ ->
                    promptRestore(force = true)
                }
                .setNegativeButton(R.string.security_cancel, null)
                .show()
        } else {
            promptRestore(force = false)
        }
    }

    private fun promptRestore(force: Boolean) {
        PinDialog.requestRaw(
            activity = this,
            titleRes = R.string.security_restore_from_backup,
            hintRes = R.string.security_restore_hint
        ) { pin ->
            restoreRunning = true
            binding.restoreBackupPinButton.isEnabled = false
            toast(R.string.security_working)
            val context = applicationContext
            SecurityWork.run(task = task@{
                if (!Vault.recoverFromImportedKey(pin, force)) return@task false
                SecurityStore.setPin(context, pin)
                true
            }) result@{ result ->
                restoreRunning = false
                binding.restoreBackupPinButton.isEnabled = true
                if (isFinishing || isDestroyed) return@result
                if (result.getOrDefault(false)) {
                    SecuritySession.markAppUnlocked()
                    SecuritySession.markPasswordSettingsUnlocked()
                    Vault.clearImportedRecoveryFile(this)
                    DiaryRepository.invalidateStateCaches()
                    LongNoteRepository.invalidateStateCaches()
                    updateUi()
                    toast(R.string.security_restore_success)
                } else {
                    toast(R.string.security_restore_failed)
                }
            }
        }
    }

    private fun removePin() {
        if (repository.hasProtectedEntries() ||
            SecurityStore.anyModuleLocked(this) ||
            SecurityStore.anyTrashEncrypted(this) ||
            repository.hasProtectedTrash() ||
            longNoteRepository.hasProtectedTrash() ||
            hasHiddenCategory()
        ) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.security_pin_remove_title)
                .setMessage(R.string.security_pin_remove_blocked)
                .setPositiveButton(R.string.security_confirm, null)
                .show()
            return
        }
        SecurityStore.clearPin(this)
        Vault.clear()
        DiaryRepository.invalidateStateCaches()
        LongNoteRepository.invalidateStateCaches()
        SecuritySession.markAppUnlocked()
        updateUi()
        toast(R.string.security_pin_removed)
    }

    private fun hasHiddenCategory(): Boolean =
        listOf(NoteCategoryStore.DIARY_ROOT, NoteCategoryStore.LONG_NOTE_ROOT).any { root ->
            NoteCategoryStore.from(this, root).categories().any { category -> category.hidden }
        }

    private fun updateUi() {
        val hasPin = SecurityStore.hasPin(this)
        updatingUi = true
        binding.securityPinStatus.setText(
            if (hasPin) R.string.security_pin_status_on else R.string.security_pin_status_off
        )
        binding.pinActionButton.setText(
            if (hasPin) R.string.security_change_pin else R.string.security_set_pin
        )
        binding.removePinButton.isVisible = hasPin
        binding.restoreBackupPinButton.isVisible =
            Vault.hasImportedRecoveryFile(this) ||
                (Vault.hasRecoveryFile(this) && !Vault.hasLocalKeyMaterial())
        binding.restoreBackupPinButton.isEnabled = !restoreRunning

        val recoveryCount = SecurityStore.recoveryQuestions(this).size
        binding.recoveryQuestionsButton.isVisible = hasPin
        binding.recoveryQuestionsStatus.isVisible = hasPin
        binding.recoveryQuestionsStatus.text = if (recoveryCount > 0) {
            getString(R.string.recovery_questions_status_count, recoveryCount)
        } else {
            getString(R.string.recovery_questions_status_none)
        }
        binding.appLockSwitch.isEnabled = hasPin
        binding.appLockSwitch.isChecked = hasPin && SecurityStore.isAppLockEnabled(this)
        moduleSwitches.forEach { (module, switch) ->
            switch.isEnabled = hasPin
            switch.isChecked = hasPin && SecurityStore.isModuleLocked(this, module)
        }
        trashSwitches.forEach { (module, switch) ->
            switch.isEnabled = hasPin && !trashChangeRunning
            switch.isChecked = hasPin && SecurityStore.isTrashEncrypted(this, module)
        }
        updatingUi = false
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
        val cardColor = AppearanceCards.cardColor(this)
        val stroke = AppearanceCards.borderColor(this)
        val content = AppearanceCards.contentColor(this)
        val secondary = AppearanceCards.mutedContentColor(this)

        listOf(
            binding.pinCard,
            binding.appLockCard,
            binding.modulesCard,
            binding.trashCard
        ).forEach { card ->
            card.setCardBackgroundColor(cardColor)
            card.setStrokeColor(stroke)
        }
        listOf(
            binding.pinTitle,
            binding.appLockTitle,
            binding.modulesTitle,
            binding.trashTitle
        ).forEach { text -> text.setTextColor(content) }
        listOf(
            binding.securityPinStatus,
            binding.appLockHint,
            binding.modulesHint,
            binding.trashHint,
            binding.recoveryQuestionsStatus
        ).forEach { text -> text.setTextColor(secondary) }
        binding.recoveryQuestionsButton.setTextColor(
            AppearanceColors.themeColor(this)
        )
    }

    override fun onDestroy() {
        if (!isChangingConfigurations) {
            SecuritySession.clearPasswordSettingsUnlocked()
        }
        super.onDestroy()
    }

    private fun toast(messageRes: Int) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
