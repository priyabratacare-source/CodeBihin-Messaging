package `in`.codebihin.messaging.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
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
import `in`.codebihin.messaging.data.CallEngineApi
import `in`.codebihin.messaging.data.LiveRelayCallEngine
import `in`.codebihin.messaging.data.WebRtcCallManager
import `in`.codebihin.messaging.ui.components.OwnerIdentity
import `in`.codebihin.messaging.ui.components.OwnerVerifiedBadge
import `in`.codebihin.messaging.ui.components.SimpleBackTopBar
import `in`.codebihin.messaging.ui.components.VerifiedUsersCache
import `in`.codebihin.messaging.ui.theme.CodeBihinColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.webrtc.SurfaceViewRenderer

private const val VDO_MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

/**
 * Multi-Engine Voice & Video Call Screen backed by Supabase `call_sessions`.
 * Engines:
 *  - VDO (DEFAULT — 100% Free Unlimited, Zero API Key): VDO.Ninja WebRTC room inside hardware-accelerated WebView!
 *  - RELAY: Two-way duplex AAC/M4A audio over Supabase (now routed via USAGE_MEDIA + MODE_NORMAL for Infinix Smart 6 HD!)
 *  - WEBRTC: Native Android WebRTC with dual renderer isolation & OpenRelay TURN
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ActiveCallScreen(
    callId: String,
    myUid: String,
    peerUid: String,
    peerName: String,
    isVideo: Boolean,
    isIncoming: Boolean,
    initialEngine: String = "",
    isOnline: Boolean = true,
    myName: String = "User",
    onEndCall: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("codebihin_call_prefs", Context.MODE_PRIVATE) }

    val defaultVoiceEngine = remember {
        prefs.getString("default_voice_engine", CallEngineApi.ENGINE_VDO) ?: CallEngineApi.ENGINE_VDO
    }
    var activeEngine by remember(callId) {
        mutableStateOf(
            when {
                initialEngine.isNotBlank() -> initialEngine
                else -> defaultVoiceEngine
            }
        )
    }

    var status by remember { mutableStateOf(if (isIncoming) "RINGING" else "CALLING") }
    var muted by remember { mutableStateOf(prefs.getBoolean("start_muted", false)) }
    var speakerOn by remember { mutableStateOf(isVideo || prefs.getBoolean("default_speaker", true)) }
    var cameraOff by remember { mutableStateOf(!isVideo) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    var callError by remember { mutableStateOf("") }
    var mediaStateText by remember { mutableStateOf("") }
    var remoteVideoActive by remember { mutableStateOf(false) }
    var accepted by remember { mutableStateOf(!isIncoming) }
    var suggestFallback by remember { mutableStateOf(false) }
    var roomUrl by remember(callId) { mutableStateOf(CallEngineApi.vdoRoomUrl(callId, isVideo, myName)) }
    var vdoWebView by remember { mutableStateOf<WebView?>(null) }
    val peerIsOwner = remember(peerUid) { OwnerIdentity.isOwner(uid = peerUid) }
    val peerIsVerified = remember(peerUid) { VerifiedUsersCache.isVerified(peerUid) }

    val requiredPerms = remember(isVideo, activeEngine) {
        if (isVideo && (activeEngine == CallEngineApi.ENGINE_WEBRTC || activeEngine == CallEngineApi.ENGINE_VDO)) {
            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        } else {
            arrayOf(Manifest.permission.RECORD_AUDIO)
        }
    }
    var permsGranted by remember(requiredPerms) {
        mutableStateOf(
            requiredPerms.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
        )
    }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { res ->
        permsGranted = requiredPerms.all {
            res[it] == true || ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (!permsGranted) callError = "Microphone / Camera permission is needed for calls."
        else callError = ""
    }

    LaunchedEffect(requiredPerms) {
        if (!permsGranted) permLauncher.launch(requiredPerms)
    }

    // Ensure WebView VDO calls use MODE_NORMAL + speakerphone for loud crisp audio on Infinix/Unisoc
    LaunchedEffect(activeEngine, speakerOn, accepted) {
        if (activeEngine == CallEngineApi.ENGINE_VDO && accepted) {
            runCatching {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                am.mode = AudioManager.MODE_NORMAL
                am.isSpeakerphoneOn = speakerOn
                val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                if (am.getStreamVolume(AudioManager.STREAM_MUSIC) < maxVol / 2) {
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, (maxVol * 0.8f).toInt(), 0)
                }
            }
        }
    }

    // Subtle ring vibration on incoming call
    LaunchedEffect(isIncoming, status, accepted) {
        if (isIncoming && status == "RINGING" && !accepted && prefs.getBoolean("vibrate_incoming", true)) {
            runCatching {
                val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                }
                while (isIncoming && status == "RINGING" && !accepted) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        vib.vibrate(VibrationEffect.createOneShot(450, VibrationEffect.DEFAULT_AMPLITUDE))
                    } else {
                        @Suppress("DEPRECATION")
                        vib.vibrate(450)
                    }
                    delay(1800L)
                }
            }
        }
    }

    // Engine 2: Live Duplex Relay Audio (fixed USAGE_MEDIA + MODE_NORMAL)
    val relayEngine = remember(callId, permsGranted, accepted, activeEngine) {
        if (!permsGranted || !accepted || activeEngine != CallEngineApi.ENGINE_RELAY) null
        else LiveRelayCallEngine(
            context = context,
            callId = callId,
            myUid = myUid,
            onStateText = { mediaStateText = it }
        )
    }
    DisposableEffect(relayEngine) {
        relayEngine?.start(startMuted = muted, defaultSpeaker = speakerOn)
        onDispose { relayEngine?.release() }
    }

    // Engine 3: Native WebRTC fallback
    val rtcManager = remember(callId, permsGranted, accepted, activeEngine) {
        if (!permsGranted || !accepted || activeEngine != CallEngineApi.ENGINE_WEBRTC) null
        else WebRtcCallManager(
            context = context,
            callId = callId,
            myUid = myUid,
            isVideo = isVideo,
            isCaller = !isIncoming,
            onStateText = { mediaStateText = it },
            onRemoteVideoReady = { remoteVideoActive = true },
            onIceFailed = {
                suggestFallback = true
                if (!isVideo) {
                    activeEngine = CallEngineApi.ENGINE_VDO
                    callError = "Switched to Free HD (VDO) for stronger signal."
                }
            }
        )
    }
    DisposableEffect(rtcManager) {
        rtcManager?.start(startMuted = muted, speakerOn = speakerOn)
        onDispose { rtcManager?.release() }
    }

    DisposableEffect(callId) {
        onDispose {
            runCatching {
                vdoWebView?.loadUrl("about:blank")
                vdoWebView?.destroy()
            }
            vdoWebView = null
        }
    }

    // Suggest fallback if native WebRTC hasn't connected after 9s
    LaunchedEffect(activeEngine, accepted, mediaStateText) {
        if (accepted && activeEngine == CallEngineApi.ENGINE_WEBRTC && !mediaStateText.contains("Connected", ignoreCase = true)) {
            delay(9000L)
            if (activeEngine == CallEngineApi.ENGINE_WEBRTC && !mediaStateText.contains("Connected", ignoreCase = true)) {
                suggestFallback = true
            }
        } else {
            suggestFallback = false
        }
    }

    // Poll Supabase call_sessions status every 1.4s
    LaunchedEffect(callId) {
        while (true) {
            runCatching {
                val sess = CallEngineApi.fetchSession(callId)
                if (sess != null) {
                    if (sess.status == "ENDED" || sess.status == "REJECTED") {
                        onEndCall()
                        return@LaunchedEffect
                    }
                    if (sess.status == "CONNECTED") status = "CONNECTED"
                    if (sess.status == "RINGING" && !isIncoming) status = "RINGING"
                    if (accepted && sess.engine in setOf(CallEngineApi.ENGINE_VDO, CallEngineApi.ENGINE_RELAY, CallEngineApi.ENGINE_WEBRTC) && sess.engine != activeEngine) {
                        activeEngine = sess.engine
                    }
                }
            }
            delay(1400L)
        }
    }

    LaunchedEffect(status, accepted) {
        if (accepted && (status == "CONNECTED" || activeEngine == CallEngineApi.ENGINE_RELAY || activeEngine == CallEngineApi.ENGINE_VDO)) {
            while (true) {
                delay(1000L)
                elapsedSec++
            }
        }
    }

    val timerText = remember(elapsedSec) { "%02d:%02d".format(elapsedSec / 60, elapsedSec % 60) }

    fun openExternalRoom() {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(CallEngineApi.vdoRoomUrl(callId, isVideo, myName))))
        }.onFailure {
            callError = "No browser found to open call room."
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF0B4447), Color(0xFF062527))))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Primary Engine 1: VDO.Ninja Free Unlimited HD Audio/Video WebView
        if (accepted && permsGranted && activeEngine == CallEngineApi.ENGINE_VDO) {
            val vdoUrl = remember(callId, isVideo, myName) { CallEngineApi.vdoRoomUrl(callId, isVideo, myName) }
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                        setBackgroundColor(android.graphics.Color.parseColor("#062527"))
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        settings.userAgentString = VDO_MOBILE_UA
                        webViewClient = WebViewClient()
                        webChromeClient = object : WebChromeClient() {
                            override fun onPermissionRequest(request: PermissionRequest?) {
                                request?.grant(request.resources)
                            }
                        }
                        loadUrl(vdoUrl)
                        vdoWebView = this
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 82.dp, bottom = 148.dp)
            )
        }

        // Full-screen remote WebRTC video
        if (isVideo && rtcManager != null && activeEngine == CallEngineApi.ENGINE_WEBRTC) {
            AndroidView(
                factory = { ctx ->
                    SurfaceViewRenderer(ctx).also { remoteView ->
                        rtcManager.attachRemoteRenderer(remoteView)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Corner PiP local camera preview for native WebRTC
        if (isVideo && rtcManager != null && activeEngine == CallEngineApi.ENGINE_WEBRTC && !cameraOff) {
            AndroidView(
                factory = { ctx ->
                    SurfaceViewRenderer(ctx).also { localView ->
                        localView.setZOrderMediaOverlay(true)
                        rtcManager.attachLocalRenderer(localView)
                    }
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 86.dp, end = 16.dp)
                    .size(width = 104.dp, height = 148.dp)
                    .clip(RoundedCornerShape(16.dp))
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // Engine Switcher Pills
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = activeEngine == CallEngineApi.ENGINE_VDO,
                        onClick = {
                            activeEngine = CallEngineApi.ENGINE_VDO
                            suggestFallback = false
                            scope.launch { runCatching { CallEngineApi.updateCallStatus(callId, if (accepted) "CONNECTED" else status, CallEngineApi.ENGINE_VDO) } }
                        },
                        label = { Text("Free HD", style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFF19B5AF),
                            selectedLabelColor = Color(0xFF042224),
                            labelColor = Color.White
                        )
                    )
                    FilterChip(
                        selected = activeEngine == CallEngineApi.ENGINE_RELAY,
                        onClick = {
                            activeEngine = CallEngineApi.ENGINE_RELAY
                            suggestFallback = false
                            scope.launch { runCatching { CallEngineApi.updateCallStatus(callId, if (accepted) "CONNECTED" else status, CallEngineApi.ENGINE_RELAY) } }
                        },
                        label = { Text("Relay", style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFF19B5AF),
                            selectedLabelColor = Color(0xFF042224),
                            labelColor = Color.White
                        )
                    )
                    FilterChip(
                        selected = activeEngine == CallEngineApi.ENGINE_WEBRTC,
                        onClick = {
                            activeEngine = CallEngineApi.ENGINE_WEBRTC
                            scope.launch { runCatching { CallEngineApi.updateCallStatus(callId, if (accepted) "CONNECTED" else status, CallEngineApi.ENGINE_WEBRTC) } }
                        },
                        label = { Text("WebRTC", style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFF19B5AF),
                            selectedLabelColor = Color(0xFF042224),
                            labelColor = Color.White
                        )
                    )
                    IconButton(onClick = { openExternalRoom() }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.OpenInNew, "Open in browser", tint = Color(0xFF99F6E4), modifier = Modifier.size(18.dp))
                    }
                }

                if (!isOnline || callError.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Surface(color = Color(0xFF7F1D1D).copy(alpha = 0.88f), shape = RoundedCornerShape(12.dp)) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                if (!isOnline) "Offline — reconnecting…" else callError,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                            if (!permsGranted) {
                                TextButton(
                                    onClick = { permLauncher.launch(requiredPerms) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                ) {
                                    Text("Allow", color = Color(0xFF5EEAD4), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }

                if (suggestFallback && activeEngine == CallEngineApi.ENGINE_WEBRTC) {
                    Spacer(Modifier.height(6.dp))
                    Surface(color = Color(0xFF0F766E), shape = RoundedCornerShape(12.dp)) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Slow P2P? Switch:", color = Color.White, style = MaterialTheme.typography.labelSmall)
                            TextButton(
                                onClick = { activeEngine = CallEngineApi.ENGINE_VDO; suggestFallback = false },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                            ) { Text("Free HD", color = Color(0xFFFEF08A), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall) }
                            TextButton(
                                onClick = { activeEngine = CallEngineApi.ENGINE_RELAY; suggestFallback = false },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                            ) { Text("Relay Audio", color = Color(0xFF99F6E4), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                }

                // Show avatar header when ringing OR non-video / relay
                if (!(accepted && activeEngine == CallEngineApi.ENGINE_VDO) && (!remoteVideoActive || activeEngine != CallEngineApi.ENGINE_WEBRTC)) {
                    Spacer(Modifier.height(24.dp))
                    Box(
                        modifier = Modifier
                            .size(104.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF19B5AF).copy(alpha = 0.28f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            peerName.take(1).uppercase().ifBlank { "U" },
                            style = MaterialTheme.typography.displayMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            peerName,
                            style = MaterialTheme.typography.headlineSmall,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        if (peerIsOwner || peerIsVerified) {
                            Spacer(Modifier.width(6.dp))
                            OwnerVerifiedBadge(
                                size = 20.dp,
                                isOwnerBadge = peerIsOwner,
                                verifiedReason = VerifiedUsersCache.reason(peerUid),
                                verifiedAtMs = VerifiedUsersCache.verifiedAtMs(peerUid),
                                displayName = peerName
                            )
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    when {
                        !isOnline -> "Reconnecting…"
                        isIncoming && !accepted -> if (isVideo) "Incoming Video Call…" else "Incoming Voice Call…"
                        activeEngine == CallEngineApi.ENGINE_VDO && accepted -> "Free HD ${if (isVideo) "Video" else "Voice"} • $timerText"
                        activeEngine == CallEngineApi.ENGINE_RELAY && accepted -> "${mediaStateText.ifBlank { "Relay Audio" }} • $timerText"
                        mediaStateText.isNotBlank() && accepted -> "$mediaStateText • $timerText"
                        status == "CONNECTED" -> "Connected • $timerText"
                        status == "RINGING" -> "Ringing…"
                        else -> "Calling…"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.9f)
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (isIncoming && !accepted) {
                    Row(horizontalArrangement = Arrangement.spacedBy(42.dp)) {
                        FloatingActionButton(
                            onClick = {
                                scope.launch {
                                    runCatching { CallEngineApi.updateCallStatus(callId, "REJECTED") }
                                    onEndCall()
                                }
                            },
                            containerColor = CodeBihinColors.DangerRed,
                            contentColor = Color.White,
                            shape = CircleShape,
                            modifier = Modifier.size(66.dp)
                        ) { Icon(Icons.Filled.CallEnd, "Decline") }
                        FloatingActionButton(
                            onClick = {
                                accepted = true
                                status = "CONNECTED"
                                scope.launch {
                                    runCatching { CallEngineApi.updateCallStatus(callId, "CONNECTED", activeEngine) }
                                }
                            },
                            containerColor = Color(0xFF10B981),
                            contentColor = Color.White,
                            shape = CircleShape,
                            modifier = Modifier.size(66.dp)
                        ) { Icon(Icons.Filled.Call, "Accept") }
                    }
                } else {
                    Surface(
                        color = Color.Black.copy(alpha = 0.4f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    muted = !muted
                                    rtcManager?.setMuted(muted)
                                    relayEngine?.setMuted(muted)
                                    vdoWebView?.evaluateJavascript("try{document.querySelectorAll('audio,video').forEach(e=>{if(e.srcObject)e.srcObject.getAudioTracks().forEach(t=>t.enabled=${!muted})});}catch(e){}", null)
                                },
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(if (muted) Color.White else Color.White.copy(alpha = 0.16f))
                            ) {
                                Icon(
                                    if (muted) Icons.Filled.MicOff else Icons.Filled.Mic,
                                    contentDescription = "Mute",
                                    tint = if (muted) Color(0xFF0B4447) else Color.White
                                )
                            }
                            if (isVideo && activeEngine == CallEngineApi.ENGINE_WEBRTC) {
                                IconButton(
                                    onClick = {
                                        cameraOff = !cameraOff
                                        rtcManager?.setCameraOff(cameraOff)
                                    },
                                    modifier = Modifier
                                        .size(46.dp)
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
                                        .size(46.dp)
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
                                    relayEngine?.setSpeaker(speakerOn)
                                    runCatching {
                                        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                                        am.isSpeakerphoneOn = speakerOn
                                    }
                                },
                                modifier = Modifier
                                    .size(46.dp)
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
                    Spacer(Modifier.height(14.dp))
                    FloatingActionButton(
                        onClick = {
                            scope.launch {
                                runCatching { CallEngineApi.updateCallStatus(callId, "ENDED") }
                                onEndCall()
                            }
                        },
                        containerColor = CodeBihinColors.DangerRed,
                        contentColor = Color.White,
                        shape = CircleShape,
                        modifier = Modifier.size(62.dp)
                    ) { Icon(Icons.Filled.CallEnd, contentDescription = "End Call") }
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

@Composable
fun CallSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("codebihin_call_prefs", Context.MODE_PRIVATE) }

    var defaultVoiceEngine by remember {
        mutableStateOf(prefs.getString("default_voice_engine", CallEngineApi.ENGINE_VDO) ?: CallEngineApi.ENGINE_VDO)
    }
    var lowData by remember { mutableStateOf(prefs.getBoolean("low_data", true)) }
    var startMuted by remember { mutableStateOf(prefs.getBoolean("start_muted", false)) }
    var defaultSpeaker by remember { mutableStateOf(prefs.getBoolean("default_speaker", true)) }
    var vibrateIncoming by remember { mutableStateOf(prefs.getBoolean("vibrate_incoming", true)) }
    var showSaved by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.White,
        topBar = { SimpleBackTopBar(title = "Call Settings", subtitle = "Free Unlimited Calling & Audio", onBack = onBack) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Default Call Engine", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = defaultVoiceEngine == CallEngineApi.ENGINE_VDO,
                    onClick = { defaultVoiceEngine = CallEngineApi.ENGINE_VDO },
                    label = { Text("Free HD (VDO)") }
                )
                FilterChip(
                    selected = defaultVoiceEngine == CallEngineApi.ENGINE_RELAY,
                    onClick = { defaultVoiceEngine = CallEngineApi.ENGINE_RELAY },
                    label = { Text("Relay Audio") }
                )
                FilterChip(
                    selected = defaultVoiceEngine == CallEngineApi.ENGINE_WEBRTC,
                    onClick = { defaultVoiceEngine = CallEngineApi.ENGINE_WEBRTC },
                    label = { Text("WebRTC") }
                )
            }
            CallSwitch("Low-Data Mode (recommended for 3G/Go)", lowData) { lowData = it }
            CallSwitch("Join calls muted by default", startMuted) { startMuted = it }
            CallSwitch("Default to speakerphone", defaultSpeaker) { defaultSpeaker = it }
            CallSwitch("Vibrate on incoming calls", vibrateIncoming) { vibrateIncoming = it }
            Surface(color = CodeBihinColors.PrimaryBlueLight, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Free HD (VDO.Ninja) provides 100% free unlimited WebRTC audio & video with no API keys and clear sound on Android + Web (including Infinix Smart 6 HD). Switch to Relay Audio or Native WebRTC anytime during a call.",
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
                        .putString("default_voice_engine", defaultVoiceEngine)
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
