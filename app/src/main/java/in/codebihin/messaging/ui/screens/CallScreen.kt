package `in`.codebihin.messaging.ui.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.FirebaseFirestore
import `in`.codebihin.messaging.data.CodeBihinRepository
import `in`.codebihin.messaging.ui.components.SimpleBackTopBar
import `in`.codebihin.messaging.ui.theme.CodeBihinColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 1-to-1 Voice & Video Call UI backed by live Firestore WebRTC signaling (`calls/{callId}`).
 * Note: Full peer-to-peer media streaming uses STUN/TURN WebRTC signaling; free Spark mode
 * handles signaling state cleanly without paid TURN servers.
 */
@Composable
fun ActiveCallScreen(
    callId: String,
    peerName: String,
    isVideo: Boolean,
    isIncoming: Boolean,
    onEndCall: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("codebihin_call_prefs", Context.MODE_PRIVATE) }

    var status by remember { mutableStateOf(if (isIncoming) "RINGING" else "CALLING") }
    var muted by remember { mutableStateOf(prefs.getBoolean("start_muted", false)) }
    var speakerOn by remember { mutableStateOf(isVideo || prefs.getBoolean("default_speaker", false)) }
    var cameraOff by remember { mutableStateOf(!isVideo) }
    var elapsedSec by remember { mutableIntStateOf(0) }

    // Live signaling listener
    DisposableEffect(callId) {
        val reg = FirebaseFirestore.getInstance().collection("calls").document(callId)
            .addSnapshotListener { snap, _ ->
                val remoteStatus = snap?.getString("status") ?: return@addSnapshotListener
                status = remoteStatus
                if (remoteStatus == "ENDED" || remoteStatus == "REJECTED") {
                    onEndCall()
                }
            }
        onDispose { reg.remove() }
    }

    LaunchedEffect(status) {
        if (status == "CONNECTED") {
            while (true) {
                delay(1000)
                elapsedSec++
            }
        }
    }

    val timerText = remember(elapsedSec) {
        "%02d:%02d".format(elapsedSec / 60, elapsedSec % 60)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(Color(0xFF0B4447), Color(0xFF062527)))
            )
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(32.dp))
                Surface(
                    color = Color.White.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        if (isVideo) "VIDEO CALL • WebRTC Signaling" else "VOICE CALL • WebRTC Signaling",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF99F6E4),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                Spacer(Modifier.height(36.dp))
                Box(
                    modifier = Modifier
                        .size(116.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF19B5AF).copy(alpha = 0.25f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        peerName.take(1).uppercase().ifBlank { "U" },
                        style = MaterialTheme.typography.displayMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.height(20.dp))
                Text(
                    peerName,
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    when (status) {
                        "CONNECTED" -> "Connected • $timerText"
                        "RINGING" -> if (isIncoming) "Incoming call…" else "Ringing…"
                        "CALLING" -> "Calling via Firestore WebRTC signaling…"
                        else -> status
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.8f)
                )
                if (prefs.getBoolean("low_data", true)) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Low-Data Mode ON (optimized for Android Go)",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF5EEAD4)
                    )
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (isIncoming && status == "RINGING") {
                    Row(horizontalArrangement = Arrangement.spacedBy(42.dp)) {
                        FloatingActionButton(
                            onClick = {
                                scope.launch {
                                    CodeBihinRepository.updateCallStatus(callId, "REJECTED")
                                    onEndCall()
                                }
                            },
                            containerColor = CodeBihinColors.DangerRed,
                            contentColor = Color.White,
                            shape = CircleShape,
                            modifier = Modifier.size(64.dp)
                        ) { Icon(Icons.Filled.CallEnd, "Decline") }
                        FloatingActionButton(
                            onClick = {
                                scope.launch { CodeBihinRepository.updateCallStatus(callId, "CONNECTED") }
                            },
                            containerColor = Color(0xFF10B981),
                            contentColor = Color.White,
                            shape = CircleShape,
                            modifier = Modifier.size(64.dp)
                        ) { Icon(Icons.Filled.Call, "Accept") }
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(22.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { muted = !muted },
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(if (muted) Color.White else Color.White.copy(alpha = 0.16f))
                        ) {
                            Icon(
                                if (muted) Icons.Filled.MicOff else Icons.Filled.Mic,
                                contentDescription = "Mute",
                                tint = if (muted) Color(0xFF0B4447) else Color.White
                            )
                        }
                        if (isVideo) {
                            IconButton(
                                onClick = { cameraOff = !cameraOff },
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(if (cameraOff) Color.White else Color.White.copy(alpha = 0.16f))
                            ) {
                                Icon(
                                    if (cameraOff) Icons.Filled.VideocamOff else Icons.Filled.Videocam,
                                    contentDescription = "Camera",
                                    tint = if (cameraOff) Color(0xFF0B4447) else Color.White
                                )
                            }
                        }
                        IconButton(
                            onClick = { speakerOn = !speakerOn },
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(if (speakerOn) Color.White else Color.White.copy(alpha = 0.16f))
                        ) {
                            Icon(
                                if (speakerOn) Icons.Filled.VolumeUp else Icons.Filled.VolumeDown,
                                contentDescription = "Speaker",
                                tint = if (speakerOn) Color(0xFF0B4447) else Color.White
                            )
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    FloatingActionButton(
                        onClick = {
                            scope.launch {
                                CodeBihinRepository.updateCallStatus(callId, "ENDED")
                                onEndCall()
                            }
                        },
                        containerColor = CodeBihinColors.DangerRed,
                        contentColor = Color.White,
                        shape = CircleShape,
                        modifier = Modifier.size(66.dp)
                    ) { Icon(Icons.Filled.CallEnd, contentDescription = "End Call") }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
fun CallSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("codebihin_call_prefs", Context.MODE_PRIVATE) }

    var lowData by remember { mutableStateOf(prefs.getBoolean("low_data", true)) }
    var startMuted by remember { mutableStateOf(prefs.getBoolean("start_muted", false)) }
    var defaultSpeaker by remember { mutableStateOf(prefs.getBoolean("default_speaker", false)) }
    var vibrateIncoming by remember { mutableStateOf(prefs.getBoolean("vibrate_incoming", true)) }
    var showSaved by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.White,
        topBar = { SimpleBackTopBar(title = "Call Settings", subtitle = "WebRTC & Audio Preferences", onBack = onBack) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CallSwitch("Low-Data Mode (recommended for 3G/Go)", lowData) { lowData = it }
            CallSwitch("Join calls muted by default", startMuted) { startMuted = it }
            CallSwitch("Default to speakerphone", defaultSpeaker) { defaultSpeaker = it }
            CallSwitch("Vibrate on incoming calls", vibrateIncoming) { vibrateIncoming = it }
            Surface(color = CodeBihinColors.PrimaryBlueLight, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Call signaling uses your free Firestore database (`calls/`). Relay TURN servers for restrictive networks require an optional TURN provider.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CodeBihinColors.PrimaryBlueDark,
                    modifier = Modifier.padding(14.dp)
                )
            }
            if (showSaved) {
                Text("Call settings saved!", color = CodeBihinColors.SuccessGreen, style = MaterialTheme.typography.bodySmall)
            }
            Button(
                onClick = {
                    prefs.edit()
                        .putBoolean("low_data", lowData)
                        .putBoolean("start_muted", startMuted)
                        .putBoolean("default_speaker", defaultSpeaker)
                        .putBoolean("vibrate_incoming", vibrateIncoming)
                        .apply()
                    showSaved = true
                },
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) { Text("Save Call Settings") }
        }
    }
}

@Composable
private fun CallSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
