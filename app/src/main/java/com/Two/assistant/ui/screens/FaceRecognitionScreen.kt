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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.Two.assistant.data.NovaPreferences
import com.Two.assistant.ui.components.NovaButton
import com.Two.assistant.ui.components.NovaButtonType
import com.Two.assistant.ui.components.NovaGlassCard
import com.Two.assistant.ui.components.NovaSectionHeader
import com.Two.assistant.ui.components.NovaTopBar
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.nightSky
import com.Two.assistant.vision.EnrollmentScanResult
import com.Two.assistant.vision.FaceProfileStore
import com.Two.assistant.vision.FaceRecognitionEngine
import java.util.concurrent.Executors

@Composable
fun FaceRecognitionScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = LocalNovaColors.current

    LaunchedEffect(Unit) {
        FaceProfileStore.ensureLoaded(context)
    }

    val profiles by FaceProfileStore.profilesFlow.collectAsState()
    val savedUserName by NovaPreferences.getFlow(
        context,
        NovaPreferences.KEY_USER_NAME,
        ""
    ).collectAsState(initial = "")

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    var personName by remember(savedUserName, profiles.size) {
        mutableStateOf(
            savedUserName.ifBlank {
                if (profiles.none { it.isOwner }) "Owner" else ""
            }
        )
    }
    var isPrimaryOwner by remember(profiles.size) {
        mutableStateOf(profiles.none { it.isOwner })
    }

    var scanResult by remember {
        mutableStateOf(
            EnrollmentScanResult(
                faceCount = 0,
                qualityHint = "Position your face inside the frame",
                moodHint = "",
                descriptor = null
            )
        )
    }
    val capturedSamples = remember { mutableStateListOf<FloatArray>() }
    var statusMessage by remember { mutableStateOf("") }

    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            cameraExecutor.shutdown()
        }
    }

    if (hasCameraPermission) {
        DisposableEffect(lifecycleOwner, hasCameraPermission) {
            val providerFuture = ProcessCameraProvider.getInstance(context)
            val mainExecutor = ContextCompat.getMainExecutor(context)
            var cameraProvider: ProcessCameraProvider? = null

            providerFuture.addListener({
                try {
                    val provider = providerFuture.get()
                    cameraProvider = provider
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .also { imageAnalysis ->
                            imageAnalysis.setAnalyzer(cameraExecutor) { imageProxy ->
                                FaceRecognitionEngine.processEnrollmentImageProxy(context, imageProxy) { res ->
                                    mainExecutor.execute {
                                        scanResult = res
                                    }
                                }
                            }
                        }

                    provider.unbindAll()
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_FRONT_CAMERA,
                        preview,
                        analysis
                    )
                } catch (_: Exception) {
                    mainExecutor.execute {
                        scanResult = EnrollmentScanResult(0, "Unable to open front camera", "", null)
                    }
                }
            }, mainExecutor)

            onDispose {
                try {
                    cameraProvider?.unbindAll()
                } catch (_: Exception) {}
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nightSky()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            NovaTopBar(title = "Face Recognition & Vision", onBack = onBack)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Camera Enrollment Card
                NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (!hasCameraPermission) {
                            Icon(
                                imageVector = Icons.Default.Face,
                                contentDescription = "Camera permission",
                                tint = colors.accent,
                                modifier = Modifier.size(48.dp)
                            )
                            Text(
                                text = "Camera Access Needed",
                                color = colors.textPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Allow camera access so Two / Riya can register your face locally and recognize you live during Voice talks.",
                                color = colors.textSecondary,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                            NovaButton(
                                text = "Grant Camera Permission",
                                onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                                leadingIcon = Icons.Default.CameraAlt,
                                testTag = "grant_face_camera_btn"
                            )
                        } else {
                            // Front camera circular preview with lock ring
                            val ringColor = when {
                                scanResult.descriptor != null -> Color(0xFF4ADE80)
                                scanResult.faceCount == 1 -> colors.accent
                                else -> colors.rimLight
                            }

                            Box(
                                modifier = Modifier
                                    .size(210.dp)
                                    .clip(CircleShape)
                                    .border(3.dp, ringColor, CircleShape)
                                    .background(Color.Black),
                                contentAlignment = Alignment.Center
                            ) {
                                AndroidView(
                                    factory = { previewView },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            Text(
                                text = scanResult.qualityHint,
                                color = if (scanResult.descriptor != null) colors.accent else colors.textSecondary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center
                            )

                            // Sample progress dots (3 angles)
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                for (i in 0 until 3) {
                                    val filled = i < capturedSamples.size
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(if (filled) colors.accent.copy(alpha = 0.22f) else colors.surfaceRaised)
                                            .border(
                                                1.dp,
                                                if (filled) colors.accent else colors.rimLight,
                                                RoundedCornerShape(14.dp)
                                            )
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (filled) Icons.Default.CheckCircle else Icons.Default.Face,
                                            contentDescription = null,
                                            tint = if (filled) colors.accent else colors.textTertiary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "Sample ${i + 1}",
                                            color = if (filled) colors.textPrimary else colors.textTertiary,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = personName,
                                onValueChange = { personName = it },
                                label = { Text("Person Name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("face_name_input"),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = colors.textPrimary,
                                    unfocusedTextColor = colors.textPrimary,
                                    focusedBorderColor = colors.accent,
                                    unfocusedBorderColor = colors.rimLight
                                )
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Primary Owner",
                                        color = colors.textPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = "Marks this face as the phone's verified owner",
                                        color = colors.textSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                                Switch(
                                    checked = isPrimaryOwner,
                                    onCheckedChange = { isPrimaryOwner = it },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = colors.accent
                                    )
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                NovaButton(
                                    text = "Capture (${capturedSamples.size}/3)",
                                    onClick = {
                                        val desc = scanResult.descriptor
                                        if (desc == null) {
                                            statusMessage = "Hold steady so your face locks clearly before capturing."
                                        } else if (capturedSamples.size >= 3) {
                                            capturedSamples[2] = desc
                                            statusMessage = "Sample 3 updated! Tap Save Profile."
                                        } else {
                                            capturedSamples.add(desc)
                                            statusMessage = when (capturedSamples.size) {
                                                1 -> "Sample 1/3 captured! Slightly turn head or smile for Sample 2."
                                                2 -> "Sample 2/3 captured! Look straight again for Sample 3."
                                                else -> "All 3 samples captured! Tap Save Profile."
                                            }
                                        }
                                    },
                                    type = NovaButtonType.SECONDARY,
                                    leadingIcon = Icons.Default.CameraAlt,
                                    modifier = Modifier.weight(1f),
                                    testTag = "capture_face_sample_btn"
                                )

                                NovaButton(
                                    text = "Save Profile",
                                    onClick = {
                                        if (capturedSamples.isEmpty()) {
                                            val liveDesc = scanResult.descriptor
                                            if (liveDesc != null) {
                                                capturedSamples.add(liveDesc)
                                            }
                                        }
                                        if (capturedSamples.isEmpty()) {
                                            statusMessage = "Capture at least 1 clear face sample first."
                                        } else {
                                            val saved = FaceProfileStore.saveProfile(
                                                context = context,
                                                name = personName,
                                                isOwner = isPrimaryOwner,
                                                embeddings = capturedSamples.toList()
                                            )
                                            capturedSamples.clear()
                                            statusMessage = "Saved ${saved.name}${if (saved.isOwner) " (Primary Owner)" else ""} on-device!"
                                        }
                                    },
                                    type = NovaButtonType.PRIMARY,
                                    modifier = Modifier.weight(1f),
                                    testTag = "save_face_profile_btn"
                                )
                            }

                            if (statusMessage.isNotBlank()) {
                                Text(
                                    text = statusMessage,
                                    color = colors.accent,
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                // Enrolled Profiles List
                NovaSectionHeader(title = "Enrolled Faces (${profiles.size})")
                NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
                    if (profiles.isEmpty()) {
                        Text(
                            text = "No faces enrolled yet. Capture your face above so Two & Riya recognize you immediately when live camera vision is on.",
                            color = colors.textSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(4.dp)
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            profiles.forEach { profile ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(colors.surfaceRaised)
                                        .border(1.dp, colors.rimLight, RoundedCornerShape(14.dp))
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (profile.isOwner) Icons.Default.Star else Icons.Default.Face,
                                        contentDescription = null,
                                        tint = if (profile.isOwner) colors.accent else colors.textSecondary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = profile.name,
                                            color = colors.textPrimary,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "${if (profile.isOwner) "Primary Owner • " else ""}${profile.embeddings.size} sample(s) saved locally",
                                            color = colors.textSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                    IconButton(
                                        onClick = { FaceProfileStore.deleteProfile(context, profile.id) },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = "Delete ${profile.name}",
                                            tint = colors.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // On-device privacy note
                NovaGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "100% On-Device Face Recognition: Your face descriptors stay private in local app storage and are matched locally using ML Kit.",
                            color = colors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}
