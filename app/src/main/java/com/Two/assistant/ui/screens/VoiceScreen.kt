package com.Two.assistant.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.Two.assistant.data.NovaPreferences
import com.Two.assistant.ui.components.NovaButton
import com.Two.assistant.ui.components.NovaButtonType
import com.Two.assistant.ui.components.StatusChip
import com.Two.assistant.ui.components.StatusLight
import com.Two.assistant.ui.fx.OrbStyle
import com.Two.assistant.ui.fx.TwoOrb
import com.Two.assistant.ui.theme.InstrumentSerif
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.nightSky
import com.Two.assistant.vision.FaceRecognitionEngine
import com.Two.assistant.vision.VisionStateManager
import com.Two.assistant.voice.VoiceActiveMode
import com.Two.assistant.voice.VoiceSessionManager
import com.Two.assistant.voice.VoiceState
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import kotlin.math.cos
import kotlin.math.sin

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VoiceScreen(
    onClose: () -> Unit,
    onAttach: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = LocalNovaColors.current
    val scope = rememberCoroutineScope()

    val voiceState by VoiceSessionManager.state.collectAsState()
    val liveRms by VoiceSessionManager.liveRms.collectAsState()
    val statusText by VoiceSessionManager.statusText.collectAsState()
    val enginesInUse by VoiceSessionManager.enginesInUse.collectAsState()
    val isMuted by VoiceSessionManager.isMuted.collectAsState()
    val activeMode by VoiceSessionManager.activeMode.collectAsState()
    val userCaption by VoiceSessionManager.userCaption.collectAsState()
    val assistantCaption by VoiceSessionManager.assistantCaption.collectAsState()
    val visionSnapshot by VisionStateManager.snapshot.collectAsState()

    val savedOrbName by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_ORB_STYLE,
        NovaPreferences.DEFAULT_ORB_STYLE
    ).collectAsState(initial = NovaPreferences.DEFAULT_ORB_STYLE)
    val orbStyle = remember(savedOrbName) {
        OrbStyle.entries.firstOrNull { it.name.equals(savedOrbName, ignoreCase = true) } ?: OrbStyle.SOLARIS
    }

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var cameraVisionEnabled by remember { mutableStateOf(false) }
    var useFrontCamera by remember { mutableStateOf(true) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (granted) {
            VoiceSessionManager.start(context)
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) {
            cameraVisionEnabled = true
        }
    }

    val visionExecutor = remember { Executors.newSingleThreadExecutor() }
    val visionPreviewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            VisionStateManager.clear()
            FaceRecognitionEngine.resetSmoothing()
            visionExecutor.shutdown()
        }
    }

    if (cameraVisionEnabled && hasCameraPermission) {
        DisposableEffect(lifecycleOwner, cameraVisionEnabled, useFrontCamera) {
            VisionStateManager.setCameraActive(true, useFrontCamera)
            val providerFuture = ProcessCameraProvider.getInstance(context)
            val mainExecutor = ContextCompat.getMainExecutor(context)
            var cameraProvider: ProcessCameraProvider? = null

            providerFuture.addListener({
                try {
                    val provider = providerFuture.get()
                    cameraProvider = provider
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = visionPreviewView.surfaceProvider
                    }
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .also { imageAnalysis ->
                            imageAnalysis.setAnalyzer(visionExecutor) { imageProxy ->
                                FaceRecognitionEngine.processLiveImageProxy(
                                    context = context,
                                    imageProxy = imageProxy,
                                    isFrontCamera = useFrontCamera,
                                    onThrottledJpegFrame = { jpegBytes ->
                                        VoiceSessionManager.sendLiveVideoFrame(jpegBytes)
                                    }
                                )
                            }
                        }

                    val selector = if (useFrontCamera) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }

                    provider.unbindAll()
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
                } catch (_: Exception) {}
            }, mainExecutor)

            onDispose {
                try {
                    cameraProvider?.unbindAll()
                } catch (_: Exception) {}
            }
        }
    } else {
        LaunchedEffect(cameraVisionEnabled) {
            if (!cameraVisionEnabled) {
                VisionStateManager.clear()
                FaceRecognitionEngine.resetSmoothing()
            }
        }
    }

    // Request mic permission if needed, then start voice session
    LaunchedEffect(Unit) {
        if (hasMicPermission) {
            VoiceSessionManager.start(context)
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val statusLight = when (voiceState) {
        VoiceState.ERROR -> StatusLight.RED
        VoiceState.CONNECTING, VoiceState.THINKING, VoiceState.MUTED, VoiceState.IDLE -> StatusLight.AMBER
        VoiceState.LISTENING, VoiceState.SPEAKING, VoiceState.ACTING, VoiceState.WAKE -> StatusLight.GREEN
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nightSky()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top bar: Engine chip, Mode Switcher & Close
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusChip(
                    label = enginesInUse,
                    light = statusLight,
                    onClick = if (voiceState == VoiceState.ERROR) {
                        { VoiceSessionManager.retryLive(context) }
                    } else null
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (hasMicPermission) {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(colors.surfaceGlass)
                                .border(1.dp, colors.rimLight, RoundedCornerShape(20.dp))
                                .clickable {
                                    if (activeMode == VoiceActiveMode.LIVE) {
                                        VoiceSessionManager.switchToPipeline(context)
                                    } else {
                                        VoiceSessionManager.retryLive(context)
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("voice_mode_switch_button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (activeMode == VoiceActiveMode.LIVE) Icons.Default.SwapHoriz else Icons.Default.Refresh,
                                contentDescription = if (activeMode == VoiceActiveMode.LIVE) "Switch to Pipeline" else "Retry Live",
                                tint = colors.accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (activeMode == VoiceActiveMode.LIVE) "Pipeline" else "Retry Live",
                                color = colors.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.size(48.dp).testTag("close_voice_screen")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = colors.textPrimary)
                    }
                }
            }

            // Center Orb (70% width) with 48 amplitude audio bars (long-press cycles orb style)
            Box(
                modifier = Modifier
                    .size(270.dp)
                    .combinedClickable(
                        onClick = {
                            if (voiceState == VoiceState.ERROR || voiceState == VoiceState.IDLE) {
                                VoiceSessionManager.start(context)
                            }
                        },
                        onLongClick = {
                            val nextIdx = (OrbStyle.entries.indexOf(orbStyle) + 1) % OrbStyle.entries.size
                            val nextStyle = OrbStyle.entries[nextIdx]
                            scope.launch {
                                NovaPreferences.set(context, NovaPreferences.KEY_ORB_STYLE, nextStyle.name)
                            }
                        }
                    )
                    .testTag("voice_orb_container"),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2, size.height / 2)
                    val baseR = size.width / 2 * 0.76f
                    val barCount = 48

                    for (i in 0 until barCount) {
                        val angle = (i * (360.0 / barCount)) * (Math.PI / 180.0)
                        val barLength = 4.dp.toPx() + (liveRms * 32.dp.toPx() * ((i % 4 + 1) / 4f))

                        val startX = center.x + (baseR * cos(angle)).toFloat()
                        val startY = center.y + (baseR * sin(angle)).toFloat()
                        val endX = center.x + ((baseR + barLength) * cos(angle)).toFloat()
                        val endY = center.y + ((baseR + barLength) * sin(angle)).toFloat()

                        drawLine(
                            color = if (voiceState == VoiceState.SPEAKING) colors.accent else colors.accent.copy(alpha = 0.55f),
                            start = Offset(startX, startY),
                            end = Offset(endX, endY),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }

                TwoOrb(
                    state = voiceState,
                    style = orbStyle,
                    amplitude = liveRms,
                    size = 205.dp
                )
            }

            // Status & Live Captions
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
            ) {
                if (!hasMicPermission) {
                    Text(
                        text = "Microphone access required",
                        fontFamily = InstrumentSerif,
                        fontSize = 26.sp,
                        fontStyle = FontStyle.Italic,
                        color = colors.textPrimary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    NovaButton(
                        text = "Grant Microphone Permission",
                        onClick = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                        type = NovaButtonType.PRIMARY
                    )
                } else {
                    Text(
                        text = statusText,
                        fontFamily = InstrumentSerif,
                        fontSize = 26.sp,
                        fontStyle = FontStyle.Italic,
                        color = colors.textPrimary,
                        textAlign = TextAlign.Center
                    )

                    if (userCaption.isNotBlank() || assistantCaption.isNotBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(colors.surfaceGlass)
                                .border(1.dp, colors.rimLight, RoundedCornerShape(18.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (userCaption.isNotBlank()) {
                                Text(
                                    text = "You: $userCaption",
                                    fontSize = 13.sp,
                                    color = colors.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (assistantCaption.isNotBlank()) {
                                Text(
                                    text = assistantCaption,
                                    fontSize = 14.sp,
                                    color = colors.textPrimary,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Barge-in active • Long-press orb to switch style (${orbStyle.displayName})",
                            fontSize = 12.sp,
                            color = colors.textTertiary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            // Bottom Frosted Control Row (Mute, Stop in red, Camera Vision, Attach)
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(32.dp))
                    .background(colors.surfaceGlass)
                    .border(1.dp, colors.rimLight, RoundedCornerShape(32.dp))
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { VoiceSessionManager.toggleMute() },
                    modifier = Modifier.size(48.dp).testTag("voice_mute_button")
                ) {
                    Icon(
                        if (isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                        contentDescription = if (isMuted) "Unmute" else "Mute",
                        tint = if (isMuted) colors.error else colors.textPrimary
                    )
                }

                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(colors.error.copy(alpha = 0.85f))
                        .clickable { VoiceSessionManager.stop(context) }
                        .testTag("voice_stop_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Stop, contentDescription = "Stop", tint = Color.White, modifier = Modifier.size(28.dp))
                }

                IconButton(
                    onClick = {
                        if (!hasCameraPermission) {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        } else {
                            cameraVisionEnabled = !cameraVisionEnabled
                        }
                    },
                    modifier = Modifier.size(48.dp).testTag("voice_camera_toggle")
                ) {
                    Icon(
                        if (cameraVisionEnabled) Icons.Default.Videocam else Icons.Default.VideocamOff,
                        contentDescription = if (cameraVisionEnabled) "Turn off live camera vision" else "Turn on live camera vision",
                        tint = if (cameraVisionEnabled) Color(0xFF4ADE80) else colors.textPrimary
                    )
                }

                IconButton(
                    onClick = onAttach,
                    modifier = Modifier.size(48.dp).testTag("voice_attach_button")
                ) {
                    Icon(Icons.Default.AttachFile, contentDescription = "Attach", tint = colors.accent)
                }
            }
        }

        // Floating Camera Vision PiP with real-time on-device Face Recognition badge
        if (cameraVisionEnabled && hasCameraPermission) {
            val pipBorderColor = when {
                visionSnapshot.recognizedName != null -> Color(0xFF4ADE80)
                visionSnapshot.faceCount > 0 -> colors.accent
                else -> colors.rimLight
            }
            val faceLabel = when {
                visionSnapshot.recognizedName != null -> {
                    val ownerStar = if (visionSnapshot.isOwner) " ★" else ""
                    "${visionSnapshot.recognizedName}$ownerStar • ${visionSnapshot.confidencePercent}%"
                }
                visionSnapshot.faceCount > 0 -> "Unknown (${visionSnapshot.faceCount})"
                else -> "Scanning..."
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 74.dp, end = 18.dp)
                    .size(width = 118.dp, height = 160.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .border(1.5.dp, pipBorderColor, RoundedCornerShape(18.dp))
                    .background(Color.Black)
                    .testTag("voice_camera_pip")
            ) {
                AndroidView(
                    factory = { visionPreviewView },
                    modifier = Modifier.fillMaxSize()
                )

                // Flip camera (Front / Back)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .clickable { useFrontCamera = !useFrontCamera }
                        .testTag("voice_camera_flip"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Cameraswitch,
                        contentDescription = "Flip camera",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }

                // Recognized face overlay pill
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = faceLabel,
                        color = if (visionSnapshot.recognizedName != null) Color(0xFF86EFAC) else Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

