package com.rozhaustech.orientationlab

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color

@Composable
fun PreviewAspectMask(
    screenApertureAspect: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val targetAspect = screenApertureAspect
        val availableAspect = size.width / size.height
        if (availableAspect > targetAspect) {
            val apertureWidth = size.height * targetAspect
            val barWidth = ((size.width - apertureWidth) / 2f).coerceAtLeast(0f)
            drawRect(Color.Black, Offset.Zero, Size(barWidth, size.height))
            drawRect(Color.Black, Offset(size.width - barWidth, 0f), Size(barWidth, size.height))
        } else {
            val apertureHeight = size.width / targetAspect
            val barHeight = ((size.height - apertureHeight) / 2f).coerceAtLeast(0f)
            drawRect(Color.Black, Offset.Zero, Size(size.width, barHeight))
            drawRect(Color.Black, Offset(0f, size.height - barHeight), Size(size.width, barHeight))
        }
    }
}