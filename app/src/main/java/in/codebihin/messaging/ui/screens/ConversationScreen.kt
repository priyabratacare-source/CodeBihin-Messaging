package `in`.codebihin.messaging.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.codebihin.messaging.data.CodeBihinRepository
import `in`.codebihin.messaging.data.DecryptedMessage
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
    messagingEnabled: Boolean,
    onBack: () -> Unit,
    onOpenBlockedUsers: () -> Unit
) {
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

    // Periodic polling over authenticated HTTPS Cloud Function so KMS-decrypted messages stay current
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
                            Text(peerName, style = MaterialTheme.typography.titleMedium)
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
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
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
                            modifier = Modifier.size(48.dp)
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
            modifier = Modifier.widthIn(max = 290.dp)
        ) {
            Text(
                text = msg.text,
                color = if (isMine) Color.White else CodeBihinColors.TextPrimary,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            )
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
