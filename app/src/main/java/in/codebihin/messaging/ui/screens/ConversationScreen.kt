package `in`.codebihin.messaging.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import `in`.codebihin.messaging.data.CodeBihinRepository
import `in`.codebihin.messaging.data.DecryptedMessage
import `in`.codebihin.messaging.data.SupabaseHelper
import `in`.codebihin.messaging.ui.components.AvatarCircle
import `in`.codebihin.messaging.ui.components.ErrorBanner
import `in`.codebihin.messaging.ui.components.formatTimestamp
import `in`.codebihin.messaging.ui.theme.CodeBihinColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationScreen(
    conversationId: String,
    peerUid: String,
    peerName: String,
    myUid: String,
    myName: String = "CodeBihin User",
    messagingEnabled: Boolean,
    callingEnabled: Boolean = true,
    liveLocationEnabled: Boolean = true,
    mediaSharingEnabled: Boolean = true,
    onStartCall: (callId: String, isVideo: Boolean) -> Unit = { _, _ -> },
    onBack: () -> Unit,
    onOpenBlockedUsers: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var messages by remember { mutableStateOf<List<DecryptedMessage>>(emptyList()) }
    var restricted by remember { mutableStateOf(false) }
    var restrictionReason by remember { mutableStateOf("") }
    var blockedByMe by remember { mutableStateOf(false) }
    var peerOnline by remember { mutableStateOf(false) }
    var peerLastSeenMs by remember { mutableStateOf(0L) }
    var draft by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var sending by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var menuExpanded by remember { mutableStateOf(false) }
    var attachMenuExpanded by remember { mutableStateOf(false) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var showBlockDialog by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var actionNotice by remember { mutableStateOf("") }

    suspend fun refreshMessages() {
        runCatching {
            CodeBihinRepository.getConversationMessages(conversationId)
        }.onSuccess { res ->
            messages = res.messages
            restricted = res.restricted
            restrictionReason = res.restrictionReason
            blockedByMe = res.blockedByMe
            peerOnline = res.peerOnline
            peerLastSeenMs = res.peerLastSeenMs
            errorMsg = ""
            CodeBihinRepository.markConversationRead(conversationId)
        }.onFailure { err ->
            errorMsg = err.localizedMessage ?: "Could not load conversation."
        }
        loading = false
    }

    fun sendMediaFromUri(uri: Uri, bucket: String, messageType: String) {
        val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        if (bytes == null || bytes.isEmpty()) {
            errorMsg = "Could not read selected file."
            return
        }
        if (bytes.size > 15 * 1024 * 1024) {
            errorMsg = "File must be smaller than 15 MB."
            return
        }
        val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
        val fileName = uri.lastPathSegment?.substringAfterLast('/') ?: if (messageType == "IMAGE") "photo.jpg" else "document.pdf"
        sending = true; errorMsg = ""
        scope.launch {
            runCatching {
                val uploaded = SupabaseHelper.uploadBytes(bucket, conversationId, fileName, mime, bytes)
                CodeBihinRepository.sendRichMessage(
                    peerUid = peerUid,
                    text = if (messageType == "IMAGE") "Photo" else "File: $fileName",
                    messageType = messageType,
                    mediaUrl = uploaded.publicUrl,
                    mediaName = fileName
                )
            }.onSuccess {
                actionNotice = if (messageType == "IMAGE") "Photo sent via Supabase!" else "File sent via Supabase!"
                refreshMessages()
            }.onFailure { err ->
                errorMsg = err.localizedMessage ?: "Upload failed."
            }
            sending = false
        }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) sendMediaFromUri(uri, "chat-media", "IMAGE")
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) sendMediaFromUri(uri, "chat-files", "FILE")
    }

    fun shareLiveLocationNow() {
        sending = true; errorMsg = ""
        scope.launch {
            val loc = runCatching {
                `in`.codebihin.messaging.data.LocationTrackerHelper.getBestLocation(context)
            }.getOrNull()
            if (loc == null) {
                sending = false
                errorMsg = "Location unavailable. Turn on GPS and allow location permission."
                return@launch
            }
            runCatching {
                SupabaseHelper.upsertLiveLocation(
                    roomId = conversationId,
                    userId = myUid,
                    displayName = myName,
                    latitude = loc.latitude,
                    longitude = loc.longitude,
                    durationMinutes = 30,
                    active = true
                )
                val mapsUrl = "https://maps.google.com/?q=${loc.latitude},${loc.longitude}"
                CodeBihinRepository.sendRichMessage(
                    peerUid = peerUid,
                    text = "Live location shared (30 min): $mapsUrl",
                    messageType = "LOCATION",
                    mediaUrl = mapsUrl,
                    latitude = loc.latitude,
                    longitude = loc.longitude,
                    isLiveLocation = true
                )
            }.onSuccess {
                actionNotice = "Live location shared via Supabase!"
                refreshMessages()
            }.onFailure { err ->
                errorMsg = err.localizedMessage ?: "Could not share location."
            }
            sending = false
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { res ->
        if (res[Manifest.permission.ACCESS_FINE_LOCATION] == true || res[Manifest.permission.ACCESS_COARSE_LOCATION] == true) {
            shareLiveLocationNow()
        } else {
            errorMsg = "Location permission denied."
        }
    }

    // Real-time refresh every 4s over Firestore
    LaunchedEffect(conversationId) {
        while (true) {
            refreshMessages()
            delay(4000)
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    val subtitle = when {
        restricted -> "Restricted"
        peerOnline -> "Online"
        peerLastSeenMs > 0L -> "Last seen ${formatTimestamp(peerLastSeenMs)}"
        else -> "Offline"
    }

    Scaffold(
        containerColor = Color.White,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AvatarCircle(name = peerName, size = 38.dp, online = peerOnline && !restricted)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            `in`.codebihin.messaging.ui.components.OwnerNameWithBadge(
                                name = peerName,
                                showBadge = `in`.codebihin.messaging.ui.components.OwnerIdentity.isOwner(uid = peerUid),
                                style = MaterialTheme.typography.titleMedium,
                                badgeSize = 15.dp
                            )
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (peerOnline && !restricted) CodeBihinColors.SuccessGreen
                                else CodeBihinColors.TextSecondary
                            )
                        }
                    }
                },
                actions = {
                    if (callingEnabled && !restricted && !blockedByMe) {
                        IconButton(onClick = {
                            scope.launch {
                                runCatching {
                                    `in`.codebihin.messaging.data.CallEngineApi.startCall(
                                        callerUid = myUid,
                                        callerName = myName,
                                        calleeUid = peerUid,
                                        calleeName = peerName,
                                        isVideo = false,
                                        engine = `in`.codebihin.messaging.data.CallEngineApi.ENGINE_RELAY
                                    )
                                }.onSuccess { callId -> onStartCall(callId, false) }
                                    .onFailure { errorMsg = it.localizedMessage ?: "Could not start call." }
                            }
                        }) {
                            Icon(Icons.Filled.Call, contentDescription = "Voice Call")
                        }
                        IconButton(onClick = {
                            scope.launch {
                                runCatching {
                                    `in`.codebihin.messaging.data.CallEngineApi.startCall(
                                        callerUid = myUid,
                                        callerName = myName,
                                        calleeUid = peerUid,
                                        calleeName = peerName,
                                        isVideo = true,
                                        engine = `in`.codebihin.messaging.data.CallEngineApi.ENGINE_WEBRTC
                                    )
                                }.onSuccess { callId -> onStartCall(callId, true) }
                                    .onFailure { errorMsg = it.localizedMessage ?: "Could not start video call." }
                            }
                        }) {
                            Icon(Icons.Filled.Videocam, contentDescription = "Video Call")
                        }
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Options")
                        }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            DropdownMenuItem(
                                text = { Text("View Profile") },
                                leadingIcon = { Icon(Icons.Filled.Person, null) },
                                onClick = { menuExpanded = false; showProfileDialog = true }
                            )
                            DropdownMenuItem(
                                text = { Text(if (blockedByMe) "Manage Blocked Users" else "Block User") },
                                leadingIcon = { Icon(Icons.Filled.Block, null, tint = CodeBihinColors.DangerRed) },
                                onClick = {
                                    menuExpanded = false
                                    if (blockedByMe) onOpenBlockedUsers() else showBlockDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Clear Chat") },
                                leadingIcon = { Icon(Icons.Filled.DeleteSweep, null) },
                                onClick = { menuExpanded = false; showClearDialog = true }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete Conversation", color = CodeBihinColors.DangerRed) },
                                leadingIcon = { Icon(Icons.Filled.DeleteSweep, null, tint = CodeBihinColors.DangerRed) },
                                onClick = { menuExpanded = false; showDeleteDialog = true }
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White)
                    .imePadding()
                    .navigationBarsPadding()
            ) {
                HorizontalDivider(color = CodeBihinColors.BorderLight)
                if (restricted) {
                    Surface(color = CodeBihinColors.DangerSoft, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Lock, null, tint = CodeBihinColors.DangerRed, modifier = Modifier.size(18.dp))
                            Text(
                                if (restrictionReason == "OWNER_RESTRICTION")
                                    "Communication between these accounts is restricted by administration."
                                else "Communication with this user is currently restricted.",
                                style = MaterialTheme.typography.bodySmall,
                                color = CodeBihinColors.DangerRed
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box {
                            IconButton(
                                onClick = { attachMenuExpanded = true },
                                enabled = messagingEnabled && !sending
                            ) {
                                Icon(Icons.Filled.AttachFile, contentDescription = "Attach", tint = CodeBihinColors.PrimaryBlue)
                            }
                            DropdownMenu(expanded = attachMenuExpanded, onDismissRequest = { attachMenuExpanded = false }) {
                                if (mediaSharingEnabled) {
                                    DropdownMenuItem(
                                        text = { Text("Image (Supabase)") },
                                        leadingIcon = { Icon(Icons.Filled.Image, null) },
                                        onClick = { attachMenuExpanded = false; imagePicker.launch("image/*") }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("File / PDF (Supabase)") },
                                        leadingIcon = { Icon(Icons.Filled.AttachFile, null) },
                                        onClick = { attachMenuExpanded = false; filePicker.launch("*/*") }
                                    )
                                }
                                if (liveLocationEnabled) {
                                    DropdownMenuItem(
                                        text = { Text("Share Live Location") },
                                        leadingIcon = { Icon(Icons.Filled.LocationOn, null) },
                                        onClick = {
                                            attachMenuExpanded = false
                                            val hasLoc = `in`.codebihin.messaging.data.LocationTrackerHelper.hasLocationPermission(context)
                                            if (hasLoc) shareLiveLocationNow()
                                            else locationPermissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                                        }
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            placeholder = { Text("Type a message…") },
                            enabled = messagingEnabled && !sending,
                            maxLines = 4,
                            shape = RoundedCornerShape(24.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = CodeBihinColors.SurfaceSoft,
                                unfocusedContainerColor = CodeBihinColors.SurfaceSoft,
                                focusedBorderColor = CodeBihinColors.PrimaryBlue,
                                unfocusedBorderColor = Color.Transparent
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        FilledIconButton(
                            onClick = {
                                val textToSend = draft.trim()
                                if (textToSend.isEmpty()) return@FilledIconButton
                                sending = true; errorMsg = ""
                                scope.launch {
                                    runCatching {
                                        CodeBihinRepository.sendEncryptedMessage(peerUid, textToSend)
                                    }.onSuccess {
                                        draft = ""
                                        refreshMessages()
                                    }.onFailure { err ->
                                        errorMsg = err.localizedMessage ?: "Failed to send message."
                                    }
                                    sending = false
                                }
                            },
                            enabled = !sending && draft.isNotBlank() && messagingEnabled,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = CodeBihinColors.PrimaryBlue
                            ),
                            modifier = Modifier.size(46.dp)
                        ) {
                            if (sending) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = Color.White)
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color.White)
        ) {
            // Required transparent server-side encryption disclosure
            Surface(
                color = CodeBihinColors.PrimaryBlueLight,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Filled.Lock,
                        contentDescription = null,
                        tint = CodeBihinColors.PrimaryBlueDark,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        "Protected over HTTPS with Firestore participant authorization (not E2EE). Upgrade to Blaze + Cloud KMS to enable server-side envelope encryption.",
                        style = MaterialTheme.typography.labelSmall,
                        color = CodeBihinColors.PrimaryBlueDark
                    )
                }
            }

            if (blockedByMe) {
                Surface(color = CodeBihinColors.WarningSoft, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "You have blocked this user. They cannot send you new messages. Manage in Settings → Blocked Users.",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = CodeBihinColors.WarningAmber
                    )
                }
            }

            if (actionNotice.isNotBlank()) {
                Surface(color = CodeBihinColors.SuccessSoft, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        actionNotice,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = CodeBihinColors.SuccessGreen
                    )
                }
            }

            ErrorBanner(errorMsg, modifier = Modifier.padding(12.dp))

            if (loading && messages.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = CodeBihinColors.PrimaryBlue)
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(messages, key = { it.messageId }) { msg ->
                        MessageBubble(msg = msg, isMine = msg.senderUid == myUid)
                    }
                }
            }
        }
    }

    if (showProfileDialog) {
        AlertDialog(
            onDismissRequest = { showProfileDialog = false },
            title = { Text(peerName) },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    AvatarCircle(name = peerName, size = 68.dp, online = peerOnline && !restricted)
                    Spacer(Modifier.height(10.dp))
                    Text(subtitle, color = CodeBihinColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Private phone number and email are kept confidential.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CodeBihinColors.TextSecondary
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showProfileDialog = false }) { Text("Close") }
            },
            dismissButton = {
                if (!blockedByMe) {
                    TextButton(onClick = {
                        showProfileDialog = false
                        showBlockDialog = true
                    }) { Text("Block User", color = CodeBihinColors.DangerRed) }
                }
            }
        )
    }

    if (showBlockDialog) {
        AlertDialog(
            onDismissRequest = { showBlockDialog = false },
            title = { Text("Block $peerName?") },
            text = {
                Text("They will no longer be able to send you messages or start conversations with you. They will not be notified. You can unblock them anytime in Settings → Blocked Users.")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = CodeBihinColors.DangerRed),
                    onClick = {
                        showBlockDialog = false
                        scope.launch {
                            runCatching { CodeBihinRepository.blockUser(peerUid) }
                                .onSuccess {
                                    blockedByMe = true
                                    actionNotice = "$peerName has been blocked."
                                }
                                .onFailure { errorMsg = it.localizedMessage ?: "Failed to block user." }
                        }
                    }
                ) { Text("Block") }
            },
            dismissButton = {
                TextButton(onClick = { showBlockDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear Chat?") },
            text = { Text("This clears message history from your view.") },
            confirmButton = {
                Button(onClick = {
                    showClearDialog = false
                    scope.launch {
                        runCatching { CodeBihinRepository.clearConversation(conversationId) }
                            .onSuccess {
                                messages = emptyList()
                                actionNotice = "Chat cleared."
                            }
                            .onFailure { errorMsg = it.localizedMessage ?: "Failed to clear chat." }
                    }
                }) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete Conversation?") },
            text = { Text("Removes this conversation from your inbox.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = CodeBihinColors.DangerRed),
                    onClick = {
                        showDeleteDialog = false
                        scope.launch {
                            runCatching { CodeBihinRepository.deleteConversation(conversationId) }
                                .onSuccess { onBack() }
                                .onFailure { errorMsg = it.localizedMessage ?: "Failed to delete conversation." }
                        }
                    }
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun MessageBubble(msg: DecryptedMessage, isMine: Boolean) {
    val context = LocalContext.current
    val hasLink = msg.mediaUrl.isNotBlank()
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
    ) {
        Surface(
            color = if (isMine) CodeBihinColors.BubbleOutgoing else CodeBihinColors.BubbleIncoming,
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (isMine) 18.dp else 4.dp,
                bottomEnd = if (isMine) 4.dp else 18.dp
            ),
            modifier = Modifier
                .widthIn(max = 290.dp)
                .then(
                    if (hasLink) Modifier.clickable {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(msg.mediaUrl)))
                        }
                    } else Modifier
                )
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                if (msg.messageType == "IMAGE" && msg.mediaUrl.startsWith("http")) {
                    var imgBmp by remember(msg.mediaUrl) { mutableStateOf<android.graphics.Bitmap?>(null) }
                    LaunchedEffect(msg.mediaUrl) {
                        imgBmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching {
                                val conn = (java.net.URL(msg.mediaUrl).openConnection() as java.net.HttpURLConnection).apply {
                                    connectTimeout = 6000; readTimeout = 8000; instanceFollowRedirects = true
                                }
                                conn.inputStream.use { android.graphics.BitmapFactory.decodeStream(it) }
                            }.getOrNull()
                        }
                    }
                    if (imgBmp != null) {
                        androidx.compose.foundation.Image(
                            bitmap = imgBmp!!.asImageBitmap(),
                            contentDescription = "Sent image",
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 120.dp, max = 220.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Spacer(Modifier.height(6.dp))
                    } else {
                        Text(
                            "📷 Loading photo… (tap to open)",
                            color = if (isMine) Color.White.copy(alpha = 0.9f) else CodeBihinColors.PrimaryBlueDark,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                } else if (msg.messageType == "FILE") {
                    Surface(
                        color = if (isMine) Color.White.copy(alpha = 0.16f) else Color(0xFFF1F5F9),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().clickable {
                            if (msg.mediaUrl.startsWith("http")) {
                                runCatching {
                                    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as android.app.DownloadManager
                                    val req = android.app.DownloadManager.Request(Uri.parse(msg.mediaUrl))
                                        .setTitle(msg.mediaName.ifBlank { "CodeBihin_File" })
                                        .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                                        .setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, msg.mediaName.ifBlank { "codebihin_file" })
                                    dm.enqueue(req)
                                    android.widget.Toast.makeText(context, "Downloading to Downloads folder…", android.widget.Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    ) {
                        Text(
                            "📎 ${msg.mediaName.ifBlank { "Document" }} • Tap to download",
                            color = if (isMine) Color.White else CodeBihinColors.PrimaryBlueDark,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                } else if (msg.messageType == "LOCATION" && msg.latitude != null && msg.longitude != null) {
                    val lat = msg.latitude
                    val lon = msg.longitude
                    val osmUrl = "https://www.openstreetmap.org/export/embed.html?bbox=${lon - 0.005},${lat - 0.005},${lon + 0.005},${lat + 0.005}&layer=mapnik&marker=$lat,$lon"
                    androidx.compose.ui.viewinterop.AndroidView(
                        factory = { ctx ->
                            android.webkit.WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                loadUrl(osmUrl)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(145.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                    Spacer(Modifier.height(6.dp))
                }
                Text(
                    text = msg.text,
                    color = if (isMine) Color.White else CodeBihinColors.TextPrimary,
                    style = MaterialTheme.typography.bodyLarge
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                formatTimestamp(msg.createdAtMs),
                style = MaterialTheme.typography.labelSmall,
                color = CodeBihinColors.TextSecondary
            )
            if (isMine) {
                when (msg.status) {
                    "READ" -> Icon(
                        Icons.Filled.DoneAll,
                        contentDescription = "Read",
                        tint = CodeBihinColors.PrimaryBlue,
                        modifier = Modifier.size(14.dp)
                    )
                    "DELIVERED" -> Icon(
                        Icons.Filled.DoneAll,
                        contentDescription = "Delivered",
                        tint = CodeBihinColors.TextSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                    else -> Icon(
                        Icons.Filled.Check,
                        contentDescription = "Sent",
                        tint = CodeBihinColors.TextSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}
