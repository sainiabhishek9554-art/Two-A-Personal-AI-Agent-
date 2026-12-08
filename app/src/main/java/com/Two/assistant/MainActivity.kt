package com.Two.assistant

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.Two.assistant.call.CallNotificationHelper
import com.Two.assistant.forge.ForgeController
import com.Two.assistant.ui.fx.ListeningEdgeGlow
import com.Two.assistant.ui.fx.OrbStyle
import com.Two.assistant.ui.fx.TwoOrb
import com.Two.assistant.ui.fx.TwoSplash3D
import com.Two.assistant.ui.screens.AboutScreen
import com.Two.assistant.ui.screens.AiEngineScreen
import com.Two.assistant.ui.screens.ChatScreen
import com.Two.assistant.ui.screens.DebugHubScreen
import com.Two.assistant.ui.screens.FaceRecognitionScreen
import com.Two.assistant.ui.screens.HomeScreen
import com.Two.assistant.ui.screens.MemoryScreen
import com.Two.assistant.ui.screens.OrbPickerScreen
import com.Two.assistant.ui.screens.PermissionsScreen
import com.Two.assistant.ui.screens.PersonaPickerScreen
import com.Two.assistant.ui.screens.SettingsScreen
import com.Two.assistant.ui.screens.SketchScreen
import com.Two.assistant.ui.screens.VoiceScreen
import com.Two.assistant.ui.screens.autoreply.AutoReplyScreen
import com.Two.assistant.ui.screens.call.CallAssistantScreen
import com.Two.assistant.ui.screens.call.CallTranscriptScreen
import com.Two.assistant.ui.screens.forge.ForgeScreen
import com.Two.assistant.ui.theme.LocalNovaColors
import com.Two.assistant.ui.theme.TwoTheme
import com.Two.assistant.ui.theme.nightSky

class MainActivity : ComponentActivity() {
    private val pendingDeepLinkRoute = mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingDeepLinkRoute.value = intent.getStringExtra(CallNotificationHelper.EXTRA_OPEN_ROUTE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        try {
            installSplashScreen()
        } catch (e: Throwable) {
            android.util.Log.w("MainActivity", "Splash screen installation fallback", e)
        }
        super.onCreate(savedInstanceState)
        pendingDeepLinkRoute.value = intent?.getStringExtra(CallNotificationHelper.EXTRA_OPEN_ROUTE)
        enableEdgeToEdge()

        setContent {
            val themeMode by com.Two.assistant.data.NovaPreferences.getFlow(
                this,
                com.Two.assistant.data.NovaPreferences.KEY_THEME_MODE,
                com.Two.assistant.data.NovaPreferences.DEFAULT_THEME
            ).collectAsState(initial = com.Two.assistant.data.NovaPreferences.DEFAULT_THEME)

            val reducedMotion by com.Two.assistant.data.NovaPreferences.getFlow(
                this,
                com.Two.assistant.data.NovaPreferences.KEY_REDUCED_MOTION,
                false
            ).collectAsState(initial = false)

            val sentimentSnapshot by com.Two.assistant.sentiment.SentimentStateManager.snapshot.collectAsState()

            LaunchedEffect(Unit) {
                com.Two.assistant.sentiment.SentimentStateManager.refreshFromDatabase(this@MainActivity)
            }

            val useDarkTheme = when (themeMode) {
                "LIGHT" -> false
                "SYSTEM" -> isSystemInDarkTheme()
                else -> true
            }

            TwoTheme(
                darkTheme = useDarkTheme,
                reducedMotion = reducedMotion,
                emotionalTone = sentimentSnapshot.tone,
                emotionalIntensity = sentimentSnapshot.intensity
            ) {
                val navController = rememberNavController()
                val navBackStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = navBackStackEntry?.destination?.route ?: "home"
                val deepLinkTarget by pendingDeepLinkRoute

                LaunchedEffect(deepLinkTarget) {
                    val target = deepLinkTarget
                    if (!target.isNullOrBlank()) {
                        pendingDeepLinkRoute.value = null
                        navController.navigate(target) { launchSingleTop = true }
                    }
                }

                var splashFinished by remember { mutableStateOf(false) }

                Box(modifier = Modifier.fillMaxSize()) {
                    Scaffold(
                        modifier = Modifier.fillMaxSize().nightSky(),
                        bottomBar = {
                            val mainRoutes = setOf("home", "chat", "memory", "settings")
                            if (currentRoute in mainRoutes) {
                                FloatingBottomBar(
                                    currentRoute = currentRoute,
                                    onNavigate = { route ->
                                        if (route == "voice") {
                                            navController.navigate("voice")
                                        } else {
                                            navController.navigate(route) {
                                                popUpTo("home") { saveState = true }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    ) { innerPadding ->
                        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                            NavHost(
                                navController = navController,
                                startDestination = "home",
                                modifier = Modifier.fillMaxSize()
                            ) {
                                composable("home") {
                                    HomeScreen(
                                        onNavigateToVoice = { navController.navigate("voice") },
                                        onNavigateToChat = { navController.navigate("chat") },
                                        onNavigateToSettings = { navController.navigate("settings") },
                                        onNavigateToForge = { prompt ->
                                            ForgeController.start(this@MainActivity, prompt)
                                            navController.navigate("forge")
                                        },
                                        onNavigateToDoctor = { navController.navigate("doctor") },
                                        onNavigateToCallAssistant = { navController.navigate("call_assistant") },
                                        onNavigateToAutoReply = { navController.navigate("auto_reply") }
                                    )
                                }

                                composable("voice") {
                                    VoiceScreen(
                                        onClose = { navController.popBackStack() },
                                        onAttach = { /* Open file/photo picker */ }
                                    )
                                }

                                composable("chat") {
                                    ChatScreen(
                                        onBack = { navController.popBackStack() },
                                        onNavigateToVoice = { navController.navigate("voice") },
                                        onNavigateToForge = { prompt ->
                                            ForgeController.start(this@MainActivity, prompt)
                                            navController.navigate("forge")
                                        },
                                        onAttach = { /* Open attach picker */ }
                                    )
                                }

                                composable("settings") {
                                    SettingsScreen(
                                        onBack = { navController.popBackStack() },
                                        onNavigateToAiEngine = { navController.navigate("ai_engine") },
                                        onNavigateToPersonas = { navController.navigate("personas") },
                                        onNavigateToOrbStyle = { navController.navigate("orb_style") },
                                        onNavigateToMemory = { navController.navigate("memory") },
                                        onNavigateToFaceRecognition = { navController.navigate("face_recognition") },
                                        onNavigateToCallAssistant = { navController.navigate("call_assistant") },
                                        onNavigateToAutoReply = { navController.navigate("auto_reply") },
                                        onNavigateToPermissions = { navController.navigate("permissions") },
                                        onNavigateToDoctor = { navController.navigate("doctor") },
                                        onNavigateToSketch = { navController.navigate("sketch") },
                                        onNavigateToAbout = { navController.navigate("about") }
                                    )
                                }

                                composable("auto_reply") {
                                    AutoReplyScreen(
                                        onBack = { navController.popBackStack() }
                                    )
                                }

                                composable("call_assistant") {
                                    CallAssistantScreen(
                                        onBack = { navController.popBackStack() },
                                        onOpenTranscript = { sessionId ->
                                            navController.navigate("call_transcript/$sessionId")
                                        }
                                    )
                                }

                                composable(
                                    route = "call_transcript/{sessionId}",
                                    arguments = listOf(navArgument("sessionId") { type = NavType.StringType })
                                ) { entry ->
                                    val sessionId = entry.arguments?.getString("sessionId").orEmpty()
                                    CallTranscriptScreen(
                                        sessionId = sessionId,
                                        onBack = { navController.popBackStack() }
                                    )
                                }

                                composable("ai_engine") {
                                    AiEngineScreen(
                                        onBack = { navController.popBackStack() },
                                        onNavigateToDoctor = { navController.navigate("doctor") }
                                    )
                                }

                                composable("personas") {
                                    PersonaPickerScreen(onBack = { navController.popBackStack() })
                                }

                                composable("orb_style") {
                                    OrbPickerScreen(onBack = { navController.popBackStack() })
                                }

                                composable("memory") {
                                    MemoryScreen(onBack = { navController.popBackStack() })
                                }

                                composable("face_recognition") {
                                    FaceRecognitionScreen(onBack = { navController.popBackStack() })
                                }

                                composable("permissions") {
                                    PermissionsScreen(onBack = { navController.popBackStack() })
                                }

                                composable("doctor") {
                                    DebugHubScreen(onBack = { navController.popBackStack() })
                                }

                                composable("sketch") {
                                    SketchScreen(onBack = { navController.popBackStack() })
                                }

                                composable("about") {
                                    AboutScreen(onBack = { navController.popBackStack() })
                                }

                                composable("forge") {
                                    ForgeScreen(
                                        prompt = ForgeController.uiState.value.prompt,
                                        onBack = { navController.popBackStack() }
                                    )
                                }
                            }
                        }
                    }

                    // Ambient Edge Glow Dialog when Two is listening/acting
                    ListeningEdgeGlow()

                    // Cinematic Once-per-process Splash Intro
                    if (!splashFinished) {
                        TwoSplash3D(onFinish = { splashFinished = true })
                    }
                }
            }
        }
    }
}

@Composable
fun FloatingBottomBar(
    currentRoute: String,
    onNavigate: (String) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val colors = LocalNovaColors.current
    val savedOrbName by com.Two.assistant.data.NovaPreferences.getFlow(
        context,
        com.Two.assistant.data.NovaPreferences.KEY_ORB_STYLE,
        com.Two.assistant.data.NovaPreferences.DEFAULT_ORB_STYLE
    ).collectAsState(initial = com.Two.assistant.data.NovaPreferences.DEFAULT_ORB_STYLE)
    val orbStyle = remember(savedOrbName) {
        OrbStyle.entries.firstOrNull { it.name.equals(savedOrbName, ignoreCase = true) } ?: OrbStyle.SOLARIS
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(32.dp))
                .background(colors.surfaceGlass)
                .border(1.dp, colors.rimLight, RoundedCornerShape(32.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            BottomNavItem(
                icon = Icons.Default.Home,
                label = "Home",
                isSelected = currentRoute == "home",
                onClick = { onNavigate("home") },
                modifier = Modifier.weight(1f)
            )
            BottomNavItem(
                icon = Icons.Default.ChatBubbleOutline,
                label = "Chat",
                isSelected = currentRoute == "chat",
                onClick = { onNavigate("chat") },
                modifier = Modifier.weight(1f)
            )

            // Center Talk Orb
            Box(
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(colors.accent)
                    .clickable { onNavigate("voice") }
                    .testTag("center_talk_orb_button"),
                contentAlignment = Alignment.Center
            ) {
                TwoOrb(
                    style = orbStyle,
                    size = 44.dp
                )
            }

            BottomNavItem(
                icon = Icons.Default.Psychology,
                label = "Memory",
                isSelected = currentRoute == "memory",
                onClick = { onNavigate("memory") },
                modifier = Modifier.weight(1f)
            )
            BottomNavItem(
                icon = Icons.Default.Settings,
                label = "Settings",
                isSelected = currentRoute == "settings",
                onClick = { onNavigate("settings") },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
fun BottomNavItem(
    icon: ImageVector,
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalNovaColors.current
    val tint = if (isSelected) colors.accent else colors.textTertiary

    Column(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(horizontal = 2.dp, vertical = 6.dp)
            .testTag("bottom_nav_${label.lowercase()}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(21.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 11.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
