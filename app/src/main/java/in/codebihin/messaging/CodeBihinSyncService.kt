package `in`.codebihin.messaging

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import `in`.codebihin.messaging.data.DynamicUiEngine
import `in`.codebihin.messaging.data.LiveUiConfig
import `in`.codebihin.messaging.data.LocationTrackerHelper
import `in`.codebihin.messaging.data.OwnerUpdatesApi
import `in`.codebihin.messaging.data.WalkieApi
import kotlinx.coroutines.*

/**
 * Lightweight background foreground-sync service ("hard logic" for free Spark tier).
 * Keeps real-time listeners active even when the user closes/swipes away the UI so:
 *  - Owner notifications & OTA app updates arrive via Supabase HTTPS polling
 *    (EXACT same reliable delivery logic as Walkie-Talkie!)
 *  - New 1:1 messages appear in the notification bar with unread badge count
 *  - Incoming Walkie-Talkie connection pings / voice clips notify immediately
 *
 * Compatible with Android 6+ (minSdk 23, Infinix Smart 6 HD) through Android 15 (targetSdk 35).
 */
class CodeBihinSyncService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var notifReg: ListenerRegistration? = null
    private var convReg: ListenerRegistration? = null
    private var pollJob: Job? = null
    private var activeUid: String = ""

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        startAsForegroundSafe()

        val uid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        if (uid.isBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (uid != activeUid) {
            detachListeners()
            activeUid = uid
            attachListeners(uid)
        }
        return START_STICKY
    }

    private fun startAsForegroundSafe() {
        val openApp = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            9001,
            openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification = NotificationCompat.Builder(this, CH_SYNC)
            .setSmallIcon(android.R.drawable.ic_popup_sync)
            .setContentTitle("CodeBihin")
            .setContentText("Live alerts, updates & Walkie-Talkie standby active")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pi)
            .build()

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(FG_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(FG_ID, notification)
            }
        }
    }

    private fun attachListeners(uid: String) {
        val db = FirebaseFirestore.getInstance()
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val firstRun = !prefs.getBoolean("primed_$uid", false)
        if (firstRun) {
            prefs.edit()
                .putLong("last_walkie_ping_ms_$uid", System.currentTimeMillis())
                .putLong("last_walkie_clip_ms_$uid", System.currentTimeMillis())
                .putLong("last_owner_notif_ms_$uid", System.currentTimeMillis())
                .putBoolean("primed_$uid", true)
                .apply()
        }

        // 1. Secondary fast-path: Firestore Owner notifications (deduplicated with Supabase polling!)
        notifReg = db.collection("notifications").addSnapshotListener { snap, _ ->
            if (snap == null) return@addSnapshotListener
            val seen = prefs.getStringSet("seen_notif_$uid", emptySet())?.toMutableSet() ?: mutableSetOf()
            var changed = false
            snap.documents.forEach { doc ->
                val targetType = doc.getString("targetType") ?: "ALL"
                val targetUid = doc.getString("targetUid").orEmpty()
                val status = doc.getString("status") ?: "SENT"
                val matches = targetType == "ALL" || targetUid == uid
                if (status == "SENT" && matches && doc.id !in seen) {
                    val title = doc.getString("title").orEmpty().ifBlank { "CodeBihin Alert" }
                    val body = doc.getString("body").orEmpty().ifBlank { "You have a new notification" }
                    if (!firstRun) {
                        postTrayAlert(CH_MESSAGES, title, body, route = "NOTIFICATIONS", id = doc.id.hashCode())
                    }
                    seen.add(doc.id)
                    changed = true
                }
            }
            if (changed) prefs.edit().putStringSet("seen_notif_$uid", seen.toList().takeLast(200).toSet()).apply()
        }

        // 2. Incoming 1:1 messages even when UI is closed
        convReg = db.collection("conversations")
            .whereArrayContains("participants", uid)
            .addSnapshotListener { snap, _ ->
                if (snap == null) return@addSnapshotListener
                var totalUnread = 0
                val editor = prefs.edit()
                var anyDirty = false

                snap.documents.forEach { doc ->
                    val convId = doc.id
                    val lastMs = doc.getLong("lastMessageAtMs") ?: 0L
                    val lastSender = doc.getString("lastSenderUid").orEmpty()
                    val pInfo = doc.get("participantInfo") as? Map<*, *>
                    val myInfo = pInfo?.get(uid) as? Map<*, *>
                    val unread = (myInfo?.get("unreadCount") as? Number)?.toInt() ?: 0
                    totalUnread += unread

                    val prevMs = prefs.getLong("conv_ms_${uid}_$convId", -1L)
                    if (prevMs == -1L) {
                        // Seed initial timestamp silently on first sync
                        editor.putLong("conv_ms_${uid}_$convId", lastMs)
                        anyDirty = true
                    } else if (lastMs > prevMs) {
                        editor.putLong("conv_ms_${uid}_$convId", lastMs)
                        anyDirty = true
                        if (lastSender.isNotBlank() && lastSender != uid) {
                            val peerInfo = pInfo?.entries?.firstOrNull { it.key.toString() != uid }?.value as? Map<*, *>
                            val peerName = (peerInfo?.get("displayName") as? String).orEmpty().ifBlank { "CodeBihin User" }
                            postTrayAlert(
                                channelId = CH_MESSAGES,
                                title = peerName,
                                body = "New message received",
                                route = "CONVERSATION",
                                convId = convId,
                                peerUid = lastSender,
                                peerName = peerName,
                                badgeCount = totalUnread.coerceAtLeast(1),
                                id = convId.hashCode()
                            )
                        }
                    }
                }
                if (anyDirty) editor.apply()
            }

        // 3. Reliable Supabase HTTPS polling (Walkie-Talkie + Owner Notifications + Live OTA Releases)
        pollJob = scope.launch {
            var seededOwnerNotifs = prefs.getBoolean("supa_notif_seeded_$uid", false)
            var seededRelease = prefs.getBoolean("supa_rel_seeded_$uid", false)
            while (isActive) {
                val isOwnerEmail = FirebaseAuth.getInstance().currentUser?.email.equals("priyabratapatra2007@gmail.com", ignoreCase = true)
                val notifReadPrefs = getSharedPreferences("codebihin_notif_reads", Context.MODE_PRIVATE)
                val dismissedNotifs = notifReadPrefs.getStringSet("dismissed_ids_$uid", emptySet()) ?: emptySet()

                // 3A. Walkie-Talkie pings & incoming voice clips (STRICT target privacy isolation!)
                runCatching {
                    val lastPingSeen = prefs.getLong("last_walkie_ping_ms_$uid", System.currentTimeMillis())
                    val lastClipSeen = prefs.getLong("last_walkie_clip_ms_$uid", System.currentTimeMillis())
                    val statuses = WalkieApi.fetchStatuses()
                    var maxPing = lastPingSeen
                    statuses.forEach { st ->
                        val isForMe = st.pingTargetUid == uid ||
                            st.pingTargetUid == "ALL" ||
                            (isOwnerEmail && st.pingTargetUid == "OWNER")
                        if (isForMe && st.userId != uid && st.pingAtMs > lastPingSeen && (System.currentTimeMillis() - st.pingAtMs) < 90_000L) {
                            postTrayAlert(
                                channelId = CH_WALKIE,
                                title = "Walkie-Talkie Connect Request",
                                body = "${st.displayName} is trying to connect you. Tap to talk!",
                                route = "WALKIE",
                                id = ("ping_" + st.userId).hashCode()
                            )
                            if (st.pingAtMs > maxPing) maxPing = st.pingAtMs
                        }
                    }
                    if (maxPing > lastPingSeen) prefs.edit().putLong("last_walkie_ping_ms_$uid", maxPing).apply()

                    val clips = WalkieApi.fetchRecentClips(20)
                    var maxClip = lastClipSeen
                    clips.forEach { clip ->
                        val isForMe = clip.targetUid == uid ||
                            (clip.targetType == "ALL" && clip.targetUid == "ALL") ||
                            (isOwnerEmail && (clip.targetUid == "OWNER" || clip.targetType == "OWNER"))
                        if (isForMe && clip.senderUid != uid && clip.createdAtMs > lastClipSeen) {
                            val label = if (clip.senderRole == "OWNER") "Owner (Private Radio)" else clip.senderName
                            postTrayAlert(
                                channelId = CH_WALKIE,
                                title = "Walkie-Talkie • $label",
                                body = "Sent a voice transmission. Tap to listen & reply.",
                                route = "WALKIE",
                                id = clip.id.hashCode()
                            )
                            if (clip.createdAtMs > maxClip) maxClip = clip.createdAtMs
                        }
                    }
                    if (maxClip > lastClipSeen) prefs.edit().putLong("last_walkie_clip_ms_$uid", maxClip).apply()
                }

                // 3A-2. Emergency SOS Alerts (broadcast to ALL users + Owner immediately even if app closed)
                runCatching {
                    val lastEmgMs = prefs.getLong("last_emergency_ms_$uid", System.currentTimeMillis())
                    val emgList = OwnerUpdatesApi.fetchEmergencyAlerts(10)
                    var maxEmg = lastEmgMs
                    emgList.filter { !it.resolved && it.createdAtMs > lastEmgMs && it.senderUid != uid }.forEach { al ->
                        postTrayAlert(
                            channelId = CH_WALKIE,
                            title = "🚨 EMERGENCY • ${al.senderName}",
                            body = al.message.ifBlank { "Emergency triggered by ${al.senderName}" },
                            route = "WALKIE",
                            badgeCount = 1,
                            id = ("emg_" + al.id).hashCode()
                        )
                        if (al.createdAtMs > maxEmg) maxEmg = al.createdAtMs
                    }
                    if (maxEmg > lastEmgMs) prefs.edit().putLong("last_emergency_ms_$uid", maxEmg).apply()
                }

                // 3A-3. Incoming Calls via Supabase call_sessions (rings even when app is closed!)
                runCatching {
                    val lastCallSeenMs = prefs.getLong("last_incoming_call_ms_$uid", System.currentTimeMillis() - 30_000L)
                    val incomingCalls = `in`.codebihin.messaging.data.CallEngineApi.fetchIncomingCalls(uid)
                    var maxCallMs = lastCallSeenMs
                    incomingCalls.forEach { cs ->
                        if (cs.createdAtMs > lastCallSeenMs && cs.callerUid != uid) {
                            postTrayAlert(
                                channelId = CH_WALKIE,
                                title = if (cs.isVideo) "📹 Incoming Video Call" else "📞 Incoming Voice Call",
                                body = "${cs.callerName} is calling you on CodeBihin. Tap to answer!",
                                route = "CALL",
                                callId = cs.callId,
                                peerUid = cs.callerUid,
                                peerName = cs.callerName,
                                isVideo = cs.isVideo,
                                badgeCount = 1,
                                id = ("call_" + cs.callId).hashCode()
                            )
                            if (cs.createdAtMs > maxCallMs) maxCallMs = cs.createdAtMs
                        }
                    }
                    if (maxCallMs > lastCallSeenMs) prefs.edit().putLong("last_incoming_call_ms_$uid", maxCallMs).apply()
                }

                // 3B. Owner-sent notifications via Supabase (EXACT SAME reliable closed-app logic as Walkie-Talkie!)
                var notifiedReleaseVersions = emptySet<String>()
                runCatching {
                    val ownerList = OwnerUpdatesApi.fetchOwnerNotifications(30)
                        .filter { it.targetType == "ALL" || it.targetUid == uid }
                    OwnerUpdatesApi.emitNotifications(ownerList)

                    val seen = prefs.getStringSet("seen_notif_$uid", emptySet())?.toMutableSet() ?: mutableSetOf()
                    val lastNotifMs = prefs.getLong("last_owner_notif_ms_$uid", 0L)
                    var maxNotifMs = lastNotifMs
                    var dirty = false
                    val newVersions = mutableSetOf<String>()

                    if (!seededOwnerNotifs) {
                        ownerList.forEach { n ->
                            seen.add(n.id)
                            if (n.sentAtMs > maxNotifMs) maxNotifMs = n.sentAtMs
                        }
                        seededOwnerNotifs = true
                        prefs.edit()
                            .putBoolean("supa_notif_seeded_$uid", true)
                            .putStringSet("seen_notif_$uid", seen.toList().takeLast(200).toSet())
                            .putLong("last_owner_notif_ms_$uid", maxNotifMs)
                            .apply()
                    } else {
                        // Process oldest -> newest so order in notification bar matches send order
                        ownerList.sortedBy { it.sentAtMs }.forEach { n ->
                            if (n.id !in seen && n.id !in dismissedNotifs && n.sentAtMs >= lastNotifMs - 5_000L) {
                                postTrayAlert(
                                    channelId = if (n.kind == "EMERGENCY") CH_WALKIE else CH_MESSAGES,
                                    title = n.title.ifBlank { "CodeBihin Alert" },
                                    body = n.body.ifBlank { "Tap to view notification" },
                                    route = if (n.kind == "EMERGENCY") "WALKIE" else "NOTIFICATIONS",
                                    badgeCount = 1,
                                    id = n.id.hashCode()
                                )
                                if (n.releaseVersion.isNotBlank()) newVersions.add(n.releaseVersion)
                                seen.add(n.id)
                                if (n.sentAtMs > maxNotifMs) maxNotifMs = n.sentAtMs
                                dirty = true
                            }
                        }
                        if (dirty) {
                            prefs.edit()
                                .putStringSet("seen_notif_$uid", seen.toList().takeLast(200).toSet())
                                .putLong("last_owner_notif_ms_$uid", maxNotifMs)
                                .apply()
                        }
                    }
                    notifiedReleaseVersions = newVersions
                }

                // 3C. Live OTA app updates / releases (applies CB-LUCS theme/flags/nav & CB-DIB screens without reinstall!)
                runCatching {
                    val latest = OwnerUpdatesApi.fetchLatestRelease()
                    if (latest != null) {
                        val lastSeq = prefs.getLong("last_release_seq_$uid", 0L)
                        if (!seededRelease || latest.releaseSeq > lastSeq) {
                            // Apply validated declarative JSON snapshots silently over internet (ZERO uninstall/reinstall)
                            if (latest.configSnapshotJson.isNotBlank() && latest.configSnapshotJson != "{}") {
                                LiveUiConfig.applyJsonSnapshot(this@CodeBihinSyncService, latest.configSnapshotJson, uid)
                            }
                            if (latest.screensSnapshotJson.isNotBlank() && latest.screensSnapshotJson != "[]") {
                                DynamicUiEngine.applyJsonArraySnapshot(this@CodeBihinSyncService, latest.screensSnapshotJson)
                            }
                            OwnerUpdatesApi.saveCachedRelease(this@CodeBihinSyncService, latest)

                            // Post fallback tray alert if Owner pushed a release without a matching notification row
                            if (seededRelease && latest.releaseSeq > lastSeq && latest.versionLabel !in notifiedReleaseVersions) {
                                val partsStr = if (latest.changedParts.isNotEmpty()) {
                                    "Parts: ${latest.changedParts.joinToString(", ")}"
                                } else latest.changeSummary
                                val suffix = if (latest.apkUrl.isNotBlank() && latest.apkVersionCode > BuildConfig.VERSION_CODE) {
                                    " Tap to update in place (no uninstall)."
                                } else {
                                    " Applied live over internet — no reinstall needed!"
                                }
                                postTrayAlert(
                                    channelId = CH_MESSAGES,
                                    title = "CodeBihin Updated • ${latest.versionLabel} (${latest.changesCount} ${if (latest.changesCount == 1) "change" else "changes"})",
                                    body = (partsStr.ifBlank { "Live improvements applied." } + suffix).take(400),
                                    route = "NOTIFICATIONS",
                                    id = ("rel_" + latest.id).hashCode()
                                )
                            }
                            seededRelease = true
                            prefs.edit()
                                .putBoolean("supa_rel_seeded_$uid", true)
                                .putLong("last_release_seq_$uid", latest.releaseSeq)
                                .apply()
                        }
                    } else if (!seededRelease) {
                        seededRelease = true
                        prefs.edit().putBoolean("supa_rel_seeded_$uid", true).apply()
                    }
                }

                // 3D. Report APK version + device heartbeat AND sync internal_map location
                // Checks BOTH Supabase platform_flags (primary, reliable like Walkie-Talkie) AND Firestore systemSettings/global!
                val nowLocMs = System.currentTimeMillis()
                val lastLocSyncMs = prefs.getLong("last_internal_loc_ms_$uid", 0L)
                if (nowLocMs - lastLocSyncMs >= 30_000L) {
                    prefs.edit().putLong("last_internal_loc_ms_$uid", nowLocMs).apply()
                    val authUser = FirebaseAuth.getInstance().currentUser
                    val displayName = authUser?.displayName?.takeIf { it.isNotBlank() }
                        ?: authUser?.email?.takeIf { it.isNotBlank() }
                        ?: uid
                    val email = authUser?.email.orEmpty()
                    val (locPermStatus, locPermErr) = LocationTrackerHelper.getLocationStatus(this@CodeBihinSyncService)
                    var finalLocErr = locPermErr
                    runCatching {
                        val flags = OwnerUpdatesApi.fetchPlatformFlags()
                        if (flags != null) OwnerUpdatesApi.emitPlatformFlags(flags)
                        val trackingOn = flags?.internalLocationTracking ?: runCatching {
                            val sysSnap = com.google.android.gms.tasks.Tasks.await(
                                db.collection("systemSettings").document("global").get()
                            )
                            sysSnap.getBoolean("internalLocationTracking") ?: false
                        }.getOrDefault(false)
                        if (trackingOn) {
                            finalLocErr = LocationTrackerHelper.syncInternalMap(this@CodeBihinSyncService, uid, displayName)
                        }
                    }.onFailure { err ->
                        finalLocErr = err.localizedMessage?.take(160) ?: "Location sync failed"
                    }
                    runCatching {
                        OwnerUpdatesApi.reportDeviceHeartbeat(
                            userId = uid,
                            displayName = displayName,
                            email = email,
                            online = true,
                            locationStatus = locPermStatus,
                            locationError = finalLocErr
                        )
                    }
                }

                delay(5000L)
            }
        }
    }

    private fun postTrayAlert(
        channelId: String,
        title: String,
        body: String,
        route: String,
        convId: String = "",
        callId: String = "",
        peerUid: String = "",
        peerName: String = "",
        isVideo: Boolean = false,
        badgeCount: Int = 1,
        id: Int
    ) {
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) return
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_route", route)
            if (convId.isNotBlank()) putExtra("conv_id", convId)
            if (callId.isNotBlank()) putExtra("call_id", callId)
            if (peerUid.isNotBlank()) putExtra("peer_uid", peerUid)
            if (peerName.isNotBlank()) putExtra("peer_name", peerName)
            putExtra("is_video", isVideo)
        }
        val pi = PendingIntent.getActivity(
            this,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val built = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(if (channelId == CH_WALKIE) NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setNumber(badgeCount.coerceAtMost(99))
            .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
            .setContentIntent(pi)
            .build()
        runCatching {
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(id, built)
        }
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val sync = NotificationChannel(CH_SYNC, "Background Live Sync", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
                description = "Keeps notifications and Walkie-Talkie alerts active when minimized"
            }
            val msg = NotificationChannel(CH_MESSAGES, "CodeBihin Messages & Alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                setShowBadge(true)
            }
            val walkie = NotificationChannel(CH_WALKIE, "Walkie-Talkie Push-to-Talk", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                setShowBadge(true)
            }
            nm.createNotificationChannels(listOf(sync, msg, walkie))
        }
    }

    private fun detachListeners() {
        notifReg?.remove(); notifReg = null
        convReg?.remove(); convReg = null
        pollJob?.cancel(); pollJob = null
    }

    override fun onDestroy() {
        detachListeners()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val PREFS = "codebihin_sync_seen"
        private const val FG_ID = 9001
        private const val CH_SYNC = "codebihin_sync"
        private const val CH_MESSAGES = "codebihin_messages"
        private const val CH_WALKIE = "codebihin_walkie"
        const val ACTION_STOP = "in.codebihin.messaging.STOP_SYNC"

        fun startSafe(context: Context) {
            val enabled = context.getSharedPreferences("codebihin_state", Context.MODE_PRIVATE)
                .getBoolean("bg_sync_enabled", true)
            if (!enabled || FirebaseAuth.getInstance().currentUser == null) return
            runCatching {
                val i = Intent(context, CodeBihinSyncService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(i)
                } else {
                    context.startService(i)
                }
            }
        }

        fun stopSafe(context: Context) {
            runCatching {
                context.stopService(Intent(context, CodeBihinSyncService::class.java))
            }
        }
    }
}
