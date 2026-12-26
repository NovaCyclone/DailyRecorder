package com.example.dailyrecorder.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import androidx.core.graphics.createBitmap
import com.example.dailyrecorder.R
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Crop overlay used when choosing a home-screen background.
 *
 * The picture is fitted inside the view and covered by a crop box whose aspect
 * ratio is the screen aspect ratio. The box can be dragged to move it and
 * resized from any corner (or with a two-finger pinch) while keeping the ratio.
 */
class CropImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private companion object {
        const val NONE = 0
        const val MOVE = 1
        const val RESIZE_TOP_LEFT = 2
        const val RESIZE_TOP_RIGHT = 3
        const val RESIZE_BOTTOM_LEFT = 4
        const val RESIZE_BOTTOM_RIGHT = 5

        const val HANDLE_TOUCH_DP = 30f
        const val HANDLE_RADIUS_DP = 8f
        const val MIN_CROP_DP = 72f
    }

    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x99000000.toInt()
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66FFFFFF
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val handleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val handleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(63, 92, 84)
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
    }

    private var bitmap: Bitmap? = null
    private var targetAspect = 1f
    private val imageRect = RectF()
    private val cropRect = RectF()

    private var mode = NONE
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var lastX = 0f
    private var lastY = 0f

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (bitmap == null) return false
                scaleCrop(detector.scaleFactor, detector.focusX, detector.focusY)
                invalidate()
                return true
            }
        }
    )

    init {
        setBackgroundColor(Color.rgb(16, 16, 16))
        isClickable = true
        contentDescription = context.getString(R.string.crop_content_description)
    }

    fun setBitmap(bitmap: Bitmap, targetWidth: Int, targetHeight: Int) {
        this.bitmap = bitmap
        targetAspect = if (targetHeight > 0) {
            targetWidth.toFloat() / targetHeight
        } else {
            1f
        }
        if (width > 0 && height > 0) {
            updateGeometry()
        } else {
            post { updateGeometry() }
        }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateGeometry()
    }

    private fun updateGeometry() {
        val source = bitmap ?: return
        if (width == 0 || height == 0) return

        val scale = min(
            width.toFloat() / source.width,
            height.toFloat() / source.height
        )
        val drawWidth = source.width * scale
        val drawHeight = source.height * scale
        imageRect.set(
            (width - drawWidth) / 2f,
            (height - drawHeight) / 2f,
            (width + drawWidth) / 2f,
            (height + drawHeight) / 2f
        )
        cropRect.set(initialCropRect(imageRect, targetAspect))
        invalidate()
    }

    private fun initialCropRect(bounds: RectF, aspect: Float): RectF {
        var cropWidth = bounds.width()
        var cropHeight = cropWidth / aspect
        if (cropHeight > bounds.height()) {
            cropHeight = bounds.height()
            cropWidth = cropHeight * aspect
        }
        val left = bounds.left + (bounds.width() - cropWidth) / 2f
        val top = bounds.top + (bounds.height() - cropHeight) / 2f
        return RectF(left, top, left + cropWidth, top + cropHeight)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val source = bitmap ?: return
        canvas.drawBitmap(source, null, imageRect, imagePaint)

        // Dim everything outside the crop box.
        canvas.drawRect(0f, 0f, width.toFloat(), cropRect.top, dimPaint)
        canvas.drawRect(0f, cropRect.bottom, width.toFloat(), height.toFloat(), dimPaint)
        canvas.drawRect(0f, cropRect.top, cropRect.left, cropRect.bottom, dimPaint)
        canvas.drawRect(cropRect.right, cropRect.top, width.toFloat(), cropRect.bottom, dimPaint)

        canvas.drawRect(cropRect, borderPaint)

        val thirdWidth = cropRect.width() / 3f
        val thirdHeight = cropRect.height() / 3f
        canvas.drawLine(
            cropRect.left + thirdWidth, cropRect.top,
            cropRect.left + thirdWidth, cropRect.bottom, gridPaint
        )
        canvas.drawLine(
            cropRect.left + thirdWidth * 2, cropRect.top,
            cropRect.left + thirdWidth * 2, cropRect.bottom, gridPaint
        )
        canvas.drawLine(
            cropRect.left, cropRect.top + thirdHeight,
            cropRect.right, cropRect.top + thirdHeight, gridPaint
        )
        canvas.drawLine(
            cropRect.left, cropRect.top + thirdHeight * 2,
            cropRect.right, cropRect.top + thirdHeight * 2, gridPaint
        )

        val radius = dp(HANDLE_RADIUS_DP)
        drawHandle(canvas, cropRect.left, cropRect.top, radius)
        drawHandle(canvas, cropRect.right, cropRect.top, radius)
        drawHandle(canvas, cropRect.left, cropRect.bottom, radius)
        drawHandle(canvas, cropRect.right, cropRect.bottom, radius)
    }

    private fun drawHandle(canvas: Canvas, x: Float, y: Float, radius: Float) {
        canvas.drawCircle(x, y, radius, handleFillPaint)
        canvas.drawCircle(x, y, radius, handleStrokePaint)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (bitmap == null) return false
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
                activePointerId = event.getPointerId(0)
                mode = hitTest(event.x, event.y)
                if (mode == NONE && cropRect.contains(event.x, event.y)) {
                    mode = MOVE
                }
                return mode != NONE
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                mode = NONE
            }

            MotionEvent.ACTION_MOVE -> {
                if (scaleDetector.isInProgress) return true
                if (mode == NONE) return false
                val pointerIndex = event.findPointerIndex(activePointerId)
                if (pointerIndex < 0) return false
                val x = event.getX(pointerIndex)
                val y = event.getY(pointerIndex)
                when (mode) {
                    MOVE -> moveCrop(x - lastX, y - lastY)
                    RESIZE_TOP_LEFT,
                    RESIZE_TOP_RIGHT,
                    RESIZE_BOTTOM_LEFT,
                    RESIZE_BOTTOM_RIGHT -> resizeFromCorner(mode, x, y)
                }
                lastX = x
                lastY = y
                invalidate()
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val pointerIndex = event.actionIndex
                if (event.getPointerId(pointerIndex) == activePointerId) {
                    val newIndex = if (pointerIndex == 0) 1 else 0
                    if (newIndex < event.pointerCount) {
                        activePointerId = event.getPointerId(newIndex)
                        lastX = event.getX(newIndex)
                        lastY = event.getY(newIndex)
                    }
                }
            }

            MotionEvent.ACTION_UP -> {
                performClick()
                mode = NONE
                activePointerId = MotionEvent.INVALID_POINTER_ID
            }

            MotionEvent.ACTION_CANCEL -> {
                mode = NONE
                activePointerId = MotionEvent.INVALID_POINTER_ID
            }
        }
        return true
    }

    private fun hitTest(x: Float, y: Float): Int {
        val radius = dp(HANDLE_TOUCH_DP)
        return when {
            distance(x, y, cropRect.left, cropRect.top) <= radius -> RESIZE_TOP_LEFT
            distance(x, y, cropRect.right, cropRect.top) <= radius -> RESIZE_TOP_RIGHT
            distance(x, y, cropRect.left, cropRect.bottom) <= radius -> RESIZE_BOTTOM_LEFT
            distance(x, y, cropRect.right, cropRect.bottom) <= radius -> RESIZE_BOTTOM_RIGHT
            else -> NONE
        }
    }

    private fun distance(x1: Float, y1: Float, x2: Float, y2: Float): Float =
        hypot(x1 - x2, y1 - y2)

    private fun moveCrop(dx: Float, dy: Float) {
        cropRect.offset(dx, dy)
        if (cropRect.left < imageRect.left) {
            cropRect.offset(imageRect.left - cropRect.left, 0f)
        }
        if (cropRect.top < imageRect.top) {
            cropRect.offset(0f, imageRect.top - cropRect.top)
        }
        if (cropRect.right > imageRect.right) {
            cropRect.offset(imageRect.right - cropRect.right, 0f)
        }
        if (cropRect.bottom > imageRect.bottom) {
            cropRect.offset(0f, imageRect.bottom - cropRect.bottom)
        }
    }

    private fun resizeFromCorner(corner: Int, x: Float, y: Float) {
        val anchorX = if (corner == RESIZE_TOP_LEFT || corner == RESIZE_BOTTOM_LEFT) {
            cropRect.right
        } else {
            cropRect.left
        }
        val anchorY = if (corner == RESIZE_TOP_LEFT || corner == RESIZE_TOP_RIGHT) {
            cropRect.bottom
        } else {
            cropRect.top
        }
        val horizontalDirection = if (corner == RESIZE_TOP_LEFT || corner == RESIZE_BOTTOM_LEFT) {
            -1f
        } else {
            1f
        }
        val verticalDirection = if (corner == RESIZE_TOP_LEFT || corner == RESIZE_TOP_RIGHT) {
            -1f
        } else {
            1f
        }

        val maxWidthByX = if (horizontalDirection < 0f) {
            anchorX - imageRect.left
        } else {
            imageRect.right - anchorX
        }
        val maxHeightByY = if (verticalDirection < 0f) {
            anchorY - imageRect.top
        } else {
            imageRect.bottom - anchorY
        }
        val maximumWidth = max(0f, min(maxWidthByX, maxHeightByY * targetAspect))
        val minimumWidth = min(dp(MIN_CROP_DP), maximumWidth)
        val rawWidth = max(
            (x - anchorX) * horizontalDirection,
            (y - anchorY) * verticalDirection * targetAspect
        )
        val width = rawWidth.coerceIn(minimumWidth, maximumWidth)
        val height = width / targetAspect

        val left = if (horizontalDirection < 0f) anchorX - width else anchorX
        val top = if (verticalDirection < 0f) anchorY - height else anchorY
        cropRect.set(left, top, left + width, top + height)
        constrainCrop()
    }

    private fun scaleCrop(factor: Float, focusX: Float, focusY: Float) {
        if (cropRect.width() <= 0f || cropRect.height() <= 0f) return
        val maximumWidth = min(imageRect.width(), imageRect.height() * targetAspect)
        if (maximumWidth <= 0f) return
        val minimumWidth = min(dp(MIN_CROP_DP), maximumWidth)
        val newWidth = (cropRect.width() * factor).coerceIn(minimumWidth, maximumWidth)
        val newHeight = newWidth / targetAspect

        val ratio = newWidth / cropRect.width()
        val centerX = focusX + (cropRect.centerX() - focusX) * ratio
        val centerY = focusY + (cropRect.centerY() - focusY) * ratio
        cropRect.set(
            centerX - newWidth / 2f,
            centerY - newHeight / 2f,
            centerX + newWidth / 2f,
            centerY + newHeight / 2f
        )
        constrainCrop()
    }

    private fun constrainCrop() {
        if (cropRect.left < imageRect.left) {
            cropRect.offsetTo(imageRect.left, cropRect.top)
        }
        if (cropRect.top < imageRect.top) {
            cropRect.offsetTo(cropRect.left, imageRect.top)
        }
        if (cropRect.right > imageRect.right) {
            cropRect.offsetTo(imageRect.right - cropRect.width(), cropRect.top)
        }
        if (cropRect.bottom > imageRect.bottom) {
            cropRect.offsetTo(cropRect.left, imageRect.bottom - cropRect.height())
        }
    }

    /**
     * Maps the crop box to source pixels and draws it into a new bitmap with the
     * screen aspect ratio. The result is never larger than the source crop.
     */
    fun cropToTarget(screenWidth: Int, screenHeight: Int): Bitmap? {
        val source = bitmap ?: return null
        if (width == 0 || height == 0) return null
        if (imageRect.width() <= 0f || imageRect.height() <= 0f) return null
        if (screenWidth <= 0 || screenHeight <= 0) return null

        val scaleX = source.width / imageRect.width()
        val scaleY = source.height / imageRect.height()

        val sourceLeft = ((cropRect.left - imageRect.left) * scaleX)
            .roundToInt()
            .coerceIn(0, source.width - 1)
        val sourceTop = ((cropRect.top - imageRect.top) * scaleY)
            .roundToInt()
            .coerceIn(0, source.height - 1)
        val sourceRight = ((cropRect.right - imageRect.left) * scaleX)
            .roundToInt()
            .coerceIn(sourceLeft + 1, source.width)
        val sourceBottom = ((cropRect.bottom - imageRect.top) * scaleY)
            .roundToInt()
            .coerceIn(sourceTop + 1, source.height)

        val sourceWidth = sourceRight - sourceLeft
        val sourceHeight = sourceBottom - sourceTop
        val aspect = screenWidth.toFloat() / screenHeight

        var targetWidth = min(screenWidth, sourceWidth).coerceAtLeast(1)
        var targetHeight = (targetWidth / aspect).roundToInt().coerceAtLeast(1)
        if (targetHeight > sourceHeight) {
            targetHeight = sourceHeight
            targetWidth = (targetHeight * aspect).roundToInt().coerceAtLeast(1)
        }

        val output = try {
            createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
        } catch (_: Exception) {
            return null
        } catch (_: OutOfMemoryError) {
            return null
        }
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(
            source,
            Rect(sourceLeft, sourceTop, sourceRight, sourceBottom),
            Rect(0, 0, targetWidth, targetHeight),
            paint
        )
        return output
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
