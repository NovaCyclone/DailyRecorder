package com.example.dailyrecorder.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.example.dailyrecorder.R
import kotlin.math.min

/**
 * A small HSV color picker: a saturation/value square plus a hue bar.
 * Dragging the square or the bar updates [color] and calls [onColorChanged].
 */
class ColorPickerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private companion object {
        const val TARGET_NONE = 0
        const val TARGET_SV = 1
        const val TARGET_HUE = 2
    }

    private val svRect = RectF()
    private val hueRect = RectF()

    private val svPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val huePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val indicatorFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val indicatorStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF333333.toInt()
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
    }

    private val hsv = FloatArray(3)
    private val hueColors = intArrayOf(
        Color.RED,
        Color.YELLOW,
        Color.GREEN,
        Color.CYAN,
        Color.BLUE,
        Color.MAGENTA,
        Color.RED
    )

    private var svShader: Shader? = null
    private var shadeShader: Shader? = null
    private var hueShader: Shader? = null

    private var hue = 0f
    private var saturation = 1f
    private var value = 1f
    private var dragTarget = TARGET_NONE

    var onColorChanged: ((Int) -> Unit)? = null

    var color: Int
        get() = Color.HSVToColor(floatArrayOf(hue, saturation, value))
        set(valueColor) {
            Color.colorToHSV(valueColor, hsv)
            hue = hsv[0]
            saturation = hsv[1]
            value = hsv[2]
            rebuildShaders()
            invalidate()
        }

    init {
        isClickable = true
        contentDescription = context.getString(R.string.color_picker_content_description)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val padding = dp(4f)
        val hueHeight = dp(24f)
        val gap = dp(14f)
        val side = min(
            w - padding * 2f,
            h - padding * 2f - hueHeight - gap
        ).coerceAtLeast(0f)

        val left = (w - side) / 2f
        svRect.set(left, padding, left + side, padding + side)
        val hueTop = svRect.bottom + gap
        hueRect.set(padding, hueTop, w - padding, hueTop + hueHeight)
        rebuildShaders()
    }

    private fun rebuildShaders() {
        if (svRect.width() <= 0f || hueRect.width() <= 0f) return
        svShader = LinearGradient(
            svRect.left,
            svRect.top,
            svRect.right,
            svRect.top,
            Color.WHITE,
            Color.HSVToColor(floatArrayOf(hue, 1f, 1f)),
            Shader.TileMode.CLAMP
        )
        shadeShader = LinearGradient(
            svRect.left,
            svRect.top,
            svRect.left,
            svRect.bottom,
            Color.TRANSPARENT,
            Color.BLACK,
            Shader.TileMode.CLAMP
        )
        hueShader = LinearGradient(
            hueRect.left,
            hueRect.top,
            hueRect.right,
            hueRect.top,
            hueColors,
            null,
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (svRect.width() <= 0f || hueRect.width() <= 0f) return

        svPaint.shader = svShader
        canvas.drawRect(svRect, svPaint)

        shadePaint.shader = shadeShader
        canvas.drawRect(svRect, shadePaint)

        val indicatorX = svRect.left + saturation * svRect.width()
        val indicatorY = svRect.top + (1f - value) * svRect.height()
        canvas.drawCircle(indicatorX, indicatorY, dp(8f), indicatorFillPaint)
        canvas.drawCircle(indicatorX, indicatorY, dp(8f), indicatorStrokePaint)

        huePaint.shader = hueShader
        val radius = hueRect.height() / 2f
        canvas.drawRoundRect(hueRect, radius, radius, huePaint)

        val hueX = hueRect.left + (hue / 360f) * hueRect.width()
        canvas.drawCircle(hueX, hueRect.centerY(), dp(9f), indicatorFillPaint)
        canvas.drawCircle(hueX, hueRect.centerY(), dp(9f), indicatorStrokePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragTarget = when {
                    svRect.contains(event.x, event.y) -> TARGET_SV
                    hueRect.contains(event.x, event.y) -> TARGET_HUE
                    else -> TARGET_NONE
                }
                if (dragTarget == TARGET_NONE) return false
                parent?.requestDisallowInterceptTouchEvent(true)
                updateFromTouch(event.x, event.y)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (dragTarget == TARGET_NONE) return false
                updateFromTouch(event.x, event.y)
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (dragTarget == TARGET_NONE) return false
                performClick()
                dragTarget = TARGET_NONE
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                dragTarget = TARGET_NONE
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return false
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun updateFromTouch(x: Float, y: Float) {
        when (dragTarget) {
            TARGET_SV -> {
                val clampedX = x.coerceIn(svRect.left, svRect.right)
                val clampedY = y.coerceIn(svRect.top, svRect.bottom)
                saturation = ((clampedX - svRect.left) / svRect.width()).coerceIn(0f, 1f)
                value = (1f - (clampedY - svRect.top) / svRect.height()).coerceIn(0f, 1f)
            }

            TARGET_HUE -> {
                val clampedX = x.coerceIn(hueRect.left, hueRect.right)
                hue = ((clampedX - hueRect.left) / hueRect.width()).coerceIn(0f, 1f) * 360f
                rebuildShaders()
            }
        }
        invalidate()
        onColorChanged?.invoke(color)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
