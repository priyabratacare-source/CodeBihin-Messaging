package `in`.codebihin.messaging.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.codebihin.messaging.data.*
import `in`.codebihin.messaging.ui.components.SimpleBackTopBar
import `in`.codebihin.messaging.ui.components.formatShortTime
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
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(CodeBihinColors.PrimaryBlueLight),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                user.displayName.take(1).uppercase(),
                                color = CodeBihinColors.PrimaryBlue,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(user.displayName, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}

@Composable
fun GroupChatScreen(
    groupId: String,
    groupName: String,
    myUid: String,
    myName: String,
    groupRepository: GroupRepository = remember { GroupRepository() },
    onBack: () -> Unit,
    onOpenGroupInfo: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val messages by remember(groupId) { groupRepository.observeMessages(groupId) }
        .collectAsState(initial = emptyList())
    var input by remember { mutableStateOf("") }
    var replyingTo by remember { mutableStateOf<GroupMessage?>(null) }

    Scaffold(
        containerColor = Color(0xFFF5F7FA),
        topBar = {
            SimpleBackTopBar(
                title = groupName,
                subtitle = "Tap info icon for members & settings",
                onBack = onBack,
                actions = {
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
        ) {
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
                                        Text(
                                            msg.senderName.ifBlank { "Member" },
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = CodeBihinColors.PrimaryBlue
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
                                            formatShortTime(msg.createdAtMs),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isMine) Color.White.copy(alpha = 0.78f) else CodeBihinColors.TextSecondary
                                        )
                                        if (isMine && !msg.deletedForEveryone) {
                                            Text(
                                                "Delete",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White.copy(alpha = 0.85f),
                                                modifier = Modifier.clickable {
                                                    scope.launch { groupRepository.deleteMessageForEveryone(groupId, msg.messageId) }
                                                }
                                            )
                                        }
                                        Text(
                                            "👍",
                                            modifier = Modifier.clickable {
                                                scope.launch {
                                                    groupRepository.toggleReaction(groupId, msg.messageId, "👍", msg.reactions)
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

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Message group...") },
                    modifier = Modifier.weight(1f),
                    maxLines = 4
                )
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = {
                        val txt = input.trim()
                        if (txt.isEmpty()) return@IconButton
                        val r = replyingTo
                        input = ""
                        replyingTo = null
                        scope.launch {
                            groupRepository.sendMessage(
                                groupId = groupId,
                                text = txt,
                                senderName = myName,
                                replyToId = r?.messageId.orEmpty(),
                                replyToText = r?.text.orEmpty()
                            )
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

@Composable
fun GroupInfoScreen(
    groupId: String,
    myUid: String,
    groupRepository: GroupRepository = remember { GroupRepository() },
    onBack: () -> Unit,
    onLeftGroup: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var members by remember { mutableStateOf<List<GroupMember>>(emptyList()) }
    var inviteLink by remember { mutableStateOf<String?>(null) }

    fun reload() {
        scope.launch { members = runCatching { groupRepository.listMembers(groupId) }.getOrDefault(emptyList()) }
    }

    LaunchedEffect(groupId) { reload() }
    val myRole = members.firstOrNull { it.userId == myUid }?.role ?: GroupRole.MEMBER
    val isAdmin = myRole == GroupRole.OWNER || myRole == GroupRole.ADMIN

    Scaffold(
        containerColor = Color.White,
        topBar = { SimpleBackTopBar(title = "Group Info", subtitle = "${members.size} members", onBack = onBack) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (isAdmin) {
                item {
                    Button(
                        onClick = {
                            scope.launch {
                                val link = runCatching { groupRepository.createInviteLink(groupId) }.getOrNull()
                                if (link != null) {
                                    inviteLink = link
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Group Invite", link))
                                    Toast.makeText(context, "Invite link copied!", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Link, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Generate & Copy Invite Link")
                    }
                    inviteLink?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = CodeBihinColors.PrimaryBlue)
                    }
                }
            }

            item { Text("Members", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }

            items(members, key = { it.userId }) { m ->
                Surface(color = CodeBihinColors.SurfaceSoft, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(m.displayName.ifBlank { m.userId }, fontWeight = FontWeight.SemiBold)
                            Text(m.role.raw, style = MaterialTheme.typography.labelSmall, color = CodeBihinColors.PrimaryBlue)
                        }
                        if (isAdmin && m.role != GroupRole.OWNER && m.userId != myUid) {
                            TextButton(onClick = {
                                scope.launch {
                                    val nextRole = if (m.role == GroupRole.ADMIN) GroupRole.MEMBER else GroupRole.ADMIN
                                    groupRepository.updateMemberRole(groupId, m.userId, nextRole)
                                    reload()
                                }
                            }) {
                                Text(if (m.role == GroupRole.ADMIN) "Demote" else "Make Admin")
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    groupRepository.removeMember(groupId, m.userId)
                                    reload()
                                }
                            }) {
                                Icon(Icons.Filled.PersonRemove, contentDescription = "Remove", tint = CodeBihinColors.DangerRed)
                            }
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            runCatching { groupRepository.leaveGroup(groupId) }
                            onLeftGroup()
                        }
                    },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = CodeBihinColors.DangerRed),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Leave Group")
                }
            }
        }
    }
}
