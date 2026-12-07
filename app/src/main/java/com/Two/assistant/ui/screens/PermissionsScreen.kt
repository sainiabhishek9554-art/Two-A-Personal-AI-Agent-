package com.Two.assistant.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.Two.assistant.ui.components.NovaButton
import com.Two.assistant.ui.components.NovaButtonType
import com.Two.assistant.ui.components.NovaGlassCard
import com.Two.assistant.ui.components.NovaTopBar
import com.Two.assistant.ui.components.StatusChip
import com.Two.assistant.ui.components.StatusLight
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.nightSky

data class PermissionItem(
    val name: String,
    val permissionString: String?,
    val description: String
)

@Composable
fun PermissionsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalNovaColors.current

    var checkTrigger by remember { mutableStateOf(0) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        checkTrigger++
    }

    val permissionsList = listOf(
        PermissionItem("Microphone", Manifest.permission.RECORD_AUDIO, "Required for voice interactions and hands-free wake word"),
        PermissionItem("Camera", Manifest.permission.CAMERA, "Used only on-demand for Live Camera Vision and on-device face recognition"),
        PermissionItem("Notifications", if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.POST_NOTIFICATIONS else null, "Shows active listening status and reminders"),
        PermissionItem("Contacts", Manifest.permission.READ_CONTACTS, "Resolves contact names when asking to message or call"),
        PermissionItem("Phone Calls", Manifest.permission.CALL_PHONE, "Initiates confirmed phone calls directly"),
        PermissionItem("SMS", Manifest.permission.SEND_SMS, "Sends confirmed SMS messages (Direct flavor)")
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nightSky()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            NovaTopBar(title = "App Permissions", onBack = onBack)

            Text(
                text = "Two AI requests permissions just-in-time when you ask for specific tasks. Sensitive data never leaves your device.",
                color = colors.textSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(permissionsList) { item ->
                    val isGranted = if (item.permissionString == null) true else {
                        ContextCompat.checkSelfPermission(context, item.permissionString) == PackageManager.PERMISSION_GRANTED
                    }

                    NovaGlassCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.name, color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                Text(item.description, color = colors.textSecondary, fontSize = 12.sp)
                            }
                            if (isGranted) {
                                StatusChip("Granted", StatusLight.GREEN)
                            } else {
                                NovaButton(
                                    text = "Grant",
                                    onClick = {
                                        item.permissionString?.let {
                                            permissionLauncher.launch(arrayOf(it))
                                        }
                                    },
                                    type = NovaButtonType.PRIMARY
                                )
                            }
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                NovaButton(
                    text = "Open System Settings",
                    onClick = {
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", context.packageName, null)
                        }
                        context.startActivity(intent)
                    },
                    type = NovaButtonType.SECONDARY,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
