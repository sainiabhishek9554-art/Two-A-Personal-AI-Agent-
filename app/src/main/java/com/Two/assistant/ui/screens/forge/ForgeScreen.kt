package com.Two.assistant.ui.screens.forge

import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.Two.assistant.forge.ForgeController
import com.Two.assistant.forge.ForgePhase
import com.Two.assistant.forge.ForgeStageDetector
import com.Two.assistant.media.AttachmentStore
import com.Two.assistant.ui.components.NovaButton
import com.Two.assistant.ui.components.NovaButtonType
import com.Two.assistant.ui.theme.InstrumentSerif
import com.Two.assistant.ui.theme.LocalNovaColors
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun ForgeScreen(
    prompt: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalNovaColors.current
    val uiState by ForgeController.uiState.collectAsState()

    val stageAccent = remember(uiState.stage) {
        try {
            Color(android.graphics.Color.parseColor(uiState.stage.accentHex))
        } catch (_: Exception) {
            Color(0xFF3FE0D0)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF06050E))
    ) {
        if (uiState.phase == ForgePhase.DONE && uiState.partialHtml.isNotBlank()) {
            // Render Generated Website Fullscreen with Result Toolbar
            Column(modifier = Modifier.fillMaxSize()) {
                // Toolbar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF15113A))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                    Text(
                        text = "Website Forge Result",
                        fontFamily = InstrumentSerif,
                        fontSize = 18.sp,
                        color = Color.White
                    )
                    Row {
                        IconButton(onClick = {
                            val file = uiState.savedFile ?: return@IconButton
                            val uri = AttachmentStore.getUriForFile(context, file)
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/html"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Share Website"))
                        }) {
                            Icon(Icons.Default.Share, contentDescription = "Share", tint = Color.White)
                        }
                        IconButton(onClick = {
                            val file = uiState.savedFile ?: return@IconButton
                            val uri = AttachmentStore.getUriForFile(context, file)
                            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, "text/html")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            try { context.startActivity(viewIntent) } catch (_: Exception) {}
                        }) {
                            Icon(Icons.Default.OpenInBrowser, contentDescription = "Browser", tint = Color.White)
                        }
                    }
                }

                // Sandboxed WebView
                AndroidView(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            webViewClient = WebViewClient()
                            loadDataWithBaseURL("https://localhost/", uiState.partialHtml, "text/html", "utf-8", null)
                        }
                    },
                    update = { view ->
                        view.loadDataWithBaseURL("https://localhost/", uiState.partialHtml, "text/html", "utf-8", null)
                    }
                )
            }
        } else {
            // Live 3D Build Scene (matching uploaded design screenshot ghr_31203149.jpg)
            Box(modifier = Modifier.fillMaxSize()) {
                // Background & Reactor Floor Canvas
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val center = Offset(w / 2, h * 0.52f)

                    // Deep indigo gradient background
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color(0xFF18173F), Color(0xFF06050E))
                        )
                    )

                    // Floor perspective grid lines
                    val gridYStart = h * 0.65f
                    for (step in 0..10) {
                        val y = gridYStart + (h - gridYStart) * (step / 10f)
                        drawLine(
                            color = stageAccent.copy(alpha = 0.15f),
                            start = Offset(0f, y),
                            end = Offset(w, y),
                            strokeWidth = 1.dp.toPx()
                        )
                    }

                    // Floor radial perspective lines
                    for (xStep in -4..4) {
                        val xBottom = w / 2 + xStep * (w / 4f)
                        drawLine(
                            color = stageAccent.copy(alpha = 0.18f),
                            start = Offset(w / 2, gridYStart),
                            end = Offset(xBottom, h),
                            strokeWidth = 1.dp.toPx()
                        )
                    }

                    // Orbit ring
                    val orbitRadiusX = w * 0.38f
                    val orbitRadiusY = h * 0.08f
                    drawOval(
                        color = stageAccent.copy(alpha = 0.4f),
                        topLeft = Offset(center.x - orbitRadiusX, center.y - orbitRadiusY),
                        size = androidx.compose.ui.geometry.Size(orbitRadiusX * 2, orbitRadiusY * 2),
                        style = Stroke(width = 1.5.dp.toPx())
                    )

                    // 6 Orbit Hexagon Nodes
                    val nodeLabels = listOf("Idea", "Structure", "Styling", "Imagery", "Motion", "Finish")
                    for (i in 0 until 6) {
                        val angle = (i * 60.0) * (Math.PI / 180.0)
                        val nx = center.x + (orbitRadiusX * cos(angle)).toFloat()
                        val ny = center.y + (orbitRadiusY * sin(angle)).toFloat()
                        val isPassed = i < uiState.stage.stageNumber
                        val isCurrent = i + 1 == uiState.stage.stageNumber

                        drawCircle(
                            color = if (isCurrent) stageAccent else if (isPassed) stageAccent.copy(alpha = 0.7f) else Color(0xFF6B6890),
                            radius = if (isCurrent) 6.dp.toPx() else 4.dp.toPx(),
                            center = Offset(nx, ny)
                        )
                    }

                    // Reactor Core Sphere
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White, stageAccent, stageAccent.copy(alpha = 0.2f), Color.Transparent),
                            center = center,
                            radius = w * 0.18f
                        ),
                        radius = w * 0.18f,
                        center = center
                    )

                    // Stacking Glass Slabs above Core
                    val slabCount = minOf(uiState.sections.size.coerceAtLeast(1), 6)
                    val slabW = w * 0.32f
                    val slabH = 14.dp.toPx()
                    for (s in 0 until slabCount) {
                        val sy = center.y - (w * 0.12f) - (s * (slabH + 6.dp.toPx()))
                        drawRoundRect(
                            color = stageAccent.copy(alpha = 0.25f),
                            topLeft = Offset(center.x - slabW / 2, sy),
                            size = androidx.compose.ui.geometry.Size(slabW, slabH),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx())
                        )
                        drawRoundRect(
                            color = stageAccent.copy(alpha = 0.8f),
                            topLeft = Offset(center.x - slabW / 2, sy),
                            size = androidx.compose.ui.geometry.Size(slabW, slabH),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()),
                            style = Stroke(width = 1.dp.toPx())
                        )
                    }
                }

                // Floating Top Chip: "Building your website" & prompt (matches reference image)
                Box(
                    modifier = Modifier
                        .padding(start = 16.dp, top = 28.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF18173F).copy(alpha = 0.85f))
                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Column {
                        Text(
                            text = "Building your website",
                            fontSize = 10.sp,
                            color = Color(0xFFA7A0CC)
                        )
                        Text(
                            text = if (prompt.isNotBlank()) prompt else "Luxury Perfume Brand",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White
                        )
                    }
                }

                // Floating Bottom Status Card (matches screenshot)
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth(0.92f)
                        .padding(bottom = 24.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xFF151A37).copy(alpha = 0.94f))
                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(22.dp))
                        .padding(16.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Row 1: Stage name & Percent
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = uiState.stage.stageName,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                Text(
                                    text = "Stage ${uiState.stage.stageNumber} of 6",
                                    fontSize = 11.sp,
                                    color = Color(0xFF8F8CB8)
                                )
                            }
                            Text(
                                text = "${uiState.progress}%",
                                fontFamily = InstrumentSerif,
                                fontSize = 32.sp,
                                color = stageAccent,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Row 2: 6-segment Progress Track
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            for (s in 1..6) {
                                val isDone = s < uiState.stage.stageNumber
                                val isCur = s == uiState.stage.stageNumber
                                val segColor = when {
                                    isDone -> stageAccent
                                    isCur -> stageAccent.copy(alpha = 0.7f)
                                    else -> Color(0xFF32355C)
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(segColor)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Row 3: 4 Equal Metrics Columns (KB written, sections, tokens/s, elapsed)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("${uiState.metrics.kbWritten}", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text("KB written", color = Color(0xFF8F8CB8), fontSize = 10.sp)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("${uiState.metrics.sectionsCount}", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text("sections", color = Color(0xFF8F8CB8), fontSize = 10.sp)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("${uiState.metrics.tokensPerSec}", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text("tokens/s", color = Color(0xFF8F8CB8), fontSize = 10.sp)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("${uiState.metrics.elapsedSec}s", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text("elapsed", color = Color(0xFF8F8CB8), fontSize = 10.sp)
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Row 4: Cancel Build button
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clickable { ForgeController.cancel(context) }
                                .testTag("cancel_forge_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Cancel build",
                                color = Color(0xFFA7A0CC),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}
