package com.holocall.design.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import com.holocall.design.theme.HolocallColors

/** Lightweight, native HOLOCALL mark — no large bitmap required. */
@Composable
fun HoloBrandMark(
    modifier: Modifier = Modifier,
    glow: Boolean = true,
) {
    Canvas(modifier = modifier) {
        val unit = size.minDimension
        if (unit <= 0f) return@Canvas
        val center = Offset(size.width / 2f, size.height / 2f)
        val cyan = Color(0xFF20D9FF)
        val blue = HolocallColors.PrimaryBlue
        val purple = Color(0xFFD638FF)
        val logoBrush = Brush.linearGradient(
            colors = listOf(cyan, blue, purple),
            start = Offset(size.width * 0.12f, size.height * 0.12f),
            end = Offset(size.width * 0.88f, size.height * 0.88f),
        )

        if (glow) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(blue.copy(alpha = 0.24f), purple.copy(alpha = 0.09f), Color.Transparent),
                    center = center,
                    radius = unit * 0.62f,
                ),
                radius = unit * 0.62f,
                center = center,
            )
        }

        // The orbit sits behind the H, like the HOLOCALL logo in the reference.
        rotate(degrees = -18f, pivot = center) {
            drawArc(
                brush = logoBrush,
                startAngle = 6f,
                sweepAngle = 342f,
                useCenter = false,
                topLeft = Offset(size.width * 0.10f, size.height * 0.37f),
                size = Size(size.width * 0.80f, size.height * 0.28f),
                style = Stroke(width = unit * 0.075f, cap = StrokeCap.Round),
            )
        }

        val leftX = size.width * 0.36f
        val rightX = size.width * 0.64f
        val top = size.height * 0.23f
        val bottom = size.height * 0.77f
        val middle = size.height * 0.50f
        val lineWidth = unit * 0.15f

        // Soft luminous under-stroke, then the crisp H strokes.
        if (glow) {
            listOf(
                Offset(leftX, top) to Offset(leftX, bottom),
                Offset(rightX, top) to Offset(rightX, bottom),
                Offset(leftX, middle) to Offset(rightX, middle),
            ).forEach { (start, end) ->
                drawLine(logoBrush, start, end, strokeWidth = lineWidth * 1.7f, cap = StrokeCap.Round, alpha = 0.20f)
            }
        }
        drawLine(logoBrush, Offset(leftX, top), Offset(leftX, bottom), strokeWidth = lineWidth, cap = StrokeCap.Round)
        drawLine(logoBrush, Offset(rightX, top), Offset(rightX, bottom), strokeWidth = lineWidth, cap = StrokeCap.Round)
        drawLine(logoBrush, Offset(leftX, middle), Offset(rightX, middle), strokeWidth = lineWidth, cap = StrokeCap.Round)
    }
}

/** Globe treatment used on the splash screen; drawn with a few cheap vector strokes. */
@Composable
fun HoloGlobeMark(modifier: Modifier = Modifier) {
    Box(modifier = modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val diameter = size.minDimension * 0.82f
            val left = (size.width - diameter) / 2f
            val top = (size.height - diameter) / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            val globeBrush = Brush.linearGradient(
                colors = listOf(Color(0xFF19D8FF), HolocallColors.PrimaryBlue, Color(0xFF9856FF)),
                start = Offset(left, top),
                end = Offset(left + diameter, top + diameter),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF185BFF).copy(alpha = 0.21f), Color.Transparent),
                    center = center,
                    radius = diameter * 0.72f,
                ),
                radius = diameter * 0.72f,
                center = center,
            )
            drawCircle(
                brush = globeBrush,
                radius = diameter * 0.47f,
                center = center,
                style = Stroke(width = diameter * 0.008f),
                alpha = 0.82f,
            )
            // Longitude and latitude rings give the mark a globe-like silhouette.
            drawOval(
                brush = globeBrush,
                topLeft = Offset(left + diameter * 0.25f, top + diameter * 0.03f),
                size = Size(diameter * 0.50f, diameter * 0.94f),
                style = Stroke(width = diameter * 0.006f),
                alpha = 0.50f,
            )
            drawOval(
                brush = globeBrush,
                topLeft = Offset(left + diameter * 0.05f, top + diameter * 0.22f),
                size = Size(diameter * 0.90f, diameter * 0.56f),
                style = Stroke(width = diameter * 0.006f),
                alpha = 0.48f,
            )
            // A bright orbital ring crossing the globe.
            rotate(degrees = -20f, pivot = center) {
                drawArc(
                    brush = globeBrush,
                    startAngle = 195f,
                    sweepAngle = 310f,
                    useCenter = false,
                    topLeft = Offset(left - diameter * 0.03f, top + diameter * 0.34f),
                    size = Size(diameter * 1.06f, diameter * 0.32f),
                    style = Stroke(width = diameter * 0.018f, cap = StrokeCap.Round),
                )
            }
            // Small constellation points add depth without a raster background.
            val stars = listOf(
                Offset(0.20f, 0.32f), Offset(0.77f, 0.26f), Offset(0.15f, 0.59f),
                Offset(0.84f, 0.62f), Offset(0.31f, 0.80f), Offset(0.67f, 0.82f),
            )
            stars.forEachIndexed { index, point ->
                drawCircle(
                    color = Color(0xFF75DFFF).copy(alpha = if (index % 2 == 0) 0.78f else 0.42f),
                    radius = diameter * if (index % 2 == 0) 0.009f else 0.006f,
                    center = Offset(size.width * point.x, size.height * point.y),
                )
            }
        }
        HoloBrandMark(
            modifier = Modifier.fillMaxSize(0.46f),
            glow = true,
        )
    }
}
