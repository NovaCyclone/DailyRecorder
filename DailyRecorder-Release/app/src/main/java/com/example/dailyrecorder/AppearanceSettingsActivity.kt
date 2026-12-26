package com.example.dailyrecorder

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import com.example.dailyrecorder.data.AlternativeDarkColorStore
import com.example.dailyrecorder.data.AlternativeLightColorStore
import com.example.dailyrecorder.data.BackgroundStore
import com.example.dailyrecorder.data.BorderColorStore
import com.example.dailyrecorder.data.BitmapDecoder
import com.example.dailyrecorder.data.CardStyleStore
import com.example.dailyrecorder.data.EditorBackgroundStore
import com.example.dailyrecorder.data.MonetColorExtractor
import com.example.dailyrecorder.data.MonetPaletteStore
import com.example.dailyrecorder.data.PreviewColorStore
import com.example.dailyrecorder.data.SubtitleColorStore
import com.example.dailyrecorder.data.ThemeColorStore
import com.example.dailyrecorder.databinding.ActivityAppearanceSettingsBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.AppearancePalette
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.ColorPickerDialog
import com.example.dailyrecorder.ui.CropDialog
import com.example.dailyrecorder.ui.MutedTextStyler
import com.example.dailyrecorder.ui.ThemeModeHelper
import com.example.dailyrecorder.ui.ThemePalette
import com.example.dailyrecorder.ui.ThemeUi
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.roundToInt

class AppearanceSettingsActivity : BaseActivity() {

    private lateinit var binding: ActivityAppearanceSettingsBinding
    private var monetRunning = false

    private val backgroundPicker = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            loadBackgroundSource(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAppearanceSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)

        setupToolbar()
        applyAppearance()
        refreshBackgroundPreview()
        rebuildAllColorSections()
        syncTransparencySwitch()
        syncEditorBackgroundSwitch()

        binding.selectBackgroundButton.setOnClickListener {
            backgroundPicker.launch("image/*")
        }
        binding.clearBackgroundButton.setOnClickListener {
            confirmClearBackground()
        }
        binding.monetButton.setOnClickListener {
            runMonetExtraction()
        }
        binding.customColorButton.setOnClickListener {
            ColorPickerDialog.show(this, ThemeColorStore.color(this)) { color ->
                applyThemeColor(color)
            }
        }
        binding.previewCustomColorButton.setOnClickListener {
            ColorPickerDialog.show(
                this,
                PreviewColorStore.color(this),
                R.string.preview_color_picker_title
            ) { color ->
                applyPreviewColor(color)
            }
        }
        binding.borderCustomColorButton.setOnClickListener {
            ColorPickerDialog.show(
                this,
                BorderColorStore.color(this),
                R.string.border_color_picker_title
            ) { color ->
                applyBorderColor(color)
            }
        }
        binding.subtitleCustomColorButton.setOnClickListener {
            ColorPickerDialog.show(
                this,
                SubtitleColorStore.color(this),
                R.string.subtitle_color_picker_title
            ) { color ->
                applySubtitleColor(color)
            }
        }
        binding.lightAltCustomColorButton.setOnClickListener {
            ColorPickerDialog.show(
                this,
                AlternativeLightColorStore.color(this),
                R.string.light_alt_color_picker_title
            ) { color ->
                applyLightAltColor(color)
            }
        }
        binding.darkAltCustomColorButton.setOnClickListener {
            ColorPickerDialog.show(
                this,
                AlternativeDarkColorStore.color(this),
                R.string.dark_alt_color_picker_title
            ) { color ->
                applyDarkAltColor(color)
            }
        }
        binding.transparencySwitch.setOnCheckedChangeListener { _, checked ->
            CardStyleStore.setOpaque(this, checked)
            applyCardSurfaceStyles()
        }
        binding.editorBackgroundSwitch.setOnCheckedChangeListener { _, checked ->
            onEditorBackgroundChanged(checked)
        }
        binding.themeModeCard.setOnClickListener {
            showThemeModeDialog()
        }
    }

    override fun onResume() {
        super.onResume()
        applyAppearance()
        BackgroundUi.applyEditorBackground(this, binding.backgroundImage, binding.backgroundScrim)
        refreshBackgroundPreview()
        rebuildAllColorSections()
        syncTransparencySwitch()
        syncEditorBackgroundSwitch()
        updateThemeModeSubtitle()
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)

        val subtitle = AppearanceCards.subtitleColor(this)
        listOf(
            binding.backgroundTitle,
            binding.themeTitle,
            binding.cardColorTitle,
            binding.transparencyTitle,
            binding.editorBackgroundTitle,
            binding.borderColorTitle,
            binding.subtitleColorTitle,
            binding.lightAltColorTitle,
            binding.darkAltColorTitle
        ).forEach { title -> title.setTextColor(subtitle) }

        styleButtons(AppearanceColors.themeColor(this))
        applyCardSurfaceStyles()
    }

    /** Colors the appearance buttons with the selected theme color. */
    private fun styleButtons(themeColor: Int) {
        val contrast = ThemePalette.contrastOn(themeColor)
        val tint = enabledStateList(themeColor)
        val contrastTint = enabledStateList(contrast)
        val contrastRipple = ColorStateList.valueOf(
            ColorUtils.setAlphaComponent(contrast, 0x33)
        )

        listOf(
            binding.selectBackgroundButton,
            binding.clearBackgroundButton,
            binding.monetButton
        ).forEach { button ->
            button.backgroundTintList = tint
            button.setTextColor(contrastTint)
            button.rippleColor = contrastRipple
        }

        val themeRipple = ColorStateList.valueOf(
            ColorUtils.setAlphaComponent(themeColor, 0x33)
        )
        listOf(
            binding.customColorButton,
            binding.previewCustomColorButton,
            binding.borderCustomColorButton,
            binding.subtitleCustomColorButton,
            binding.lightAltCustomColorButton,
            binding.darkAltCustomColorButton
        ).forEach { button ->
            button.strokeColor = tint
            button.setTextColor(tint)
            button.rippleColor = themeRipple
        }
    }

    /** Keeps the disabled state visibly dimmed for the themed buttons. */
    private fun enabledStateList(color: Int): ColorStateList = ColorStateList(
        arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
        intArrayOf(ColorUtils.setAlphaComponent(color, 0x66), color)
    )

    /** Applies the card color / border / opacity settings to this screen's cards. */
    private fun applyCardSurfaceStyles() {
        AppearanceCards.styleCard(binding.backgroundCard, this)
        AppearanceCards.styleCard(binding.previewSampleCard, this)
        AppearanceCards.styleCard(binding.transparencyCard, this)
        AppearanceCards.styleCard(binding.editorBackgroundCard, this)
        AppearanceCards.styleCard(binding.themeModeCard, this)

        val muted = AppearanceCards.mutedContentColor(this)
        binding.sampleDate.setTextColor(AppearanceCards.subtitleColor(this))
        binding.sampleTitle.setTextColor(AppearanceCards.contentColor(this))
        binding.sampleWordCount.setTextColor(muted)
        binding.themeModeTitle.setTextColor(AppearanceCards.contentColor(this))
        binding.themeModeSubtitle.setTextColor(muted)
        ImageViewCompat.setImageTintList(
            binding.themeModeChevron,
            ColorStateList.valueOf(muted)
        )
    }

    private fun updateThemeModeSubtitle() {
        binding.themeModeSubtitle.setText(ThemeModeHelper.current(this).labelRes)
    }

    private fun showThemeModeDialog() {
        val modes = ThemeModeHelper.Mode.values()
        val current = ThemeModeHelper.current(this)
        val labels = modes.map { mode -> getString(mode.labelRes) }.toTypedArray()
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.appearance_theme_mode_title)
            .setSingleChoiceItems(labels, modes.indexOf(current)) { choiceDialog, which ->
                choiceDialog.dismiss()
                val selected = modes[which]
                if (selected != current) {
                    ThemeModeHelper.setMode(this, selected)
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .create()
        dialog.setOnShowListener {
            ThemeUi.styleSingleChoiceCheckMarks(dialog, this)
        }
        dialog.show()
    }

    private fun syncTransparencySwitch() {
        val opaque = CardStyleStore.isOpaque(this)
        if (binding.transparencySwitch.isChecked != opaque) {
            binding.transparencySwitch.setOnCheckedChangeListener(null)
            binding.transparencySwitch.isChecked = opaque
            binding.transparencySwitch.setOnCheckedChangeListener { _, checked ->
                CardStyleStore.setOpaque(this, checked)
                applyCardSurfaceStyles()
            }
        }
    }

    private fun syncEditorBackgroundSwitch() {
        val enabled = EditorBackgroundStore.isEnabled(this)
        if (binding.editorBackgroundSwitch.isChecked != enabled) {
            binding.editorBackgroundSwitch.setOnCheckedChangeListener(null)
            binding.editorBackgroundSwitch.isChecked = enabled
            binding.editorBackgroundSwitch.setOnCheckedChangeListener { _, checked ->
                onEditorBackgroundChanged(checked)
            }
        }
    }

    /** Repaints this page right away when "背景图应用至编辑页" flips. */
    private fun onEditorBackgroundChanged(enabled: Boolean) {
        EditorBackgroundStore.setEnabled(this, enabled)
        BackgroundUi.applyEditorBackground(this, binding.backgroundImage, binding.backgroundScrim)
    }

    // ---------------------------------------------------------------------
    // Background picture
    // ---------------------------------------------------------------------

    private fun refreshBackgroundPreview() {
        val store = BackgroundStore.from(this)
        binding.clearBackgroundButton.isEnabled = store.exists()
        val bitmap = store.loadBitmap(1080, 1080)
        if (bitmap != null) {
            binding.backgroundPreview.setImageBitmap(bitmap)
            binding.backgroundPreview.isVisible = true
            binding.backgroundPlaceholder.isVisible = false
        } else {
            binding.backgroundPreview.setImageDrawable(null)
            binding.backgroundPreview.isVisible = false
            binding.backgroundPlaceholder.isVisible = true
        }
    }

    private fun loadBackgroundSource(uri: Uri) {
        Toast.makeText(this, R.string.background_loading, Toast.LENGTH_SHORT).show()
        Thread {
            val bitmap = BitmapDecoder.decodeUri(contentResolver, uri, 2560, 2560)
            runOnUiThread {
                if (isFinishing || isDestroyed) {
                    if (bitmap != null && !bitmap.isRecycled) bitmap.recycle()
                    return@runOnUiThread
                }
                if (bitmap == null) {
                    Toast.makeText(
                        this,
                        R.string.background_pick_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    CropDialog.show(this, bitmap) { cropped ->
                        saveBackground(cropped)
                    }
                }
            }
        }.start()
    }

    private fun saveBackground(bitmap: Bitmap) {
        val store = BackgroundStore.from(this)
        Thread {
            val saved = store.save(bitmap)
            if (!bitmap.isRecycled) bitmap.recycle()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (saved) {
                    refreshBackgroundPreview()
                    BackgroundUi.applyEditorBackground(this, binding.backgroundImage, binding.backgroundScrim)
                    Toast.makeText(this, R.string.background_saved, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(
                        this,
                        R.string.background_save_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }.start()
    }

    private fun confirmClearBackground() {
        if (!BackgroundStore.from(this).exists()) return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.background_remove_title)
            .setMessage(R.string.background_remove_message)
            .setPositiveButton(R.string.image_delete_confirm) { _, _ ->
                val cleared = BackgroundStore.from(this).clear()
                refreshBackgroundPreview()
                BackgroundUi.applyEditorBackground(this, binding.backgroundImage, binding.backgroundScrim)
                Toast.makeText(
                    this,
                    if (cleared) {
                        R.string.background_removed
                    } else {
                        R.string.background_remove_failed
                    },
                    Toast.LENGTH_SHORT
                ).show()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    // ---------------------------------------------------------------------
    // One-tap Monet color extraction
    // ---------------------------------------------------------------------

    private fun runMonetExtraction() {
        if (monetRunning) return
        val store = BackgroundStore.from(this)
        if (!store.exists()) {
            Toast.makeText(
                this,
                R.string.appearance_monet_no_background,
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        monetRunning = true
        binding.monetButton.isEnabled = false
        Toast.makeText(this, R.string.appearance_monet_loading, Toast.LENGTH_SHORT).show()

        Thread {
            val palette = runCatching {
                store.loadBitmap(1280, 1280)?.let { bitmap ->
                    try {
                        MonetColorExtractor.extract(bitmap)
                    } finally {
                        if (!bitmap.isRecycled) bitmap.recycle()
                    }
                }
            }.getOrNull()

            runOnUiThread {
                monetRunning = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                binding.monetButton.isEnabled = true
                if (palette == null) {
                    Toast.makeText(
                        this,
                        R.string.appearance_monet_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    MonetPaletteStore.save(this, palette)
                    rebuildAllColorSections()
                    Toast.makeText(
                        this,
                        R.string.appearance_monet_done,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }.start()
    }

    // ---------------------------------------------------------------------
    // Colors
    // ---------------------------------------------------------------------

    private fun rebuildAllColorSections() {
        rebuildThemeColorSection()
        rebuildCardColorSection()
        rebuildBorderColorSection()
        rebuildSubtitleColorSection()
        rebuildLightAltColorSection()
        rebuildDarkAltColorSection()
    }

    private fun rebuildThemeColorSection() {
        val current = ThemeColorStore.color(this)
        binding.colorGrid.removeAllViews()
        AppearancePalette.themeColors(this).forEach { color ->
            binding.colorGrid.addView(
                createColorSwatch(
                    color = color,
                    selected = color == current,
                    descriptionRes = R.string.theme_color_swatch,
                    onSelected = { selected -> applyThemeColor(selected) }
                )
            )
        }
        binding.customColorPreview.background = circleDrawable(current)
        binding.currentColorHex.text = ThemePalette.hex(current)
    }

    private fun rebuildCardColorSection() {
        val current = PreviewColorStore.color(this)
        binding.previewColorGrid.removeAllViews()
        AppearancePalette.cardColors(this).forEach { color ->
            binding.previewColorGrid.addView(
                createColorSwatch(
                    color = color,
                    selected = color == current,
                    descriptionRes = R.string.preview_color_swatch,
                    onSelected = { selected -> applyPreviewColor(selected) }
                )
            )
        }
        binding.previewColorSwatch.background = circleDrawable(current)
        binding.previewColorHex.text = ThemePalette.hex(current)
    }

    private fun rebuildBorderColorSection() {
        val current = BorderColorStore.color(this)
        binding.borderColorGrid.removeAllViews()
        AppearancePalette.borderColors(this).forEach { color ->
            binding.borderColorGrid.addView(
                createColorSwatch(
                    color = color,
                    selected = color == current,
                    descriptionRes = R.string.border_color_swatch,
                    onSelected = { selected -> applyBorderColor(selected) }
                )
            )
        }
        binding.borderColorSwatch.background = circleDrawable(current)
        binding.borderColorHex.text = ThemePalette.hex(current)
    }

    private fun rebuildSubtitleColorSection() {
        val current = SubtitleColorStore.color(this)
        binding.subtitleColorGrid.removeAllViews()
        AppearancePalette.subtitleColors(this).forEach { color ->
            binding.subtitleColorGrid.addView(
                createColorSwatch(
                    color = color,
                    selected = color == current,
                    descriptionRes = R.string.subtitle_color_swatch,
                    onSelected = { selected -> applySubtitleColor(selected) }
                )
            )
        }
        binding.subtitleColorSwatch.background = circleDrawable(current)
        binding.subtitleColorHex.text = ThemePalette.hex(current)
    }

    private fun rebuildLightAltColorSection() {
        val current = AlternativeLightColorStore.color(this)
        binding.lightAltColorGrid.removeAllViews()
        AppearancePalette.lightColors(this).forEach { color ->
            binding.lightAltColorGrid.addView(
                createColorSwatch(
                    color = color,
                    selected = color == current,
                    descriptionRes = R.string.light_alt_color_swatch,
                    onSelected = { selected -> applyLightAltColor(selected) }
                )
            )
        }
        binding.lightAltColorSwatch.background = circleDrawable(current)
        binding.lightAltColorHex.text = ThemePalette.hex(current)
    }

    private fun rebuildDarkAltColorSection() {
        val current = AlternativeDarkColorStore.color(this)
        binding.darkAltColorGrid.removeAllViews()
        AppearancePalette.darkColors(this).forEach { color ->
            binding.darkAltColorGrid.addView(
                createColorSwatch(
                    color = color,
                    selected = color == current,
                    descriptionRes = R.string.dark_alt_color_swatch,
                    onSelected = { selected -> applyDarkAltColor(selected) }
                )
            )
        }
        binding.darkAltColorSwatch.background = circleDrawable(current)
        binding.darkAltColorHex.text = ThemePalette.hex(current)
    }

    private fun createColorSwatch(
        color: Int,
        selected: Boolean,
        descriptionRes: Int,
        onSelected: (Int) -> Unit
    ): FrameLayout {
        val size = dp(44)
        val cell = FrameLayout(this).apply {
            layoutParams = GridLayout.LayoutParams().apply {
                width = size
                height = size
                setMargins(dp(4), dp(4), dp(4), dp(4))
            }
            isClickable = true
            isFocusable = true
            contentDescription = getString(descriptionRes, ThemePalette.hex(color))
            setOnClickListener { onSelected(color) }
        }

        val circle = android.view.View(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER)
            background = circleDrawable(color)
        }
        cell.addView(circle)

        if (selected) {
            val check = TextView(this).apply {
                text = "✓"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ThemePalette.contrastOn(color))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            }
            cell.addView(check)
        }
        return cell
    }

    private fun applyThemeColor(color: Int) {
        ThemeColorStore.save(this, color)
        applyAppearance()
        rebuildThemeColorSection()
    }

    private fun applyPreviewColor(color: Int) {
        PreviewColorStore.save(this, color)
        rebuildCardColorSection()
        applyCardSurfaceStyles()
    }

    private fun applyBorderColor(color: Int) {
        BorderColorStore.save(this, color)
        rebuildBorderColorSection()
        applyCardSurfaceStyles()
    }

    private fun applySubtitleColor(color: Int) {
        SubtitleColorStore.save(this, color)
        rebuildSubtitleColorSection()
        applyAppearance()
    }

    private fun applyLightAltColor(color: Int) {
        AlternativeLightColorStore.save(this, color)
        rebuildLightAltColorSection()
    }

    private fun applyDarkAltColor(color: Int) {
        AlternativeDarkColorStore.save(this, color)
        rebuildDarkAltColorSection()
        applyCardSurfaceStyles()
        MutedTextStyler.refresh(binding.root, this)
    }

    private fun circleDrawable(color: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(dp(1), AppearanceCards.borderColor(this@AppearanceSettingsActivity))
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()
}
