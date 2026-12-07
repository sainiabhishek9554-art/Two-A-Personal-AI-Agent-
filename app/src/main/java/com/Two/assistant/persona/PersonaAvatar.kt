package com.Two.assistant.persona

import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.Two.assistant.sentiment.SentimentStateManager
import com.Two.assistant.ui.theme.LocalNovaColors

@Composable
fun PersonaAvatar(
    personaId: String,
    size: Dp = 48.dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = LocalNovaColors.current
    val sentiment by SentimentStateManager.snapshot.collectAsState()
    val persona = remember(personaId) { PersonaAssets.getPersona(personaId) }

    if (personaId == "two_gf_riya") {
        RiyaExpressionAvatar(
            tone = sentiment.tone,
            intensity = sentiment.intensity,
            size = size,
            modifier = modifier
        )
        return
    }

    val drawableResult = remember(persona.drawableRes) {
        runCatching {
            context.resources.getResourceName(persona.drawableRes)
            persona.drawableRes
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .border(1.5.dp, colors.accent.copy(alpha = 0.55f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (drawableResult.isSuccess && drawableResult.getOrNull() != null) {
            Image(
                painter = painterResource(id = drawableResult.getOrThrow()),
                contentDescription = persona.name,
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape),
                contentScale = ContentScale.Crop
            )
        } else {
            Log.w("PersonaAvatar", "Failed loading image for persona: $personaId")
            // Generated gradient-and-initial fallback: never renders blank
            val gradient = Brush.linearGradient(
                colors = listOf(colors.backgroundGradientTop, colors.accentSecondary, colors.accent)
            )
            Box(
                modifier = Modifier
                    .size(size)
                    .background(gradient, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                val initial = persona.name.firstOrNull()?.uppercase() ?: "T"
                Text(
                    text = initial,
                    color = Color.White,
                    fontSize = (size.value * 0.45f).sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
