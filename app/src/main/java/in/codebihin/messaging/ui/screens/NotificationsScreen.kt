package `in`.codebihin.messaging.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
    Scaffold(
        containerColor = Color.White,
        topBar = {
            SimpleBackTopBar(
                title = "Notifications",
                subtitle = "${notifications.size} updates",
                onBack = onBack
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
                    val isHigh = item.priority.equals("high", ignoreCase = true)
                    Surface(
                        color = if (isHigh) CodeBihinColors.PrimaryBlueLight else CodeBihinColors.SurfaceSoft,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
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
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isHigh) {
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
                                color = CodeBihinColors.TextPrimary
                            )
                            Text(
                                formatFullDateTime(item.sentAtMs),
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
