package com.example

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VideoCameraFront
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.Recording
import com.example.service.ScreenCaptureService
import com.example.ui.theme.*
import com.example.viewmodel.RecorderViewModel
import java.io.File
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val recordScreenLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val viewModel = ViewModelProvider(this)[RecorderViewModel::class.java]
        if (result.resultCode == RESULT_OK && result.data != null) {
            val metrics = resources.displayMetrics
            viewModel.startScreenRecording(
                context = this,
                resultCode = result.resultCode,
                data = result.data!!,
                screenWidth = metrics.widthPixels,
                screenHeight = metrics.heightPixels,
                screenDensity = metrics.densityDpi
            )
        } else {
            Toast.makeText(this, "Screen Capture Permission Denied", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                val viewModel: RecorderViewModel = viewModel()
                
                // Track lifecycle state changes to check permissions
                LaunchedEffect(Unit) {
                    viewModel.checkSystemPermissions()
                }

                MainScreen(
                    viewModel = viewModel,
                    onRequestCapture = {
                        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                        recordScreenLauncher.launch(projectionManager.createScreenCaptureIntent())
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Re-check permissions on resume (e.g., if returning from system settings)
        try {
            val viewModel = ViewModelProvider(this)[RecorderViewModel::class.java]
            viewModel.checkSystemPermissions()
        } catch (e: Exception) {
            // Ignored
        }
    }
}

@Composable
fun MainScreen(
    viewModel: RecorderViewModel,
    onRequestCapture: () -> Unit
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableStateOf(0) }
    val isRecording by viewModel.isRecording.collectAsState()
    val recordingDuration by viewModel.recordingDurationSeconds.collectAsState()
    
    val hasMicPermission by viewModel.hasMicPermission.collectAsState()
    val hasNotificationPermission by viewModel.hasNotificationPermission.collectAsState()

    // Permissions launcher
    val permissionsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        viewModel.checkSystemPermissions()
        val allGranted = permissions.values.all { it }
        if (allGranted) {
            Toast.makeText(context, "All permissions granted!", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "Permissions are required for high-quality audio and notifications", Toast.LENGTH_SHORT).show()
        }
    }

    // Function to handle recording toggle click
    val onRecordToggleClick = {
        if (isRecording) {
            viewModel.stopScreenRecording(context)
        } else {
            // Check necessary permissions first
            val neededPermissions = mutableListOf<String>()
            if (!hasMicPermission) neededPermissions.add(android.Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
                neededPermissions.add(android.Manifest.permission.POST_NOTIFICATIONS)
            }

            if (neededPermissions.isNotEmpty()) {
                permissionsLauncher.launch(neededPermissions.toTypedArray())
            } else {
                onRequestCapture()
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(PremiumBackground)
                .padding(innerPadding)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Highly Polished Top Header
            MIUIHeader()

            // Main Tab Selection Row (Professional Apple-styled Utility navigation)
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = PremiumSurface,
                contentColor = PremiumTextPrimary,
                indicator = { tabPositions ->
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                        color = PremiumBlue
                    )
                },
                divider = {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(PremiumBorder)
                    )
                }
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = {
                        Text(
                            text = "RECORDER",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = if (selectedTab == 0) PremiumBlue else PremiumTextSecondary,
                            letterSpacing = 0.5.sp
                        )
                    },
                    modifier = Modifier.testTag("tab_dashboard")
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = {
                        Text(
                            text = "GALLERY",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = if (selectedTab == 1) PremiumBlue else PremiumTextSecondary,
                            letterSpacing = 0.5.sp
                        )
                    },
                    modifier = Modifier.testTag("tab_recordings")
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = {
                        Text(
                            text = "CONFIG",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = if (selectedTab == 2) PremiumBlue else PremiumTextSecondary,
                            letterSpacing = 0.5.sp
                        )
                    },
                    modifier = Modifier.testTag("tab_settings")
                )
            }

            // Tab Content
            Box(modifier = Modifier.weight(1f)) {
                when (selectedTab) {
                    0 -> DashboardTab(
                        viewModel = viewModel,
                        isRecording = isRecording,
                        duration = recordingDuration,
                        onRecordToggle = onRecordToggleClick
                    )
                    1 -> RecordingsTab(
                        viewModel = viewModel
                    )
                    2 -> SettingsTab(
                        viewModel = viewModel
                    )
                }
            }
        }
    }
}

@Composable
fun MIUIHeader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(PremiumSurface)
            .padding(horizontal = 24.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "SYSTEM UTILITY",
                color = PremiumBlue,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Screen Recorder",
                    color = PremiumTextPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(PremiumBlue.copy(alpha = 0.12f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "PRO",
                        color = PremiumBlue,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.5.sp
                    )
                }
            }
        }
    }
}

@Composable
fun DashboardTab(
    viewModel: RecorderViewModel,
    isRecording: Boolean,
    duration: Long,
    onRecordToggle: () -> Unit
) {
    val isRootGranted by viewModel.isRootGranted.collectAsState()
    val isCheckingRoot by viewModel.isCheckingRoot.collectAsState()
    val isSimulationMode by viewModel.isSimulationMode.collectAsState()

    val hasMicPermission by viewModel.hasMicPermission.collectAsState()
    val hasOverlayPermission by viewModel.hasOverlayPermission.collectAsState()
    val hasNotificationPermission by viewModel.hasNotificationPermission.collectAsState()

    val context = LocalContext.current

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // SU Root Access Card
        item {
            val isSuccessState = isRootGranted || isSimulationMode
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = PremiumSurface
                ),
                shape = RoundedCornerShape(28.dp),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isSuccessState) EmeraldGreen.copy(alpha = 0.3f) else PremiumBorder
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (isSuccessState) EmeraldGreenLight else AlertOrangeLight),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = "Root Status",
                                tint = if (isSuccessState) EmeraldGreen else AlertOrange,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Superuser Status",
                                color = if (isSuccessState) EmeraldGreen else PremiumTextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.5.sp
                            )
                            Text(
                                text = if (isSimulationMode) {
                                    "Simulated Root: ACTIVE"
                                } else if (isRootGranted) {
                                    "Root Access Granted"
                                } else {
                                    "Root Status: Denied"
                                },
                                color = PremiumTextPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.3).sp
                            )
                        }
                        
                        // Check Root Button styled as a clean blue rounded pill
                        Button(
                            onClick = { viewModel.checkRootAccess() },
                            enabled = !isCheckingRoot,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = PremiumBlueLight,
                                contentColor = PremiumBlue,
                                disabledContainerColor = PremiumBackground,
                                disabledContentColor = PremiumTextSecondary
                            ),
                            shape = RoundedCornerShape(20.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("root_check_button")
                        ) {
                            if (isCheckingRoot) {
                                Text("Checking...", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            } else {
                                Text("Refresh", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Superuser access allows bypassing SECURE content restrictions to record applications that usually output black screens. Turn on Simulation Mode if you are using a standard unrooted environment.",
                        color = PremiumTextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )

                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider(color = PremiumBorder, thickness = 1.dp)
                    Spacer(modifier = Modifier.height(12.dp))

                    // Simulation Mode Toggle Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Simulation Mode",
                                color = PremiumTextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Bypass hardware checks for testing",
                                color = PremiumTextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = isSimulationMode,
                            onCheckedChange = { viewModel.toggleSimulationMode(it) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = PremiumBlue,
                                uncheckedThumbColor = PremiumTextSecondary,
                                uncheckedTrackColor = PremiumBorder
                            ),
                            modifier = Modifier.scale(0.85f).testTag("simulation_switch")
                        )
                    }
                }
            }
        }

        // Action Center: Live Record Controller
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = PremiumSurface
                ),
                shape = RoundedCornerShape(28.dp),
                border = BorderStroke(1.dp, PremiumBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "RECORDER HUB",
                        color = PremiumBlue,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.5.sp
                    )
                    
                    Spacer(modifier = Modifier.height(20.dp))

                    // Pulsing / Recording Circle UI
                    RecordControlCircle(
                        isRecording = isRecording,
                        duration = duration,
                        onClick = onRecordToggle
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    Text(
                        text = if (isRecording) "RECORDING IN PROGRESS" else "READY TO CAPTURE",
                        color = if (isRecording) Color.Red else PremiumTextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        letterSpacing = 0.5.sp
                    )

                    if (isRecording) {
                        val activeName by viewModel.currentRecordingName.collectAsState()
                        Text(
                            text = activeName,
                            color = PremiumTextSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    } else {
                        Text(
                            text = "Standard Android MediaProjection API is utilized to capture your screen actions smoothly, safely, and efficiently.",
                            color = PremiumTextSecondary,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            lineHeight = 16.sp,
                            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp)
                        )
                    }
                }
            }
        }

        // Permissions Status Checklist Card
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = PremiumSurface
                ),
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, PremiumBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = "System Requirements",
                        color = PremiumTextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.3).sp
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    PermissionRow(
                        title = "Microphone Access",
                        description = "Required to capture internal speech and environment narration.",
                        isGranted = hasMicPermission,
                        onRequest = {
                            val perm = arrayOf(android.Manifest.permission.RECORD_AUDIO)
                            (context as? MainActivity)?.requestPermissions(perm, 101)
                        }
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    PermissionRow(
                        title = "System Overlay Control",
                        description = "Required to display drawing shortcuts and recorder overlay buttons.",
                        isGranted = hasOverlayPermission,
                        onRequest = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                                context.startActivity(intent)
                            } else {
                                Toast.makeText(context, "Overlay permission is granted on your version", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        Spacer(modifier = Modifier.height(12.dp))
                        PermissionRow(
                            title = "Notifications Status",
                            description = "Required to show active recorder controls in the status bar.",
                            isGranted = hasNotificationPermission,
                            onRequest = {
                                val perm = arrayOf(android.Manifest.permission.POST_NOTIFICATIONS)
                                (context as? MainActivity)?.requestPermissions(perm, 102)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun RecordControlCircle(
    isRecording: Boolean,
    duration: Long,
    onClick: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition()
    val pulseScale by if (isRecording) {
        infiniteTransition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.15f,
            animationSpec = infiniteRepeatable(
                animation = tween(1000, easing = { it }),
                repeatMode = RepeatMode.Reverse
            )
        )
    } else {
        remember { mutableStateOf(1.0f) }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(160.dp)
            .clickable(onClick = onClick)
            .testTag("record_toggle_button")
    ) {
        // Glowing Background Pulse Effect
        Box(
            modifier = Modifier
                .size(130.dp)
                .scale(pulseScale)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = if (isRecording) {
                            listOf(Color.Red.copy(alpha = 0.25f), Color.Transparent)
                        } else {
                            listOf(PremiumBlue.copy(alpha = 0.15f), Color.Transparent)
                        }
                    )
                )
        )

        // Main Solid Rounded Circle Button
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(100.dp)
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        colors = if (isRecording) {
                            listOf(Color(0xFFEF4444), Color(0xFFDC2626))
                        } else {
                            listOf(PremiumBlue, Color(0xFF0056B3))
                        }
                    )
                )
        ) {
            if (isRecording) {
                // Display stopwatch duration
                val mins = duration / 60
                val secs = duration % 60
                val durationText = String.format(Locale.getDefault(), "%02d:%02d", mins, secs)

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = durationText,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else {
                Icon(
                    imageVector = Icons.Default.Videocam,
                    contentDescription = "Start Recording",
                    tint = Color.White,
                    modifier = Modifier.size(40.dp)
                )
            }
        }
    }
}

@Composable
fun PermissionRow(
    title: String,
    description: String,
    isGranted: Boolean,
    onRequest: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(PremiumBackground)
            .clickable(onClick = onRequest)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(if (isGranted) EmeraldGreenLight else AlertOrangeLight),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isGranted) Icons.Default.CheckCircle else Icons.Default.Warning,
                contentDescription = null,
                tint = if (isGranted) EmeraldGreen else AlertOrange,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = PremiumTextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = description,
                color = PremiumTextSecondary,
                fontSize = 11.sp,
                lineHeight = 14.sp
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = if (isGranted) "OK" else "GRANT",
            color = if (isGranted) EmeraldGreen else PremiumBlue,
            fontSize = 11.sp,
            fontWeight = FontWeight.Black
        )
    }
}

@Composable
fun RecordingsTab(
    viewModel: RecorderViewModel
) {
    val recordings by viewModel.allRecordings.collectAsState()
    val context = LocalContext.current

    if (recordings.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(24.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(90.dp)
                        .clip(CircleShape)
                        .background(PremiumBlueLight),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Videocam,
                        contentDescription = "No Videos",
                        tint = PremiumBlue,
                        modifier = Modifier.size(44.dp)
                    )
                }
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = "NO CAPTURED VIDEOS",
                    color = PremiumTextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    letterSpacing = 0.5.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "All your secure screen recordings will appear right here. Tap the recorder circle on the Dashboard to start your first capture!",
                    color = PremiumTextSecondary,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(recordings) { recording ->
                RecordingItemRow(
                    recording = recording,
                    onPlay = {
                        try {
                            val file = File(recording.filePath)
                            if (file.exists()) {
                                val authority = "com.aistudio.miuirecorder.kxmpzq.fileprovider"
                                val uri = FileProvider.getUriForFile(context, authority, file)
                                val playIntent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(uri, "video/mp4")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(playIntent, "Play Video with:"))
                            } else {
                                Toast.makeText(context, "Physical file not found on device", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: Exception) {
                            Toast.makeText(context, "Error playing video: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onDelete = {
                        viewModel.deleteRecording(recording)
                        Toast.makeText(context, "Video deleted", Toast.LENGTH_SHORT).show()
                    }
                )
            }
        }
    }
}

@Composable
fun RecordingItemRow(
    recording: Recording,
    onPlay: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = PremiumSurface
        ),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, PremiumBorder),
        modifier = Modifier.fillMaxWidth().testTag("recording_item_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Visual Simulated Video Thumbnail
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(PremiumBackground)
                    .clickable(onClick = onPlay),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawRect(color = PremiumBlue.copy(alpha = 0.05f))
                }
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Play Icon",
                    tint = PremiumBlue,
                    modifier = Modifier.size(32.dp)
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = recording.title,
                    color = PremiumTextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                
                Spacer(modifier = Modifier.height(4.dp))
                
                // Formatted details
                val minutes = (recording.durationMs / 1000) / 60
                val seconds = (recording.durationMs / 1000) % 60
                val durationText = String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
                
                val sizeInMb = recording.fileSize.toDouble() / (1024 * 1024)
                val sizeText = String.format(Locale.getDefault(), "%.1f MB", sizeInMb)

                Text(
                    text = "$durationText  |  $sizeText  |  ${recording.resolution}",
                    color = PremiumTextSecondary,
                    fontSize = 11.sp
                )
                
                Text(
                    text = File(recording.filePath).name,
                    color = PremiumTextSecondary.copy(alpha = 0.6f),
                    fontSize = 9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }

            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("delete_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Delete Video",
                    tint = PremiumTextSecondary
                )
            }
        }
    }
}

@Composable
fun SettingsTab(
    viewModel: RecorderViewModel
) {
    val resolution by viewModel.resolution.collectAsState()
    val bitrate by viewModel.bitrate.collectAsState()
    val fps by viewModel.fps.collectAsState()
    val recordAudio by viewModel.recordAudio.collectAsState()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Video Configuration Card
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = PremiumSurface
                ),
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, PremiumBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = "Video Parameters",
                        color = PremiumTextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.3).sp
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    // Resolution selector
                    SettingsSelectorRow(
                        label = "Resolution",
                        currentValue = resolution,
                        options = listOf("1080p", "720p", "480p"),
                        onSelect = { viewModel.updateSettings(it, bitrate, fps, recordAudio) }
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // Bitrate selector
                    val bitrateText = when (bitrate) {
                        20000000 -> "20 Mbps (Ultra)"
                        16000000 -> "16 Mbps (High)"
                        8000000 -> "8 Mbps (Standard)"
                        4000000 -> "4 Mbps (Low)"
                        else -> "8 Mbps"
                    }
                    SettingsSelectorRow(
                        label = "Video Quality",
                        currentValue = bitrateText,
                        options = listOf("20 Mbps", "16 Mbps", "8 Mbps", "4 Mbps"),
                        onSelect = {
                            val bps = when (it) {
                                "20 Mbps" -> 20000000
                                "16 Mbps" -> 16000000
                                "8 Mbps" -> 8000000
                                "4 Mbps" -> 4000000
                                else -> 8000000
                            }
                            viewModel.updateSettings(resolution, bps, fps, recordAudio)
                        }
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // FPS selector
                    SettingsSelectorRow(
                        label = "Frame Rate (FPS)",
                        currentValue = "$fps FPS",
                        options = listOf("60 FPS", "30 FPS", "24 FPS"),
                        onSelect = {
                            val frameRate = it.split(" ")[0].toInt()
                            viewModel.updateSettings(resolution, bitrate, frameRate, recordAudio)
                        }
                    )
                }
            }
        }

        // Audio Settings Card
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = PremiumSurface
                ),
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, PremiumBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = "Audio Parameters",
                        color = PremiumTextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.3).sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(PremiumBackground)
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(PremiumBlueLight),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (recordAudio) Icons.Default.Mic else Icons.Default.MicOff,
                                contentDescription = null,
                                tint = PremiumBlue,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Record Sound Source",
                                color = PremiumTextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (recordAudio) "Microphone narration is active" else "Recording in absolute silence",
                                color = PremiumTextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = recordAudio,
                            onCheckedChange = { viewModel.updateSettings(resolution, bitrate, fps, it) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = PremiumBlue,
                                uncheckedThumbColor = PremiumTextSecondary,
                                uncheckedTrackColor = PremiumBorder
                            ),
                            modifier = Modifier.testTag("audio_switch")
                        )
                    }
                }
            }
        }

        // About / Architecture Card
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = PremiumSurface
                ),
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, PremiumBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = "About Utility",
                        color = PremiumTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.3).sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "This screen recording utility implements standard, secure, and highly optimized Android foreground services to ensure record stability, low battery consumption, and zero frame-drops. It strictly respects the native security boundary of third-party secure applications.",
                        color = PremiumTextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Version: 1.1.0 Pro\nDeveloper Mode: Active",
                        color = PremiumBlue,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsSelectorRow(
    label: String,
    currentValue: String,
    options: List<String>,
    onSelect: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(PremiumBackground)
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                color = PremiumTextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = currentValue,
                color = PremiumBlue,
                fontSize = 12.sp,
                fontWeight = FontWeight.Black
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { option ->
                val isSelected = currentValue.startsWith(option.split(" ")[0])
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSelected) PremiumBlue else PremiumSurface)
                        .border(
                            width = 1.dp,
                            color = if (isSelected) Color.Transparent else PremiumBorder,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable { onSelect(option) }
                        .padding(vertical = 10.dp)
                ) {
                    Text(
                        text = option,
                        color = if (isSelected) Color.White else PremiumTextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
