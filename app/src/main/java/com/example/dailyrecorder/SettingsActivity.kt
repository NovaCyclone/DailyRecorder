package com.example.dailyrecorder

import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import com.example.dailyrecorder.alarm.ScheduleAlarmScheduler
import com.example.dailyrecorder.data.BackupManager
import com.example.dailyrecorder.data.GuidanceStore
import com.example.dailyrecorder.data.PlaintextBackupExporter
import com.example.dailyrecorder.data.PresetFortunes
import com.example.dailyrecorder.databinding.ActivitySettingsBinding
import com.example.dailyrecorder.databinding.DialogImportModeBinding
import com.example.dailyrecorder.security.SecuritySession
import com.example.dailyrecorder.security.SecurityStore
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.HomeGridMode
import com.example.dailyrecorder.ui.LanguageHelper
import com.example.dailyrecorder.ui.PinDialog
import com.example.dailyrecorder.ui.ThemeUi
import com.example.dailyrecorder.widget.ScheduleWidgetUpdater
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.io.InputStream

class SettingsActivity : BaseActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private var backupRunning = false
    private var pendingExportMode = PlaintextBackupExporter.Choice.ENCRYPTED

    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            performExport(uri, pendingExportMode)
        }
    }

    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            confirmImport(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)

        setupToolbar()
        reorderSettingsRows()
        // A preset APK exported from 自定义抽签 must not expose the editor.
        binding.customFortuneRow.isVisible = !PresetFortunes.isPreset(this)
        applyAppearance()
        updateHomeLayoutAvailability()

        binding.appearanceRow.setOnClickListener {
            startActivity(Intent(this, AppearanceSettingsActivity::class.java))
        }
        binding.securityRow.setOnClickListener {
            openPasswordSettings()
        }
        binding.widgetSettingsRow.setOnClickListener {
            startActivity(Intent(this, WidgetSettingsActivity::class.java))
        }
        binding.homeLayoutRow.setOnClickListener {
            if (HomeGridMode.isAdaptive(this)) {
                Toast.makeText(this, R.string.home_layout_unavailable, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            startActivity(Intent(this, HomeLayoutActivity::class.java))
        }
        binding.customFortuneRow.setOnClickListener {
            startActivity(Intent(this, CustomFortuneActivity::class.java))
        }
        binding.languageRow.setOnClickListener {
            showLanguageDialog()
        }
        binding.backupRow.setOnClickListener {
            showBackupDialog()
        }
        binding.clearDataRow.setOnClickListener {
            showClearDataDialog()
        }
        binding.tutorialRow.setOnClickListener {
            openTutorial()
        }
        updateLanguageSubtitle()
        updateSecuritySubtitle()
    }

    override fun onResume() {
        super.onResume()
        applyAppearance()
        updateLanguageSubtitle()
        updateSecuritySubtitle()
        updateHomeLayoutAvailability()
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
    }

    private fun openPasswordSettings() {
        if (!SecurityStore.hasPin(this) || SecuritySession.isPasswordSettingsUnlocked()) {
            startActivity(Intent(this, PasswordSettingsActivity::class.java))
            return
        }
        // A PIN exists: verify it before showing the password-management page.
        PinDialog.requestVerify(this) {
            SecuritySession.markPasswordSettingsUnlocked()
            startActivity(Intent(this, PasswordSettingsActivity::class.java))
        }
    }

    private fun updateHomeLayoutAvailability() {
        val adaptive = HomeGridMode.isAdaptive(this)
        binding.homeLayoutRow.isEnabled = !adaptive
        binding.homeLayoutRow.alpha = if (adaptive) 0.5f else 1f
        binding.homeLayoutSubtitle.setText(
            if (adaptive) R.string.home_layout_unavailable
            else R.string.settings_home_layout_subtitle
        )
    }

    private fun updateSecuritySubtitle() {
        binding.securitySubtitle.setText(
            if (SecurityStore.hasPin(this)) {
                R.string.settings_security_subtitle_on
            } else {
                R.string.settings_security_subtitle_off
            }
        )
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)

        val cardColor = AppearanceCards.cardColor(this)
        val stroke = AppearanceCards.borderColor(this)
        val content = AppearanceCards.contentColor(this)
        val secondary = AppearanceCards.mutedContentColor(this)
        val muted = ColorUtils.setAlphaComponent(content, 0x99)
        val ripple = ColorStateList.valueOf(ColorUtils.setAlphaComponent(content, 0x33))

        listOf(
            binding.appearanceRow,
            binding.securityRow,
            binding.widgetSettingsRow,
            binding.homeLayoutRow,
            binding.customFortuneRow,
            binding.languageRow,
            binding.backupRow,
            binding.clearDataRow,
            binding.tutorialRow
        ).forEach { card ->
            card.setCardBackgroundColor(cardColor)
            card.setStrokeColor(stroke)
            card.setRippleColor(ripple)
        }

        binding.appearanceTitle.setTextColor(content)
        binding.appearanceSubtitle.setTextColor(secondary)
        binding.securityTitle.setTextColor(content)
        binding.securitySubtitle.setTextColor(secondary)
        binding.widgetSettingsTitle.setTextColor(content)
        binding.widgetSettingsSubtitle.setTextColor(secondary)
        binding.homeLayoutTitle.setTextColor(content)
        binding.homeLayoutSubtitle.setTextColor(secondary)
        binding.customFortuneTitle.setTextColor(content)
        binding.customFortuneSubtitle.setTextColor(secondary)
        binding.languageTitle.setTextColor(content)
        binding.languageSubtitle.setTextColor(secondary)
        binding.backupTitle.setTextColor(content)
        binding.backupSubtitle.setTextColor(secondary)
        binding.clearDataTitle.setTextColor(content)
        binding.clearDataSubtitle.setTextColor(secondary)
        binding.tutorialTitle.setTextColor(content)
        binding.tutorialSubtitle.setTextColor(secondary)

        ImageViewCompat.setImageTintList(
            binding.appearanceChevron,
            ColorStateList.valueOf(muted)
        )
        ImageViewCompat.setImageTintList(
            binding.securityChevron,
            ColorStateList.valueOf(muted)
        )
        ImageViewCompat.setImageTintList(
            binding.widgetSettingsChevron,
            ColorStateList.valueOf(muted)
        )
        ImageViewCompat.setImageTintList(
            binding.homeLayoutChevron,
            ColorStateList.valueOf(muted)
        )
        ImageViewCompat.setImageTintList(
            binding.customFortuneChevron,
            ColorStateList.valueOf(muted)
        )
        ImageViewCompat.setImageTintList(
            binding.languageChevron,
            ColorStateList.valueOf(muted)
        )
        ImageViewCompat.setImageTintList(
            binding.backupChevron,
            ColorStateList.valueOf(muted)
        )
        ImageViewCompat.setImageTintList(
            binding.clearDataChevron,
            ColorStateList.valueOf(muted)
        )
        ImageViewCompat.setImageTintList(
            binding.tutorialChevron,
            ColorStateList.valueOf(muted)
        )
    }

    private fun reorderSettingsRows() {
        val order = listOf(
            binding.appearanceRow,
            binding.securityRow,
            binding.widgetSettingsRow,
            binding.homeLayoutRow,
            binding.customFortuneRow,
            binding.languageRow,
            binding.backupRow,
            binding.clearDataRow,
            binding.tutorialRow
        )
        val parent = binding.settingsList
        order.forEach { row ->
            parent.removeView(row)
            parent.addView(row)
        }
    }

    private fun updateLanguageSubtitle() {
        binding.languageSubtitle.setText(
            if (LanguageHelper.currentLanguage(this) == LanguageHelper.ENGLISH) {
                R.string.language_english
            } else {
                R.string.language_chinese
            }
        )
    }

    private fun showLanguageDialog() {
        val current = LanguageHelper.currentLanguage(this)
        val options = arrayOf(
            getString(R.string.language_chinese),
            getString(R.string.language_english)
        )
        val checked = if (current == LanguageHelper.ENGLISH) 1 else 0
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.language_dialog_title)
            .setSingleChoiceItems(options, checked) { dialog, which ->
                dialog.dismiss()
                val target = if (which == 0) {
                    LanguageHelper.CHINESE
                } else {
                    LanguageHelper.ENGLISH
                }
                if (target != current) {
                    LanguageHelper.applyLanguage(target)
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun showClearDataDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.clear_data_dialog_title)
            .setMessage(R.string.clear_data_dialog_message)
            .setPositiveButton(R.string.clear_data_confirm) { _, _ ->
                clearData()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun clearData() {
        if (backupRunning) {
            toast(R.string.backup_running)
            return
        }
        backupRunning = true
        Thread {
            val success = BackupManager.clearData(this)
            runOnUiThread {
                backupRunning = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (success) {
                    ScheduleAlarmScheduler.sync(this)
                    ScheduleWidgetUpdater.updateAll(this)
                }
                toast(
                    if (success) R.string.clear_data_success
                    else R.string.clear_data_failed
                )
            }
        }.start()
    }

    private fun showBackupDialog() {
        val options = arrayOf(
            getString(R.string.backup_export_option),
            getString(R.string.backup_import_option)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.backup_dialog_title)
            .setItems(options) { _, which ->
                if (backupRunning) {
                    toast(R.string.backup_running)
                    return@setItems
                }
                if (which == 0) {
                    requestExport()
                } else {
                    importBackupLauncher.launch(
                        arrayOf(
                            "application/zip",
                            "application/x-zip-compressed",
                            "application/octet-stream",
                            "*/*"
                        )
                    )
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun confirmImport(uri: Uri) {
        val view = DialogImportModeBinding.inflate(layoutInflater)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.backup_import_mode_title)
            .setView(view.root)
            .setNegativeButton(R.string.dialog_cancel, null)
            .create()

        view.overwriteButton.setOnClickListener {
            dialog.dismiss()
            performImport(uri, BackupManager.ImportMode.OVERWRITE)
        }
        view.mergeButton.setOnClickListener {
            dialog.dismiss()
            checkMergeTrash(uri)
        }
        dialog.show()
    }

    private fun requestExport() {
        if (!PlaintextBackupExporter.hasProtectedFiles(this)) {
            launchExport(PlaintextBackupExporter.Choice.ENCRYPTED)
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.backup_export_security_title)
            .setMessage(R.string.backup_export_security_message)
            .setPositiveButton(R.string.backup_export_encrypted) { _, _ ->
                launchExport(PlaintextBackupExporter.Choice.ENCRYPTED)
            }
            .setNegativeButton(R.string.backup_export_plaintext) { _, _ ->
                launchExport(PlaintextBackupExporter.Choice.PLAINTEXT)
            }
            .setNeutralButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun launchExport(mode: PlaintextBackupExporter.Choice) {
        pendingExportMode = mode
        exportBackupLauncher.launch(BackupManager.defaultFileName())
    }

    private fun performExport(uri: Uri, mode: PlaintextBackupExporter.Choice) {
        if (backupRunning) {
            toast(R.string.backup_running)
            return
        }
        backupRunning = true
        toast(R.string.backup_exporting)
        Thread {
            val success = runCatching {
                contentResolver.openOutputStream(uri)?.use { output ->
                    when (mode) {
                        PlaintextBackupExporter.Choice.ENCRYPTED ->
                            BackupManager.export(this, output)
                        PlaintextBackupExporter.Choice.PLAINTEXT ->
                            PlaintextBackupExporter.export(this, output)
                    }
                } ?: false
            }.getOrDefault(false)

            runOnUiThread {
                backupRunning = false
                if (!isFinishing && !isDestroyed) {
                    toast(
                        if (success) R.string.backup_exported
                        else R.string.backup_export_failed
                    )
                }
            }
        }.start()
    }

    private fun checkMergeTrash(uri: Uri) {
        if (backupRunning) {
            toast(R.string.backup_running)
            return
        }
        backupRunning = true
        Thread {
            val hasTrash = runCatching {
                openBackupInput(uri)?.use { input ->
                    BackupManager.containsRecentlyDeleted(input)
                } ?: false
            }.getOrDefault(false)
            runOnUiThread {
                backupRunning = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (hasTrash) {
                    confirmMergeWithTrash(uri)
                } else {
                    performImport(uri, BackupManager.ImportMode.MERGE)
                }
            }
        }.start()
    }

    private fun confirmMergeWithTrash(uri: Uri) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.backup_merge_trash_title)
            .setMessage(R.string.backup_merge_trash_message)
            .setNegativeButton(R.string.backup_merge_trash_cancel, null)
            .setPositiveButton(R.string.backup_merge_trash_continue) { _, _ ->
                performImport(uri, BackupManager.ImportMode.MERGE)
            }
            .show()
    }

    /**
     * Opens the picked backup file. Some third-party file pickers (for example
     * ZArchiver) return a provider URI whose provider is not registered for the
     * receiving app, so ContentResolver cannot open it. Their URI still carries
     * the real shared-storage path, which this app can read directly.
     */
    private fun openBackupInput(uri: Uri): InputStream? {
        val fromProvider = runCatching { contentResolver.openInputStream(uri) }.getOrNull()
        if (fromProvider != null) return fromProvider
        val path = uri.path?.let { value -> Uri.decode(value) } ?: return null
        val file = runCatching { File(path) }.getOrNull() ?: return null
        if (!file.isFile || !file.canRead()) return null
        return runCatching { file.inputStream() }.getOrNull()
    }

    private fun performImport(uri: Uri, mode: BackupManager.ImportMode) {
        if (backupRunning) {
            toast(R.string.backup_running)
            return
        }
        backupRunning = true
        toast(R.string.backup_importing)
        Thread {
            val result = runCatching {
                openBackupInput(uri)?.use { input ->
                    BackupManager.importBackup(this, input, mode)
                } ?: BackupManager.ImportResult.FAILED
            }.getOrDefault(BackupManager.ImportResult.FAILED)

            runOnUiThread {
                backupRunning = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                when (result) {
                    BackupManager.ImportResult.SUCCESS -> {
                        ScheduleAlarmScheduler.sync(this)
                        ScheduleWidgetUpdater.updateAll(this)
                        toast(R.string.backup_imported)
                    }
                    BackupManager.ImportResult.EMPTY -> toast(R.string.backup_import_empty)
                    BackupManager.ImportResult.FAILED -> toast(R.string.backup_import_failed)
                }
            }
        }.start()
    }

    private fun toast(messageRes: Int) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show()
    }

    private fun openTutorial() {
        val file = GuidanceStore.from(this).ensure()
        if (file == null) {
            Toast.makeText(this, R.string.guidance_failed, Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(Intent(this, TutorialActivity::class.java))
    }
}
