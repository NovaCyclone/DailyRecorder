package com.example.dailyrecorder

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.widget.Toast
import com.example.dailyrecorder.data.DiaryRepository
import com.example.dailyrecorder.data.LongNoteRepository
import com.example.dailyrecorder.data.TrashStore
import com.example.dailyrecorder.databinding.ActivityEditTrashBinding
import com.example.dailyrecorder.security.SecurityModule
import com.example.dailyrecorder.security.SecurityStore
import com.example.dailyrecorder.security.SecurityWork
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.ThemePalette
import com.example.dailyrecorder.ui.ThemeUi

/**
 * The edit page of the "最近删除" category. Its editable property is whether
 * the deleted items are encrypted at rest (which also requires the PIN to
 * enter the list). The retention period is shown but fixed by [TrashStore].
 */
class EditTrashActivity : BaseActivity() {

    companion object {
        private const val EXTRA_MODULE = "extra_trash_module"

        fun open(context: Context, module: String) {
            val intent = Intent(context, EditTrashActivity::class.java).apply {
                putExtra(EXTRA_MODULE, module)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityEditTrashBinding
    private var module = TrashActivity.MODULE_DIARY
    private var saving = false

    val trashSecurityModule: SecurityModule
        get() = if (module == TrashActivity.MODULE_LONG_NOTE) {
            SecurityModule.LONG_NOTE
        } else {
            SecurityModule.DIARY
        }

    fun requiresTrashPin(): Boolean = TrashActivity.requiresPin(this, module)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        module = intent.getStringExtra(EXTRA_MODULE)
            ?.takeIf { value -> value == TrashActivity.MODULE_LONG_NOTE }
            ?: TrashActivity.MODULE_DIARY
        binding = ActivityEditTrashBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)

        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.title = getString(R.string.trash_edit_title)
        binding.toolbar.subtitle = getString(
            if (module == TrashActivity.MODULE_LONG_NOTE) {
                R.string.long_note_title
            } else {
                R.string.diary_title
            }
        )

        binding.encryptSwitch.isChecked =
            SecurityStore.isTrashEncrypted(this, trashSecurityModule)
        binding.encryptSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked && !SecurityStore.hasPin(this)) {
                binding.encryptSwitch.isChecked = false
                Toast.makeText(this, R.string.security_trash_need_pin, Toast.LENGTH_SHORT).show()
            }
        }
        binding.retentionText.text = getString(
            R.string.trash_edit_retention,
            TrashStore.RETENTION_DAYS
        )
        binding.saveButton.setOnClickListener { save() }

        applyAppearance()
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || isDestroyed) return
        applyAppearance()
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
    }

    private fun save() {
        if (saving) return
        val encrypted = binding.encryptSwitch.isChecked
        if (encrypted == SecurityStore.isTrashEncrypted(this, trashSecurityModule)) {
            finish()
            return
        }
        if (encrypted && !SecurityStore.hasPin(this)) {
            Toast.makeText(this, R.string.security_trash_need_pin, Toast.LENGTH_SHORT).show()
            return
        }

        saving = true
        binding.saveButton.isEnabled = false
        binding.encryptSwitch.isEnabled = false
        val context = applicationContext
        SecurityWork.run(task = {
            if (module == TrashActivity.MODULE_LONG_NOTE) {
                LongNoteRepository.from(context).migrateTrashEncryption(encrypted)
            } else {
                DiaryRepository.from(context).migrateTrashEncryption(encrypted)
            }
        }) result@{ result ->
            saving = false
            if (isFinishing || isDestroyed) return@result
            binding.saveButton.isEnabled = true
            binding.encryptSwitch.isEnabled = true
            if (result.getOrDefault(false)) {
                SecurityStore.setTrashEncrypted(context, trashSecurityModule, encrypted)
                Toast.makeText(
                    this,
                    if (encrypted) R.string.security_trash_enabled
                    else R.string.security_trash_disabled,
                    Toast.LENGTH_SHORT
                ).show()
                finish()
            } else {
                Toast.makeText(
                    this,
                    R.string.security_trash_change_failed,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
        val cardColor = AppearanceCards.cardColor(this)
        val border = AppearanceCards.borderColor(this)
        val content = AppearanceCards.contentColor(this)
        val secondary = AppearanceCards.mutedContentColor(this)
        binding.encryptCard.setCardBackgroundColor(cardColor)
        binding.encryptCard.setStrokeColor(border)
        binding.encryptLabel.setTextColor(content)
        binding.encryptHint.setTextColor(secondary)
        binding.retentionText.setTextColor(secondary)
        val theme = AppearanceColors.themeColor(this)
        binding.saveButton.backgroundTintList = ColorStateList.valueOf(theme)
        binding.saveButton.setTextColor(ThemePalette.contrastOn(theme))
    }
}
