package com.Two.assistant.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val LocalBottomBarInset = compositionLocalOf { 80.dp }

@Composable
fun Modifier.nightSky(): Modifier {
    val colors = LocalNovaColors.current
    return this
        .background(
            brush = Brush.verticalGradient(
                colors = listOf(colors.backgroundGradientTop, colors.background)
            )
        )
        .drawBehind {
            // Draw subtle starry background dots
            val seedPoints = listOf(
                Offset(size.width * 0.12f, size.height * 0.08f),
                Offset(size.width * 0.85f, size.height * 0.15f),
                Offset(size.width * 0.25f, size.height * 0.32f),
                Offset(size.width * 0.72f, size.height * 0.44f),
                Offset(size.width * 0.15f, size.height * 0.65f),
                Offset(size.width * 0.88f, size.height * 0.78f)
            )
            for (p in seedPoints) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.35f),
                    radius = 1.8f,
                    center = p
                )
            }
        }
}

@Composable
fun Modifier.depthSurface(
    shape: Shape = RoundedCornerShape(20.dp),
    elevation: Dp = 6.dp
): Modifier {
    val colors = LocalNovaColors.current
    return this
        .shadow(elevation, shape, ambientColor = colors.depthShadow, spotColor = colors.depthShadow)
        .clip(shape)
        .background(colors.surfaceGlass)
        .border(1.dp, colors.rimLight, shape)
}
