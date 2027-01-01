package `in`.codebihin.messaging.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.FirebaseFirestore
import `in`.codebihin.messaging.data.*
import `in`.codebihin.messaging.ui.components.EmptyPlaceholder
import `in`.codebihin.messaging.ui.components.SimpleBackTopBar
import `in`.codebihin.messaging.ui.components.formatTimestamp
import `in`.codebihin.messaging.ui.theme.CodeBihinColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlin.math.*

private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
    return r * 2 * atan2(sqrt(a), sqrt(1 - a))
}

private fun formatDist(km: Double): String =
    if (km < 1.0) "${(km * 1000).roundToInt()} m" else String.format("%.2f km", km)

/**
 * Displays live user locations shared with the current user (or ALL users) by the Owner,
 * including real-time Haversine distance from this device's own GPS fix.
 */
@Composable
fun SharedLocationsScreen(
    myUid: String,
    isOwner: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var rules by remember { mutableStateOf<List<OwnerUpdatesApi.LocationShareRule>>(emptyList()) }
    var locs by remember { mutableStateOf<List<SupabaseHelper.LiveLocationPoint>>(emptyList()) }
    var myLat by remember { mutableStateOf<Double?>(null) }
    var myLon by remember { mutableStateOf<Double?>(null) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(myUid, isOwner) {
        while (true) {
            runCatching {
                val me = LocationTrackerHelper.getBestLocation(context)
                if (me != null) { myLat = me.latitude; myLon = me.longitude }
            }
            runCatching {
                val allRules = OwnerUpdatesApi.fetchLocationShares()
                rules = allRules.filter { isOwner || it.viewerScope == "ALL" || it.viewerUid == myUid }
                locs = OwnerUpdatesApi.fetchAllActiveLocations()
            }
            loading = false
            delay(10_000L)
        }
    }

    // Map subjectUid -> newest live_location (prefer internal_map)
    val bestLocByUid = remember(locs) {
        val map = mutableMapOf<String, SupabaseHelper.LiveLocationPoint>()
        locs.forEach { p ->
            val prev = map[p.userId]
            val isInt = p.roomId == "internal_map"
            val prevInt = prev?.roomId == "internal_map"
            if (prev == null || (isInt && !prevInt) || (isInt == prevInt && p.updatedAtMs > prev.updatedAtMs)) {
                map[p.userId] = p
            }
        }
        map
    }

    Scaffold(
        containerColor = Color.White,
        topBar = { SimpleBackTopBar("Live Shared Locations", "Auto-refreshes every 10s", onBack = onBack) }
    ) { padding ->
        if (loading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else if (rules.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding)) {
                EmptyPlaceholder(
                    icon = Icons.Filled.LocationOn,
                    title = "No shared locations yet",
                    subtitle = "When the Owner shares a user's live location with you or everyone, it appears here with live distance."
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(rules, key = { it.id }) { rule ->
                    val pt = bestLocByUid[rule.subjectUid]
                    val dist = if (pt != null && myLat != null && myLon != null) {
                        formatDist(haversineKm(myLat!!, myLon!!, pt.latitude, pt.longitude))
                    } else null
                    Surface(
                        color = Color(0xFFF0FDFA),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                Text(rule.subjectName.ifBlank { rule.subjectUid }, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                if (dist != null) {
                                    Surface(color = Color(0xFF0B4447), shape = RoundedCornerShape(999.dp)) {
                                        Text(
                                            "$dist away",
                                            color = Color(0xFF5EEAD4),
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                            if (pt != null) {
                                Text(
                                    "${String.format("%.5f", pt.latitude)}, ${String.format("%.5f", pt.longitude)} • ${formatTimestamp(pt.updatedAtMs)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CodeBihinColors.TextSecondary
                                )
                                TextButton(
                                    onClick = {
                                        val url = "https://maps.google.com/?q=${pt.latitude},${pt.longitude}"
                                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                    },
                                    contentPadding = PaddingValues(0.dp)
                                ) {
                                    Icon(Icons.Filled.Map, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Open in Google Maps")
                                }
                            } else {
                                Text("Waiting for user's live GPS ping…", style = MaterialTheme.typography.bodySmall, color = CodeBihinColors.TextSecondary)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * In-app Owner Control Panel (ONLY shown to verified Owner account).
 * Supports Maintenance Mode, Live Flags, User Block/Suspend/Reactivate,
 * Live Location Sharing setup, and Global Notification cleanup.
 */
@Composable
fun OwnerControlScreen(
    ownerUid: String,
    settings: SystemSettings,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val db = remember { FirebaseFirestore.getInstance() }
    val scope = rememberCoroutineScope()

    var tab by remember { mutableStateOf(0) } // 0=Controls, 1=Users, 2=LocShares, 3=Notifs
    var maintOn by remember(settings.maintenanceMode) { mutableStateOf(settings.maintenanceMode) }
    var maintMsg by remember(settings.maintenanceMessage) { mutableStateOf(settings.maintenanceMessage) }
    var locTrack by remember(settings.internalLocationTracking) { mutableStateOf(settings.internalLocationTracking) }
    var walkieOn by remember(settings.walkieEnabled) { mutableStateOf(settings.walkieEnabled) }
    var screenProt by remember(settings.screenshotProtection) { mutableStateOf(settings.screenshotProtection) }

    var users by remember { mutableStateOf<List<Map<String, Any?>>>(emptyList()) }
    var search by remember { mutableStateOf("") }
    var shares by remember { mutableStateOf<List<OwnerUpdatesApi.LocationShareRule>>(emptyList()) }
    var notifs by remember { mutableStateOf<List<OwnerNotification>>(emptyList()) }
    var shareSubjectIdx by remember { mutableStateOf(0) }
    var shareToAll by remember { mutableStateOf(true) }
    var shareViewerIdx by remember { mutableStateOf(0) }

    fun reloadAll() {
        scope.launch {
            runCatching {
                val uSnap = db.collection("users").get().await()
                users = uSnap.documents.map { d -> d.data.orEmpty() + ("uid" to d.id) }
            }
            runCatching { shares = OwnerUpdatesApi.fetchLocationShares() }
            runCatching { notifs = OwnerUpdatesApi.fetchOwnerNotifications(30) }
        }
    }

    LaunchedEffect(Unit) { reloadAll() }

    Scaffold(
        containerColor = Color.White,
        topBar = { SimpleBackTopBar("Owner Control", "Platform Administration", onBack = onBack) }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ScrollableTabRow(selectedTabIndex = tab, containerColor = Color(0xFF062124), contentColor = Color.White) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Controls") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Users") })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Share Loc") })
                Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("Notifs") })
            }

            when (tab) {
                0 -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OwnerToggleRow("Maintenance Mode", "Locks non-owner users out after login", maintOn) { maintOn = it }
                    OutlinedTextField(
                        value = maintMsg,
                        onValueChange = { maintMsg = it.take(300) },
                        label = { Text("Maintenance Message") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OwnerToggleRow("Internal Location Tracking", "Collect device GPS to Control Room", locTrack) { locTrack = it }
                    OwnerToggleRow("Walkie-Talkie Enabled", "Allow Push-to-Talk radio globally", walkieOn) { walkieOn = it }
                    OwnerToggleRow("Screenshot Protection", "Block screenshots (FLAG_SECURE)", screenProt) { screenProt = it }
                    Button(
                        onClick = {
                            scope.launch {
                                runCatching {
                                    db.collection("systemSettings").document("global").update(
                                        mapOf(
                                            "maintenanceMode" to maintOn,
                                            "maintenanceMessage" to maintMsg.trim(),
                                            "internalLocationTracking" to locTrack,
                                            "walkieEnabled" to walkieOn,
                                            "screenshotProtection" to screenProt
                                        )
                                    ).await()
                                    OwnerUpdatesApi.pushPlatformFlags(
                                        internalLocationTracking = locTrack,
                                        screenshotProtection = screenProt,
                                        walkieEnabled = walkieOn,
                                        maintenanceMode = maintOn,
                                        maintenanceMessage = maintMsg.trim()
                                    )
                                }.onSuccess {
                                    Toast.makeText(context, "Settings updated live!", Toast.LENGTH_SHORT).show()
                                }.onFailure {
                                    Toast.makeText(context, "Error: ${it.localizedMessage}", Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0B4447))
                    ) { Text("Save & Sync Live Settings") }
                }

                1 -> Column(Modifier.fillMaxSize().padding(12.dp)) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        label = { Text("Search name / email / uid") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    val filtered = users.filter {
                        val hay = "${it["displayName"]} ${it["email"]} ${it["uid"]}".lowercase()
                        search.isBlank() || hay.contains(search.trim().lowercase())
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(filtered, key = { it["uid"].toString() }) { u ->
                            val uid = u["uid"].toString()
                            val name = (u["displayName"] as? String).orEmpty().ifBlank { (u["email"] as? String).orEmpty() }
                            val st = (u["accountStatus"] as? String).orEmpty().ifBlank { "APPROVED" }
                            Surface(color = Color(0xFFF8FAFC), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("$name • $st", fontWeight = FontWeight.Bold)
                                    Text((u["email"] as? String).orEmpty(), style = MaterialTheme.typography.bodySmall, color = CodeBihinColors.TextSecondary)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedButton(onClick = {
                                            scope.launch {
                                                runCatching {
                                                    db.collection("users").document(uid).update(
                                                        mapOf("accountStatus" to "APPROVED", "disabled" to false, "forceLogout" to false)
                                                    ).await()
                                                    reloadAll()
                                                }
                                            }
                                        }) { Text("Approve", style = MaterialTheme.typography.labelSmall) }
                                        OutlinedButton(onClick = {
                                            scope.launch {
                                                runCatching {
                                                    db.collection("users").document(uid).update(
                                                        mapOf("accountStatus" to "SUSPENDED", "forceLogout" to true)
                                                    ).await()
                                                    reloadAll()
                                                }
                                            }
                                        }) { Text("Suspend", style = MaterialTheme.typography.labelSmall) }
                                        OutlinedButton(onClick = {
                                            scope.launch {
                                                runCatching {
                                                    db.collection("users").document(uid).update(
                                                        mapOf("accountStatus" to "BLOCKED", "disabled" to true, "forceLogout" to true)
                                                    ).await()
                                                    reloadAll()
                                                }
                                            }
                                        }) { Text("Block", color = CodeBihinColors.DangerRed, style = MaterialTheme.typography.labelSmall) }
                                    }
                                }
                            }
                        }
                    }
                }

                2 -> LazyColumn(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        if (users.isNotEmpty()) {
                            val sub = users.getOrElse(shareSubjectIdx) { users.first() }
                            val vwr = users.getOrElse(shareViewerIdx) { users.first() }
                            Surface(color = Color(0xFFF0FDFA), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Share User's Live Location", fontWeight = FontWeight.Bold)
                                    Text("Subject: ${(sub["displayName"] ?: sub["email"])} (tap to cycle)", modifier = Modifier.clickable {
                                        shareSubjectIdx = (shareSubjectIdx + 1) % users.size
                                    }, color = Color(0xFF0B4447))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(selected = shareToAll, onClick = { shareToAll = true }, label = { Text("To ALL Users") })
                                        FilterChip(selected = !shareToAll, onClick = { shareToAll = false }, label = { Text("To Specific User") })
                                    }
                                    if (!shareToAll) {
                                        Text("Viewer: ${(vwr["displayName"] ?: vwr["email"])} (tap to cycle)", modifier = Modifier.clickable {
                                            shareViewerIdx = (shareViewerIdx + 1) % users.size
                                        }, color = Color(0xFF0B4447))
                                    }
                                    Button(onClick = {
                                        scope.launch {
                                            val ok = OwnerUpdatesApi.upsertLocationShare(
                                                subjectUid = sub["uid"].toString(),
                                                subjectName = (sub["displayName"] ?: sub["email"]).toString(),
                                                viewerScope = if (shareToAll) "ALL" else "USER",
                                                viewerUid = if (shareToAll) "" else vwr["uid"].toString(),
                                                viewerName = if (shareToAll) "All Users" else (vwr["displayName"] ?: vwr["email"]).toString(),
                                                sharedByUid = ownerUid
                                            )
                                            if (ok) {
                                                Toast.makeText(context, "Live location share enabled!", Toast.LENGTH_SHORT).show()
                                                reloadAll()
                                            }
                                        }
                                    }) { Text("Enable Share") }
                                }
                            }
                        }
                    }
                    items(shares, key = { it.id }) { s ->
                        Surface(color = Color(0xFFF8FAFC), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("${s.subjectName} → ${s.viewerName.ifBlank { s.viewerScope }}", fontWeight = FontWeight.Bold)
                                    Text("Active live share", style = MaterialTheme.typography.labelSmall, color = Color(0xFF0F766E))
                                }
                                IconButton(onClick = {
                                    scope.launch {
                                        if (OwnerUpdatesApi.deleteLocationShare(s.id)) reloadAll()
                                    }
                                }) { Icon(Icons.Filled.Delete, "Revoke", tint = CodeBihinColors.DangerRed) }
                            }
                        }
                    }
                }

                3 -> LazyColumn(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(notifs, key = { it.id }) { n ->
                        Surface(color = Color(0xFFF8FAFC), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(n.title, fontWeight = FontWeight.Bold, maxLines = 1)
                                    Text(n.body, style = MaterialTheme.typography.bodySmall, maxLines = 2, color = CodeBihinColors.TextSecondary)
                                }
                                IconButton(onClick = {
                                    scope.launch {
                                        runCatching { db.collection("notifications").document(n.id).delete().await() }
                                        OwnerUpdatesApi.deleteOwnerNotificationGlobally(n.id)
                                        reloadAll()
                                    }
                                }) { Icon(Icons.Filled.Delete, "Delete globally", tint = CodeBihinColors.DangerRed) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OwnerToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = CodeBihinColors.TextSecondary)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
