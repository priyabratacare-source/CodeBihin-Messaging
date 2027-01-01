package `in`.codebihin.messaging.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.ui.viewinterop.AndroidView
import com.google.firebase.firestore.FirebaseFirestore
import `in`.codebihin.messaging.data.*
import `in`.codebihin.messaging.ui.components.EmptyPlaceholder
import `in`.codebihin.messaging.ui.components.OwnerIdentity
import `in`.codebihin.messaging.ui.components.OwnerNameWithBadge
import `in`.codebihin.messaging.ui.components.SimpleBackTopBar
import `in`.codebihin.messaging.ui.components.formatTimestamp
import `in`.codebihin.messaging.ui.theme.CodeBihinColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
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

private data class TrackedMapUser(
    val uid: String,
    val name: String,
    val lat: Double?,
    val lon: Double?,
    val updatedAtMs: Long,
    val source: String,
    val isSharedRule: Boolean
)

private val LEAFLET_MAP_HTML = """
<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1.0,maximum-scale=1.0,user-scalable=no"/>
<link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css"/>
<script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
<style>
  html,body,#map{margin:0;padding:0;width:100%;height:100%;background:#e2e8f0;font-family:sans-serif;}
  .cb-dot-blue{width:18px;height:18px;border-radius:50%;background:#2563eb;border:3px solid #fff;box-shadow:0 0 0 5px rgba(37,99,235,0.28),0 2px 6px rgba(0,0,0,0.3);}
  .cb-dot-red{width:18px;height:18px;border-radius:50%;background:#dc2626;border:3px solid #fff;box-shadow:0 0 0 5px rgba(220,38,38,0.26),0 2px 6px rgba(0,0,0,0.3);}
  .leaflet-popup-content{font-size:12.5px;line-height:1.35;}
</style>
</head>
<body>
<div id="map"></div>
<script>
  var map, layer, meMarker, markersByUid = {}, fittedOnce = false;
  function init(){
    if (!window.L) {
      document.getElementById('map').innerHTML = '<div style="padding:18px;text-align:center;color:#475569;font-size:13px">Map tiles unavailable offline — live distance cards below still work.</div>';
      return;
    }
    map = L.map('map', { zoomControl: true }).setView([22.57, 88.36], 5);
    L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', { maxZoom: 19, attribution: '© OSM' }).addTo(map);
    layer = L.layerGroup().addTo(map);
  }
  init();
  function esc(s){ return String(s||'').replace(/[&<>"']/g, function(c){ return {'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]; }); }
  window.cbUpdateMap = function(meJson, usersJson, forceFit){
    if (!map || !window.L) return;
    var me = meJson ? JSON.parse(meJson) : null;
    var users = usersJson ? JSON.parse(usersJson) : [];
    layer.clearLayers();
    markersByUid = {};
    var bounds = [];
    if (me && typeof me.lat === 'number' && typeof me.lon === 'number') {
      var blueIcon = L.divIcon({ className: '', html: '<div class="cb-dot-blue"></div>', iconSize: [24,24], iconAnchor: [12,12] });
      meMarker = L.marker([me.lat, me.lon], { icon: blueIcon }).addTo(layer).bindPopup('<b style="color:#2563eb">● My Location (You)</b><br/>' + me.lat.toFixed(5) + ', ' + me.lon.toFixed(5));
      bounds.push([me.lat, me.lon]);
    }
    users.forEach(function(u){
      if (typeof u.lat !== 'number' || typeof u.lon !== 'number') return;
      var redIcon = L.divIcon({ className: '', html: '<div class="cb-dot-red"></div>', iconSize: [24,24], iconAnchor: [12,12] });
      var badge = u.isOwner ? ' <span style="color:#1d9bf0">✓</span>' : '';
      var distHtml = u.dist ? '<br/><b>' + esc(u.dist) + ' away</b>' : '';
      var m = L.marker([u.lat, u.lon], { icon: redIcon }).addTo(layer).bindPopup('<b style="color:#dc2626">● ' + esc(u.name) + badge + '</b>' + distHtml + '<br/>' + u.lat.toFixed(5) + ', ' + u.lon.toFixed(5));
      markersByUid[u.uid] = m;
      bounds.push([u.lat, u.lon]);
    });
    if (bounds.length && (!fittedOnce || forceFit)) {
      try { map.fitBounds(bounds, { padding: [36, 36], maxZoom: 15 }); fittedOnce = true; } catch(e){}
    }
  };
  window.cbFocusUser = function(uid, lat, lon){
    if (!map) return;
    map.flyTo([lat, lon], 15, { duration: 0.6 });
    setTimeout(function(){ if (markersByUid[uid]) markersByUid[uid].openPopup(); }, 350);
  };
  window.cbFocusMe = function(lat, lon){
    if (!map) return;
    map.flyTo([lat, lon], 15, { duration: 0.6 });
    setTimeout(function(){ if (meMarker) meMarker.openPopup(); }, 350);
  };
</script>
</body>
</html>
""".trimIndent()

/**
 * In-app interactive Live Map showing:
 *  - Blue marker (#2563EB): My Location (this phone's live GPS fix)
 *  - Red marker (#DC2626): Tracked / Shared user locations
 *
 * Owner login rule: When `isOwner == true`, ALWAYS shows ALL users' live locations
 * (with optional toggle between "All Users" and "Shared Only").
 * Regular users see only locations shared with ALL or specifically with their UID.
 */
@SuppressLint("SetJavaScriptEnabled")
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
    var ownerShowAll by remember { mutableStateOf(true) } // Owner ALWAYS defaults to ALL users!
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var mapReady by remember { mutableStateOf(false) }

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
            delay(8_000L)
        }
    }

    // Best live location per user (prefer internal_map)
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

    val trackedUsers = remember(rules, bestLocByUid, isOwner, ownerShowAll, myUid) {
        val out = LinkedHashMap<String, TrackedMapUser>()
        // Shared rules first
        rules.forEach { r ->
            val pt = bestLocByUid[r.subjectUid]
            if (r.subjectUid != myUid) {
                out[r.subjectUid] = TrackedMapUser(
                    uid = r.subjectUid,
                    name = r.subjectName.ifBlank { pt?.displayName ?: r.subjectUid },
                    lat = pt?.latitude,
                    lon = pt?.longitude,
                    updatedAtMs = pt?.updatedAtMs ?: 0L,
                    source = if (pt?.roomId == "internal_map") "Shared • GPS" else "Shared",
                    isSharedRule = true
                )
            }
        }
        // If Owner is logged in & All Users mode is active, ALWAYS include ALL active users on the map!
        if (isOwner && ownerShowAll) {
            bestLocByUid.values.forEach { pt ->
                if (pt.userId != myUid && !out.containsKey(pt.userId)) {
                    out[pt.userId] = TrackedMapUser(
                        uid = pt.userId,
                        name = pt.displayName.ifBlank { pt.userId },
                        lat = pt.latitude,
                        lon = pt.longitude,
                        updatedAtMs = pt.updatedAtMs,
                        source = if (pt.roomId == "internal_map") "Owner Live Track" else "Chat Pin",
                        isSharedRule = false
                    )
                }
            }
        }
        out.values.toList()
    }

    fun pushToMap(forceFit: Boolean = false) {
        val wv = webViewRef ?: return
        if (!mapReady) return
        val meJson = if (myLat != null && myLon != null) {
            JSONObject().put("lat", myLat).put("lon", myLon).toString()
        } else "null"
        val arr = JSONArray()
        trackedUsers.forEach { u ->
            if (u.lat != null && u.lon != null) {
                val dist = if (myLat != null && myLon != null) {
                    formatDist(haversineKm(myLat!!, myLon!!, u.lat, u.lon))
                } else ""
                arr.put(
                    JSONObject()
                        .put("uid", u.uid)
                        .put("name", u.name)
                        .put("lat", u.lat)
                        .put("lon", u.lon)
                        .put("dist", dist)
                        .put("isOwner", OwnerIdentity.isOwner(uid = u.uid))
                )
            }
        }
        val meEsc = JSONObject.quote(meJson)
        val usersEsc = JSONObject.quote(arr.toString())
        wv.evaluateJavascript("window.cbUpdateMap($meEsc, $usersEsc, $forceFit);", null)
    }

    LaunchedEffect(mapReady, myLat, myLon, trackedUsers) {
        if (mapReady) pushToMap(false)
    }

    Scaffold(
        containerColor = Color.White,
        topBar = {
            SimpleBackTopBar(
                title = if (isOwner && ownerShowAll) "Live User Map (Owner)" else "Live Shared Locations",
                subtitle = "Blue = You • Red = Tracked Users",
                onBack = onBack,
                actions = {
                    if (myLat != null && myLon != null) {
                        IconButton(onClick = {
                            webViewRef?.evaluateJavascript("window.cbFocusMe($myLat, $myLon);", null)
                        }) {
                            Icon(Icons.Filled.MyLocation, "Center on me", tint = Color(0xFF2563EB))
                        }
                    }
                    IconButton(onClick = { pushToMap(true) }) {
                        Icon(Icons.Filled.ZoomOutMap, "Fit all markers", tint = Color(0xFF0B4447))
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // Legend + Owner filter bar
            Surface(color = Color(0xFFF8FAFC), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(Color(0xFF2563EB)))
                            Text("My Location", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color(0xFF1E40AF))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(Color(0xFFDC2626)))
                            Text("Tracked (${trackedUsers.count { it.lat != null }})", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color(0xFF991B1B))
                        }
                    }
                    if (isOwner) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilterChip(
                                selected = ownerShowAll,
                                onClick = { ownerShowAll = true },
                                label = { Text("All", style = MaterialTheme.typography.labelSmall) }
                            )
                            FilterChip(
                                selected = !ownerShowAll,
                                onClick = { ownerShowAll = false },
                                label = { Text("Shared", style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
            }

            // Embedded Interactive Leaflet Map (Blue = Me, Red = Tracked Users)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(310.dp)
                    .background(Color(0xFFE2E8F0))
            ) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.loadWithOverviewMode = true
                            settings.useWideViewPort = true
                            webChromeClient = WebChromeClient()
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    mapReady = true
                                }
                            }
                            loadDataWithBaseURL("https://unpkg.com", LEAFLET_MAP_HTML, "text/html", "UTF-8", null)
                            webViewRef = this
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Tracked / Shared Users list below map
            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else if (trackedUsers.isEmpty()) {
                Box(Modifier.fillMaxSize()) {
                    EmptyPlaceholder(
                        icon = Icons.Filled.LocationOn,
                        title = if (isOwner) "No active user GPS pings yet" else "No shared locations yet",
                        subtitle = if (isOwner) "Users appear here automatically as red pins once they share GPS." else "When the Owner shares a user's live location with you or everyone, it appears on the map above in red."
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(trackedUsers, key = { it.uid }) { u ->
                        val dist = if (u.lat != null && u.lon != null && myLat != null && myLon != null) {
                            formatDist(haversineKm(myLat!!, myLon!!, u.lat, u.lon))
                        } else null
                        Surface(
                            color = Color(0xFFFEF2F2),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = u.lat != null && u.lon != null) {
                                    webViewRef?.evaluateJavascript("window.cbFocusUser(${JSONObject.quote(u.uid)}, ${u.lat}, ${u.lon});", null)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Box(Modifier.size(12.dp).clip(CircleShape).background(Color(0xFFDC2626)))
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        OwnerNameWithBadge(
                                            name = u.name,
                                            showBadge = OwnerIdentity.isOwner(uid = u.uid),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            if (u.lat != null && u.lon != null)
                                                "${u.source} • ${String.format("%.4f", u.lat)}, ${String.format("%.4f", u.lon)} • ${formatTimestamp(u.updatedAtMs)}"
                                            else "Waiting for live GPS ping…",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = CodeBihinColors.TextSecondary
                                        )
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    if (dist != null) {
                                        Surface(color = Color(0xFF0B4447), shape = RoundedCornerShape(999.dp)) {
                                            Text(
                                                dist,
                                                color = Color(0xFF5EEAD4),
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    if (u.lat != null && u.lon != null) {
                                        TextButton(
                                            onClick = {
                                                val url = "https://maps.google.com/?q=${u.lat},${u.lon}"
                                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                            },
                                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                        ) {
                                            Text("Maps ↗", style = MaterialTheme.typography.labelSmall)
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
}

/**
 * In-app Owner Control Panel (ONLY shown to verified Owner account).
 * Supports Maintenance Mode, Live Flags, User Block/Suspend/Reactivate,
 * Live Location Sharing setup, Quick Map Tracking, and Global Notification cleanup.
 */
@Composable
fun OwnerControlScreen(
    ownerUid: String,
    settings: SystemSettings,
    onOpenLiveMap: () -> Unit = {},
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
                    OutlinedButton(
                        onClick = onOpenLiveMap,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Map, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open Live Map (Track All Users)")
                    }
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
                                    OwnerNameWithBadge(
                                        name = "$name • $st",
                                        showBadge = OwnerIdentity.isOwner(uid = uid, email = u["email"] as? String),
                                        fontWeight = FontWeight.Bold
                                    )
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
                        Button(
                            onClick = onOpenLiveMap,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0B4447))
                        ) {
                            Icon(Icons.Filled.Map, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Track All Users on Live Map")
                        }
                    }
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
