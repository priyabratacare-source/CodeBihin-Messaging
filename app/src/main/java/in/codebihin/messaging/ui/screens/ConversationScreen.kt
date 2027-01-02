package `in`.codebihin.messaging.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material.icons.filled.SentimentSatisfiedAlt
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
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
import `in`.codebihin.messaging.data.CallEngineApi
import `in`.codebihin.messaging.data.CodeBihinRepository
import `in`.codebihin.messaging.data.DecryptedMessage
import `in`.codebihin.messaging.data.StickerHelper
import `in`.codebihin.messaging.data.SupabaseHelper
import `in`.codebihin.messaging.ui.components.AvatarCircle
import `in`.codebihin.messaging.ui.components.ErrorBanner
import `in`.codebihin.messaging.ui.components.OwnerIdentity
import `in`.codebihin.messaging.ui.components.OwnerNameWithBadge
import `in`.codebihin.messaging.ui.components.VerifiedUsersCache
import `in`.codebihin.messaging.ui.components.formatTimestamp
import `in`.codebihin.messaging.ui.theme.CodeBihinColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val stickerBmpCache = java.util.concurrent.ConcurrentHashMap<String, android.graphics.Bitmap>()

private fun miniMapHtml(lat: Double, lon: Double): String = """
<!DOCTYPE html><html><head>
<meta charset="utf-8"/><meta name="viewport" content="width=device-width,initial-scale=1.0,user-scalable=no"/>
<meta name="referrer" content="no-referrer"/>
<style>html,body,#m{margin:0;padding:0;width:100%;height:100%;background:#e5e7eb;overflow:hidden;position:relative;}#m img{position:absolute;width:256px;height:256px;border:0;}.pin{position:absolute;left:50%;top:50%;width:18px;height:18px;border-radius:50%;background:#ea4335;border:3px solid #fff;transform:translate(-50%,-50%);box-shadow:0 2px 8px rgba(0,0,0,0.4);z-index:5;}.lbl{position:absolute;left:6px;bottom:4px;z-index:6;background:rgba(255,255,255,0.88);color:#0f172a;font:700 9px sans-serif;padding:1px 5px;border-radius:4px;}</style>
</head><body><div id="m"></div><div class="pin"></div><div class="lbl">Google Maps</div><script>
(function(){var el=document.getElementById('m'),z=15,n=Math.pow(2,z),lat=$lat,lon=$lon;
var rad=Math.max(-85,Math.min(85,lat))*Math.PI/180;
var cx=(lon+180)/360*256*n,cy=(1-Math.log(Math.tan(rad)+1/Math.cos(rad))/Math.PI)/2*256*n;
var w=el.clientWidth||260,h=el.clientHeight||145,x0=cx-w/2,y0=cy-h/2;
for(var ty=Math.floor(y0/256);ty<=Math.floor((y0+h)/256);ty++){
for(var tx=Math.floor(x0/256);tx<=Math.floor((x0+w)/256);tx++){
var wx=((tx%n)+n)%n,i=document.createElement('img'),s=(wx+ty)&3;
i.src='https://mt'+s+'.google.com/vt/lyrs=m&hl=en&x='+wx+'&y='+ty+'&z='+z;
i.style.left=Math.round(tx*256-x0)+'px';i.style.top=Math.round(ty*256-y0)+'px';
el.appendChild(i);}}})();
</script></body></html>
""".trimIndent()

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
    var blockedByPeer by remember { mutableStateOf(false) }
    var peerOnline by remember { mutableStateOf(false) }
    var peerLastSeenMs by remember { mutableStateOf(0L) }
    var draft by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var sending by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var menuExpanded by remember { mutableStateOf(false) }
    var attachMenuExpanded by remember { mutableStateOf(false) }
    var showStickerSheet by remember { mutableStateOf(false) }
    var stickerTab by remember { mutableStateOf("Popular") }
    var favStickers by remember { mutableStateOf(StickerHelper.loadFavourites(context)) }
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
            blockedByPeer = res.blockedByPeer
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

    val peerIsOwner = remember(peerUid) { OwnerIdentity.isOwner(uid = peerUid) }
    val peerIsVerified = remember(peerUid) { VerifiedUsersCache.isVerified(peerUid) }
    val isLocked = restricted || blockedByMe || blockedByPeer
    val subtitle = when {
        blockedByPeer -> "Blocked you"
        blockedByMe -> "Blocked"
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
                        AvatarCircle(name = peerName, size = 38.dp, online = peerOnline && !isLocked)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            OwnerNameWithBadge(
                                name = peerName,
                                showBadge = peerIsOwner || peerIsVerified,
                                isOwnerBadge = peerIsOwner,
                                verifiedReason = VerifiedUsersCache.reason(peerUid),
                                verifiedAtMs = VerifiedUsersCache.verifiedAtMs(peerUid),
                                style = MaterialTheme.typography.titleMedium,
                                badgeSize = 16.dp
                            )
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (peerOnline && !isLocked) CodeBihinColors.SuccessGreen
                                else if (isLocked) CodeBihinColors.DangerRed
                                else CodeBihinColors.TextSecondary
                            )
                        }
                    }
                },
                actions = {
                    if (callingEnabled && !isLocked) {
                        IconButton(onClick = {
                            scope.launch {
                                runCatching {
                                    CallEngineApi.startCall(
                                        callerUid = myUid,
                                        callerName = myName,
                                        calleeUid = peerUid,
                                        calleeName = peerName,
                                        isVideo = false,
                                        engine = CallEngineApi.ENGINE_VDO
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
                                    CallEngineApi.startCall(
                                        callerUid = myUid,
                                        callerName = myName,
                                        calleeUid = peerUid,
                                        calleeName = peerName,
                                        isVideo = true,
                                        engine = CallEngineApi.ENGINE_VDO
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
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            shape = RoundedCornerShape(16.dp),
                            containerColor = Color.White,
                            shadowElevation = 8.dp
                        ) {
                            DropdownMenuItem(
                                text = { Text("View Profile") },
                                leadingIcon = { Icon(Icons.Filled.Person, null) },
                                onClick = { menuExpanded = false; showProfileDialog = true }
                            )
                            DropdownMenuItem(
                                text = { Text(if (blockedByMe) "Unblock User" else "Block User") },
                                leadingIcon = { Icon(Icons.Filled.Block, null, tint = if (blockedByMe) CodeBihinColors.SuccessGreen else CodeBihinColors.DangerRed) },
                                onClick = {
                                    menuExpanded = false
                                    if (blockedByMe) {
                                        scope.launch {
                                            runCatching { CodeBihinRepository.unblockUser(peerUid) }
                                                .onSuccess {
                                                    blockedByMe = false
                                                    actionNotice = "$peerName unblocked."
                                                    refreshMessages()
                                                }
                                                .onFailure { errorMsg = it.localizedMessage ?: "Unblock failed." }
                                        }
                                    } else showBlockDialog = true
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
                if (isLocked) {
                    Surface(color = CodeBihinColors.DangerSoft, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Lock, null, tint = CodeBihinColors.DangerRed, modifier = Modifier.size(18.dp))
                            Text(
                                when {
                                    restrictionReason == "OWNER_RESTRICTION" ->
                                        "Communication between these accounts is restricted by administration."
                                    blockedByPeer ->
                                        "You are blocked by $peerName. Message sending and calling are locked."
                                    blockedByMe ->
                                        "You blocked $peerName. Message sending and calling are locked."
                                    else ->
                                        "Communication with this user is currently restricted."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = CodeBihinColors.DangerRed,
                                modifier = Modifier.weight(1f)
                            )
                            if (blockedByMe) {
                                TextButton(onClick = {
                                    scope.launch {
                                        runCatching { CodeBihinRepository.unblockUser(peerUid) }
                                            .onSuccess {
                                                blockedByMe = false
                                                actionNotice = "$peerName unblocked."
                                                refreshMessages()
                                            }
                                            .onFailure { errorMsg = it.localizedMessage ?: "Unblock failed." }
                                    }
                                }) {
                                    Text("Unblock", fontWeight = FontWeight.Bold, color = Color(0xFF0B4447))
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box {
                            IconButton(
                                onClick = { attachMenuExpanded = true },
                                enabled = messagingEnabled && !sending
                            ) {
                                Icon(Icons.Filled.AttachFile, contentDescription = "Attach", tint = CodeBihinColors.PrimaryBlue)
                            }
                            DropdownMenu(
                                expanded = attachMenuExpanded,
                                onDismissRequest = { attachMenuExpanded = false },
                                shape = RoundedCornerShape(16.dp),
                                containerColor = Color.White,
                                shadowElevation = 8.dp
                            ) {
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
                        IconButton(
                            onClick = {
                                favStickers = StickerHelper.loadFavourites(context)
                                showStickerSheet = true
                            },
                            enabled = messagingEnabled && !sending
                        ) {
                            Icon(Icons.Filled.SentimentSatisfiedAlt, contentDescription = "Stickers", tint = Color(0xFF0F766E))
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
                        MessageBubble(
                            msg = msg,
                            isMine = msg.senderUid == myUid,
                            onToggleFavSticker = { url ->
                                favStickers = StickerHelper.toggleFavourite(context, url)
                                actionNotice = if (url in favStickers) "Sticker added to Favourites!" else "Sticker removed from Favourites."
                            }
                        )
                    }
                }
            }
        }
    }

    // Sticker Picker Bottom Sheet (Google Noto 512px PNG CDN + Favourites)
    if (showStickerSheet) {
        ModalBottomSheet(
            onDismissRequest = { showStickerSheet = false },
            containerColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp)
                    .padding(bottom = 18.dp)
            ) {
                Text("Stickers (Tap to send • Long-tap / ★ to favourite)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                ScrollableTabRow(
                    selectedTabIndex = StickerHelper.CATEGORIES.indexOf(stickerTab).coerceAtLeast(0),
                    containerColor = Color.White,
                    edgePadding = 0.dp
                ) {
                    StickerHelper.CATEGORIES.forEach { cat ->
                        Tab(
                            selected = stickerTab == cat,
                            onClick = { stickerTab = cat },
                            text = { Text(if (cat == "Favourites") "★ Fav (${favStickers.size})" else cat, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                val itemsToShow = if (stickerTab == "Favourites") {
                    StickerHelper.ALL_STICKERS.filter { it.url in favStickers }
                } else {
                    StickerHelper.ALL_STICKERS.filter { it.category == stickerTab }
                }
                if (itemsToShow.isEmpty()) {
                    Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                        Text("No favourite stickers yet — tap ★ on any sticker!", color = CodeBihinColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        modifier = Modifier.fillMaxWidth().height(230.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(itemsToShow, key = { it.id }) { st ->
                            val isFav = st.url in favStickers
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFFF8FAFC))
                                    .clickable {
                                        showStickerSheet = false
                                        sending = true
                                        scope.launch {
                                            runCatching {
                                                CodeBihinRepository.sendRichMessage(
                                                    peerUid = peerUid,
                                                    text = st.label,
                                                    messageType = "STICKER",
                                                    mediaUrl = st.url,
                                                    mediaName = st.label
                                                )
                                            }.onSuccess { refreshMessages() }
                                                .onFailure { errorMsg = it.localizedMessage ?: "Failed to send sticker." }
                                            sending = false
                                        }
                                    }
                                    .padding(6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                StickerImageView(url = st.url, desc = st.label, modifier = Modifier.fillMaxSize(0.84f))
                                IconButton(
                                    onClick = { favStickers = StickerHelper.toggleFavourite(context, st.url) },
                                    modifier = Modifier.align(Alignment.TopEnd).size(22.dp)
                                ) {
                                    Icon(
                                        if (isFav) Icons.Filled.Star else Icons.Filled.StarBorder,
                                        contentDescription = "Favourite",
                                        tint = if (isFav) Color(0xFFF59E0B) else Color(0xFF94A3B8),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showProfileDialog) {
        AlertDialog(
            onDismissRequest = { showProfileDialog = false },
            title = {
                OwnerNameWithBadge(
                    name = peerName,
                    showBadge = peerIsOwner || peerIsVerified,
                    isOwnerBadge = peerIsOwner,
                    verifiedReason = VerifiedUsersCache.reason(peerUid),
                    verifiedAtMs = VerifiedUsersCache.verifiedAtMs(peerUid),
                    badgeSize = 19.dp
                )
            },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    AvatarCircle(name = peerName, size = 68.dp, online = peerOnline && !isLocked)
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
                Text("Until unblocked, neither user will receive new messages, calls, video calls, or status updates from the other.")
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
                                    restricted = true
                                    restrictionReason = "BLOCKED_BY_ME"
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
internal fun StickerImageView(url: String, desc: String, modifier: Modifier = Modifier) {
    var bmp by remember(url) { mutableStateOf(stickerBmpCache[url]) }
    LaunchedEffect(url) {
        if (bmp == null && url.startsWith("https://")) {
            val loaded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                        connectTimeout = 5000; readTimeout = 7000; instanceFollowRedirects = true
                    }
                    conn.inputStream.use { android.graphics.BitmapFactory.decodeStream(it) }
                }.getOrNull()
            }
            if (loaded != null) {
                stickerBmpCache[url] = loaded
                bmp = loaded
            }
        }
    }
    if (bmp != null) {
        Image(bitmap = bmp!!.asImageBitmap(), contentDescription = desc, modifier = modifier)
    } else {
        Text(desc.take(10), style = MaterialTheme.typography.labelSmall, color = CodeBihinColors.TextSecondary)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MessageBubble(
    msg: DecryptedMessage,
    isMine: Boolean,
    onToggleFavSticker: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val hasLink = msg.mediaUrl.isNotBlank() && msg.messageType != "STICKER"
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
    ) {
        if (msg.messageType == "STICKER" && msg.mediaUrl.startsWith("https://")) {
            Box(
                modifier = Modifier
                    .size(138.dp)
                    .clickable { onToggleFavSticker(msg.mediaUrl) }
                    .padding(4.dp),
                contentAlignment = Alignment.Center
            ) {
                StickerImageView(url = msg.mediaUrl, desc = msg.text.ifBlank { "Sticker" }, modifier = Modifier.fillMaxSize())
            }
        } else {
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
                            Image(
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
                        val html = remember(lat, lon) { miniMapHtml(lat, lon) }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(145.dp)
                                .clip(RoundedCornerShape(12.dp))
                        ) {
                            androidx.compose.ui.viewinterop.AndroidView(
                                factory = { ctx ->
                                    WebView(ctx).apply {
                                        settings.javaScriptEnabled = true
                                        settings.domStorageEnabled = true
                                        settings.loadsImagesAutomatically = true
                                        settings.blockNetworkImage = false
                                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                        settings.userAgentString = "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 Chrome/126.0.0.0 Mobile Safari/537.36"
                                        webViewClient = WebViewClient()
                                        loadDataWithBaseURL("https://www.google.com/", html, "text/html", "UTF-8", null)
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clickable {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://maps.google.com/?q=$lat,$lon")))
                                        }
                                    }
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    Text(
                        text = msg.text,
                        color = if (isMine) Color.White else CodeBihinColors.TextPrimary,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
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
