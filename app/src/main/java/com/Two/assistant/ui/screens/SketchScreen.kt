package com.Two.assistant.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.Two.assistant.media.AttachmentStore
import com.Two.assistant.media.PhotoToSketchEngine
import com.Two.assistant.media.SketchStyle
import com.Two.assistant.ui.components.NovaButton
import com.Two.assistant.ui.components.NovaButtonType
import com.Two.assistant.ui.components.NovaGlassCard
import com.Two.assistant.ui.components.NovaTopBar
import com.Two.assistant.ui.theme.InstrumentSerif
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.nightSky
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun SketchScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalNovaColors.current
    val scope = rememberCoroutineScope()

    var selectedStyle by remember { mutableStateOf(SketchStyle.PENCIL) }
    var convertedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isProcessing by remember { mutableStateOf(false) }

    fun processLatestPhoto() {
        isProcessing = true
        scope.launch {
            val attachments = AttachmentStore.getAllAttachments()
            val photo = attachments.firstOrNull { it.mimeType.contains("image") }
            if (photo != null) {
                val bmp = PhotoToSketchEngine.convert(File(photo.localFilePath), selectedStyle)
                convertedBitmap = bmp
            }
            isProcessing = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nightSky()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            NovaTopBar(title = "Photo to Artistic Sketch", onBack = onBack)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "High-speed on-device sketch engine with authentic paper texture. 100% private and offline.",
                    fontSize = 13.sp,
                    color = colors.textSecondary
                )

                // Preview Card
                NovaGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        if (convertedBitmap != null) {
                            Image(
                                bitmap = convertedBitmap!!.asImageBitmap(),
                                contentDescription = "Sketch preview",
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(12.dp))
                            )
                        } else {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = if (isProcessing) "Rendering ${selectedStyle.displayName}..." else "Select style & tap Convert",
                                    fontFamily = InstrumentSerif,
                                    fontSize = 18.sp,
                                    color = colors.textPrimary
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Supports Pencil, Fine Line, Charcoal, Ink & Colored",
                                    fontSize = 12.sp,
                                    color = colors.accent
                                )
                            }
                        }
                    }
                }

                // Style Selector Chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (style in SketchStyle.entries) {
                        val isSel = selectedStyle == style
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (isSel) colors.accent else colors.surfaceRaised)
                                .border(1.dp, colors.rimLight, RoundedCornerShape(16.dp))
                                .clickable {
                                    selectedStyle = style
                                    processLatestPhoto()
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = style.displayName,
                                color = if (isSel) colors.onAccent else colors.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                // Action Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    NovaButton(
                        text = if (isProcessing) "Processing..." else "Convert Photo",
                        onClick = { processLatestPhoto() },
                        type = NovaButtonType.PRIMARY,
                        modifier = Modifier.weight(1f)
                    )
                    NovaButton(
                        text = "Use for Post",
                        onClick = { /* Attached to post */ },
                        type = NovaButtonType.SECONDARY,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(30.dp))
            }
        }
    }
}
