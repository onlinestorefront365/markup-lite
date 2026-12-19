package com.markuplite.app

import android.graphics.RectF

/** All geometry is stored in image-pixel coordinates so export is resolution independent. */
sealed interface Annotation {
    val id: Long
    val color: Int
}

data class HighlightBox(
    override val id: Long,
    val rect: RectF,
    override val color: Int,
) : Annotation

data class TextBox(
    override val id: Long,
    val x: Float,
    val y: Float,
    val text: String,
    override val color: Int,
    val sizePx: Float,
) : Annotation

enum class Tool { Select, Highlight, Text }

val PALETTE: List<Int> = listOf(
    0xFFFFEB3B.toInt(), // yellow
    0xFF76FF03.toInt(), // green
    0xFFFF4081.toInt(), // pink
    0xFF18FFFF.toInt(), // cyan
    0xFFFF9100.toInt(), // orange
    0xFFE53935.toInt(), // red
    0xFF1E88E5.toInt(), // blue
    0xFF212121.toInt(), // black
)
