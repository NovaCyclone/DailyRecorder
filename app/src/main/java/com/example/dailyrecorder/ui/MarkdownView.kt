package com.example.dailyrecorder.ui

import android.content.Context
import android.graphics.Rect
import android.graphics.Typeface
import androidx.core.net.toUri
import android.text.method.LinkMovementMethod
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.NestedScrollView
import com.example.dailyrecorder.R
import com.example.dailyrecorder.data.BitmapDecoder
import com.example.dailyrecorder.markdown.MarkdownBlock
import com.example.dailyrecorder.markdown.MarkdownInline
import com.example.dailyrecorder.markdown.MarkdownParser
import com.example.dailyrecorder.markdown.MarkdownSpans
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel
import java.io.File
import kotlin.math.roundToInt

/**
 * Renders the diary body as Markdown.
 *
 * Text blocks are built as [TextView]s with spans; standalone images become
 * rounded [ShapeableImageView]s that can be tapped to view them full screen.
 * Relative image targets are resolved against [render]'s base directory, which
 * is the month folder that also contains the txt file.
 */
class MarkdownView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    /** Heading views by anchor, so `[目录](#目录)` style links can jump to them. */
    private val anchorViews = mutableMapOf<String, View>()

    init {
        orientation = VERTICAL
    }

    fun render(markdown: String, baseDirectory: File?) {
        removeAllViews()
        anchorViews.clear()
        val blocks = MarkdownParser.parse(markdown)
        if (blocks.isEmpty()) {
            addView(emptyView())
            return
        }

        blocks.forEachIndexed { index, block ->
            val view = when (block) {
                is MarkdownBlock.Heading -> headingView(block)
                is MarkdownBlock.Paragraph ->
                    textView(block.content, 16f, R.color.diary_text)
                is MarkdownBlock.Quote -> quoteView(block)
                is MarkdownBlock.ListItem -> listItemView(block)
                is MarkdownBlock.Code -> codeView(block)
                is MarkdownBlock.Image -> imageView(block, baseDirectory)
                MarkdownBlock.Rule -> ruleView()
            }
            addWithMargin(view, if (index == blocks.lastIndex) 0 else bottomMargin(block))
            if (block is MarkdownBlock.Heading && block.anchor.isNotEmpty()) {
                anchorViews[block.anchor] = view
            }
        }
    }

    private fun headingView(block: MarkdownBlock.Heading): View {
        val size = when (block.level) {
            1 -> 24f
            2 -> 20f
            3 -> 18f
            else -> 16.5f
        }
        return textView(block.content, size, R.color.ink, bold = true).apply {
            setPadding(0, dp(4), 0, 0)
        }
    }

    private fun quoteView(block: MarkdownBlock.Quote): View {
        return textView(block.content, 15.5f, R.color.diary_text).apply {
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setBackgroundResource(R.drawable.bg_markdown_quote)
        }
    }

    private fun listItemView(block: MarkdownBlock.ListItem): View {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            setPadding(dp(4 + block.indent.coerceAtMost(4) * 16), 0, 0, 0)
        }

        val marker = TextView(context).apply {
            text = if (block.ordered) "${block.number}." else "•"
            setTextColor(ContextCompat.getColor(context, R.color.brand_secondary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            gravity = Gravity.TOP or Gravity.START
            layoutParams = LayoutParams(dp(28), LayoutParams.WRAP_CONTENT)
        }

        val content = textView(block.content, 16f, R.color.diary_text).apply {
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }

        row.addView(marker)
        row.addView(content)
        return row
    }

    private fun codeView(block: MarkdownBlock.Code): View {
        val container = FrameLayout(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundResource(R.drawable.bg_markdown_code)
        }

        val code = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.MONOSPACE
            setTextColor(ContextCompat.getColor(context, R.color.diary_text))
            text = block.text.ifEmpty { " " }
            setTextIsSelectable(true)
            setLineSpacing(dp(3).toFloat(), 1f)
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        val scroll = HorizontalScrollView(context).apply {
            isFillViewport = false
            addView(code)
        }
        container.addView(
            scroll,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )
        return container
    }

    private fun imageView(block: MarkdownBlock.Image, baseDirectory: File?): View {
        val file = resolveImage(baseDirectory, block.target)
            ?: return missingImageView(block.target)
        val maxWidth = maxImageWidth()
        val bitmap = BitmapDecoder.decodeFile(file, maxWidth, maxWidth * 2)
            ?: return missingImageView(block.target)
        val description = block.alt.ifBlank {
            context.getString(R.string.image_default_alt)
        }

        return ShapeableImageView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageBitmap(bitmap)
            contentDescription = description
            shapeAppearanceModel = ShapeAppearanceModel.builder()
                .setAllCorners(CornerFamily.ROUNDED, dp(12).toFloat())
                .build()
            setOnClickListener {
                ImagePreviewDialog.show(context, bitmap, description)
            }
        }
    }

    private fun missingImageView(target: String): View {
        return TextView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            text = context.getString(R.string.image_missing, target)
            MutedTextStyler.applyMuted(this, context)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundResource(R.drawable.bg_markdown_code)
        }
    }

    private fun ruleView(): View {
        return View(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(1))
            setBackgroundColor(ContextCompat.getColor(context, R.color.card_stroke))
        }
    }

    private fun emptyView(): TextView {
        return TextView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            setText(R.string.empty_body)
            MutedTextStyler.applyMuted(this, context)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        }
    }

    private fun textView(
        content: List<MarkdownInline>,
        textSizeSp: Float,
        colorRes: Int,
        bold: Boolean = false
    ): TextView {
        val color = ContextCompat.getColor(context, colorRes)
        val hasLink = containsLink(content)
        return TextView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
            setLineSpacing(dp(5).toFloat(), 1f)
            text = MarkdownSpans.build(context, content, color, ::scrollToAnchor)
            if (hasLink) {
                movementMethod = LinkMovementMethod.getInstance()
                linksClickable = true
                setTextIsSelectable(false)
            } else {
                setTextIsSelectable(true)
            }
            setLinkTextColor(ContextCompat.getColor(context, R.color.brand_secondary))
            if (bold) {
                setTypeface(typeface, Typeface.BOLD)
            }
        }
    }

    private fun containsLink(nodes: List<MarkdownInline>): Boolean = nodes.any { node ->
        when (node) {
            is MarkdownInline.Link -> true
            is MarkdownInline.Strong -> containsLink(node.content)
            is MarkdownInline.Emphasis -> containsLink(node.content)
            is MarkdownInline.Strikethrough -> containsLink(node.content)
            else -> false
        }
    }

    /**
     * Scrolls the enclosing page to the heading behind [anchor]; this is what
     * in-page links such as `[返回目录](#目录)` use.
     */
    private fun scrollToAnchor(anchor: String) {
        val target = anchorViews[anchor] ?: return
        var offset = 0
        var current: View = target
        while (true) {
            val parent = current.parent as? View ?: break
            offset += current.top
            if (parent is ScrollView) {
                parent.smoothScrollTo(0, offset)
                return
            }
            if (parent is NestedScrollView) {
                parent.smoothScrollTo(0, offset)
                return
            }
            current = parent
        }
        // No scroll container above us (for example inside a dialog): let the
        // framework bring the heading into view.
        target.requestRectangleOnScreen(
            Rect(0, 0, target.width, target.height),
            false
        )
    }

    private fun addWithMargin(view: View, bottomMarginDp: Int) {
        val params = view.layoutParams as? LayoutParams
            ?: LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        params.bottomMargin = dp(bottomMarginDp)
        addView(view, params)
    }

    private fun bottomMargin(block: MarkdownBlock): Int = when (block) {
        is MarkdownBlock.ListItem -> 6
        MarkdownBlock.Rule -> 16
        else -> 12
    }

    private fun resolveImage(baseDirectory: File?, target: String): File? {
        val clean = target.trim().removeSurrounding("<", ">")
        if (clean.isEmpty()) return null

        val base = runCatching { baseDirectory?.canonicalFile }.getOrNull()
        val candidate = when {
            clean.startsWith("file://") -> runCatching {
                clean.toUri().path?.let(::File)
            }.getOrNull()
            File(clean).isAbsolute -> File(clean)
            base != null -> File(base, clean)
            else -> null
        } ?: return null

        val canonical = runCatching { candidate.canonicalFile }.getOrNull() ?: return null
        if (!canonical.isFile) return null
        if (base != null) {
            val prefix = base.path + File.separator
            if (canonical != base && !canonical.path.startsWith(prefix)) return null
        }
        return canonical
    }

    private fun maxImageWidth(): Int {
        val screenWidth = resources.displayMetrics.widthPixels
        return (screenWidth - dp(44)).coerceIn(dp(200), dp(1400))
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()
}
