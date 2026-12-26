package com.example.dailyrecorder

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.example.dailyrecorder.data.WidgetColorStore
import com.example.dailyrecorder.databinding.ActivityWidgetSettingsBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.ColorPickerDialog
import com.example.dailyrecorder.ui.ThemePalette
import com.example.dailyrecorder.ui.ThemeUi
import com.example.dailyrecorder.ui.WidgetPalette
import com.example.dailyrecorder.widget.ScheduleWidgetUpdater
import kotlin.math.roundToInt

/** Chooses the card color shared by every schedule widget style. */
class WidgetSettingsActivity : BaseActivity() {

    private lateinit var binding: ActivityWidgetSettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityWidgetSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)

        setupToolbar()
        applyAppearance()
        applyWidgetColor()
        rebuildColorSection()

        binding.customColorButton.setOnClickListener {
            ColorPickerDialog.show(
                this,
                WidgetColorStore.color(this),
                R.string.widget_settings_color_picker_title
            ) { color -> applySelectedColor(color) }
        }
        binding.resetColorButton.setOnClickListener {
            WidgetColorStore.reset(this)
            applyWidgetColor()
            rebuildColorSection()
            refreshWidgets()
        }
        binding.transparencySwitch.isChecked = !WidgetColorStore.isOpaque(this)
        binding.transparencySwitch.setOnCheckedChangeListener { _, transparent ->
            WidgetColorStore.setOpaque(this, !transparent)
            applyWidgetColor()
            refreshWidgets()
        }
    }

    override fun onResume() {
        super.onResume()
        applyAppearance()
        applyWidgetColor()
        rebuildColorSection()
        BackgroundUi.applyEditorBackground(this, binding.backgroundImage, binding.backgroundScrim)
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)

        val titleColor = AppearanceColors.subtitleColor(this)
        listOf(
            binding.previewTitle,
            binding.colorTitle,
            binding.transparencyTitle
        ).forEach { title ->
            title.setTextColor(titleColor)
        }
        binding.transparencySwitch.setTextColor(AppearanceCards.contentColor(this))

        val themeColor = AppearanceColors.themeColor(this)
        val tint = ColorStateList.valueOf(themeColor)
        val ripple = ColorStateList.valueOf(
            ColorUtils.setAlphaComponent(themeColor, 0x33)
        )
        listOf(binding.customColorButton, binding.resetColorButton).forEach { button ->
            button.strokeColor = tint
            button.setTextColor(tint)
            button.rippleColor = ripple
        }
    }

    /** Colors the preview exactly like the rendered home-screen widget. */
    private fun applyWidgetColor() {
        val color = WidgetColorStore.color(this)
        val content = ThemePalette.contrastOn(color)
        val secondary = ColorUtils.setAlphaComponent(content, 0xC0)
        val divider = ColorUtils.setAlphaComponent(content, 0x24)

        binding.previewCard.setCardBackgroundColor(WidgetColorStore.displayColor(this))
        binding.previewCard.setStrokeColor(divider)

        binding.previewHeader.setTextColor(secondary)
        listOf(
            binding.previewTitle1,
            binding.previewTitle2,
            binding.previewTitle3
        ).forEach { title -> title.setTextColor(content) }
        listOf(
            binding.previewTime1,
            binding.previewTime2,
            binding.previewTime3
        ).forEach { time -> time.setTextColor(secondary) }
        listOf(
            binding.previewBar1,
            binding.previewBar2,
            binding.previewBar3
        ).forEach { bar -> bar.setBackgroundColor(AppearanceColors.themeColor(this)) }
    }

    private fun rebuildColorSection() {
        val current = WidgetColorStore.color(this)
        binding.colorGrid.removeAllViews()
        WidgetPalette.COMMON_COLORS.forEach { color ->
            binding.colorGrid.addView(
                createColorSwatch(
                    color = color,
                    selected = color == current,
                    onSelected = { selected -> applySelectedColor(selected) }
                )
            )
        }
        binding.currentColorSwatch.background = circleDrawable(current)
        binding.currentColorHex.text = ThemePalette.hex(current)
    }

    private fun applySelectedColor(color: Int) {
        WidgetColorStore.save(this, color)
        applyWidgetColor()
        rebuildColorSection()
        refreshWidgets()
    }

    private fun refreshWidgets() {
        ScheduleWidgetUpdater.updateAll(this)
    }

    private fun createColorSwatch(
        color: Int,
        selected: Boolean,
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
            contentDescription = getString(
                R.string.widget_settings_color_swatch,
                ThemePalette.hex(color)
            )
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

    private fun circleDrawable(color: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(dp(1), AppearanceCards.borderColor(this@WidgetSettingsActivity))
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()
}
