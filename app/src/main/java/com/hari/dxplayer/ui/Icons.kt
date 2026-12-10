package com.hari.dxplayer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The app's own line icons, drawn on a 24 × 24 grid so they stay sharp at any size. */
internal enum class Icon { Play, Pause, Next, Previous, Shuffle, Repeat, RepeatOne, Back, Chevron, Search, Gear, Library, Note, Bars, Wave }

@Composable
internal fun IconGlyph(icon: Icon, color: Color, size: Dp, label: String?) {
    val described = if (label == null) Modifier else Modifier.semantics { contentDescription = label }
    Canvas(described.size(size)) { drawIcon(icon, color, this.size.width / 24f) }
}

@Composable
internal fun IconButton(icon: Icon, label: String, size: Dp, bg: Color, fg: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(bg).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { IconGlyph(icon, fg, size * 0.5f, label) }
}

private fun DrawScope.drawIcon(icon: Icon, color: Color, u: Float) {
    val pen = Stroke(width = 2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun at(x: Float, y: Float) = Offset(x * u, y * u)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(color, at(x1, y1), at(x2, y2), 2f * u, StrokeCap.Round)
    fun shape(vararg p: Float, fill: Boolean = true, close: Boolean = true) {
        val path = Path()
        path.moveTo(p[0] * u, p[1] * u)
        for (i in 2 until p.size step 2) path.lineTo(p[i] * u, p[i + 1] * u)
        if (close) path.close()
        if (fill) drawPath(path, color)
        drawPath(path, color, style = pen)
    }
    when (icon) {
        Icon.Play -> shape(7f, 4.5f, 20f, 12f, 7f, 19.5f)
        Icon.Pause -> {
            drawRect(color, at(5.5f, 4.5f), Size(4.5f * u, 15f * u))
            drawRect(color, at(14f, 4.5f), Size(4.5f * u, 15f * u))
        }
        Icon.Next -> { shape(4f, 6f, 13f, 12f, 4f, 18f); shape(13f, 6f, 21f, 12f, 13f, 18f) }
        Icon.Previous -> { shape(20f, 6f, 11f, 12f, 20f, 18f); shape(11f, 6f, 3f, 12f, 11f, 18f) }
        Icon.Shuffle -> {
            shape(3f, 7f, 7f, 7f, 15f, 17f, 21f, 17f, fill = false, close = false)
            shape(3f, 17f, 7f, 17f, 15f, 7f, 21f, 7f, fill = false, close = false)
            shape(18f, 4f, 21f, 7f, 18f, 10f, fill = false, close = false)
            shape(18f, 14f, 21f, 17f, 18f, 20f, fill = false, close = false)
        }
        Icon.Repeat, Icon.RepeatOne -> {
            shape(4f, 11f, 4f, 7f, 20f, 7f, fill = false, close = false)
            shape(17f, 4f, 20f, 7f, 17f, 10f, fill = false, close = false)
            shape(20f, 13f, 20f, 17f, 4f, 17f, fill = false, close = false)
            shape(7f, 14f, 4f, 17f, 7f, 20f, fill = false, close = false)
            if (icon == Icon.RepeatOne) shape(11f, 10.5f, 12.5f, 9.5f, 12.5f, 14.5f, fill = false, close = false)
        }
        Icon.Back -> shape(15f, 5f, 8f, 12f, 15f, 19f, fill = false, close = false)
        Icon.Chevron -> shape(9f, 5f, 16f, 12f, 9f, 19f, fill = false, close = false)
        Icon.Search -> { drawCircle(color, 6.5f * u, at(10.5f, 10.5f), style = pen); line(15.5f, 15.5f, 20f, 20f) }
        Icon.Gear -> {
            drawCircle(color, 6f * u, at(12f, 12f), style = pen)
            drawCircle(color, 2f * u, at(12f, 12f), style = pen)
            for (i in 0 until 8) {
                val a = i * PI / 4
                val c = cos(a).toFloat()
                val s = sin(a).toFloat()
                line(12f + 7f * c, 12f + 7f * s, 12f + 9.5f * c, 12f + 9.5f * s)
            }
        }
        Icon.Library -> { line(5f, 4f, 5f, 20f); line(10f, 4f, 10f, 20f); line(14.5f, 5f, 20f, 19.5f) }
        Icon.Note -> {
            drawCircle(color, 3.2f * u, at(8f, 17f))
            line(11f, 17f, 11f, 4.5f)
            shape(11f, 4.5f, 18f, 6.5f, 18f, 10f, 11f, 8f)
        }
        Icon.Bars -> {
            line(5f, 4f, 5f, 20f); line(12f, 4f, 12f, 20f); line(19f, 4f, 19f, 20f)
            drawCircle(color, 2.6f * u, at(5f, 15f)); drawCircle(color, 2.6f * u, at(12f, 8f)); drawCircle(color, 2.6f * u, at(19f, 13f))
        }
        Icon.Wave -> {
            line(3f, 10f, 3f, 14f); line(7.5f, 6f, 7.5f, 18f); line(12f, 3f, 12f, 21f); line(16.5f, 7f, 16.5f, 17f); line(21f, 10f, 21f, 14f)
        }
    }
}
