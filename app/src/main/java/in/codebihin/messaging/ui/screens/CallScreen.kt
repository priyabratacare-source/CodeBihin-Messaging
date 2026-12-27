package `in`.codebihin.messaging.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.firebase.firestore.FirebaseFirestore
import `in`.codebihin.messaging.data.CodeBihinRepository
import `in`.codebihin.messaging.data.WebRtcCallManager
import `in`.codebihin.messaging.ui.components.SimpleBackTopBar
import `in`.codebihin.messaging.ui.theme.CodeBihinColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.webrtc.SurfaceViewRenderer

/**
 * 1-to-1 & Group Voice/Video Call UI backed by real WebRTC (`WebRtcCallManager`) + Firestore signaling.
 */
@Composable
fun ActiveCallScreen(
    callId: String,
    peerName: String,
    isVideo: Boolean,
    isIncoming: Boolean,
    isOnline: Boolean = true,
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
    var callError by remember { mutableStateOf("") }
    var mediaStateText by remember { mutableStateOf("") }
    var remoteVideoActive by remember { mutableStateOf(false) }
    var listenerKey by remember { mutableIntStateOf(0) }
    var accepted by remember { mutableStateOf(!isIncoming) }

    val requiredPerms = remember(isVideo) {
        if (isVideo) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        else arrayOf(Manifest.permission.RECORD_AUDIO)
    }
    var permsGranted by remember {
        mutableStateOf(
            requiredPerms.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
        )
    }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { res ->
        permsGranted = requiredPerms.all { res[it] == true || ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
        if (!permsGranted) callError = "Microphone/Camera permission required for call audio & video."
    }

    LaunchedEffect(Unit) {
        if (!permsGranted) permLauncher.launch(requiredPerms)
    }

    val rtcManager = remember(callId, permsGranted, accepted) {
        if (!permsGranted || !accepted) null
        else WebRtcCallManager(
            context = context,
            callId = callId,
            isVideo = isVideo,
            isCaller = !isIncoming,
            onStateText = { mediaStateText = it },
            onRemoteVideoReady = { remoteVideoActive = true }
        )
    }

    DisposableEffect(rtcManager) {
        rtcManager?.start(startMuted = muted, speakerOn = speakerOn)
        onDispose { rtcManager?.release() }
    }

    // Resilient isolated signaling listener — exchanges SDP offer/answer & call status
    DisposableEffect(callId, listenerKey, rtcManager) {
        val reg = FirebaseFirestore.getInstance().collection("calls").document(callId)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    callError = if (!isOnline) "Network lost — reconnecting…" else "Call sync interrupted. Tap Retry."
                    return@addSnapshotListener
                }
                callError = ""
                val remoteStatus = snap?.getString("status") ?: return@addSnapshotListener
                status = remoteStatus
                if (remoteStatus == "ENDED" || remoteStatus == "REJECTED") {
                    onEndCall()
                    return@addSnapshotListener
                }
                if (rtcManager != null) {
                    if (isIncoming) {
                        val offer = snap.get("offer") as? Map<*, *>
                        val oType = offer?.get("type") as? String
                        val oSdp = offer?.get("sdp") as? String
                        if (!oType.isNullOrBlank() && !oSdp.isNullOrBlank()) {
                            rtcManager.onRemoteOfferReceived(oType, oSdp)
                        }
                    } else {
                        val ans = snap.get("answer") as? Map<*, *>
                        val aType = ans?.get("type") as? String
                        val aSdp = ans?.get("sdp") as? String
                        if (!aType.isNullOrBlank() && !aSdp.isNullOrBlank()) {
                            rtcManager.onRemoteAnswerReceived(aType, aSdp)
                        }
                    }
                }
            }
        onDispose { runCatching { reg.remove() } }
    }

    LaunchedEffect(isOnline) {
        if (isOnline && callError.isNotBlank()) {
            listenerKey++
        }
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
        // Full-screen remote WebRTC video when active
        if (isVideo && rtcManager != null) {
            AndroidView(
                factory = { ctx ->
                    SurfaceViewRenderer(ctx).also { remoteView ->
                        rtcManager.attachRenderers(null, remoteView)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Corner PiP local camera preview
        if (isVideo && rtcManager != null && !cameraOff) {
            AndroidView(
                factory = { ctx ->
                    SurfaceViewRenderer(ctx).also { localView ->
                        localView.setZOrderMediaOverlay(true)
                        rtcManager.attachRenderers(localView, null)
                    }
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 72.dp, end = 16.dp)
                    .size(width = 104.dp, height = 148.dp)
                    .clip(RoundedCornerShape(16.dp))
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(14.dp))
                Surface(
                    color = Color.Black.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        if (isVideo) "VIDEO CALL • WebRTC" else "VOICE CALL • WebRTC",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF99F6E4),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                if (!isOnline || callError.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Surface(color = Color(0xFF7F1D1D).copy(alpha = 0.85f), shape = RoundedCornerShape(12.dp)) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                if (!isOnline) "Offline — auto-reconnecting…" else callError,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                            TextButton(
                                onClick = {
                                    callError = ""
                                    if (!permsGranted) permLauncher.launch(requiredPerms) else listenerKey++
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                            ) {
                                Text("Retry", color = Color(0xFF5EEAD4), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                if (!remoteVideoActive) {
                    Spacer(Modifier.height(34.dp))
                    Box(
                        modifier = Modifier
                            .size(112.dp)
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
                } else {
                    Spacer(Modifier.height(12.dp))
                }

                Spacer(Modifier.height(16.dp))
                Text(
                    peerName,
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    when {
                        !isOnline -> "Reconnecting…"
                        mediaStateText.isNotBlank() && status == "CONNECTED" -> "$mediaStateText • $timerText"
                        status == "CONNECTED" -> "Connected • $timerText"
                        status == "RINGING" -> if (isIncoming) "Incoming call…" else "Ringing…"
                        status == "CALLING" -> "Calling…"
                        else -> status
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.85f)
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (isIncoming && status == "RINGING" && !accepted) {
                    Row(horizontalArrangement = Arrangement.spacedBy(42.dp)) {
                        FloatingActionButton(
                            onClick = {
                                scope.launch {
                                    runCatching { CodeBihinRepository.updateCallStatus(callId, "REJECTED") }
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
                                accepted = true
                                scope.launch {
                                    runCatching { CodeBihinRepository.updateCallStatus(callId, "CONNECTED") }
                                        .onFailure { callError = "Offline — reconnect to accept call." }
                                }
                            },
                            containerColor = Color(0xFF10B981),
                            contentColor = Color.White,
                            shape = CircleShape,
                            modifier = Modifier.size(64.dp)
                        ) { Icon(Icons.Filled.Call, "Accept") }
                    }
                } else {
                    Surface(
                        color = Color.Black.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    muted = !muted
                                    rtcManager?.setMuted(muted)
                                },
                                modifier = Modifier
                                    .size(48.dp)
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
                                    onClick = {
                                        cameraOff = !cameraOff
                                        rtcManager?.setCameraOff(cameraOff)
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(if (cameraOff) Color.White else Color.White.copy(alpha = 0.16f))
                                ) {
                                    Icon(
                                        if (cameraOff) Icons.Filled.VideocamOff else Icons.Filled.Videocam,
                                        contentDescription = "Camera",
                                        tint = if (cameraOff) Color(0xFF0B4447) else Color.White
                                    )
                                }
                                IconButton(
                                    onClick = { rtcManager?.switchCamera() },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.16f))
                                ) {
                                    Icon(Icons.Filled.Cameraswitch, contentDescription = "Switch camera", tint = Color.White)
                                }
                            }
                            IconButton(
                                onClick = {
                                    speakerOn = !speakerOn
                                    rtcManager?.setSpeaker(speakerOn)
                                },
                                modifier = Modifier
                                    .size(48.dp)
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
                    }
                    Spacer(Modifier.height(20.dp))
                    FloatingActionButton(
                        onClick = {
                            scope.launch {
                                runCatching { CodeBihinRepository.updateCallStatus(callId, "ENDED") }
                                onEndCall()
                            }
                        },
                        containerColor = CodeBihinColors.DangerRed,
                        contentColor = Color.White,
                        shape = CircleShape,
                        modifier = Modifier.size(66.dp)
                    ) { Icon(Icons.Filled.CallEnd, contentDescription = "End Call") }
                }
                Spacer(Modifier.height(12.dp))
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
                    "Calls use real-time WebRTC audio & video with Firestore signaling (`calls/`).",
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
