package com.philkes.notallyx.presentation.activity.note

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.text.NoCopySpan
import android.text.Spanned
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.ImageSpan
import android.text.style.ReplacementSpan
import android.widget.EditText
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.philkes.notallyx.data.model.FileAttachment
import com.philkes.notallyx.presentation.InlineImageReference
import com.philkes.notallyx.presentation.inlineAttachmentText
import com.philkes.notallyx.utils.security.attachmentImageUri
import kotlin.math.roundToInt

/** Display-only spans. The editor history and the database retain only image references. */
internal class InlineNoteImages(
    private val editor: EditText,
    private val onImageReady: () -> Unit,
) : AutoCloseable {
    private val requests = Glide.with(editor)
    private val targets = mutableMapOf<Pair<InlineImageReference, Int>, CustomTarget<Bitmap>>()
    private val spans = mutableMapOf<Pair<InlineImageReference, Int>, ReplacementSpan>()

    init {
        editor.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) refresh()
        }
    }

    private var permittedNames = emptySet<String>()

    private var permittedFiles = emptyMap<String, FileAttachment>()

    fun renderedImageNames(): Set<String> = spans.entries
        .filter { (_, span) -> span is InlinePreviewSpan }
        .mapTo(mutableSetOf()) { (key, _) -> key.first.name }

    fun refresh(
        names: Set<String> = permittedNames,
        files: Map<String, FileAttachment> = permittedFiles,
    ) {
        permittedNames = names
        permittedFiles = files
        val width = editor.width - editor.totalPaddingLeft - editor.totalPaddingRight
        if (width <= 0) return
        val text = editor.editableText
        val refs = text.getSpans(0, text.length, InlineImageReference::class.java).filter {
            val start = text.getSpanStart(it)
            val end = text.getSpanEnd(it)
            start >= 0 && end <= text.length && start < end && (it.name in names || it.name in files) &&
                text.subSequence(start, end).toString() == it.name.inlineAttachmentText()
        }
        val keys = refs.mapTo(mutableSetOf()) { it to width }
        ((targets.keys + spans.keys) - keys).forEach { key ->
            spans.remove(key)?.let(text::removeSpan)
            targets.remove(key)?.let(requests::clear)
        }
        refs.forEach { reference ->
            val key = reference to width
            val file = files[reference.name]
            val preview = spans[key] ?: file?.let {
                val prefix = if (it.mimeType.startsWith("video/")) "▶  " else "▤  "
                InlineFileChip(prefix + it.originalName, width).also { chip -> spans[key] = chip }
            }
            if (preview != null) {
                val start = text.getSpanStart(reference)
                val end = text.getSpanEnd(reference)
                if (text.getSpanStart(preview) != start || text.getSpanEnd(preview) != end) {
                    text.setSpan(preview, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            } else if (key !in targets) {
                // Bound the decode size, not the drawn aspect ratio. Long images still show all
                // their rows, without using a cropped thumbnail or creating a huge bitmap.
                val decodeWidth = width.coerceAtMost(768)
                val target = object : CustomTarget<Bitmap>(decodeWidth, 4096) {
                    override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                        val drawable = BitmapDrawable(editor.resources, resource)
                        val ratio = resource.height.toDouble() / resource.width
                        val drawWidth = minOf(width, (16_000 / ratio).toInt()).coerceAtLeast(1)
                        val height = (drawWidth * ratio).roundToInt().coerceAtLeast(1)
                        drawable.setBounds(0, 0, drawWidth, height)
                        spans[key] = InlinePreviewSpan(drawable)
                        refresh()
                        editor.post { onImageReady() }
                    }

                    override fun onLoadCleared(placeholder: Drawable?) {
                        spans.remove(key)?.let(editor.editableText::removeSpan)
                    }
                }
                targets[key] = target
                requests.asBitmap()
                    .load(editor.context.attachmentImageUri(reference.name))
                    .fitCenter()
                    .diskCacheStrategy(DiskCacheStrategy.NONE)
                    .into(target)
            }
        }
    }

    override fun close() {
        targets.values.forEach(requests::clear)
        targets.clear()
        spans.values.forEach(editor.editableText::removeSpan)
        spans.clear()
    }

    private class InlineFileChip(private val label: String, private val maxWidth: Int) :
        ReplacementSpan(), NoCopySpan {

        private fun padding(paint: Paint) = paint.textSize * 0.65f

        override fun getSize(
            paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?,
        ): Int {
            fm?.let {
                val metrics = paint.fontMetricsInt
                val extra = (paint.textSize * 0.25f).toInt()
                it.top = metrics.top - extra
                it.ascent = metrics.ascent - extra
                it.descent = metrics.descent + extra
                it.bottom = metrics.bottom + extra
            }
            return (paint.measureText(label) + 2 * padding(paint)).roundToInt().coerceIn(1, maxWidth)
        }

        override fun draw(
            canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int,
            y: Int, bottom: Int, paint: Paint,
        ) {
            val padding = padding(paint)
            val width = getSize(paint, text, start, end, null)
            val rect = RectF(x, top.toFloat() + 1, x + width, bottom.toFloat() - 1)
            val chip = TextPaint(paint)
            chip.alpha = 28
            canvas.drawRoundRect(rect, padding, padding, chip)
            chip.alpha = paint.alpha
            val visible = TextUtils.ellipsize(
                label, chip, (width - 2 * padding).coerceAtLeast(0f), TextUtils.TruncateAt.END,
            ).toString()
            canvas.drawText(visible, x + padding, y.toFloat(), chip)
        }
    }

    private class InlinePreviewSpan(drawable: Drawable) : ImageSpan(drawable), NoCopySpan
}
