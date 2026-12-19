package com.markuplite.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint

/**
 * One renderer used by both the on-screen canvas and the PNG export,
 * so what you see is exactly what you save.
 */
object Renderer {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)

    private const val PAD_EM = 0.35f

    fun luminance(color: Int): Float =
        (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f

    /** Stroke thickness scales with image size so markup looks the same on any resolution. */
    fun strokeWidth(imageWidth: Int): Float = (imageWidth / 360f).coerceAtLeast(2f)

    fun textLayout(tb: TextBox, imageWidth: Int): StaticLayout {
        textPaint.textSize = tb.sizePx
        val maxW = (imageWidth * 0.7f).toInt().coerceAtLeast(64)
        val text = tb.text.ifEmpty { " " }
        val natural = StaticLayout.getDesiredWidth(text, textPaint).toInt() + 1
        val w = natural.coerceIn(1, maxW)
        return StaticLayout.Builder.obtain(text, 0, text.length, textPaint, w)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .build()
    }

    fun textBounds(tb: TextBox, imageWidth: Int): RectF {
        val l = textLayout(tb, imageWidth)
        val pad = tb.sizePx * PAD_EM
        return RectF(tb.x, tb.y, tb.x + l.width + pad * 2, tb.y + l.height + pad * 2)
    }

    fun bounds(a: Annotation, imageWidth: Int): RectF = when (a) {
        is HighlightBox -> RectF(a.rect)
        is TextBox -> textBounds(a, imageWidth)
    }

    fun drawAnnotations(canvas: Canvas, list: List<Annotation>, imageWidth: Int) {
        val sw = strokeWidth(imageWidth)
        for (a in list) when (a) {
            is HighlightBox -> {
                fill.color = a.color
                fill.alpha = 90
                canvas.drawRect(a.rect, fill)
                stroke.color = a.color
                stroke.alpha = 255
                stroke.strokeWidth = sw
                canvas.drawRect(a.rect, stroke)
            }
            is TextBox -> {
                val layout = textLayout(a, imageWidth)
                val pad = a.sizePx * PAD_EM
                val box = RectF(a.x, a.y, a.x + layout.width + pad * 2, a.y + layout.height + pad * 2)
                val dark = luminance(a.color) < 0.6f
                fill.color = if (dark) Color.WHITE else Color.BLACK
                fill.alpha = 225
                canvas.drawRoundRect(box, pad, pad, fill)
                stroke.color = a.color
                stroke.alpha = 255
                stroke.strokeWidth = sw
                canvas.drawRoundRect(box, pad, pad, stroke)
                textPaint.textSize = a.sizePx
                textPaint.color = a.color
                canvas.save()
                canvas.translate(a.x + pad, a.y + pad)
                layout.draw(canvas)
                canvas.restore()
            }
        }
    }

    fun export(base: Bitmap, list: List<Annotation>): Bitmap {
        val out = Bitmap.createBitmap(base.width, base.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawBitmap(base, 0f, 0f, null)
        drawAnnotations(c, list, base.width)
        return out
    }
}
