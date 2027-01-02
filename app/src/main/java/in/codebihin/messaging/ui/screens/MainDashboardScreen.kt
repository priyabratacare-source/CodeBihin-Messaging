package `in`.codebihin.messaging.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SettingsVoice
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.codebihin.messaging.data.ConversationItem
import `in`.codebihin.messaging.data.DibScreen
import `in`.codebihin.messaging.data.GroupItem
import `in`.codebihin.messaging.data.LiveUiConfig
import `in`.codebihin.messaging.ui.components.AvatarCircle
import `in`.codebihin.messaging.ui.components.EmptyPlaceholder
import `in`.codebihin.messaging.ui.components.ErrorBanner
import `in`.codebihin.messaging.ui.components.InfoBanner
import `in`.codebihin.messaging.ui.components.formatTimestamp
import `in`.codebihin.messaging.ui.theme.CodeBihinColors

@Composable
fun MainDashboardScreen(
    conversations: List<ConversationItem>,
    groups: List<GroupItem> = emptyList(),
    loading: Boolean,
    errorMessage: String,
    messagingEnabled: Boolean,
    appNotice: String = "",
    liveConfig: LiveUiConfig = LiveUiConfig(),
    dynamicScreens: List<DibScreen> = emptyList(),
    isOnline: Boolean = true,
    isOwner: Boolean = false,
    maintenanceActive: Boolean = false,
    notificationCount: Int = 0,
    onRefresh: () -> Unit,
    onOpenConversation: (ConversationItem) -> Unit,
    onOpenGroup: (GroupItem) -> Unit = {},
    onCreateGroup: () -> Unit = {},
    onOpenContacts: () -> Unit,
    onOpenNotifications: () -> Unit = {},
    onOpenStatus: () -> Unit = {},
    onOpenWalkieTalkie: () -> Unit = {},
    onOpenSharedLocations: () -> Unit = {},
    onOpenOwnerControl: () -> Unit = {},
    onOpenSettings: () -> Unit,
    onOpenDynamicScreen: (DibScreen) -> Unit = {}
) {
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Chats, 1 = Groups
    var moreMenuOpen by remember { mutableStateOf(false) }
    val headerColor = liveConfig.primaryColor
    val bottomDynamicScreens = remember(dynamicScreens) {
        dynamicScreens.filter { it.status == "PUBLISHED" && it.navLocation == "bottom" }.take(2)
    }
    val menuDynamicScreens = remember(dynamicScreens) {
        dynamicScreens.filter { it.status == "PUBLISHED" && it.navLocation in setOf("menu", "side", "top") }
    }

    val filtered = remember(conversations, searchQuery) {
        if (searchQuery.isBlank()) conversations
        else conversations.filter {
            it.peerName.contains(searchQuery, ignoreCase = true) ||
                it.lastMessagePreview.contains(searchQuery, ignoreCase = true)
        }
    }
    val filteredGroups = remember(groups, searchQuery) {
        if (searchQuery.isBlank()) groups
        else groups.filter {
            it.name.contains(searchQuery, ignoreCase = true) ||
                it.lastMessagePreview.contains(searchQuery, ignoreCase = true)
        }
    }

    Scaffold(
        containerColor = headerColor,
        floatingActionButton = {
            FloatingActionButton(
                onClick = if (selectedTab == 1) onCreateGroup else onOpenContacts,
                containerColor = headerColor,
                contentColor = Color.White,
                shape = CircleShape
            ) {
                Icon(
                    if (selectedTab == 1) Icons.Filled.GroupAdd else Icons.Filled.AddComment,
                    contentDescription = if (selectedTab == 1) "Create group" else "New conversation"
                )
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                if (liveConfig.navShowChats) {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0; onRefresh() },
                        icon = { Icon(Icons.Filled.ChatBubbleOutline, null) },
                        label = { Text("Chats", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
                if (liveConfig.navShowGroups && liveConfig.featureGroups) {
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1; onRefresh() },
                        icon = { Icon(Icons.Filled.Groups, null) },
                        label = { Text("Groups", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
                // CB-DIB dynamic bottom-navigation screens (e.g., "CodeBihin Services")
                bottomDynamicScreens.forEach { dyn ->
                    NavigationBarItem(
                        selected = false,
                        onClick = { onOpenDynamicScreen(dyn) },
                        icon = { Icon(dibIconFor(dyn.icon), null) },
                        label = { Text(dyn.name.take(10), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
                if (bottomDynamicScreens.isEmpty() && liveConfig.navShowContacts && liveConfig.featureContacts) {
                    NavigationBarItem(
                        selected = false,
                        onClick = onOpenStatus,
                        icon = { Icon(Icons.Filled.AutoAwesome, null) },
                        label = { Text("Status", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
                if (bottomDynamicScreens.size < 2 && liveConfig.navShowAlerts) {
                    NavigationBarItem(
                        selected = false,
                        onClick = onOpenNotifications,
                        icon = {
                            BadgedBox(badge = {
                                if (notificationCount > 0) Badge { Text(notificationCount.coerceAtMost(99).toString()) }
                            }) {
                                Icon(Icons.Filled.Notifications, null)
                            }
                        },
                        label = { Text("Alerts", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
                if (liveConfig.navShowSettings) {
                    NavigationBarItem(
                        selected = false,
                        onClick = onOpenSettings,
                        icon = { Icon(Icons.Filled.Settings, null) },
                        label = { Text("Settings", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = padding.calculateBottomPadding())
                .background(headerColor)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            "CODEBIHIN",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.8f),
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (selectedTab == 1) "Groups" else "Chats",
                            style = MaterialTheme.typography.headlineLarge,
                            color = Color.White
                        )
                    }
                    Row {
                        IconButton(onClick = onOpenSharedLocations) {
                            Icon(Icons.Filled.LocationOn, contentDescription = if (isOwner) "Live User Map" else "Shared Locations", tint = Color.White)
                        }
                        IconButton(onClick = onOpenWalkieTalkie) {
                            Icon(Icons.Filled.SettingsVoice, contentDescription = "Walkie-Talkie", tint = Color.White)
                        }
                        IconButton(onClick = onCreateGroup) {
                            Icon(Icons.Filled.GroupAdd, contentDescription = "Create Group", tint = Color.White)
                        }
                        IconButton(onClick = onOpenNotifications) {
                            BadgedBox(badge = {
                                if (notificationCount > 0) Badge { Text(notificationCount.coerceAtMost(99).toString()) }
                            }) {
                                Icon(Icons.Filled.Notifications, contentDescription = "Notifications", tint = Color.White)
                            }
                        }
                        IconButton(onClick = { searchOpen = !searchOpen; if (!searchOpen) searchQuery = "" }) {
                            Icon(Icons.Filled.Search, contentDescription = "Search", tint = Color.White)
                        }
                        Box {
                            IconButton(onClick = { moreMenuOpen = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "More options", tint = Color.White)
                            }
                            DropdownMenu(expanded = moreMenuOpen, onDismissRequest = { moreMenuOpen = false }) {
                                if (isOwner) {
                                    DropdownMenuItem(
                                        text = { Text("Owner Control") },
                                        leadingIcon = { Icon(Icons.Filled.AdminPanelSettings, null, tint = Color(0xFF0B4447)) },
                                        onClick = {
                                            moreMenuOpen = false
                                            onOpenOwnerControl()
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Live Shared Locations") },
                                    leadingIcon = { Icon(Icons.Filled.LocationOn, null) },
                                    onClick = {
                                        moreMenuOpen = false
                                        onOpenSharedLocations()
                                    }
                                )
                                menuDynamicScreens.forEach { dyn ->
                                    DropdownMenuItem(
                                        text = { Text(dyn.name) },
                                        leadingIcon = { Icon(dibIconFor(dyn.icon), null) },
                                        onClick = {
                                            moreMenuOpen = false
                                            onOpenDynamicScreen(dyn)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                if (searchOpen) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(if (selectedTab == 1) "Search groups…" else "Search conversations…") },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = Color.White,
                            unfocusedContainerColor = Color.White,
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                color = Color.White,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (selectedTab == 1) "${filteredGroups.size} Groups" else "${filtered.size} Chats",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (selectedTab == 1) {
                                TextButton(onClick = onCreateGroup) {
                                    Text("+ New Group", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            TextButton(onClick = onRefresh) {
                                Text("Refresh", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    if (!isOnline) {
                        Surface(
                            color = CodeBihinColors.WarningSoft,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Filled.WifiOff, null, tint = CodeBihinColors.WarningAmber, modifier = Modifier.size(16.dp))
                                Text(
                                    "Offline — reconnecting automatically…",
                                    color = CodeBihinColors.WarningAmber,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onRefresh, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                                    Text("Retry", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }

                    if (appNotice.isNotBlank()) {
                        InfoBanner(appNotice, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    }

                    if (!messagingEnabled) {
                        Surface(
                            color = CodeBihinColors.WarningSoft,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        ) {
                            Text(
                                "Messaging is temporarily paused by administration.",
                                color = CodeBihinColors.WarningAmber,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    ErrorBanner(errorMessage, modifier = Modifier.padding(horizontal = 16.dp))

                    if (selectedTab == 1) {
                        if (filteredGroups.isEmpty()) {
                            EmptyPlaceholder(
                                icon = Icons.Filled.Groups,
                                title = if (searchQuery.isBlank()) "No groups yet" else "No matching groups",
                                subtitle = "Create a WhatsApp-style group with admins, polls, invite links, and media sharing.",
                                actionLabel = "Create Group",
                                onAction = onCreateGroup
                            )
                        } else {
                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                items(filteredGroups, key = { it.groupId }) { g ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onOpenGroup(g) }
                                            .padding(horizontal = 20.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        AvatarCircle(
                                            name = g.name,
                                            size = 50.dp,
                                            backgroundColor = Color(0xFFE6F8F7),
                                            contentColor = Color(0xFF0B4447)
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(g.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Spacer(Modifier.height(3.dp))
                                            Text(
                                                "${g.memberCount} members • ${g.lastMessagePreview.ifBlank { "Tap to open group" }}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = CodeBihinColors.TextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Text(
                                            formatTimestamp(g.lastMessageAtMs),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = CodeBihinColors.TextSecondary
                                        )
                                    }
                                    HorizontalDivider(
                                        color = CodeBihinColors.BorderLight.copy(alpha = 0.6f),
                                        modifier = Modifier.padding(start = 82.dp, end = 16.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        when {
                            loading && conversations.isEmpty() -> {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = CodeBihinColors.PrimaryBlue)
                                }
                            }
                            filtered.isEmpty() -> {
                                EmptyPlaceholder(
                                    icon = Icons.Filled.ChatBubbleOutline,
                                    title = if (searchQuery.isBlank()) "No conversations yet" else "No matching chats",
                                    subtitle = "Tap Contacts to find registered CodeBihin users and start messaging.",
                                    actionLabel = "Open Contacts",
                                    onAction = onOpenContacts
                                )
                            }
                            else -> {
                                LazyColumn(modifier = Modifier.fillMaxSize()) {
                                    items(filtered, key = { it.conversationId }) { item ->
                                        ConversationRow(item = item, onClick = { onOpenConversation(item) })
                                        HorizontalDivider(
                                            color = CodeBihinColors.BorderLight.copy(alpha = 0.6f),
                                            modifier = Modifier.padding(start = 82.dp, end = 16.dp)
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
}

@Composable
private fun ConversationRow(item: ConversationItem, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AvatarCircle(name = item.peerName, size = 50.dp, online = item.peerOnline && !item.restricted, photoUrl = item.peerPhotoUrl)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val peerIsOwner = `in`.codebihin.messaging.ui.components.OwnerIdentity.isOwner(uid = item.peerUid)
                val peerIsVer = `in`.codebihin.messaging.ui.components.VerifiedUsersCache.isVerified(item.peerUid)
                `in`.codebihin.messaging.ui.components.OwnerNameWithBadge(
                    name = item.peerName,
                    showBadge = peerIsOwner || peerIsVer,
                    isOwnerBadge = peerIsOwner,
                    verifiedReason = `in`.codebihin.messaging.ui.components.VerifiedUsersCache.reason(item.peerUid),
                    verifiedAtMs = `in`.codebihin.messaging.ui.components.VerifiedUsersCache.verifiedAtMs(item.peerUid),
                    style = MaterialTheme.typography.titleMedium,
                    badgeSize = 15.dp,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (item.restricted || item.blockedByMe) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Filled.Lock,
                        contentDescription = "Restricted",
                        tint = CodeBihinColors.DangerRed,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = when {
                    item.restricted -> "Communication restricted"
                    item.blockedByMe -> "You blocked this user"
                    item.lastMessagePreview.isNotBlank() -> item.lastMessagePreview
                    else -> "Tap to start messaging"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (item.restricted) CodeBihinColors.DangerRed else CodeBihinColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                formatTimestamp(item.lastMessageAtMs),
                style = MaterialTheme.typography.labelSmall,
                color = CodeBihinColors.TextSecondary
            )
            Spacer(Modifier.height(6.dp))
            if (item.unreadCount > 0) {
                Box(
                    modifier = Modifier
                        .sizeIn(minWidth = 22.dp, minHeight = 22.dp)
                        .clip(CircleShape)
                        .background(CodeBihinColors.UnreadBadge)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        item.unreadCount.toString(),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
