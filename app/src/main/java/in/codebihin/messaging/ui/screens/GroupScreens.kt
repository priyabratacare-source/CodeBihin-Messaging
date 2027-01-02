package `in`.codebihin.messaging.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.codebihin.messaging.data.*
import `in`.codebihin.messaging.ui.components.AvatarCircle
import `in`.codebihin.messaging.ui.components.ErrorBanner
import `in`.codebihin.messaging.ui.components.OwnerIdentity
import `in`.codebihin.messaging.ui.components.OwnerNameWithBadge
import `in`.codebihin.messaging.ui.components.SimpleBackTopBar
import `in`.codebihin.messaging.ui.components.VerifiedUsersCache
import `in`.codebihin.messaging.ui.components.formatFullDateTime
import `in`.codebihin.messaging.ui.components.formatTimestamp
import `in`.codebihin.messaging.ui.theme.CodeBihinColors
import kotlinx.coroutines.launch

@Composable
fun CreateGroupScreen(
    directoryUsers: List<DirectoryUser>,
    currentUserName: String,
    groupRepository: GroupRepository = remember { GroupRepository() },
    onBack: () -> Unit,
    onGroupCreated: (GroupItem) -> Unit
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var selectedUids by remember { mutableStateOf(setOf<String>()) }
    var creating by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    Scaffold(
        containerColor = Color.White,
        topBar = { SimpleBackTopBar(title = "Create Group", subtitle = "${selectedUids.size} selected", onBack = onBack) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    if (name.isBlank()) {
                        errorMsg = "Please enter a group name."
                        return@ExtendedFloatingActionButton
                    }
                    creating = true
                    errorMsg = null
                    scope.launch {
                        runCatching {
                            val members = directoryUsers.filter { it.uid in selectedUids }
                            groupRepository.createGroup(name, description, members, currentUserName)
                        }.onSuccess { onGroupCreated(it) }
                            .onFailure { errorMsg = it.localizedMessage ?: "Failed to create group" }
                        creating = false
                    }
                },
                containerColor = CodeBihinColors.PrimaryBlue,
                contentColor = Color.White,
                icon = { Icon(Icons.Filled.Check, contentDescription = null) },
                text = { Text(if (creating) "Creating..." else "Create") }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Group Name *") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Description (optional)") },
                modifier = Modifier.fillMaxWidth()
            )
            errorMsg?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = CodeBihinColors.DangerRed, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(16.dp))
            Text("Add Members", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(directoryUsers, key = { it.uid }) { user ->
                    val checked = user.uid in selectedUids
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedUids = if (checked) selectedUids - user.uid else selectedUids + user.uid
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = {
                                selectedUids = if (it) selectedUids + user.uid else selectedUids - user.uid
                            }
                        )
                        Spacer(Modifier.width(8.dp))
                        AvatarCircle(name = user.displayName, size = 38.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(user.displayName, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupChatScreen(
    groupId: String,
    groupName: String,
    myUid: String,
    myName: String,
    isOnline: Boolean = true,
    groupRepository: GroupRepository = remember { GroupRepository() },
    onBack: () -> Unit,
    onStartGroupCall: (callId: String, isVideo: Boolean) -> Unit = { _, _ -> },
    onOpenGroupInfo: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var messages by remember(groupId) { mutableStateOf<List<GroupMessage>>(emptyList()) }
    var chatError by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    var replyingTo by remember { mutableStateOf<GroupMessage?>(null) }
    var myMember by remember { mutableStateOf<GroupMember?>(null) }

    LaunchedEffect(groupId, isOnline) {
        if (isOnline) {
            myMember = runCatching { groupRepository.listMembers(groupId).firstOrNull { it.userId == myUid } }.getOrNull()
        }
        runCatching {
            groupRepository.observeMessages(groupId).collect { list ->
                messages = list
                chatError = ""
            }
        }.onFailure { err ->
            chatError = if (!isOnline) "Offline — reconnecting automatically…" else (err.localizedMessage ?: "Connection interrupted")
        }
    }

    val isRestricted = myMember?.restricted == true || myMember?.role == GroupRole.RESTRICTED
    val myRole = myMember?.role ?: GroupRole.MEMBER
    val canModerate = myRole == GroupRole.OWNER || myRole == GroupRole.ADMIN || myRole == GroupRole.MODERATOR
    var showStickerSheet by remember { mutableStateOf(false) }
    var stickerTab by remember { mutableStateOf("Popular") }
    var favStickers by remember { mutableStateOf(StickerHelper.loadFavourites(context)) }

    Scaffold(
        containerColor = Color(0xFFF5F7FA),
        topBar = {
            SimpleBackTopBar(
                title = groupName,
                subtitle = if (!isOnline) "Reconnecting…" else "Tap info for members, roles & settings",
                onBack = onBack,
                actions = {
                    IconButton(onClick = {
                        scope.launch {
                            runCatching {
                                CallEngineApi.startCall(
                                    callerUid = myUid,
                                    callerName = myName,
                                    calleeUid = groupId,
                                    calleeName = groupName,
                                    isVideo = false,
                                    engine = CallEngineApi.ENGINE_VDO
                                )
                            }.onSuccess { cid -> onStartGroupCall(cid, false) }
                        }
                    }) {
                        Icon(Icons.Filled.Call, contentDescription = "Group Voice Call")
                    }
                    IconButton(onClick = {
                        scope.launch {
                            runCatching {
                                CallEngineApi.startCall(
                                    callerUid = myUid,
                                    callerName = myName,
                                    calleeUid = groupId,
                                    calleeName = groupName,
                                    isVideo = true,
                                    engine = CallEngineApi.ENGINE_VDO
                                )
                            }.onSuccess { cid -> onStartGroupCall(cid, true) }
                        }
                    }) {
                        Icon(Icons.Filled.Videocam, contentDescription = "Group Video Call")
                    }
                    IconButton(onClick = onOpenGroupInfo) {
                        Icon(Icons.Filled.Info, contentDescription = "Group Info")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .navigationBarsPadding()
        ) {
            if (!isOnline) {
                Surface(color = CodeBihinColors.WarningSoft, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.WifiOff, null, tint = CodeBihinColors.WarningAmber, modifier = Modifier.size(16.dp))
                        Text(
                            "Offline — reconnecting at high speed when network returns…",
                            color = CodeBihinColors.WarningAmber,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
            if (chatError.isNotBlank()) {
                ErrorBanner(chatError, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                contentPadding = PaddingValues(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(messages, key = { it.messageId }) { msg ->
                    val isMine = msg.senderId == myUid
                    if (msg.messageType == "SYSTEM") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Surface(color = Color(0xFFE2E8F0), shape = RoundedCornerShape(10.dp)) {
                                Text(
                                    msg.text,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF334155),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    } else if (msg.messageType == "STICKER" && msg.mediaUrl.startsWith("https://")) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
                        ) {
                            if (!isMine) {
                                Text(
                                    msg.senderName.ifBlank { "Member" },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = CodeBihinColors.PrimaryBlue
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(126.dp)
                                    .clickable {
                                        favStickers = StickerHelper.toggleFavourite(context, msg.mediaUrl)
                                        Toast.makeText(
                                            context,
                                            if (msg.mediaUrl in favStickers) "Added to Favourite Stickers!" else "Removed from Favourites",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                            ) {
                                StickerImageView(url = msg.mediaUrl, desc = msg.text.ifBlank { "Sticker" }, modifier = Modifier.fillMaxSize())
                            }
                            Text(
                                formatTimestamp(msg.createdAtMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = CodeBihinColors.TextSecondary
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
                        ) {
                            Surface(
                                color = if (isMine) CodeBihinColors.PrimaryBlue else Color.White,
                                shape = RoundedCornerShape(14.dp),
                                shadowElevation = 1.dp,
                                modifier = Modifier
                                    .widthIn(max = 290.dp)
                                    .clickable { replyingTo = msg }
                            ) {
                                Column(Modifier.padding(10.dp)) {
                                    if (!isMine) {
                                        val sIsOwner = OwnerIdentity.isOwner(uid = msg.senderId)
                                        OwnerNameWithBadge(
                                            name = msg.senderName.ifBlank { "Member" },
                                            showBadge = sIsOwner || VerifiedUsersCache.isVerified(msg.senderId),
                                            isOwnerBadge = sIsOwner,
                                            verifiedReason = VerifiedUsersCache.reason(msg.senderId),
                                            verifiedAtMs = VerifiedUsersCache.verifiedAtMs(msg.senderId),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = CodeBihinColors.PrimaryBlue,
                                            badgeSize = 13.dp
                                        )
                                    }
                                    if (msg.replyToText.isNotBlank()) {
                                        Surface(
                                            color = if (isMine) Color.White.copy(alpha = 0.16f) else Color(0xFFF1F5F9),
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.padding(vertical = 4.dp)
                                        ) {
                                            Text(
                                                msg.replyToText,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (isMine) Color.White else Color.DarkGray,
                                                modifier = Modifier.padding(6.dp),
                                                maxLines = 2
                                            )
                                        }
                                    }
                                    Text(
                                        msg.text,
                                        color = if (isMine) Color.White else CodeBihinColors.TextPrimary,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.padding(top = 2.dp)
                                    ) {
                                        Text(
                                            formatTimestamp(msg.createdAtMs),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isMine) Color.White.copy(alpha = 0.78f) else CodeBihinColors.TextSecondary
                                        )
                                        if ((isMine || canModerate) && !msg.deletedForEveryone) {
                                            Text(
                                                "Delete",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (isMine) Color.White.copy(alpha = 0.85f) else CodeBihinColors.DangerRed,
                                                modifier = Modifier.clickable {
                                                    scope.launch {
                                                        runCatching {
                                                            groupRepository.deleteMessageForEveryone(groupId, msg.messageId)
                                                        }.onFailure {
                                                            chatError = it.localizedMessage ?: "Delete failed"
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                        Text(
                                            "👍",
                                            modifier = Modifier.clickable {
                                                scope.launch {
                                                    runCatching {
                                                        groupRepository.toggleReaction(groupId, msg.messageId, "👍", msg.reactions)
                                                    }
                                                }
                                            }
                                        )
                                    }
                                    if (msg.reactions.isNotEmpty()) {
                                        Text(
                                            msg.reactions.values.joinToString(" "),
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(top = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            replyingTo?.let { reply ->
                Surface(color = Color(0xFFE0F2FE), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Replying to: ${reply.text.take(50)}",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { replyingTo = null }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Filled.Close, contentDescription = "Cancel reply", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            if (isRestricted) {
                Surface(color = CodeBihinColors.DangerSoft, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "You are temporarily restricted/suspended from sending messages in this group.",
                        color = CodeBihinColors.DangerRed,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.White)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        favStickers = StickerHelper.loadFavourites(context)
                        showStickerSheet = true
                    }) {
                        Icon(Icons.Filled.SentimentSatisfiedAlt, contentDescription = "Stickers", tint = Color(0xFF0F766E))
                    }
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = { Text("Message group...") },
                        modifier = Modifier.weight(1f),
                        maxLines = 4
                    )
                    Spacer(Modifier.width(6.dp))
                    IconButton(
                        onClick = {
                            val txt = input.trim()
                            if (txt.isEmpty()) return@IconButton
                            val r = replyingTo
                            input = ""
                            replyingTo = null
                            scope.launch {
                                runCatching {
                                    groupRepository.sendMessage(
                                        groupId = groupId,
                                        text = txt,
                                        senderName = myName,
                                        replyToId = r?.messageId.orEmpty(),
                                        replyToText = r?.text.orEmpty()
                                    )
                                }.onFailure { err ->
                                    chatError = err.localizedMessage ?: "Failed to send message"
                                }
                            }
                        },
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(CodeBihinColors.PrimaryBlue)
                    ) {
                        Icon(Icons.Filled.Send, contentDescription = "Send", tint = Color.White)
                    }
                }
            }
        }
    }

    if (showStickerSheet) {
        ModalBottomSheet(onDismissRequest = { showStickerSheet = false }, containerColor = Color.White) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp)
                    .padding(bottom = 18.dp)
            ) {
                Text("Group Stickers", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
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
                Spacer(Modifier.height(8.dp))
                val itemsToShow = if (stickerTab == "Favourites") {
                    StickerHelper.ALL_STICKERS.filter { it.url in favStickers }
                } else {
                    StickerHelper.ALL_STICKERS.filter { it.category == stickerTab }
                }
                if (itemsToShow.isEmpty()) {
                    Box(Modifier.fillMaxWidth().height(140.dp), contentAlignment = Alignment.Center) {
                        Text("Tap ★ on any sticker to save favourites!", color = CodeBihinColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        modifier = Modifier.fillMaxWidth().height(220.dp),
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
                                        scope.launch {
                                            runCatching {
                                                groupRepository.sendMessage(
                                                    groupId = groupId,
                                                    text = st.label,
                                                    senderName = myName,
                                                    messageType = "STICKER",
                                                    mediaUrl = st.url
                                                )
                                            }.onFailure { err ->
                                                chatError = err.localizedMessage ?: "Failed to send sticker"
                                            }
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupInfoScreen(
    groupId: String,
    myUid: String,
    groupRepository: GroupRepository = remember { GroupRepository() },
    onBack: () -> Unit,
    onLeftGroup: () -> Unit,
    onMessageMember: (peerUid: String, peerName: String) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var group by remember { mutableStateOf<GroupItem?>(null) }
    var members by remember { mutableStateOf<List<GroupMember>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf("") }
    var inviteLink by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var roleFilter by remember { mutableStateOf("ALL") } // ALL | ADMINS | MODS | RESTRICTED

    var selectedMemberForSheet by remember { mutableStateOf<GroupMember?>(null) }
    var profilePreviewMember by remember { mutableStateOf<GroupMember?>(null) }
    var showAddMemberSheet by remember { mutableStateOf(false) }
    var directoryUsers by remember { mutableStateOf<List<DirectoryUser>>(emptyList()) }
    var addSearch by remember { mutableStateOf("") }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showExitConfirm by remember { mutableStateOf(false) }
    var showReportDialog by remember { mutableStateOf(false) }
    var reportReason by remember { mutableStateOf("") }

    fun reload() {
        scope.launch {
            loading = true
            runCatching {
                group = groupRepository.getGroup(groupId)
                members = groupRepository.listMembers(groupId)
                errorMsg = ""
            }.onFailure {
                errorMsg = it.localizedMessage ?: "Failed to load group info."
            }
            loading = false
        }
    }

    LaunchedEffect(groupId) { reload() }

    val myRole = members.firstOrNull { it.userId == myUid }?.role ?: GroupRole.MEMBER
    val isGroupOwner = myRole == GroupRole.OWNER || group?.ownerId == myUid
    val isAdmin = isGroupOwner || myRole == GroupRole.ADMIN
    val isMod = myRole == GroupRole.MODERATOR

    val filteredMembers = remember(members, searchQuery, roleFilter) {
        members.filter { m ->
            val matchesRole = when (roleFilter) {
                "ADMINS" -> m.role == GroupRole.OWNER || m.role == GroupRole.ADMIN
                "MODS" -> m.role == GroupRole.MODERATOR
                "RESTRICTED" -> m.restricted || m.role == GroupRole.RESTRICTED
                else -> true
            }
            val q = searchQuery.trim()
            val matchesQ = q.isEmpty() || m.displayName.contains(q, ignoreCase = true) || m.role.raw.contains(q, ignoreCase = true)
            matchesRole && matchesQ
        }
    }

    Scaffold(
        containerColor = Color.White,
        topBar = {
            SimpleBackTopBar(
                title = "Group Info",
                subtitle = "${members.size} members",
                onBack = onBack,
                actions = {
                    if (isAdmin) {
                        IconButton(onClick = {
                            showAddMemberSheet = true
                            scope.launch {
                                directoryUsers = runCatching { CodeBihinRepository.listApprovedDirectory() }.getOrDefault(emptyList())
                            }
                        }) {
                            Icon(Icons.Filled.PersonAdd, contentDescription = "Add member")
                        }
                    }
                    IconButton(onClick = { reload() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                }
            )
        }
    ) { padding ->
        if (loading && members.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color(0xFF0B4447))
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header card
                item {
                    Surface(
                        color = Color(0xFFF3FAFA),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            AvatarCircle(
                                name = group?.name ?: "G",
                                size = 72.dp,
                                backgroundColor = Color(0xFF0B4447),
                                contentColor = Color.White
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                group?.name ?: "CodeBihin Group",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            if (!group?.description.isNullOrBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    group?.description.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CodeBihinColors.TextSecondary
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "${group?.privacy ?: "PRIVATE"} • ${members.size} members • Created ${formatFullDateTime(group?.createdAtMs ?: 0L)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = CodeBihinColors.TextSecondary
                            )
                        }
                    }
                }

                if (errorMsg.isNotBlank()) {
                    item { ErrorBanner(errorMsg) }
                }

                // WhatsApp-style Add Member & Invite Link action rows
                if (isAdmin) {
                    item {
                        GroupCircleActionRow(
                            icon = Icons.Filled.PersonAdd,
                            title = "Add member",
                            subtitle = "Pick from approved CodeBihin users",
                            onClick = {
                                showAddMemberSheet = true
                                scope.launch {
                                    directoryUsers = runCatching { CodeBihinRepository.listApprovedDirectory() }.getOrDefault(emptyList())
                                }
                            }
                        )
                    }
                    item {
                        GroupCircleActionRow(
                            icon = Icons.Filled.Link,
                            title = "Invite to group via link",
                            subtitle = "Generate and share a secure join link",
                            onClick = {
                                scope.launch {
                                    runCatching { groupRepository.createInviteLink(groupId) }
                                        .onSuccess { link ->
                                            inviteLink = link
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("Group Invite", link))
                                            Toast.makeText(context, "Invite link copied!", Toast.LENGTH_SHORT).show()
                                        }
                                        .onFailure {
                                            errorMsg = it.localizedMessage ?: "Failed to create invite link"
                                        }
                                }
                            }
                        )
                        inviteLink?.let { link ->
                            Surface(
                                color = Color(0xFFE6F8F7),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        link,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF0B4447),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = {
                                        val share = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, "Join my CodeBihin group: $link")
                                        }
                                        context.startActivity(Intent.createChooser(share, "Share invite link"))
                                    }) {
                                        Icon(Icons.Filled.Share, "Share link", tint = Color(0xFF0B4447))
                                    }
                                }
                            }
                        }
                    }
                }

                // Filter chips + Search members bar (matching reference screenshot 1)
                item {
                    HorizontalDivider(color = CodeBihinColors.BorderLight.copy(alpha = 0.6f), modifier = Modifier.padding(vertical = 4.dp))
                    Text("${members.size} members", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("ALL" to "All", "ADMINS" to "Admins", "MODS" to "Moderators", "RESTRICTED" to "Suspended").forEach { (key, label) ->
                            FilterChip(
                                selected = roleFilter == key,
                                onClick = { roleFilter = key },
                                label = { Text(label) }
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search members…") },
                        leadingIcon = { Icon(Icons.Filled.Search, null) },
                        trailingIcon = if (searchQuery.isNotEmpty()) {
                            { IconButton(onClick = { searchQuery = "" }) { Icon(Icons.Filled.Close, "Clear") } }
                        } else null,
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Member rows with role pills + three-dot sheet trigger
                items(filteredMembers, key = { it.userId }) { m ->
                    val isMe = m.userId == myUid
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFFF8FAFC))
                            .clickable {
                                if (!isMe) selectedMemberForSheet = m else profilePreviewMember = m
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AvatarCircle(
                            name = m.displayName.ifBlank { m.userId },
                            size = 44.dp,
                            backgroundColor = if (m.role == GroupRole.OWNER || m.role == GroupRole.ADMIN) Color(0xFFD1FAE5) else CodeBihinColors.PrimaryBlueLight,
                            contentColor = if (m.role == GroupRole.OWNER || m.role == GroupRole.ADMIN) Color(0xFF065F46) else CodeBihinColors.PrimaryBlueDark
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                `in`.codebihin.messaging.ui.components.OwnerNameWithBadge(
                                    name = if (isMe) "${m.displayName.ifBlank { "You" }} (You)" else m.displayName.ifBlank { m.userId },
                                    showBadge = `in`.codebihin.messaging.ui.components.OwnerIdentity.isOwner(uid = m.userId),
                                    fontWeight = FontWeight.SemiBold,
                                    badgeSize = 15.dp
                                )
                            }
                            Text(
                                if (m.restricted || m.role == GroupRole.RESTRICTED) "Suspended in group"
                                else if (m.joinedAtMs > 0L) "Joined ${formatTimestamp(m.joinedAtMs)}" else "Active member",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (m.restricted || m.role == GroupRole.RESTRICTED) CodeBihinColors.DangerRed else CodeBihinColors.TextSecondary
                            )
                        }
                        RolePill(m.role, m.restricted)
                        if (!isMe) {
                            IconButton(onClick = { selectedMemberForSheet = m }) {
                                Icon(Icons.Filled.MoreHoriz, contentDescription = "Member actions")
                            }
                        }
                    }
                }

                // Bottom danger actions (matching reference screenshot 2)
                item {
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = CodeBihinColors.BorderLight.copy(alpha = 0.7f))
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { showExitConfirm = true }
                            .padding(horizontal = 10.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Filled.ExitToApp, null, tint = CodeBihinColors.DangerRed)
                        Text("Exit group", color = CodeBihinColors.DangerRed, fontWeight = FontWeight.SemiBold)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { showReportDialog = true }
                            .padding(horizontal = 10.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Filled.ThumbDown, null, tint = CodeBihinColors.DangerRed)
                        Text("Report group", color = CodeBihinColors.DangerRed, fontWeight = FontWeight.SemiBold)
                    }
                    if (isGroupOwner) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { showDeleteConfirm = true }
                                .padding(horizontal = 10.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Filled.DeleteForever, null, tint = CodeBihinColors.DangerRed)
                            Text("Delete group (Owner)", color = CodeBihinColors.DangerRed, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    // Per-member action bottom sheet (matching reference screenshot 1)
    selectedMemberForSheet?.let { member ->
        ModalBottomSheet(
            onDismissRequest = { selectedMemberForSheet = null },
            containerColor = Color.White
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { selectedMemberForSheet = null }) {
                        Icon(Icons.Filled.Close, contentDescription = "Close")
                    }
                    Text(
                        member.displayName.ifBlank { member.userId },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    RolePill(member.role, member.restricted)
                }
                HorizontalDivider(color = CodeBihinColors.BorderLight)

                val canManageTarget = member.role != GroupRole.OWNER && (isAdmin || (isMod && member.role == GroupRole.MEMBER))
                val isCurrentlyRestricted = member.restricted || member.role == GroupRole.RESTRICTED

                if (canManageTarget) {
                    SheetActionRow(
                        icon = if (isCurrentlyRestricted) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff,
                        title = if (isCurrentlyRestricted) "Unsuspend in group" else "Suspend in group",
                        subtitle = if (isCurrentlyRestricted) "Allow sending messages again" else "Temporarily restrict from messaging",
                        onClick = {
                            scope.launch {
                                runCatching { groupRepository.restrictMember(groupId, member.userId, !isCurrentlyRestricted) }
                                    .onSuccess {
                                        Toast.makeText(context, if (!isCurrentlyRestricted) "Member suspended in group" else "Member restored", Toast.LENGTH_SHORT).show()
                                        reload()
                                    }
                                    .onFailure { errorMsg = it.localizedMessage ?: "Permission denied" }
                                selectedMemberForSheet = null
                            }
                        }
                    )
                }

                if (isAdmin && member.role != GroupRole.OWNER) {
                    SheetActionRow(
                        icon = Icons.Filled.PersonRemove,
                        title = "Remove member",
                        tint = CodeBihinColors.DangerRed,
                        onClick = {
                            scope.launch {
                                runCatching { groupRepository.removeMember(groupId, member.userId) }
                                    .onSuccess {
                                        Toast.makeText(context, "Member removed", Toast.LENGTH_SHORT).show()
                                        reload()
                                    }
                                    .onFailure { errorMsg = it.localizedMessage ?: "Could not remove member" }
                                selectedMemberForSheet = null
                            }
                        }
                    )
                    SheetActionRow(
                        icon = Icons.Filled.AdminPanelSettings,
                        title = if (member.role == GroupRole.ADMIN) "Remove as admin" else "Invite as admin",
                        subtitle = if (member.role == GroupRole.ADMIN) "Demote to regular member" else "Can add/remove members & manage invites",
                        onClick = {
                            scope.launch {
                                val next = if (member.role == GroupRole.ADMIN) GroupRole.MEMBER else GroupRole.ADMIN
                                runCatching { groupRepository.updateMemberRole(groupId, member.userId, next) }
                                    .onSuccess { reload() }
                                    .onFailure { errorMsg = it.localizedMessage ?: "Role update failed" }
                                selectedMemberForSheet = null
                            }
                        }
                    )
                    SheetActionRow(
                        icon = Icons.Filled.VerifiedUser,
                        title = if (member.role == GroupRole.MODERATOR) "Remove moderator" else "Invite as moderator",
                        subtitle = if (member.role == GroupRole.MODERATOR) "Demote to regular member" else "Can delete inappropriate messages & suspend",
                        onClick = {
                            scope.launch {
                                val next = if (member.role == GroupRole.MODERATOR) GroupRole.MEMBER else GroupRole.MODERATOR
                                runCatching { groupRepository.updateMemberRole(groupId, member.userId, next) }
                                    .onSuccess { reload() }
                                    .onFailure { errorMsg = it.localizedMessage ?: "Role update failed" }
                                selectedMemberForSheet = null
                            }
                        }
                    )
                    if (isGroupOwner) {
                        SheetActionRow(
                            icon = Icons.Filled.SwapHoriz,
                            title = "Transfer group ownership",
                            subtitle = "Make ${member.displayName.ifBlank { "member" }} the new Owner",
                            tint = Color(0xFF0B4447),
                            onClick = {
                                scope.launch {
                                    runCatching { groupRepository.transferOwnership(groupId, member.userId) }
                                        .onSuccess {
                                            Toast.makeText(context, "Ownership transferred!", Toast.LENGTH_SHORT).show()
                                            reload()
                                        }
                                        .onFailure { errorMsg = it.localizedMessage ?: "Transfer failed" }
                                    selectedMemberForSheet = null
                                }
                            }
                        )
                    }
                }

                SheetActionRow(
                    icon = Icons.Filled.ChatBubbleOutline,
                    title = "Send message",
                    onClick = {
                        selectedMemberForSheet = null
                        onMessageMember(member.userId, member.displayName.ifBlank { "Member" })
                    }
                )
                SheetActionRow(
                    icon = Icons.Filled.AccountCircle,
                    title = "View profile",
                    onClick = {
                        selectedMemberForSheet = null
                        profilePreviewMember = member
                    }
                )
            }
        }
    }

    // Add member sheet
    if (showAddMemberSheet) {
        ModalBottomSheet(onDismissRequest = { showAddMemberSheet = false }, containerColor = Color.White) {
            val existingIds = members.map { it.userId }.toSet()
            val candidates = directoryUsers.filter { u ->
                u.uid !in existingIds && (addSearch.isBlank() || u.displayName.contains(addSearch, ignoreCase = true))
            }
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
                Text("Add Member", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = addSearch,
                    onValueChange = { addSearch = it },
                    placeholder = { Text("Search approved users…") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                if (candidates.isEmpty()) {
                    Text(
                        "No other approved users available to add.",
                        color = CodeBihinColors.TextSecondary,
                        modifier = Modifier.padding(vertical = 18.dp)
                    )
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(candidates, key = { it.uid }) { user ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        scope.launch {
                                            runCatching { groupRepository.addMember(groupId, user) }
                                                .onSuccess {
                                                    Toast.makeText(context, "${user.displayName} added!", Toast.LENGTH_SHORT).show()
                                                    reload()
                                                }
                                                .onFailure { errorMsg = it.localizedMessage ?: "Failed to add member" }
                                            showAddMemberSheet = false
                                        }
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AvatarCircle(name = user.displayName, size = 40.dp)
                                Spacer(Modifier.width(12.dp))
                                `in`.codebihin.messaging.ui.components.OwnerNameWithBadge(
                                    name = user.displayName,
                                    showBadge = `in`.codebihin.messaging.ui.components.OwnerIdentity.isOwner(uid = user.uid),
                                    modifier = Modifier.weight(1f),
                                    fontWeight = FontWeight.Medium,
                                    badgeSize = 15.dp
                                )
                                Icon(Icons.Filled.AddCircleOutline, null, tint = Color(0xFF0B4447))
                            }
                        }
                    }
                }
            }
        }
    }

    profilePreviewMember?.let { m ->
        AlertDialog(
            onDismissRequest = { profilePreviewMember = null },
            title = {
                `in`.codebihin.messaging.ui.components.OwnerNameWithBadge(
                    name = m.displayName.ifBlank { "Member Profile" },
                    showBadge = `in`.codebihin.messaging.ui.components.OwnerIdentity.isOwner(uid = m.userId),
                    badgeSize = 18.dp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Role: ${m.role.raw}")
                    Text("Status: ${if (m.restricted) "Suspended in group" else m.status}")
                    Text("Joined: ${formatFullDateTime(m.joinedAtMs)}")
                    Text("ID: ${m.userId.take(12)}…", style = MaterialTheme.typography.labelSmall, color = CodeBihinColors.TextSecondary)
                }
            },
            confirmButton = {
                TextButton(onClick = { profilePreviewMember = null }) { Text("Close") }
            }
        )
    }

    if (showExitConfirm) {
        AlertDialog(
            onDismissRequest = { showExitConfirm = false },
            title = { Text("Exit group?") },
            text = {
                Text(
                    if (isGroupOwner) "As the Group Owner, consider deleting the group instead if you want to close it for everyone."
                    else "You will no longer receive messages from this group."
                )
            },
            dismissButton = { TextButton(onClick = { showExitConfirm = false }) { Text("Cancel") } },
            confirmButton = {
                TextButton(onClick = {
                    showExitConfirm = false
                    scope.launch {
                        runCatching { groupRepository.leaveGroup(groupId) }
                            .onSuccess { onLeftGroup() }
                            .onFailure { errorMsg = it.localizedMessage ?: "Could not exit group" }
                    }
                }) { Text("Exit", color = CodeBihinColors.DangerRed) }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete group permanently?") },
            text = { Text("This deletes the group for all members and cannot be undone.") },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") } },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = CodeBihinColors.DangerRed),
                    onClick = {
                        showDeleteConfirm = false
                        scope.launch {
                            runCatching { groupRepository.deleteGroup(groupId) }
                                .onSuccess {
                                    Toast.makeText(context, "Group deleted", Toast.LENGTH_SHORT).show()
                                    onLeftGroup()
                                }
                                .onFailure { errorMsg = it.localizedMessage ?: "Only owner can delete group" }
                        }
                    }
                ) { Text("Delete Group") }
            }
        )
    }

    if (showReportDialog) {
        AlertDialog(
            onDismissRequest = { showReportDialog = false },
            title = { Text("Report group") },
            text = {
                OutlinedTextField(
                    value = reportReason,
                    onValueChange = { reportReason = it },
                    label = { Text("Reason (spam, abuse, etc.)") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            dismissButton = { TextButton(onClick = { showReportDialog = false }) { Text("Cancel") } },
            confirmButton = {
                TextButton(onClick = {
                    val r = reportReason.trim()
                    showReportDialog = false
                    reportReason = ""
                    scope.launch {
                        runCatching { groupRepository.reportGroup(groupId, r) }
                        Toast.makeText(context, "Group report logged for review.", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Report", color = CodeBihinColors.DangerRed) }
            }
        )
    }
}

@Composable
private fun GroupCircleActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Color(0xFF10B981)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = Color.White)
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = CodeBihinColors.TextSecondary)
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String = "",
    tint: Color = CodeBihinColors.TextPrimary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = tint, fontWeight = FontWeight.Medium)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = CodeBihinColors.TextSecondary)
            }
        }
    }
}

@Composable
private fun RolePill(role: GroupRole, restricted: Boolean) {
    val (label, bg, fg) = when {
        restricted || role == GroupRole.RESTRICTED -> Triple("Suspended", Color(0xFFFEE2E2), Color(0xFF991B1B))
        role == GroupRole.OWNER -> Triple("Owner", Color(0xFFD1FAE5), Color(0xFF065F46))
        role == GroupRole.ADMIN -> Triple("Group admin", Color(0xFFCCFBF1), Color(0xFF115E59))
        role == GroupRole.MODERATOR -> Triple("Moderator", Color(0xFFE0F2FE), Color(0xFF075985))
        else -> return
    }
    Surface(color = bg, shape = RoundedCornerShape(999.dp)) {
        Text(
            label,
            color = fg,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}
