package com.example.dailyrecorder.markdown

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import androidx.core.net.toUri
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.TextPaint
import android.text.style.BackgroundColorSpan
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.view.View
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.example.dailyrecorder.R

/** Converts parsed inline nodes into styled text. */
object MarkdownSpans {

    fun build(
        context: Context,
        nodes: List<MarkdownInline>,
        textColor: Int
    ): CharSequence {
        val builder = SpannableStringBuilder()
        appendNodes(context, builder, nodes, textColor)
        return builder
    }

    private fun appendNodes(
        context: Context,
        builder: SpannableStringBuilder,
        nodes: List<MarkdownInline>,
        textColor: Int
    ) {
        nodes.forEach { node ->
            when (node) {
                is MarkdownInline.Text -> builder.append(node.text)

                is MarkdownInline.Strong -> {
                    val start = builder.length
                    appendNodes(context, builder, node.content, textColor)
                    applySpan(builder, StyleSpan(Typeface.BOLD), start)
                }

                is MarkdownInline.Emphasis -> {
                    val start = builder.length
                    appendNodes(context, builder, node.content, textColor)
                    applySpan(builder, StyleSpan(Typeface.ITALIC), start)
                }

                is MarkdownInline.Strikethrough -> {
                    val start = builder.length
                    appendNodes(context, builder, node.content, textColor)
                    applySpan(builder, StrikethroughSpan(), start)
                }

                is MarkdownInline.Code -> {
                    val start = builder.length
                    builder.append(node.text)
                    applySpan(builder, TypefaceSpan("monospace"), start)
                    applySpan(
                        builder,
                        BackgroundColorSpan(
                            ContextCompat.getColor(context, R.color.markdown_code_background)
                        ),
                        start
                    )
                    applySpan(builder, ForegroundColorSpan(textColor), start)
                }

                is MarkdownInline.Link -> {
                    val start = builder.length
                    if (node.content.isEmpty()) {
                        builder.append(node.url)
                    } else {
                        appendNodes(context, builder, node.content, textColor)
                    }
                    if (builder.length > start) {
                        applySpan(
                            builder,
                            MarkdownLinkSpan(
                                node.url,
                                ContextCompat.getColor(context, R.color.brand_secondary)
                            ),
                            start
                        )
                    }
                }

                is MarkdownInline.Image -> {
                    val alt = node.alt.ifBlank {
                        context.getString(R.string.image_default_alt)
                    }
                    val start = builder.length
                    builder.append(alt)
                    applySpan(
                        builder,
                        ForegroundColorSpan(
                            ContextCompat.getColor(context, R.color.brand_secondary)
                        ),
                        start
                    )
                    applySpan(builder, StyleSpan(Typeface.ITALIC), start)
                }
            }
        }
    }

    private fun applySpan(
        builder: SpannableStringBuilder,
        span: Any,
        start: Int
    ) {
        if (builder.length <= start) return
        builder.setSpan(
            span,
            start,
            builder.length,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
    }

    private class MarkdownLinkSpan(
        private val url: String,
        private val color: Int
    ) : ClickableSpan() {

        override fun updateDrawState(ds: TextPaint) {
            ds.color = color
            ds.isUnderlineText = false
        }

        override fun onClick(widget: View) {
            val normalized = if (url.toUri().scheme.isNullOrBlank()) {
                "https://$url"
            } else {
                url
            }
            val intent = Intent(Intent.ACTION_VIEW, normalized.toUri())
            runCatching { widget.context.startActivity(intent) }
                .onFailure {
                    Toast.makeText(
                        widget.context,
                        R.string.markdown_link_open_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                }
        }
    }
}
