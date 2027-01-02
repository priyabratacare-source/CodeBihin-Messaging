package `in`.codebihin.messaging.ui.screens

import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.firebase.firestore.FirebaseFirestore
import `in`.codebihin.messaging.data.OwnerUpdatesApi
import `in`.codebihin.messaging.data.SupabaseHelper
import `in`.codebihin.messaging.ui.components.AvatarCircle
import `in`.codebihin.messaging.ui.components.EmptyPlaceholder
import `in`.codebihin.messaging.ui.components.OwnerIdentity
import `in`.codebihin.messaging.ui.components.OwnerNameWithBadge
import `in`.codebihin.messaging.ui.components.SimpleBackTopBar
import `in`.codebihin.messaging.ui.components.VerifiedUsersCache
import `in`.codebihin.messaging.ui.components.formatTimestamp
import `in`.codebihin.messaging.ui.theme.CodeBihinColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.net.URL

data class StatusPost(
    val id: String = "",
    val uid: String = "",
    val displayName: String = "",
    val type: String = "TEXT",
    val text: String = "",
    val bgColor: String = "#0B4447",
    val mediaUrl: String = "",
    val musicTitle: String = "",
    val musicArtist: String = "",
    val musicUrl: String = "",
    val viewers: List<String> = emptyList(),
    val createdAtMs: Long = 0L,
    val expiresAtMs: Long = 0L
)

private val STATUS_COLORS = listOf("#0B4447", "#1565D8", "#7C3AED", "#BE123C", "#0F766E", "#1F2937")

private fun parseColorSafe(hex: String): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color(0xFF0B4447))

@Composable
fun StatusFeedScreen(
    myUid: String,
    myName: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val db = remember { FirebaseFirestore.getInstance() }
    val scope = rememberCoroutineScope()

    var statuses by remember { mutableStateOf<List<StatusPost>>(emptyList()) }
    var blockedPairUids by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showPostDialog by remember { mutableStateOf(false) }
    var viewingStatus by remember { mutableStateOf<StatusPost?>(null) }

    // Composer state
    var statusText by remember { mutableStateOf("") }
    var pickedBg by remember { mutableStateOf(STATUS_COLORS.first()) }
    var pickedImageUri by remember { mutableStateOf<Uri?>(null) }
    var pickedVideoUri by remember { mutableStateOf<Uri?>(null) }
    var uploading by remember { mutableStateOf(false) }

    // Music search & inline preview state (free iTunes Search API — 30s HTTPS previews)
    var musicQuery by remember { mutableStateOf("") }
    var searchingMusic by remember { mutableStateOf(false) }
    var musicResults by remember { mutableStateOf<List<OwnerUpdatesApi.MusicTrack>>(emptyList()) }
    var selectedTrack by remember { mutableStateOf<OwnerUpdatesApi.MusicTrack?>(null) }
    var previewingUrl by remember { mutableStateOf("") }
    var previewPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    fun stopPreview() {
        runCatching { previewPlayer?.stop(); previewPlayer?.release() }
        previewPlayer = null
        previewingUrl = ""
    }

    fun togglePreview(url: String) {
        if (!url.startsWith("https://")) return
        if (previewingUrl == url) { stopPreview(); return }
        stopPreview()
        previewingUrl = url
        runCatching {
            previewPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(url)
                setOnPreparedListener { it.start() }
                setOnCompletionListener { stopPreview() }
                setOnErrorListener { _, _, _ -> stopPreview(); true }
                prepareAsync()
            }
        }.onFailure { stopPreview() }
    }

    DisposableEffect(Unit) {
        onDispose { stopPreview() }
    }

    val imgPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) { pickedImageUri = uri; pickedVideoUri = null }
    }
    val vidPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) { pickedVideoUri = uri; pickedImageUri = null }
    }

    var viewerCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var viewedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var headerMenuExpanded by remember { mutableStateOf(false) }

    // Track outgoing active blocks (incoming block reads are private to blocker/owner; rules block fan-out)
    DisposableEffect(myUid) {
        if (myUid.isBlank()) {
            onDispose {}
        } else {
            val regOut = db.collection("userBlocks")
                .whereEqualTo("blockerUid", myUid)
                .addSnapshotListener { snap, _ ->
                    val outBlocks = mutableSetOf<String>()
                    snap?.documents?.forEach { d ->
                        if (d.getBoolean("active") == true) d.getString("blockedUid")?.let { outBlocks.add(it) }
                    }
                    blockedPairUids = outBlocks
                }
            onDispose { regOut.remove() }
        }
    }

    DisposableEffect(myUid) {
        if (myUid.isBlank()) {
            onDispose {}
        } else {
            val byId = linkedMapOf<String, StatusPost>()
            fun emitMerged() {
                val now = System.currentTimeMillis()
                statuses = byId.values
                    .filter { it.expiresAtMs == 0L || it.expiresAtMs > now }
                    .sortedByDescending { it.createdAtMs }
            }
            fun parseDoc(d: com.google.firebase.firestore.DocumentSnapshot): StatusPost {
                val exp = d.getLong("expiresAtMs") ?: 0L
                return StatusPost(
                    id = d.id,
                    uid = d.getString("uid").orEmpty(),
                    displayName = d.getString("displayName").orEmpty(),
                    type = d.getString("type") ?: "TEXT",
                    text = d.getString("text").orEmpty(),
                    bgColor = d.getString("bgColor").orEmpty().ifBlank { "#0B4447" },
                    mediaUrl = d.getString("mediaUrl").orEmpty(),
                    musicTitle = d.getString("musicTitle").orEmpty(),
                    musicArtist = d.getString("musicArtist").orEmpty(),
                    musicUrl = d.getString("musicUrl").orEmpty(),
                    viewers = emptyList(),
                    createdAtMs = d.getLong("createdAtMs") ?: 0L,
                    expiresAtMs = exp
                )
            }
            val ownIds = mutableSetOf<String>()
            val sharedIds = mutableSetOf<String>()
            val regOwn = db.collection("statuses")
                .whereEqualTo("uid", myUid)
                .addSnapshotListener { snap, _ ->
                    ownIds.forEach { if (it !in sharedIds) byId.remove(it) }
                    ownIds.clear()
                    snap?.documents?.forEach { d ->
                        if (d.getBoolean("deleted") != true) {
                            ownIds.add(d.id)
                            byId[d.id] = parseDoc(d)
                        }
                    }
                    emitMerged()
                }
            val regShared = db.collection("statusInbox")
                .document(myUid)
                .collection("items")
                .addSnapshotListener { snap, _ ->
                    sharedIds.forEach { if (it !in ownIds) byId.remove(it) }
                    sharedIds.clear()
                    snap?.documents?.forEach { d ->
                        sharedIds.add(d.id)
                        byId[d.id] = parseDoc(d)
                    }
                    emitMerged()
                }
            onDispose {
                regOwn.remove()
                regShared.remove()
            }
        }
    }

    val visibleStatuses = remember(statuses, blockedPairUids, myUid) {
        statuses.filter { it.uid == myUid || it.uid !in blockedPairUids }
    }

    Scaffold(
        containerColor = Color.White,
        topBar = {
            SimpleBackTopBar(
                title = "Status",
                subtitle = "24h Photo, Video, Text & Music",
                onBack = onBack,
                actions = {
                    Box {
                        IconButton(onClick = { headerMenuExpanded = true }) {
                            Icon(Icons.Filled.MoreVert, "Status options")
                        }
                        DropdownMenu(
                            expanded = headerMenuExpanded,
                            onDismissRequest = { headerMenuExpanded = false },
                            shape = RoundedCornerShape(16.dp),
                            containerColor = Color.White,
                            shadowElevation = 8.dp
                        ) {
                            DropdownMenuItem(
                                text = { Text("New Text / Music Status") },
                                leadingIcon = { Icon(Icons.Filled.Edit, null) },
                                onClick = { headerMenuExpanded = false; showPostDialog = true }
                            )
                            DropdownMenuItem(
                                text = { Text("New Photo Status") },
                                leadingIcon = { Icon(Icons.Filled.Image, null) },
                                onClick = { headerMenuExpanded = false; showPostDialog = true; imgPicker.launch("image/*") }
                            )
                            DropdownMenuItem(
                                text = { Text("New Video Status") },
                                leadingIcon = { Icon(Icons.Filled.Videocam, null) },
                                onClick = { headerMenuExpanded = false; showPostDialog = true; vidPicker.launch("video/*") }
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            // Crisp WhatsApp-style always-visible bottom action bar above system navigation bar
            Surface(
                color = Color.White,
                shadowElevation = 10.dp,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { showPostDialog = true; imgPicker.launch("image/*") },
                        modifier = Modifier.weight(1f).height(44.dp),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(Icons.Filled.PhotoCamera, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Photo", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = { showPostDialog = true; vidPicker.launch("video/*") },
                        modifier = Modifier.weight(1f).height(44.dp),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(Icons.Filled.Videocam, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Video", style = MaterialTheme.typography.labelMedium)
                    }
                    Button(
                        onClick = { showPostDialog = true },
                        modifier = Modifier.weight(1.1f).height(44.dp),
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0B4447)),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(Icons.Filled.Add, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Status", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    ) { padding ->
        if (visibleStatuses.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding)) {
                EmptyPlaceholder(
                    icon = Icons.Filled.AutoAwesome,
                    title = "No status updates yet",
                    subtitle = "Share a 24-hour status with photo, video, text, and music preview.",
                    actionLabel = "Post Status",
                    onAction = { showPostDialog = true }
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(visibleStatuses, key = { it.id }) { st ->
                    val isOwnerSt = OwnerIdentity.isOwner(uid = st.uid)
                    val isVerSt = VerifiedUsersCache.isVerified(st.uid)
                    Surface(
                        color = Color(0xFFF8FAFC),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().clickable { viewingStatus = st }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(CircleShape)
                                    .border(2.5.dp, Color(0xFF19B5AF), CircleShape)
                                    .padding(2.dp)
                            ) {
                                AvatarCircle(
                                    name = st.displayName.ifBlank { "U" },
                                    size = 48.dp,
                                    backgroundColor = Color(0xFFD1FAE5),
                                    contentColor = Color(0xFF065F46)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                OwnerNameWithBadge(
                                    name = if (st.uid == myUid) "My Status" else st.displayName.ifBlank { "User" },
                                    showBadge = isOwnerSt || isVerSt,
                                    isOwnerBadge = isOwnerSt,
                                    verifiedReason = VerifiedUsersCache.reason(st.uid),
                                    verifiedAtMs = VerifiedUsersCache.verifiedAtMs(st.uid),
                                    fontWeight = FontWeight.Bold,
                                    badgeSize = 15.dp
                                )
                                val subtitle = buildString {
                                    when (st.type) {
                                        "VIDEO" -> append("🎬 ")
                                        "IMAGE" -> append("📷 ")
                                    }
                                    append(
                                        st.text.ifBlank {
                                            when (st.type) {
                                                "VIDEO" -> "Video status"
                                                "IMAGE" -> "Photo status"
                                                else -> "Status"
                                            }
                                        }
                                    )
                                    if (st.musicTitle.isNotBlank()) append(" • 🎵 ${st.musicTitle}")
                                }
                                Text(
                                    subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CodeBihinColors.TextSecondary,
                                    maxLines = 1
                                )
                            }
                            Text(
                                formatTimestamp(st.createdAtMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = CodeBihinColors.TextSecondary
                            )
                            if (st.uid == myUid) {
                                IconButton(onClick = {
                                    scope.launch {
                                        runCatching { db.collection("statuses").document(st.id).update("deleted", true).await() }
                                        runCatching {
                                            val viewers = db.collection("publicProfiles")
                                                .whereEqualTo("accountStatus", "APPROVED")
                                                .get().await().documents.map { it.id }
                                            viewers.filter { it != myUid }.forEach { vUid ->
                                                runCatching {
                                                    db.collection("statusInbox").document(vUid)
                                                        .collection("items").document(st.id).delete().await()
                                                }
                                            }
                                        }
                                    }
                                }) {
                                    Icon(Icons.Filled.Delete, "Delete", tint = CodeBihinColors.DangerRed)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPostDialog) {
        AlertDialog(
            onDismissRequest = { if (!uploading) { stopPreview(); showPostDialog = false } },
            title = { Text("Post 24h Status") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = statusText,
                        onValueChange = { statusText = it.take(300) },
                        label = { Text("Caption / Text") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        STATUS_COLORS.forEach { hex ->
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(parseColorSafe(hex))
                                    .then(
                                        if (pickedBg == hex) Modifier.border(2.dp, Color.Black, CircleShape)
                                        else Modifier
                                    )
                                    .clickable { pickedBg = hex }
                            )
                        }
                    }
                    // Photo or Video attachment
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(onClick = { imgPicker.launch("image/*") }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                            Icon(Icons.Filled.Image, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (pickedImageUri != null) "Photo ✓" else "Photo", style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(onClick = { vidPicker.launch("video/*") }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                            Icon(Icons.Filled.Videocam, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (pickedVideoUri != null) "Video ✓" else "Video", style = MaterialTheme.typography.labelSmall)
                        }
                        if (pickedImageUri != null || pickedVideoUri != null) {
                            TextButton(onClick = { pickedImageUri = null; pickedVideoUri = null }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                Text("Clear", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    // Music Search with inline Play/Pause preview + Set Track
                    HorizontalDivider()
                    Text("Music (Preview & Set Track)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    if (selectedTrack != null) {
                        Surface(color = Color(0xFFE6F8F7), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = { togglePreview(selectedTrack!!.previewUrl) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        if (previewingUrl == selectedTrack!!.previewUrl) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                        "Preview track",
                                        tint = Color(0xFF0B4447)
                                    )
                                }
                                Spacer(Modifier.width(4.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(selectedTrack!!.title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                    Text(selectedTrack!!.artist, style = MaterialTheme.typography.labelSmall, color = CodeBihinColors.TextSecondary, maxLines = 1)
                                }
                                IconButton(onClick = { stopPreview(); selectedTrack = null }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Filled.Close, "Remove song", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = musicQuery,
                            onValueChange = { musicQuery = it },
                            label = { Text("Search song / artist") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            enabled = !searchingMusic && musicQuery.trim().length >= 2,
                            onClick = {
                                searchingMusic = true
                                scope.launch {
                                    musicResults = runCatching { OwnerUpdatesApi.searchMusicItunes(musicQuery) }.getOrDefault(emptyList())
                                    if (musicResults.isEmpty()) Toast.makeText(context, "No songs found.", Toast.LENGTH_SHORT).show()
                                    searchingMusic = false
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp)
                        ) { Text(if (searchingMusic) "…" else "Search") }
                    }
                    musicResults.take(6).forEach { track ->
                        val isPlaying = previewingUrl == track.previewUrl
                        Surface(
                            color = if (isPlaying) Color(0xFFE6F8F7) else Color(0xFFF8FAFC),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(Modifier.padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { togglePreview(track.previewUrl) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                        contentDescription = "Preview",
                                        tint = Color(0xFF0F766E)
                                    )
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(track.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    Text(track.artist, style = MaterialTheme.typography.labelSmall, color = CodeBihinColors.TextSecondary, maxLines = 1)
                                }
                                TextButton(
                                    onClick = {
                                        stopPreview()
                                        selectedTrack = track
                                        musicResults = emptyList()
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Text("Set Track", color = Color(0xFF0B4447), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(enabled = !uploading, onClick = { stopPreview(); showPostDialog = false }) { Text("Cancel") }
            },
            confirmButton = {
                Button(
                    enabled = !uploading && (statusText.isNotBlank() || pickedImageUri != null || pickedVideoUri != null),
                    onClick = {
                        stopPreview()
                        uploading = true
                        scope.launch {
                            var uploadedUrl = ""
                            var statusType = "TEXT"
                            runCatching {
                                pickedVideoUri?.let { uri ->
                                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                                    require(bytes != null && bytes.isNotEmpty()) { "Could not read video." }
                                    require(bytes.size <= 25 * 1024 * 1024) { "Status video must be under 25 MB." }
                                    val mime = context.contentResolver.getType(uri) ?: "video/mp4"
                                    val ext = if (mime.contains("webm")) "webm" else "mp4"
                                    val res = SupabaseHelper.uploadBytes(
                                        bucket = "chat-media",
                                        folder = "status/$myUid",
                                        fileName = "status_${System.currentTimeMillis()}.$ext",
                                        mimeType = mime,
                                        bytes = bytes
                                    )
                                    uploadedUrl = res.publicUrl
                                    statusType = "VIDEO"
                                }
                                if (statusType != "VIDEO") {
                                    pickedImageUri?.let { uri ->
                                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                                        if (bytes != null && bytes.isNotEmpty()) {
                                            val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                                            val res = SupabaseHelper.uploadBytes(
                                                bucket = "chat-media",
                                                folder = "status/$myUid",
                                                fileName = "status_${System.currentTimeMillis()}.jpg",
                                                mimeType = mime,
                                                bytes = bytes
                                            )
                                            uploadedUrl = res.publicUrl
                                            statusType = "IMAGE"
                                        }
                                    }
                                }
                                val now = System.currentTimeMillis()
                                val track = selectedTrack
                                val statusPayload = mapOf(
                                    "uid" to myUid,
                                    "displayName" to myName,
                                    "type" to statusType,
                                    "text" to statusText.trim(),
                                    "bgColor" to pickedBg,
                                    "mediaUrl" to uploadedUrl,
                                    "musicTitle" to (track?.title ?: ""),
                                    "musicArtist" to (track?.artist ?: ""),
                                    "musicUrl" to (track?.previewUrl ?: ""),
                                    "createdAtMs" to now,
                                    "expiresAtMs" to (now + 86_400_000L)
                                )
                                val statusRef = db.collection("statuses").document()
                                statusRef.set(statusPayload).await()
                                // Exclude users I blocked (rules keep incoming blocks private and deny blocked fan-out)
                                val excluded = blockedPairUids.toMutableSet()
                                runCatching {
                                    db.collection("userBlocks")
                                        .whereEqualTo("blockerUid", myUid)
                                        .get().await()
                                        .documents
                                        .filter { it.getBoolean("active") == true }
                                        .mapNotNullTo(excluded) { it.getString("blockedUid") }
                                }
                                val approvedUids = runCatching {
                                    db.collection("publicProfiles")
                                        .whereEqualTo("accountStatus", "APPROVED")
                                        .get().await()
                                        .documents
                                        .map { it.id }
                                }.getOrDefault(emptyList())
                                for (viewerUid in approvedUids.distinct()) {
                                    if (viewerUid == myUid || viewerUid in excluded) continue
                                    runCatching {
                                        db.collection("statusInbox")
                                            .document(viewerUid)
                                            .collection("items")
                                            .document(statusRef.id)
                                            .set(statusPayload)
                                            .await()
                                    }
                                }
                            }.onSuccess {
                                statusText = ""
                                pickedImageUri = null
                                pickedVideoUri = null
                                selectedTrack = null
                                musicQuery = ""
                                showPostDialog = false
                                Toast.makeText(context, "Status posted!", Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                Toast.makeText(context, "Post failed: ${err.localizedMessage}", Toast.LENGTH_LONG).show()
                            }
                            uploading = false
                        }
                    }
                ) { Text(if (uploading) "Uploading…" else "Post") }
            }
        )
    }

    viewingStatus?.let { st ->
        var bmp by remember(st.mediaUrl, st.type) { mutableStateOf<android.graphics.Bitmap?>(null) }
        var muted by remember { mutableStateOf(false) }
        var mp by remember { mutableStateOf<MediaPlayer?>(null) }
        val isOwnerSt = OwnerIdentity.isOwner(uid = st.uid)
        val isVerSt = VerifiedUsersCache.isVerified(st.uid)

        LaunchedEffect(st.id) {
            if (st.uid == myUid) {
                runCatching {
                    val cnt = db.collection("statuses").document(st.id)
                        .collection("viewers")
                        .whereEqualTo("authorUid", myUid)
                        .get().await().size()
                    viewerCounts = viewerCounts + (st.id to cnt)
                }
            } else if (myUid.isNotBlank() && st.id !in viewedIds) {
                runCatching {
                    db.collection("statuses").document(st.id)
                        .collection("viewers").document(myUid)
                        .set(
                            mapOf(
                                "viewerUid" to myUid,
                                "authorUid" to st.uid,
                                "viewedAtMs" to System.currentTimeMillis()
                            )
                        )
                        .await()
                    viewedIds = viewedIds + st.id
                }
            }
        }
        LaunchedEffect(st.mediaUrl, st.type) {
            if (st.type != "VIDEO" && st.mediaUrl.startsWith("https://")) {
                bmp = withContext(Dispatchers.IO) {
                    runCatching {
                        URL(st.mediaUrl).openStream().use { BitmapFactory.decodeStream(it) }
                    }.getOrNull()
                }
            }
        }
        DisposableEffect(st.id, st.musicUrl) {
            if (st.musicUrl.startsWith("https://")) {
                runCatching {
                    mp = MediaPlayer().apply {
                        setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build()
                        )
                        setDataSource(st.musicUrl)
                        isLooping = true
                        setOnPreparedListener { if (!muted) it.start() }
                        prepareAsync()
                    }
                }
            }
            onDispose { runCatching { mp?.stop(); mp?.release() }; mp = null }
        }

        AlertDialog(
            onDismissRequest = { viewingStatus = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    OwnerNameWithBadge(
                        name = st.displayName.ifBlank { "Status" },
                        showBadge = isOwnerSt || isVerSt,
                        isOwnerBadge = isOwnerSt,
                        verifiedReason = VerifiedUsersCache.reason(st.uid),
                        verifiedAtMs = VerifiedUsersCache.verifiedAtMs(st.uid),
                        badgeSize = 18.dp,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (st.musicUrl.startsWith("https://")) {
                        IconButton(onClick = {
                            muted = !muted
                            runCatching { if (muted) mp?.pause() else mp?.start() }
                        }) {
                            Icon(if (muted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp, "Toggle music")
                        }
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 180.dp, max = 340.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(parseColorSafe(st.bgColor)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (st.type == "VIDEO" && st.mediaUrl.startsWith("https://")) {
                            AndroidView(
                                factory = { ctx ->
                                    VideoView(ctx).apply {
                                        setMediaController(MediaController(ctx).also { it.setAnchorView(this) })
                                        setVideoURI(Uri.parse(st.mediaUrl))
                                        setOnPreparedListener { player ->
                                            player.isLooping = true
                                            start()
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(260.dp)
                            )
                        } else {
                            bmp?.let {
                                Image(
                                    bitmap = it.asImageBitmap(),
                                    contentDescription = "Status photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxWidth().height(260.dp)
                                )
                            }
                        }
                        if (st.text.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(if (bmp != null || st.type == "VIDEO") Alignment.BottomCenter else Alignment.Center)
                                    .background(if (bmp != null || st.type == "VIDEO") Color.Black.copy(alpha = 0.5f) else Color.Transparent)
                                    .padding(14.dp)
                            ) {
                                Text(
                                    st.text,
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleMedium,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                    if (st.musicTitle.isNotBlank()) {
                        Surface(color = Color(0xFFE6F8F7), shape = RoundedCornerShape(8.dp)) {
                            Text(
                                "🎵 ${st.musicTitle} — ${st.musicArtist}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF0B4447),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                    val metaSuffix = if (st.uid == myUid) " • ${viewerCounts[st.id] ?: 0} views" else ""
                    Text("Posted ${formatTimestamp(st.createdAtMs)}$metaSuffix", style = MaterialTheme.typography.labelSmall)
                }
            },
            confirmButton = { TextButton(onClick = { viewingStatus = null }) { Text("Close") } }
        )
    }
}
