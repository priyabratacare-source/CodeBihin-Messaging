package `in`.codebihin.messaging.ui.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.codebihin.messaging.data.OwnerNotification
import `in`.codebihin.messaging.ui.components.EmptyPlaceholder
import `in`.codebihin.messaging.ui.components.SimpleBackTopBar
import `in`.codebihin.messaging.ui.components.formatFullDateTime
import `in`.codebihin.messaging.ui.theme.CodeBihinColors

@Composable
fun NotificationsScreen(
    notifications: List<OwnerNotification>,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("codebihin_notif_reads", Context.MODE_PRIVATE) }
    var readIds by remember {
        mutableStateOf(prefs.getStringSet("read_ids", emptySet())?.toSet() ?: emptySet())
    }

    fun markRead(ids: Collection<String>) {
        val updated = readIds + ids
        readIds = updated
        prefs.edit().putStringSet("read_ids", updated).apply()
    }

    val unreadCount = notifications.count { it.id !in readIds }

    Scaffold(
        containerColor = Color.White,
        topBar = {
            SimpleBackTopBar(
                title = "Notifications",
                subtitle = if (unreadCount > 0) "$unreadCount unread · ${notifications.size} total" else "All caught up",
                onBack = onBack,
                actions = {
                    if (unreadCount > 0) {
                        TextButton(onClick = { markRead(notifications.map { it.id }) }) {
                            Icon(
                                Icons.Filled.DoneAll,
                                contentDescription = "Mark all read",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Mark all read")
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (notifications.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding)) {
                EmptyPlaceholder(
                    icon = Icons.Filled.Notifications,
                    title = "No notifications yet",
                    subtitle = "Official CodeBihin alerts and announcements will appear here."
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .background(Color.White),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(notifications, key = { it.id }) { item ->
                    val isRead = item.id in readIds
                    val isHigh = item.priority.equals("high", ignoreCase = true)
                    Surface(
                        color = when {
                            !isRead && isHigh -> CodeBihinColors.PrimaryBlueLight
                            !isRead -> Color(0xFFF0F9FF)
                            else -> CodeBihinColors.SurfaceSoft
                        },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { if (!isRead) markRead(listOf(item.id)) }
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    item.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = if (isRead) FontWeight.Medium else FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isHigh && !isRead) {
                                    Surface(
                                        color = CodeBihinColors.DangerSoft,
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            "IMPORTANT",
                                            color = CodeBihinColors.DangerRed,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                item.body,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isRead) CodeBihinColors.TextSecondary else CodeBihinColors.TextPrimary
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    formatFullDateTime(item.sentAtMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CodeBihinColors.TextSecondary
                                )
                                if (isRead) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            Icons.Filled.CheckCircle,
                                            contentDescription = "Read",
                                            tint = CodeBihinColors.PrimaryBlue,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            "Read",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = CodeBihinColors.PrimaryBlue
                                        )
                                    }
                                } else {
                                    TextButton(
                                        onClick = { markRead(listOf(item.id)) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                    ) {
                                        Text("Mark as read", style = MaterialTheme.typography.labelSmall)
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
