package `in`.codebihin.messaging.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import `in`.codebihin.messaging.data.*
import `in`.codebihin.messaging.ui.components.AvatarCircle
import `in`.codebihin.messaging.ui.components.SimpleBackTopBar
import `in`.codebihin.messaging.ui.components.formatTimestamp
import `in`.codebihin.messaging.ui.theme.CodeBihinColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun WalkieTalkieScreen(
    myUid: String,
    myName: String,
    walkieEnabled: Boolean = true,
    isOwner: Boolean = false,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showEmergencyConfirm by remember { mutableStateOf(false) }

    var hasMicPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasMicPerm = granted
        if (!granted) Toast.makeText(context, "Microphone permission is required for Walkie-Talkie.", Toast.LENGTH_SHORT).show()
    }

    // Target selection: "OWNER" | "ALL" (control_room) | "USER"
    var targetType by remember { mutableStateOf("OWNER") }
    var selectedUser by remember { mutableStateOf<DirectoryUser?>(null) }
    var directory by remember { mutableStateOf<List<DirectoryUser>>(emptyList()) }
    var showUserPicker by remember { mutableStateOf(false) }

    var isTalking by remember { mutableStateOf(false) }
    var isUploading by remember { mutableStateOf(false) }
    var talkStartedMs by remember { mutableLongStateOf(0L) }
    var talkSeconds by remember { mutableIntStateOf(0) }
    var autoPlay by remember { mutableStateOf(true) }
    var statusBanner by remember { mutableStateOf("") }
    var playingClipId by remember { mutableStateOf("") }

    var clips by remember { mutableStateOf<List<WalkieClip>>(emptyList()) }
    var liveSpeakers by remember { mutableStateOf<List<WalkieStatus>>(emptyList()) }
    var seenClipIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var primed by remember { mutableStateOf(false) }

    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var currentAudioFile by remember { mutableStateOf<File?>(null) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    val targetUid = when (targetType) {
        "OWNER" -> "OWNER"
        "ALL" -> "ALL"
        else -> selectedUser?.uid ?: "OWNER"
    }
    val targetName = when (targetType) {
        "OWNER" -> "Owner Control Room"
        "ALL" -> "Control Room (All)"
        else -> selectedUser?.displayName ?: "Select User"
    }
    val roomId = if (targetType == "ALL") "control_room" else "direct"

    fun playClip(clip: WalkieClip) {
        if (!clip.audioUrl.startsWith("http")) return
        runCatching {
            mediaPlayer?.release()
            playingClipId = clip.id
            mediaPlayer = MediaPlayer().apply {
                setDataSource(clip.audioUrl)
                setOnPreparedListener { it.start() }
                setOnCompletionListener {
                    playingClipId = ""
                    it.release()
                }
                setOnErrorListener { mp, _, _ ->
                    playingClipId = ""
                    mp.release()
                    true
                }
                prepareAsync()
            }
        }.onFailure { playingClipId = "" }
    }

    LaunchedEffect(Unit) {
        directory = runCatching { CodeBihinRepository.listApprovedDirectory() }.getOrDefault(emptyList())
    }

    // Live polling loop with STRICT privacy isolation (Owner -> Specific User ONLY heard by that user!)
    LaunchedEffect(myUid, isOwner) {
        while (true) {
            runCatching {
                val now = System.currentTimeMillis()
                val fetchedStatuses = WalkieApi.fetchStatuses()
                liveSpeakers = fetchedStatuses.filter { st ->
                    val fresh = st.isSpeaking && (now - st.updatedAtMs) < 15_000L
                    if (!fresh) return@filter false
                    st.userId == myUid ||
                        st.targetUid == myUid ||
                        (st.targetType == "ALL" && st.targetUid == "ALL") ||
                        isOwner
                }

                val fetchedClips = WalkieApi.fetchRecentClips(40).filter { clip ->
                    clip.senderUid == myUid ||
                        clip.targetUid == myUid ||
                        (clip.targetType == "ALL" && clip.targetUid == "ALL") ||
                        isOwner
                }
                if (!primed) {
                    seenClipIds = fetchedClips.map { it.id }.toSet()
                    primed = true
                } else if (autoPlay) {
                    val newestIncoming = fetchedClips.firstOrNull { it.id !in seenClipIds && it.senderUid != myUid }
                    if (newestIncoming != null && !isTalking) {
                        playClip(newestIncoming)
                    }
                    seenClipIds = fetchedClips.map { it.id }.toSet()
                }
                clips = fetchedClips
            }
            delay(2500L)
        }
    }

    LaunchedEffect(isTalking) {
        if (isTalking) {
            talkSeconds = 0
            while (isTalking) {
                delay(1000L)
                talkSeconds++
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            runCatching { mediaPlayer?.release() }
        }
    }

    fun startTalking() {
        if (!walkieEnabled) {
            statusBanner = "Walkie-Talkie is temporarily paused by administration."
            return
        }
        if (!hasMicPerm) {
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (targetType == "USER" && selectedUser == null) {
            showUserPicker = true
            return
        }
        runCatching {
            val outFile = File(context.cacheDir, "ptt_${System.currentTimeMillis()}.m4a")
            val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioEncodingBitRate(24000)
            mr.setAudioSamplingRate(16000)
            mr.setOutputFile(outFile.absolutePath)
            mr.prepare()
            mr.start()
            recorder = mr
            currentAudioFile = outFile
            talkStartedMs = System.currentTimeMillis()
            isTalking = true
            statusBanner = "🔴 Live transmitting to $targetName… Tap again to send."
            scope.launch {
                runCatching {
                    WalkieApi.upsertStatus(
                        userId = myUid,
                        displayName = myName,
                        role = "USER",
                        roomId = roomId,
                        targetType = targetType,
                        targetUid = targetUid,
                        isSpeaking = true
                    )
                }
            }
        }.onFailure { err ->
            statusBanner = "Mic error: ${err.localizedMessage ?: "Cannot start recording"}"
            isTalking = false
        }
    }

    fun stopAndSend() {
        if (!isTalking) return
        isTalking = false
        val durationMs = (System.currentTimeMillis() - talkStartedMs).toInt().coerceAtLeast(300)
        val file = currentAudioFile
        runCatching {
            recorder?.stop()
        }
        runCatching { recorder?.release() }
        recorder = null

        scope.launch {
            runCatching {
                WalkieApi.upsertStatus(
                    userId = myUid,
                    displayName = myName,
                    role = "USER",
                    roomId = roomId,
                    targetType = targetType,
                    targetUid = targetUid,
                    isSpeaking = false
                )
            }
            if (file == null || !file.exists() || file.length() < 500L) {
                statusBanner = "Recording too short — hold/tap and speak for at least 1 second."
                return@launch
            }
            isUploading = true
            statusBanner = "Sending voice transmission…"
            runCatching {
                val bytes = file.readBytes()
                val upload = SupabaseHelper.uploadBytes(
                    bucket = "chat-media",
                    folder = "walkie/$roomId",
                    fileName = file.name,
                    mimeType = "audio/mp4",
                    bytes = bytes
                )
                WalkieApi.insertClip(
                    roomId = roomId,
                    senderUid = myUid,
                    senderName = myName,
                    senderRole = "USER",
                    targetType = targetType,
                    targetUid = targetUid,
                    targetName = targetName,
                    audioUrl = upload.publicUrl,
                    durationMs = durationMs
                )
                file.delete()
            }.onSuccess {
                statusBanner = "✓ Voice sent to $targetName (Owner monitored for security)."
            }.onFailure { err ->
                statusBanner = "Send failed: ${err.localizedMessage ?: "Network error"}"
            }
            isUploading = false
        }
    }

    Scaffold(
        containerColor = Color(0xFFF8FAFC),
        topBar = {
            SimpleBackTopBar(
                title = "Walkie-Talkie PTT",
                subtitle = "Push-to-Talk Control Room",
                onBack = onBack,
                actions = {
                    IconButton(onClick = { autoPlay = !autoPlay }) {
                        Icon(
                            if (autoPlay) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff,
                            contentDescription = "Auto-play incoming",
                            tint = if (autoPlay) Color(0xFF0B4447) else Color.Gray
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Security disclosure
            Surface(color = Color(0xFFFFF8DB), modifier = Modifier.fillMaxWidth()) {
                Text(
                    "🔒 Audio travels over HTTPS. For platform security & safety, authorized CodeBihin Owner can hear and monitor Walkie-Talkie transmissions.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF78350F),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    textAlign = TextAlign.Center
                )
            }

            // Live active speaker bar
            if (liveSpeakers.isNotEmpty()) {
                val sp = liveSpeakers.first()
                Surface(color = Color(0xFFDC2626), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.GraphicEq, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Text(
                            "LIVE: ${if (sp.role == "OWNER") "Owner" else sp.displayName} is speaking…",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelLarge
                        )
                        if (sp.role == "OWNER" || `in`.codebihin.messaging.ui.components.OwnerIdentity.isOwner(uid = sp.userId)) {
                            `in`.codebihin.messaging.ui.components.OwnerVerifiedBadge(size = 16.dp)
                        }
                    }
                }
            }

            // Target selector
            Surface(color = Color.White, modifier = Modifier.fillMaxWidth().padding(12.dp), shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Who can hear you?", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilterChip(
                            selected = targetType == "OWNER",
                            onClick = { targetType = "OWNER" },
                            label = { Text("Owner") }
                        )
                        FilterChip(
                            selected = targetType == "ALL",
                            onClick = { targetType = "ALL" },
                            label = { Text("Control Room") }
                        )
                        FilterChip(
                            selected = targetType == "USER",
                            onClick = {
                                targetType = "USER"
                                showUserPicker = true
                            },
                            label = { Text(selectedUser?.displayName?.take(10) ?: "User") }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Channel: $targetName",
                            style = MaterialTheme.typography.bodySmall,
                            color = CodeBihinColors.TextSecondary
                        )
                        TextButton(onClick = {
                            if (targetType == "USER" && selectedUser == null) {
                                showUserPicker = true
                                return@TextButton
                            }
                            scope.launch {
                                runCatching {
                                    WalkieApi.upsertStatus(
                                        userId = myUid,
                                        displayName = myName,
                                        role = "USER",
                                        roomId = roomId,
                                        targetType = targetType,
                                        targetUid = targetUid,
                                        isSpeaking = false,
                                        pingTargetUid = targetUid,
                                        pingAtMs = System.currentTimeMillis()
                                    )
                                }.onSuccess {
                                    statusBanner = "🔔 Connect alert sent to $targetName!"
                                }.onFailure {
                                    statusBanner = "Could not send connect alert."
                                }
                            }
                        }) {
                            Icon(Icons.Filled.NotificationsActive, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Connect / Ping")
                        }
                    }
                }
            }

            // Big tactile Push-to-Talk button
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(134.dp)
                        .clip(CircleShape)
                        .background(
                            if (isTalking) Brush.radialGradient(listOf(Color(0xFFEF4444), Color(0xFF991B1B)))
                            else Brush.radialGradient(listOf(Color(0xFF19B5AF), Color(0xFF0B4447)))
                        )
                        .clickable(enabled = !isUploading) {
                            if (isTalking) stopAndSend() else startTalking()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            if (isTalking) Icons.Filled.Stop else Icons.Filled.Mic,
                            contentDescription = "Push to Talk",
                            tint = Color.White,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            if (isUploading) "Sending…" else if (isTalking) "STOP (${talkSeconds}s)" else "TAP TO TALK",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                if (statusBanner.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        statusBanner,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isTalking) CodeBihinColors.DangerRed else Color(0xFF0B4447),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { showEmergencyConfirm = true },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626), contentColor = Color.White),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Icon(Icons.Filled.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("EMERGENCY SOS ALERT (ALL USERS)", fontWeight = FontWeight.Bold)
                }
            }

            if (showEmergencyConfirm) {
                AlertDialog(
                    onDismissRequest = { showEmergencyConfirm = false },
                    title = { Text("Trigger Emergency Alert?") },
                    text = { Text("This sends an urgent red alert with your name (and GPS location if enabled) to ALL CodeBihin users and the Owner Control Room immediately.") },
                    confirmButton = {
                        Button(
                            onClick = {
                                showEmergencyConfirm = false
                                scope.launch {
                                    statusBanner = "🚨 Sending emergency alert to all users…"
                                    val loc = runCatching { LocationTrackerHelper.getBestLocation(context) }.getOrNull()
                                    val ok = runCatching {
                                        OwnerUpdatesApi.triggerEmergencyAlert(
                                            senderUid = myUid,
                                            senderName = myName,
                                            latitude = loc?.latitude,
                                            longitude = loc?.longitude
                                        )
                                    }.getOrDefault(false)
                                    statusBanner = if (ok) {
                                        "🚨 Emergency alert sent to ALL users & Control Room!"
                                    } else {
                                        "Failed to send emergency alert. Check internet."
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626), contentColor = Color.White)
                        ) { Text("SEND SOS NOW") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showEmergencyConfirm = false }) { Text("Cancel") }
                    }
                )
            }

            HorizontalDivider(color = CodeBihinColors.BorderLight)
            Text(
                "Recent Radio Transmissions (${clips.size})",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(clips, key = { it.id }) { clip ->
                    val isMine = clip.senderUid == myUid
                    val isPlaying = playingClipId == clip.id
                    Surface(
                        color = if (clip.senderRole == "OWNER") Color(0xFFE6F8F7) else Color.White,
                        shape = RoundedCornerShape(14.dp),
                        shadowElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            IconButton(
                                onClick = { playClip(clip) },
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(if (isPlaying) Color(0xFFDC2626) else Color(0xFF0B4447))
                            ) {
                                Icon(
                                    if (isPlaying) Icons.Filled.GraphicEq else Icons.Filled.PlayArrow,
                                    contentDescription = "Play voice",
                                    tint = Color.White
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (clip.senderRole == "OWNER") "🛡 Owner (Control Room)"
                                    else if (isMine) "You → ${clip.targetName}"
                                    else "${clip.senderName} → ${clip.targetName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "${(clip.durationMs / 1000).coerceAtLeast(1)}s • ${formatTimestamp(clip.createdAtMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CodeBihinColors.TextSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showUserPicker) {
        AlertDialog(
            onDismissRequest = { showUserPicker = false },
            title = { Text("Select User to Talk To") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                    items(directory, key = { it.uid }) { user ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedUser = user
                                    targetType = "USER"
                                    showUserPicker = false
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AvatarCircle(name = user.displayName, size = 36.dp, online = user.online, photoUrl = user.photoUrl)
                            Spacer(Modifier.width(10.dp))
                            `in`.codebihin.messaging.ui.components.OwnerNameWithBadge(
                                name = user.displayName,
                                showBadge = `in`.codebihin.messaging.ui.components.OwnerIdentity.isOwner(uid = user.uid),
                                fontWeight = FontWeight.Medium,
                                badgeSize = 15.dp
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showUserPicker = false }) { Text("Close") } }
        )
    }
}
