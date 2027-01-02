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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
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
    myUid: String = "",
    notifications: List<OwnerNotification>,
    latestRelease: AppReleaseInfo? = null,
    onInstallApkUpdate: (String, String) -> Unit = { _, _ -> },
    onInstallRelease: ((AppReleaseInfo) -> Unit)? = null,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("codebihin_notif_reads", Context.MODE_PRIVATE) }
    val dismissedKey = if (myUid.isNotBlank()) "dismissed_ids_$myUid" else "dismissed_ids"
    var readIds by remember {
        mutableStateOf(prefs.getStringSet("read_ids", emptySet())?.toSet() ?: emptySet())
    }
    var dismissedIds by remember(dismissedKey) {
        mutableStateOf(prefs.getStringSet(dismissedKey, emptySet())?.toSet() ?: emptySet())
    }
    var matchedPatch by remember(latestRelease?.id) {
        mutableStateOf<`in`.codebihin.messaging.data.DeltaPatchInfo?>(null)
    }
    var showFilesList by remember { mutableStateOf(false) }
    val updateProgress by `in`.codebihin.messaging.data.DeltaApkUpdater.progressFlow.collectAsState()

    LaunchedEffect(latestRelease?.id, latestRelease?.patches) {
        matchedPatch = if (latestRelease != null && latestRelease.apkVersionCode > BuildConfig.VERSION_CODE) {
            runCatching { `in`.codebihin.messaging.data.DeltaApkUpdater.findMatchingPatch(context, latestRelease) }.getOrNull()
        } else null
    }

    fun markRead(ids: Collection<String>) {
        val updated = readIds + ids
        readIds = updated
        prefs.edit().putStringSet("read_ids", updated).apply()
    }

    fun dismiss(ids: Collection<String>) {
        val updated = (dismissedIds + ids).toList().takeLast(300).toSet()
        dismissedIds = updated
        prefs.edit().putStringSet(dismissedKey, updated).apply()
    }

    val visibleNotifications = remember(notifications, dismissedIds) {
        notifications.filter { it.id !in dismissedIds }
    }
    val unreadCount = visibleNotifications.count { it.id !in readIds }

    Scaffold(
        containerColor = Color.White,
        topBar = {
            SimpleBackTopBar(
                title = "Notifications & Updates",
                subtitle = if (unreadCount > 0) "$unreadCount unread · ${visibleNotifications.size} total" else "${visibleNotifications.size} alerts",
                onBack = onBack,
                actions = {
                    if (unreadCount > 0) {
                        IconButton(onClick = { markRead(visibleNotifications.map { it.id }) }) {
                            Icon(Icons.Filled.DoneAll, contentDescription = "Mark all read")
                        }
                    }
                    if (visibleNotifications.isNotEmpty()) {
                        TextButton(onClick = { dismiss(visibleNotifications.map { it.id }) }) {
                            Icon(Icons.Filled.DeleteSweep, contentDescription = "Clear all", modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("Clear")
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
            // Live OTA Update / Smart File-Based Delta APK Upgrade Card
            if (latestRelease != null) {
                val hasNewerApk = latestRelease.apkUrl.startsWith("https://") &&
                    latestRelease.apkVersionCode > BuildConfig.VERSION_CODE
                val fullSizeStr = if (latestRelease.fileSizeBytes > 0L) {
                    `in`.codebihin.messaging.data.DeltaApkUpdater.formatBytes(latestRelease.fileSizeBytes)
                } else ""
                val patchSizeStr = matchedPatch?.let {
                    `in`.codebihin.messaging.data.DeltaApkUpdater.formatBytes(it.patchSizeBytes)
                }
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
                                        "Update Available: ${latestRelease.versionLabel}"
                                    } else {
                                        "Up to Date • v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (hasNewerApk) Color.White else Color(0xFF0B4447)
                                )
                            }
                            if (hasNewerApk) {
                                Text(
                                    text = "Installed: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})  →  New: ${latestRelease.versionLabel} (${latestRelease.apkVersionCode})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFCBD5E1)
                                )
                            }
                            Text(
                                text = "${latestRelease.changesCount} ${if (latestRelease.changesCount == 1) "part" else "parts"} updated" +
                                    if (latestRelease.changedParts.isNotEmpty()) ": ${latestRelease.changedParts.joinToString(", ")}" else "",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (hasNewerApk) Color(0xFF99F6E4) else Color(0xFF0F766E)
                            )
                            if (hasNewerApk && (matchedPatch != null || latestRelease.changedFiles.isNotEmpty())) {
                                Surface(
                                    color = Color(0xFF0B4447),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        if (matchedPatch != null) {
                                            Text(
                                                "⚡ File-Based Delta Patch Ready: $patchSizeStr" +
                                                    (if (fullSizeStr.isNotBlank()) " vs $fullSizeStr full" else "") +
                                                    " (${String.format("%.0f", matchedPatch!!.savedPct)}% saved!)",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFFFDE047)
                                            )
                                        }
                                        if (latestRelease.totalEntriesCount > 0) {
                                            Text(
                                                "${latestRelease.changedFiles.size} file(s) changed • ${latestRelease.unchangedEntriesCount} unchanged kept directly on your phone",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(0xFFCCFBF1)
                                            )
                                        }
                                        if (latestRelease.changedFiles.isNotEmpty()) {
                                            Text(
                                                if (showFilesList) "Hide changed files ▲" else "Inspect changed files ▼",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(0xFF5EEAD4),
                                                modifier = Modifier.clickable { showFilesList = !showFilesList }.padding(top = 2.dp)
                                            )
                                            if (showFilesList) {
                                                Text(
                                                    latestRelease.changedFiles.take(12).joinToString("\n") { "• $it" },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color(0xFFE2E8F0)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            if (latestRelease.changeSummary.isNotBlank()) {
                                Text(
                                    text = latestRelease.changeSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (hasNewerApk) Color(0xFFE2E8F0) else CodeBihinColors.TextPrimary
                                )
                            }
                            Text(
                                text = if (hasNewerApk) {
                                    if (matchedPatch != null) "Only changed bytes download, then merge with your installed app + SHA-256 check. Chats stay safe."
                                    else "Upgrade in place without uninstalling — all chats & login stay safe."
                                } else {
                                    "Live config & UI updates apply automatically over internet without reinstalling."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (hasNewerApk) Color(0xFF94A3B8) else CodeBihinColors.TextSecondary
                            )
                            if (updateProgress.active || updateProgress.stage.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                LinearProgressIndicator(
                                    progress = { (updateProgress.percent / 100f).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().height(6.dp),
                                    color = Color(0xFF19B5AF),
                                    trackColor = Color(0xFF1E3A3D)
                                )
                                Text(
                                    "${updateProgress.stage} ${if (updateProgress.percent > 0) "${updateProgress.percent}%" else ""}" +
                                        if (updateProgress.detail.isNotBlank()) " • ${updateProgress.detail}" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF5EEAD4)
                                )
                            }
                            if (hasNewerApk) {
                                Spacer(Modifier.height(4.dp))
                                Button(
                                    onClick = {
                                        if (onInstallRelease != null) onInstallRelease(latestRelease)
                                        else onInstallApkUpdate(latestRelease.apkUrl, latestRelease.versionLabel)
                                    },
                                    enabled = !updateProgress.active,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF19B5AF),
                                        contentColor = Color(0xFF052023)
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        if (matchedPatch != null) "Update Changed Files ($patchSizeStr)"
                                        else if (fullSizeStr.isNotBlank()) "Download & Update ($fullSizeStr)"
                                        else "Download & Update (Keep All Chats)",
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                if (matchedPatch != null && !updateProgress.active) {
                                    TextButton(
                                        onClick = { onInstallApkUpdate(latestRelease.apkUrl, latestRelease.versionLabel) },
                                        modifier = Modifier.align(Alignment.CenterHorizontally),
                                        contentPadding = PaddingValues(vertical = 2.dp, horizontal = 8.dp)
                                    ) {
                                        Text(
                                            "Download Full APK instead${if (fullSizeStr.isNotBlank()) " ($fullSizeStr)" else ""}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFF94A3B8)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (visibleNotifications.isEmpty()) {
                item(key = "empty_state") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 48.dp)) {
                        EmptyPlaceholder(
                            icon = Icons.Filled.Notifications,
                            title = "No notifications",
                            subtitle = "Official CodeBihin alerts, emergency notices, and live app updates will appear here."
                        )
                    }
                }
            } else {
                items(visibleNotifications, key = { it.id }) { item ->
                    val isRead = item.id in readIds
                    val isHigh = item.priority.equals("high", ignoreCase = true)
                    val isUpdate = item.kind.equals("UPDATE", ignoreCase = true)
                    val isEmergency = item.kind.equals("EMERGENCY", ignoreCase = true)
                    val canInstallItemApk = item.apkUrl.startsWith("https://") && item.apkVersionCode > BuildConfig.VERSION_CODE
                    Surface(
                        color = when {
                            isEmergency -> Color(0xFFFEF2F2)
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
                                    color = if (isEmergency) Color(0xFF991B1B) else CodeBihinColors.TextPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isEmergency) {
                                    Surface(color = Color(0xFFDC2626), shape = RoundedCornerShape(8.dp)) {
                                        Text(
                                            "SOS",
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                } else if (isUpdate) {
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
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (isRead) {
                                        Icon(
                                            Icons.Filled.CheckCircle,
                                            contentDescription = "Read",
                                            tint = CodeBihinColors.PrimaryBlue,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(Modifier.width(3.dp))
                                        Text("Read", style = MaterialTheme.typography.labelSmall, color = CodeBihinColors.PrimaryBlue)
                                    } else {
                                        TextButton(
                                            onClick = { markRead(listOf(item.id)) },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                        ) {
                                            Text("Mark read", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                    IconButton(
                                        onClick = { dismiss(listOf(item.id)) },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            contentDescription = "Delete notification",
                                            tint = CodeBihinColors.DangerRed,
                                            modifier = Modifier.size(17.dp)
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
