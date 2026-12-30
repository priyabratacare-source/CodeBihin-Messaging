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
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.codebihin.messaging.BuildConfig
import `in`.codebihin.messaging.data.AppReleaseInfo
import `in`.codebihin.messaging.data.OwnerNotification
import `in`.codebihin.messaging.ui.components.EmptyPlaceholder
import `in`.codebihin.messaging.ui.components.SimpleBackTopBar
import `in`.codebihin.messaging.ui.components.formatFullDateTime
import `in`.codebihin.messaging.ui.theme.CodeBihinColors

@Composable
fun NotificationsScreen(
    notifications: List<OwnerNotification>,
    latestRelease: AppReleaseInfo? = null,
    onInstallApkUpdate: (String, String) -> Unit = { _, _ -> },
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
                title = "Notifications & Updates",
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color.White),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Live OTA Update / In-Place APK Upgrade Status Card
            if (latestRelease != null) {
                val hasNewerApk = latestRelease.apkUrl.startsWith("https://") &&
                    latestRelease.apkVersionCode > BuildConfig.VERSION_CODE
                item(key = "ota_release_card") {
                    Surface(
                        color = if (hasNewerApk) Color(0xFF062124) else Color(0xFFF0FDFA),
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
                                Icon(
                                    if (hasNewerApk) Icons.Filled.SystemUpdate else Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = if (hasNewerApk) Color(0xFF5EEAD4) else Color(0xFF0F766E)
                                )
                                Text(
                                    text = if (hasNewerApk) {
                                        "Update Ready: ${latestRelease.versionLabel}"
                                    } else {
                                        "Live Update Active: ${latestRelease.versionLabel}"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (hasNewerApk) Color.White else Color(0xFF0B4447)
                                )
                            }
                            Text(
                                text = "${latestRelease.changesCount} ${if (latestRelease.changesCount == 1) "part" else "parts"} updated" +
                                    if (latestRelease.changedParts.isNotEmpty()) ": ${latestRelease.changedParts.joinToString(", ")}" else "",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (hasNewerApk) Color(0xFF99F6E4) else Color(0xFF0F766E)
                            )
                            if (latestRelease.changeSummary.isNotBlank()) {
                                Text(
                                    text = latestRelease.changeSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (hasNewerApk) Color(0xFFE2E8F0) else CodeBihinColors.TextPrimary
                                )
                            }
                            Text(
                                text = if (hasNewerApk) {
                                    "Upgrade in place without uninstalling — all chats & login stay safe."
                                } else {
                                    "Applied live over the internet — no uninstall or reinstall needed."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (hasNewerApk) Color(0xFF94A3B8) else CodeBihinColors.TextSecondary
                            )
                            if (hasNewerApk) {
                                Spacer(Modifier.height(4.dp))
                                Button(
                                    onClick = { onInstallApkUpdate(latestRelease.apkUrl, latestRelease.versionLabel) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF19B5AF),
                                        contentColor = Color(0xFF052023)
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Download & Update (Keep All Chats)", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            if (notifications.isEmpty()) {
                item(key = "empty_state") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 48.dp)) {
                        EmptyPlaceholder(
                            icon = Icons.Filled.Notifications,
                            title = "No notifications yet",
                            subtitle = "Official CodeBihin alerts, announcements, and live app updates will appear here."
                        )
                    }
                }
            } else {
                items(notifications, key = { it.id }) { item ->
                    val isRead = item.id in readIds
                    val isHigh = item.priority.equals("high", ignoreCase = true)
                    val isUpdate = item.kind.equals("UPDATE", ignoreCase = true)
                    val canInstallItemApk = item.apkUrl.startsWith("https://") && item.apkVersionCode > BuildConfig.VERSION_CODE
                    Surface(
                        color = when {
                            !isRead && isUpdate -> Color(0xFFECFEFF)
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
                                if (isUpdate) {
                                    Surface(color = Color(0xFF0B4447), shape = RoundedCornerShape(8.dp)) {
                                        Text(
                                            if (item.changesCount > 0) "${item.changesCount} CHG" else "UPDATE",
                                            color = Color(0xFF99F6E4),
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                } else if (isHigh && !isRead) {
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
                            if (canInstallItemApk) {
                                TextButton(
                                    onClick = { onInstallApkUpdate(item.apkUrl, item.releaseVersion.ifBlank { "latest" }) },
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                ) {
                                    Text("Download & Update (No Uninstall) →", fontWeight = FontWeight.Bold)
                                }
                            }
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
