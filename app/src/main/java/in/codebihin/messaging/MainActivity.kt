package `in`.codebihin.messaging

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import `in`.codebihin.messaging.data.*
import `in`.codebihin.messaging.ui.components.LoadingScreen
import `in`.codebihin.messaging.ui.screens.*
import `in`.codebihin.messaging.ui.theme.CodeBihinTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Result read dynamically from NotificationManagerCompat */ }

    private val multiPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { /* Results checked dynamically */ }

    private val pendingNavIntent = mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createMessageNotificationChannel()
        pendingNavIntent.value = intent

        setContent {
            val liveCfgState = remember { mutableStateOf(LiveUiConfig.loadCache(this)) }
            val serviceLiveCfg by LiveUiConfig.liveConfigFlow.collectAsState()
            LaunchedEffect(serviceLiveCfg) {
                serviceLiveCfg?.let { liveCfgState.value = it }
            }
            DisposableEffect(Unit) {
                val reg = LiveUiConfig.listenActive(
                    context = this@MainActivity,
                    currentUidProvider = { CodeBihinRepository.currentUser?.uid.orEmpty() },
                    onConfig = { liveCfgState.value = it }
                )
                onDispose { reg.remove() }
            }
            val activeUi = liveCfgState.value
            CodeBihinTheme(
                livePrimary = activeUi.primaryColor,
                liveSecondary = activeUi.secondaryColor,
                cardRadiusDp = activeUi.cardRadiusDp
            ) {
                CodeBihinApp(
                    liveConfig = activeUi,
                    navIntent = pendingNavIntent.value,
                    onConsumeNavIntent = { pendingNavIntent.value = null },
                    onRequestSystemNotifications = ::requestNotificationPermission,
                    onRequestPermissions = { perms -> multiPermissionLauncher.launch(perms) },
                    onMailSupport = ::openSupportEmailIntent,
                    onPostLocalNotification = ::showLocalOwnerNotification,
                    onInstallApkUpdate = ::downloadAndInstallApk,
                    onInstallRelease = ::installSmartReleaseUpdate
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingNavIntent.value = intent
    }

    override fun onStart() {
        super.onStart()
        if (CodeBihinRepository.currentUser != null) {
            CoroutineScope(Dispatchers.IO).launch { CodeBihinRepository.setPresence(true) }
            CodeBihinSyncService.startSafe(this)
        }
    }

    override fun onStop() {
        super.onStop()
        if (CodeBihinRepository.currentUser != null) {
            CoroutineScope(Dispatchers.IO).launch { CodeBihinRepository.setPresence(false) }
        }
    }

    companion object {
        var hasShownSplashThisProcess: Boolean = false
    }

    private fun createMessageNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "codebihin_messages",
                "CodeBihin Messages & Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts for new messages, support replies, and owner notifications"
                enableVibration(true)
                setShowBadge(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            }
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(channel)
        }
    }

    private fun showLocalOwnerNotification(notif: OwnerNotification) {
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) return
        val openApp = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            notif.id.hashCode(),
            openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val priority = if (notif.priority.equals("high", ignoreCase = true)) {
            NotificationCompat.PRIORITY_HIGH
        } else {
            NotificationCompat.PRIORITY_DEFAULT
        }
        val built = NotificationCompat.Builder(this, "codebihin_messages")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(notif.title)
            .setContentText(notif.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notif.body))
            .setPriority(priority)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .notify(notif.id.hashCode(), built)
    }

    private fun requestNotificationPermission() {
        val enabled = NotificationManagerCompat.from(this).areNotificationsEnabled()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (!enabled) {
            startActivity(
                Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
            )
        }
    }

    private fun openSupportEmailIntent() {
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:${BuildConfig.SUPPORT_EMAIL}")
            putExtra(Intent.EXTRA_SUBJECT, "CodeBihin Account Support")
        }
        runCatching { startActivity(intent) }
    }

    private var apkDownloadId: Long = -1L
    private var apkReceiver: android.content.BroadcastReceiver? = null

    private fun downloadAndInstallApk(rawApkUrl: String, versionLabel: String) {
        val apkUrl = OwnerUpdatesApi.normalizeApkUrl(rawApkUrl)
        if (!apkUrl.startsWith("https://")) return
        if (apkUrl.contains("actions/runs/") && apkUrl.contains("/artifacts/")) {
            android.widget.Toast.makeText(
                this,
                "Opening GitHub Actions artifact page (unzip after download to install APK).",
                android.widget.Toast.LENGTH_LONG
            ).show()
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl))) }
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            android.widget.Toast.makeText(
                this,
                "Allow 'Install unknown apps' for CodeBihin, then tap Update again.",
                android.widget.Toast.LENGTH_LONG
            ).show()
            runCatching {
                startActivity(
                    Intent(
                        android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName")
                    )
                )
            }.onFailure {
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl))) }
            }
            return
        }
        runCatching {
            val safeVer = versionLabel.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "latest" }
            val fileName = "CodeBihin-$safeVer.apk"
            val downloadsDir = getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS)
            val targetFile = java.io.File(downloadsDir, fileName)
            if (targetFile.exists()) runCatching { targetFile.delete() }

            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as android.app.DownloadManager
            val req = android.app.DownloadManager.Request(Uri.parse(apkUrl))
                .setTitle("CodeBihin Update $versionLabel")
                .setDescription("Downloading in-place update (chats stay safe)…")
                .setMimeType("application/vnd.android.package-archive")
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)
                .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(this, android.os.Environment.DIRECTORY_DOWNLOADS, fileName)
            apkDownloadId = dm.enqueue(req)
            android.widget.Toast.makeText(this, "Downloading update $versionLabel…", android.widget.Toast.LENGTH_SHORT).show()

            apkReceiver?.let { runCatching { unregisterReceiver(it) } }
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    val id = intent.getLongExtra(android.app.DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
                    if (id == apkDownloadId) {
                        var statusOk = false
                        var failReason = ""
                        runCatching {
                            val cursor = dm.query(android.app.DownloadManager.Query().setFilterById(id))
                            cursor?.use {
                                if (it.moveToFirst()) {
                                    val st = it.getInt(it.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_STATUS))
                                    statusOk = (st == android.app.DownloadManager.STATUS_SUCCESSFUL)
                                    if (!statusOk) {
                                        val reason = it.getInt(it.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_REASON))
                                        failReason = "code $reason"
                                    }
                                }
                            }
                        }
                        val file = java.io.File(downloadsDir, fileName)
                        if (statusOk && file.exists() && file.length() > 100_000L) {
                            val contentUri = androidx.core.content.FileProvider.getUriForFile(
                                ctx,
                                "$packageName.fileprovider",
                                file
                            )
                            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(contentUri, "application/vnd.android.package-archive")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching { startActivity(installIntent) }
                                .onFailure { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl))) } }
                        } else {
                            val msg = if (!statusOk) {
                                "Download failed ($failReason). Opening download link in browser…"
                            } else {
                                "Link did not return a valid APK file. Opening in browser…"
                            }
                            android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_LONG).show()
                            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl))) }
                        }
                        runCatching { unregisterReceiver(this) }
                        apkReceiver = null
                    }
                }
            }
            apkReceiver = receiver
            androidx.core.content.ContextCompat.registerReceiver(
                this,
                receiver,
                android.content.IntentFilter(android.app.DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                androidx.core.content.ContextCompat.RECEIVER_EXPORTED
            )
        }.onFailure {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl))) }
        }
    }

    private fun openApkInstaller(file: java.io.File, fallbackUrl: String) {
        val contentUri = androidx.core.content.FileProvider.getUriForFile(
            this,
            "$packageName.fileprovider",
            file
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { startActivity(installIntent) }
            .onFailure {
                if (fallbackUrl.startsWith("https://")) {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl))) }
                }
            }
    }

    private fun installSmartReleaseUpdate(release: `in`.codebihin.messaging.data.AppReleaseInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            android.widget.Toast.makeText(
                this,
                "Allow 'Install unknown apps' for CodeBihin, then tap Update again.",
                android.widget.Toast.LENGTH_LONG
            ).show()
            runCatching {
                startActivity(
                    Intent(
                        android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName")
                    )
                )
            }
            return
        }
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
            val matched = runCatching {
                `in`.codebihin.messaging.data.DeltaApkUpdater.findMatchingPatch(this@MainActivity, release)
            }.getOrNull()
            if (matched != null) {
                runCatching {
                    `in`.codebihin.messaging.data.DeltaApkUpdater.downloadAndApplyDelta(this@MainActivity, release, matched)
                }.onSuccess { apkFile ->
                    openApkInstaller(apkFile, release.apkUrl)
                }.onFailure { err ->
                    android.widget.Toast.makeText(
                        this@MainActivity,
                        "Delta patch unavailable (${err.localizedMessage?.take(60)}). Downloading full APK…",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                    downloadAndInstallApk(release.apkUrl, release.versionLabel)
                }
            } else {
                downloadAndInstallApk(release.apkUrl, release.versionLabel)
            }
        }
    }

    override fun onDestroy() {
        apkReceiver?.let { runCatching { unregisterReceiver(it) } }
        apkReceiver = null
        super.onDestroy()
    }
}

@Composable
private fun CodeBihinApp(
    liveConfig: LiveUiConfig = LiveUiConfig(),
    navIntent: Intent? = null,
    onConsumeNavIntent: () -> Unit = {},
    onRequestSystemNotifications: () -> Unit,
    onRequestPermissions: (Array<String>) -> Unit = {},
    onMailSupport: () -> Unit,
    onPostLocalNotification: (OwnerNotification) -> Unit,
    onInstallApkUpdate: (String, String) -> Unit = { _, _ -> },
    onInstallRelease: ((AppReleaseInfo) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("codebihin_state", Context.MODE_PRIVATE) }

    val isOnline by remember(context) { NetworkMonitor.observeOnline(context) }.collectAsState(initial = true)
    var dynamicScreens by remember(context) { mutableStateOf(DynamicUiEngine.loadCache(context)) }
    val serviceDynamicScreens by DynamicUiEngine.liveScreensFlow.collectAsState()
    LaunchedEffect(serviceDynamicScreens) {
        serviceDynamicScreens?.let { dynamicScreens = it }
    }
    var permissionsDone by remember { mutableStateOf(prefs.getBoolean("permissions_prompted_v1", false)) }
    var showSplash by remember { mutableStateOf(!MainActivity.hasShownSplashThisProcess) }
    var firebaseUser by remember { mutableStateOf(CodeBihinRepository.currentUser) }
    var profile by remember { mutableStateOf<UserProfile?>(null) }
    var profileLoaded by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(SystemSettings()) }
    var showPreAuthPrivacy by remember { mutableStateOf(false) }

    // Persisted status screen when auto-logged out due to SUSPENDED or BLOCKED
    var forcedStatusScreen by remember {
        mutableStateOf(prefs.getString("forced_status", "") ?: "")
    }
    var forcedStatusReason by remember {
        mutableStateOf(prefs.getString("forced_reason", "") ?: "")
    }

    fun clearForcedStatus() {
        forcedStatusScreen = ""
        forcedStatusReason = ""
        prefs.edit().remove("forced_status").remove("forced_reason").apply()
    }

    LaunchedEffect(Unit) {
        if (!MainActivity.hasShownSplashThisProcess) {
            delay(500)
            MainActivity.hasShownSplashThisProcess = true
        }
        showSplash = false
    }

    DisposableEffect(Unit) {
        val authListener = CodeBihinRepository.observeAuthState { user ->
            firebaseUser = user
            if (user == null) {
                profile = null
                profileLoaded = false
            } else {
                // Clear previous cached screen briefly until fresh Firestore profile loads
                CodeBihinRepository.syncDeviceToken()
            }
        }
        val settingsListener = CodeBihinRepository.listenSystemSettings { settings = it }
        val dibListener = DynamicUiEngine.listenPublishedScreens(context) { dynamicScreens = it }
        onDispose {
            CodeBihinRepository.removeAuthListener(authListener)
            settingsListener.remove()
            dibListener.remove()
        }
    }

    DisposableEffect(firebaseUser?.uid) {
        val uid = firebaseUser?.uid
        if (uid == null) {
            onDispose { }
        } else {
            val reg = CodeBihinRepository.listenUserProfile(uid) { updated ->
                profile = updated
                profileLoaded = true

                // Instant auto-logout when owner Suspends, Blocks, or Force-Logouts an active session!
                if (updated != null) {
                    when {
                        updated.accountStatus == AccountStatus.BLOCKED || updated.disabled -> {
                            val r = updated.blockReason
                            prefs.edit().putString("forced_status", "BLOCKED").putString("forced_reason", r).apply()
                            forcedStatusScreen = "BLOCKED"
                            forcedStatusReason = r
                            CodeBihinRepository.signOut()
                        }
                        updated.accountStatus == AccountStatus.SUSPENDED -> {
                            val r = updated.suspendReason
                            prefs.edit().putString("forced_status", "SUSPENDED").putString("forced_reason", r).apply()
                            forcedStatusScreen = "SUSPENDED"
                            forcedStatusReason = r
                            CodeBihinRepository.signOut()
                        }
                        updated.forceLogout -> {
                            scope.launch {
                                CodeBihinRepository.clearForceLogoutFlag(uid)
                                CodeBihinRepository.signOut()
                            }
                        }
                        else -> {
                            if (forcedStatusScreen.isNotEmpty()) clearForcedStatus()
                        }
                    }
                }
            }
            onDispose { reg.remove() }
        }
    }

    if (showSplash) {
        SplashScreen()
        return
    }

    if (!permissionsDone) {
        PermissionsSetupScreen(
            darkTheme = false,
            onRequestPermissions = onRequestPermissions,
            onContinue = {
                prefs.edit().putBoolean("permissions_prompted_v1", true).apply()
                permissionsDone = true
            },
            onSkip = {
                prefs.edit().putBoolean("permissions_prompted_v1", true).apply()
                permissionsDone = true
            }
        )
        return
    }

    val signOutAction: () -> Unit = {
        clearForcedStatus()
        CodeBihinSyncService.stopSafe(context)
        context.getSharedPreferences("codebihin_nav_state", Context.MODE_PRIVATE).edit().clear().apply()
        CodeBihinRepository.signOut()
    }

    // Owner-controlled Screenshot & Screen-Recording Protection (FLAG_SECURE)
    LaunchedEffect(settings.screenshotProtection) {
        val win = (context as? android.app.Activity)?.window ?: return@LaunchedEffect
        if (settings.screenshotProtection) {
            win.setFlags(
                android.view.WindowManager.LayoutParams.FLAG_SECURE,
                android.view.WindowManager.LayoutParams.FLAG_SECURE
            )
        } else {
            win.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    // Verify Owner privilege via server-issued custom claim (with admins/{uid} fallback)
    var isOwner by remember(firebaseUser?.uid) { mutableStateOf(false) }
    LaunchedEffect(firebaseUser?.uid) {
        val u = firebaseUser
        if (u == null) {
            isOwner = false
            return@LaunchedEffect
        }
        var ownerClaim = false
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching {
                val tok = com.google.android.gms.tasks.Tasks.await(u.getIdToken(false))
                ownerClaim = (tok.claims["owner"] == true)
            }
            if (!ownerClaim) {
                runCatching {
                    val adm = com.google.android.gms.tasks.Tasks.await(
                        com.google.firebase.firestore.FirebaseFirestore.getInstance()
                            .collection("admins").document(u.uid).get()
                    )
                    ownerClaim = adm.exists() && (adm.getBoolean("active") != false) && adm.getString("role") == "owner"
                }
            }
        }
        isOwner = ownerClaim
    }

    // Fetch latest PUBLISHED release early so Mandatory Update freeze gate works immediately after login
    val serviceRelEarly by OwnerUpdatesApi.latestReleaseFlow.collectAsState()
    var cachedRelEarly by remember(context) { mutableStateOf(OwnerUpdatesApi.loadCachedRelease(context)) }
    LaunchedEffect(firebaseUser?.uid) {
        if (firebaseUser != null) {
            runCatching {
                val rel = OwnerUpdatesApi.fetchLatestRelease()
                if (rel != null) {
                    OwnerUpdatesApi.saveCachedRelease(context, rel)
                    cachedRelEarly = rel
                }
            }
        }
    }
    val activeReleaseEarly = serviceRelEarly ?: cachedRelEarly

    // If auto-logged out due to SUSPENDED or BLOCKED, show exact status screen even when signed out.
    // Note: Login screen stays accessible during Maintenance Mode so the Owner can sign in and manage the app!
    val user = firebaseUser
    if (user == null) {
        when (forcedStatusScreen) {
            "BLOCKED" -> {
                BlockedAccountScreen(
                    reason = forcedStatusReason,
                    onContactMail = onMailSupport,
                    onSignOut = { clearForcedStatus() }
                )
                return
            }
            "SUSPENDED" -> {
                SuspendedAccountScreen(
                    reason = forcedStatusReason,
                    onContactMail = onMailSupport,
                    onSignOut = { clearForcedStatus() }
                )
                return
            }
        }
        if (showPreAuthPrivacy) {
            BackHandler { showPreAuthPrivacy = false }
            PrivacyPolicyScreen(onBack = { showPreAuthPrivacy = false })
        } else {
            AuthScreen(onOpenPrivacyPolicy = { showPreAuthPrivacy = true })
        }
        return
    }

    // Maintenance Mode gate AFTER login: regular users are locked out, verified OWNER bypasses it!
    if ((settings.maintenanceMode || liveConfig.maintenanceMode) && !isOwner) {
        MaintenanceScreen(
            message = if (liveConfig.maintenanceMode) liveConfig.maintenanceMessage else settings.maintenanceMessage,
            showSignOut = true,
            onSignOut = signOutAction
        )
        return
    }

    // Mandatory Update Hard-Freeze Gate: locks regular users until updated APK is installed!
    val mustMandatoryUpdate = activeReleaseEarly != null &&
        activeReleaseEarly.mandatory &&
        activeReleaseEarly.apkUrl.startsWith("https://") &&
        activeReleaseEarly.apkVersionCode > BuildConfig.VERSION_CODE
    if (mustMandatoryUpdate && !isOwner) {
        val rel = activeReleaseEarly!!
        var mandPatch by remember(rel.id) { mutableStateOf<`in`.codebihin.messaging.data.DeltaPatchInfo?>(null) }
        LaunchedEffect(rel.id, rel.patches) {
            mandPatch = runCatching { `in`.codebihin.messaging.data.DeltaApkUpdater.findMatchingPatch(context, rel) }.getOrNull()
        }
        val deltaNote = if (mandPatch != null) {
            "⚡ File-Based Patch Ready: ${`in`.codebihin.messaging.data.DeltaApkUpdater.formatBytes(mandPatch!!.patchSizeBytes)} (${String.format("%.0f", mandPatch!!.savedPct)}% smaller than full APK)"
        } else if (rel.changedFiles.isNotEmpty()) {
            "${rel.changedFiles.size} file(s) changed • ${rel.unchangedEntriesCount} unchanged"
        } else ""
        MandatoryUpdateScreen(
            currentVersion = BuildConfig.VERSION_NAME,
            currentCode = BuildConfig.VERSION_CODE,
            requiredVersion = rel.versionLabel,
            requiredCode = rel.apkVersionCode,
            summary = rel.changeSummary,
            changedParts = rel.changedParts,
            deltaNote = deltaNote,
            onUpdateNow = {
                if (onInstallRelease != null) onInstallRelease(rel)
                else onInstallApkUpdate(rel.apkUrl, rel.versionLabel)
            },
            onSignOut = signOutAction
        )
        return
    }

    if (!profileLoaded) {
        LoadingScreen("Loading your account…")
        return
    }

    val currentEmail = user.email.orEmpty()
    val isGoogleProvider = user.providerData.any { it.providerId == "google.com" }
    if (!isGoogleProvider && !user.isEmailVerified) {
        EmailVerificationScreen(
            email = currentEmail,
            onVerified = { scope.launch { firebaseUser = CodeBihinRepository.reloadUser() } },
            onSignOut = signOutAction
        )
        return
    }

    val currentProfile = profile
    if (currentProfile == null || currentProfile.phoneE164Masked.isBlank()) {
        MobileVerificationScreen(
            initialName = currentProfile?.displayName.orEmpty().ifBlank { user.displayName.orEmpty() },
            email = currentEmail,
            onCompleted = { /* Firestore listener transitions automatically */ },
            onSignOut = signOutAction
        )
        return
    }

    when (currentProfile.accountStatus) {
        AccountStatus.BLOCKED -> {
            BlockedAccountScreen(
                reason = currentProfile.blockReason,
                onContactMail = onMailSupport,
                onSignOut = signOutAction
            )
            return
        }
        AccountStatus.SUSPENDED -> {
            SuspendedAccountScreen(
                reason = currentProfile.suspendReason,
                onContactMail = onMailSupport,
                onSignOut = signOutAction
            )
            return
        }
        AccountStatus.REJECTED -> {
            RejectedAccountScreen(
                reason = currentProfile.rejectionReason,
                onContactMail = onMailSupport,
                onSignOut = signOutAction
            )
            return
        }
        AccountStatus.PENDING_APPROVAL -> {
            ApprovalPendingScreen(
                email = currentProfile.email,
                phoneMasked = currentProfile.phoneE164Masked,
                onSignOut = signOutAction
            )
            return
        }
        AccountStatus.APPROVED -> Unit
    }

    // Approved user navigation stack + EXACT screen resume ("hard logic")
    val navPrefs = remember { context.getSharedPreferences("codebihin_nav_state", Context.MODE_PRIVATE) }
    var destination by remember { mutableStateOf(loadLastDestination(navPrefs)) }
    LaunchedEffect(destination) {
        saveLastDestination(navPrefs, destination)
    }
    LaunchedEffect(currentProfile.uid) {
        CodeBihinSyncService.startSafe(context)
    }
    LaunchedEffect(navIntent) {
        val route = navIntent?.getStringExtra("open_route") ?: return@LaunchedEffect
        when (route) {
            "WALKIE" -> destination = AppDestination.WalkieTalkie
            "NOTIFICATIONS" -> destination = AppDestination.Notifications
            "LOCATIONS" -> destination = AppDestination.SharedLocations
            "CALL" -> {
                val callId = navIntent.getStringExtra("call_id").orEmpty()
                val pUid = navIntent.getStringExtra("peer_uid").orEmpty()
                val pName = navIntent.getStringExtra("peer_name").orEmpty().ifBlank { "CodeBihin User" }
                val isVid = navIntent.getBooleanExtra("is_video", false)
                if (callId.isNotBlank()) {
                    destination = AppDestination.ActiveCall(callId, pUid, pName, isVid, isIncoming = true)
                }
            }
            "CONVERSATION" -> {
                val cid = navIntent.getStringExtra("conv_id").orEmpty()
                val pUid = navIntent.getStringExtra("peer_uid").orEmpty()
                val pName = navIntent.getStringExtra("peer_name").orEmpty().ifBlank { "Chat" }
                if (cid.isNotBlank() && pUid.isNotBlank()) {
                    destination = AppDestination.Conversation(cid, pUid, pName)
                }
            }
        }
        onConsumeNavIntent()
    }
    var conversations by remember { mutableStateOf<List<ConversationItem>>(emptyList()) }
    var groups by remember { mutableStateOf<List<GroupItem>>(emptyList()) }
    val groupRepo = remember { GroupRepository() }
    var incomingCall by remember { mutableStateOf<CodeBihinRepository.IncomingCall?>(null) }
    var convLoading by remember { mutableStateOf(true) }
    var convError by remember { mutableStateOf("") }
    var blockedUsers by remember { mutableStateOf<List<BlockedUserRecord>>(emptyList()) }
    var tickets by remember { mutableStateOf<List<SupportTicket>>(emptyList()) }
    var activeReplies by remember { mutableStateOf<List<TicketReply>>(emptyList()) }
    var driveInfo by remember { mutableStateOf(DriveConnectionInfo()) }
    var backups by remember { mutableStateOf<List<BackupRecord>>(emptyList()) }
    var ownerNotifications by remember { mutableStateOf<List<OwnerNotification>>(emptyList()) }
    val supaNotifications by OwnerUpdatesApi.ownerNotificationsFlow.collectAsState()
    val serviceLatestRelease by OwnerUpdatesApi.latestReleaseFlow.collectAsState()
    val liveFlags by OwnerUpdatesApi.platformFlagsFlow.collectAsState()
    var latestRelease by remember(context) { mutableStateOf(OwnerUpdatesApi.loadCachedRelease(context)) }
    LaunchedEffect(serviceLatestRelease) {
        if (serviceLatestRelease != null) latestRelease = serviceLatestRelease
    }
    val mergedNotifications = remember(ownerNotifications, supaNotifications, currentProfile.uid) {
        val supaFiltered = supaNotifications.filter { it.targetType == "ALL" || it.targetUid == currentProfile.uid }
        (supaFiltered + ownerNotifications).distinctBy { it.id }.sortedByDescending { it.sentAtMs }
    }
    val effectiveLocationTracking = settings.internalLocationTracking || (liveFlags?.internalLocationTracking == true)
    var locPromptDismissed by remember(currentProfile.uid) { mutableStateOf(false) }
    var locTick by remember { mutableStateOf(0) }
    val locState = remember(locTick, effectiveLocationTracking) {
        LocationTrackerHelper.getLocationStatus(context)
    }

    val fgLocLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) {
        locTick++
        scope.launch {
            val (st, err) = LocationTrackerHelper.getLocationStatus(context)
            var finalErr = err
            if (effectiveLocationTracking && (st == "ALL_TIME" || st == "WHILE_USING")) {
                finalErr = runCatching {
                    LocationTrackerHelper.syncInternalMap(
                        context = context,
                        uid = currentProfile.uid,
                        displayName = currentProfile.displayName.ifBlank { currentProfile.email }
                    )
                }.getOrElse { it.localizedMessage.orEmpty() }
            }
            runCatching {
                OwnerUpdatesApi.reportDeviceHeartbeat(
                    userId = currentProfile.uid,
                    displayName = currentProfile.displayName.ifBlank { currentProfile.email },
                    email = currentProfile.email,
                    online = true,
                    locationStatus = st,
                    locationError = finalErr
                )
            }
        }
    }

    LaunchedEffect(currentProfile.uid) {
        runCatching {
            val fl = OwnerUpdatesApi.fetchPlatformFlags()
            if (fl != null) OwnerUpdatesApi.emitPlatformFlags(fl)
        }
        runCatching {
            val fetched = OwnerUpdatesApi.fetchOwnerNotifications(40)
                .filter { it.targetType == "ALL" || it.targetUid == currentProfile.uid }
            if (fetched.isNotEmpty()) OwnerUpdatesApi.emitNotifications(fetched)
        }
        runCatching {
            val rel = OwnerUpdatesApi.fetchLatestRelease()
            if (rel != null) {
                OwnerUpdatesApi.saveCachedRelease(context, rel)
                latestRelease = rel
                if (rel.configSnapshotJson.isNotBlank() && rel.configSnapshotJson != "{}") {
                    LiveUiConfig.applyJsonSnapshot(context, rel.configSnapshotJson, currentProfile.uid)
                }
                if (rel.screensSnapshotJson.isNotBlank() && rel.screensSnapshotJson != "[]") {
                    DynamicUiEngine.applyJsonArraySnapshot(context, rel.screensSnapshotJson)
                }
            }
        }
    }

    fun refreshConversations() {
        scope.launch {
            convLoading = true
            runCatching { CodeBihinRepository.listConversations() }
                .onSuccess {
                    conversations = it
                    convError = ""
                }
                .onFailure {
                    convError = it.localizedMessage ?: "Could not load conversations."
                }
            runCatching { groupRepo.listMyGroups() }
                .onSuccess { groups = it }
            convLoading = false
        }
    }

    var prevOnline by remember { mutableStateOf(isOnline) }
    LaunchedEffect(currentProfile.uid) {
        refreshConversations()
        CodeBihinRepository.setPresence(true)
        val (st, err) = LocationTrackerHelper.getLocationStatus(context)
        runCatching {
            OwnerUpdatesApi.reportDeviceHeartbeat(
                userId = currentProfile.uid,
                displayName = currentProfile.displayName.ifBlank { currentProfile.email },
                email = currentProfile.email,
                online = true,
                locationStatus = st,
                locationError = err
            )
        }
        // Reliable Supabase incoming call polling (zero Firestore permission failures!)
        while (true) {
            runCatching {
                val calls = `in`.codebihin.messaging.data.CallEngineApi.fetchIncomingCalls(currentProfile.uid)
                val first = calls.firstOrNull { it.callerUid != currentProfile.uid }
                if (first != null && destination !is AppDestination.ActiveCall) {
                    destination = AppDestination.ActiveCall(
                        callId = first.callId,
                        peerUid = first.callerUid,
                        peerName = first.callerName,
                        isVideo = first.isVideo,
                        isIncoming = true
                    )
                }
            }
            delay(2000L)
        }
    }
    LaunchedEffect(currentProfile.uid, effectiveLocationTracking, locTick) {
        if (effectiveLocationTracking) {
            while (true) {
                val (st, err) = LocationTrackerHelper.getLocationStatus(context)
                val syncErr = runCatching {
                    LocationTrackerHelper.syncInternalMap(
                        context = context,
                        uid = currentProfile.uid,
                        displayName = currentProfile.displayName.ifBlank { currentProfile.email }
                    )
                }.getOrElse { it.localizedMessage ?: err }
                runCatching {
                    OwnerUpdatesApi.reportDeviceHeartbeat(
                        userId = currentProfile.uid,
                        displayName = currentProfile.displayName.ifBlank { currentProfile.email },
                        email = currentProfile.email,
                        online = true,
                        locationStatus = st,
                        locationError = syncErr
                    )
                }
                delay(30_000L)
            }
        }
    }

    if (effectiveLocationTracking && !locPromptDismissed && locState.first != "ALL_TIME" && destination == AppDestination.Chats) {
        val statusCode = locState.first
        AlertDialog(
            onDismissRequest = { locPromptDismissed = true },
            title = {
                Text(
                    when (statusCode) {
                        "DENIED" -> "Allow Location Sharing"
                        "GPS_OFF" -> "Turn On Device GPS"
                        else -> "Enable Background Location"
                    }
                )
            },
            text = {
                Text(
                    when (statusCode) {
                        "DENIED" -> "CodeBihin Control Room location sharing is enabled. Please allow location access so your device appears accurately on the live system map."
                        "GPS_OFF" -> "Your device Location / GPS switch is currently OFF. Turn it on to share live coordinates with the CodeBihin system."
                        else -> "Location is currently set to 'While using the app'. Choose 'Allow all the time' in Settings so location updates keep syncing smoothly when minimized."
                    }
                )
            },
            confirmButton = {
                Button(onClick = {
                    locPromptDismissed = true
                    when (statusCode) {
                        "DENIED" -> fgLocLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                        "GPS_OFF" -> runCatching {
                            context.startActivity(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                        }
                        else -> runCatching {
                            context.startActivity(
                                Intent(
                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:${context.packageName}")
                                )
                            )
                        }
                    }
                }) {
                    Text(
                        when (statusCode) {
                            "DENIED" -> "Allow Location"
                            "GPS_OFF" -> "Open GPS Settings"
                            else -> "Open App Settings"
                        }
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { locPromptDismissed = true }) { Text("Later") }
            }
        )
    }
    LaunchedEffect(isOnline) {
        if (isOnline && !prevOnline) {
            refreshConversations()
            CodeBihinRepository.setPresence(true)
        }
        prevOnline = isOnline
    }

    DisposableEffect(currentProfile.uid) {
        val blockReg = CodeBihinRepository.listenBlockedUsers(currentProfile.uid) { blockedUsers = it }
        val ticketReg = CodeBihinRepository.listenSupportTickets(currentProfile.uid) { tickets = it }
        val driveReg = CodeBihinRepository.listenDriveConnection(currentProfile.uid) { driveInfo = it }
        val backupReg = CodeBihinRepository.listenBackupRecords(currentProfile.uid) { backups = it }
        val callReg = CodeBihinRepository.listenIncomingCalls(currentProfile.uid) { incoming ->
            incomingCall = incoming
            if (incoming != null && destination !is AppDestination.ActiveCall) {
                destination = AppDestination.ActiveCall(
                    callId = incoming.callId,
                    peerUid = incoming.callerUid,
                    peerName = incoming.callerName,
                    isVideo = incoming.isVideo,
                    isIncoming = true
                )
            }
        }
        val notifReg = CodeBihinRepository.listenOwnerNotifications(currentProfile.uid) { list ->
            ownerNotifications = list
            val syncPrefs = context.getSharedPreferences("codebihin_sync_seen", Context.MODE_PRIVATE)
            val seenKey = "seen_notif_${currentProfile.uid}"
            val seen = syncPrefs.getStringSet(seenKey, emptySet())?.toMutableSet() ?: mutableSetOf()
            var changed = false
            list.forEach { n ->
                if (n.id !in seen) {
                    if (currentProfile.notificationPreferences.accountStatus) {
                        onPostLocalNotification(n)
                    }
                    seen.add(n.id)
                    changed = true
                }
            }
            if (changed) syncPrefs.edit().putStringSet(seenKey, seen.toList().takeLast(200).toSet()).apply()
        }
        onDispose {
            blockReg.remove()
            ticketReg.remove()
            driveReg.remove()
            backupReg.remove()
            callReg.remove()
            notifReg.remove()
        }
    }

    val activeTicketId = (destination as? AppDestination.SupportThread)?.ticket?.ticketId
    DisposableEffect(activeTicketId) {
        if (activeTicketId == null) {
            activeReplies = emptyList()
            onDispose { }
        } else {
            val reg = CodeBihinRepository.listenTicketReplies(activeTicketId) { activeReplies = it }
            onDispose { reg.remove() }
        }
    }

    if (destination != AppDestination.Chats) {
        BackHandler {
            destination = when (destination) {
                is AppDestination.Conversation,
                AppDestination.Contacts,
                AppDestination.Notifications,
                AppDestination.Settings -> AppDestination.Chats
                is AppDestination.SupportThread -> AppDestination.SupportHistory
                AppDestination.Profile,
                AppDestination.BlockedUsers,
                AppDestination.NotificationSettings,
                AppDestination.CallSettings,
                AppDestination.ChatBackup,
                AppDestination.ContactUs,
                AppDestination.SupportHistory,
                AppDestination.PrivacyPolicy,
                AppDestination.About -> AppDestination.Settings
                is AppDestination.ActiveCall -> AppDestination.Chats
                AppDestination.CreateGroup,
                is AppDestination.GroupChat -> AppDestination.Chats
                is AppDestination.GroupInfo -> AppDestination.Chats
                is AppDestination.DynamicPage -> AppDestination.Chats
                AppDestination.Status -> AppDestination.Chats
                AppDestination.WalkieTalkie -> AppDestination.Chats
                AppDestination.OwnerControl -> AppDestination.Chats
                AppDestination.SharedLocations -> AppDestination.Chats
                AppDestination.Chats -> AppDestination.Chats
            }
        }
    }

    when (val dest = destination) {
        AppDestination.Chats -> MainDashboardScreen(
            conversations = conversations,
            groups = groups,
            loading = convLoading,
            errorMessage = convError,
            messagingEnabled = settings.messagingEnabled,
            appNotice = if (settings.maintenanceMode && isOwner) {
                "🛠 Maintenance Mode ON (Owner Bypass Active) — regular users are locked out."
            } else if (liveConfig.bannerEnabled && liveConfig.appNotice.isNotBlank()) {
                liveConfig.appNotice
            } else settings.appNotice,
            liveConfig = liveConfig,
            dynamicScreens = dynamicScreens,
            isOnline = isOnline,
            isOwner = isOwner,
            maintenanceActive = settings.maintenanceMode || liveConfig.maintenanceMode,
            notificationCount = mergedNotifications.size,
            onRefresh = ::refreshConversations,
            onOpenConversation = { item ->
                destination = AppDestination.Conversation(
                    conversationId = item.conversationId,
                    peerUid = item.peerUid,
                    peerName = item.peerName,
                    peerPhotoDriveId = item.peerPhotoDriveId
                )
            },
            onOpenGroup = { g ->
                destination = AppDestination.GroupChat(g.groupId, g.name)
            },
            onCreateGroup = { destination = AppDestination.CreateGroup },
            onOpenContacts = { destination = AppDestination.Contacts },
            onOpenNotifications = { destination = AppDestination.Notifications },
            onOpenStatus = { destination = AppDestination.Status },
            onOpenWalkieTalkie = { destination = AppDestination.WalkieTalkie },
            onOpenSharedLocations = { destination = AppDestination.SharedLocations },
            onOpenOwnerControl = { if (isOwner) destination = AppDestination.OwnerControl },
            onOpenSettings = { destination = AppDestination.Settings },
            onOpenDynamicScreen = { dyn -> destination = AppDestination.DynamicPage(dyn.screenId) }
        )

        AppDestination.Notifications -> NotificationsScreen(
            myUid = currentProfile.uid,
            notifications = mergedNotifications,
            latestRelease = latestRelease,
            onInstallApkUpdate = onInstallApkUpdate,
            onInstallRelease = onInstallRelease,
            onBack = { destination = AppDestination.Chats }
        )

        AppDestination.Contacts -> ContactsScreen(
            myDisplayName = currentProfile.displayName,
            onBack = { destination = AppDestination.Chats },
            onStartChat = { convId, peerUid, peerName, peerPhoto ->
                destination = AppDestination.Conversation(convId, peerUid, peerName, peerPhoto)
            }
        )

        is AppDestination.Conversation -> ConversationScreen(
            conversationId = dest.conversationId,
            peerUid = dest.peerUid,
            peerName = dest.peerName,
            myUid = currentProfile.uid,
            myName = currentProfile.displayName,
            messagingEnabled = settings.messagingEnabled,
            callingEnabled = settings.callingEnabled && liveConfig.featureCalling,
            liveLocationEnabled = settings.liveLocationEnabled && liveConfig.featureLiveLocation,
            mediaSharingEnabled = settings.mediaSharingEnabled && liveConfig.featureMediaSharing,
            onStartCall = { callId, isVideo ->
                destination = AppDestination.ActiveCall(callId, dest.peerUid, dest.peerName, isVideo, isIncoming = false)
            },
            onBack = {
                refreshConversations()
                destination = AppDestination.Chats
            },
            onOpenBlockedUsers = { destination = AppDestination.BlockedUsers }
        )

        AppDestination.Settings -> SettingsScreen(
            profile = currentProfile,
            isOwner = isOwner,
            onBack = { destination = AppDestination.Chats },
            onOpenProfile = { destination = AppDestination.Profile },
            onOpenNotifications = { destination = AppDestination.NotificationSettings },
            onOpenCallSettings = { destination = AppDestination.CallSettings },
            onOpenWalkieTalkie = { destination = AppDestination.WalkieTalkie },
            onOpenSharedLocations = { destination = AppDestination.SharedLocations },
            onOpenOwnerControl = { if (isOwner) destination = AppDestination.OwnerControl },
            onOpenBlockedUsers = { destination = AppDestination.BlockedUsers },
            onOpenChatBackup = { destination = AppDestination.ChatBackup },
            onOpenContactUs = { destination = AppDestination.ContactUs },
            onOpenSupportHistory = { destination = AppDestination.SupportHistory },
            onOpenPrivacyPolicy = { destination = AppDestination.PrivacyPolicy },
            onOpenAbout = { destination = AppDestination.About },
            onSignOut = signOutAction
        )

        AppDestination.Profile -> ProfileScreen(profile = currentProfile, onBack = { destination = AppDestination.Settings })
        AppDestination.BlockedUsers -> BlockedUsersScreen(blockedUsers = blockedUsers, onBack = { destination = AppDestination.Settings })
        AppDestination.NotificationSettings -> NotificationSettingsScreen(
            prefs = currentProfile.notificationPreferences,
            onRequestSystemNotifications = onRequestSystemNotifications,
            onBack = { destination = AppDestination.Settings }
        )
        AppDestination.CallSettings -> CallSettingsScreen(onBack = { destination = AppDestination.Settings })
        is AppDestination.ActiveCall -> ActiveCallScreen(
            callId = dest.callId,
            myUid = currentProfile.uid,
            peerUid = dest.peerUid,
            peerName = dest.peerName,
            isVideo = dest.isVideo,
            isIncoming = dest.isIncoming,
            isOnline = isOnline,
            myName = currentProfile.displayName,
            onEndCall = {
                incomingCall = null
                destination = AppDestination.Chats
            }
        )
        AppDestination.ChatBackup -> ChatBackupScreen(
            uid = currentProfile.uid,
            email = currentProfile.email,
            driveInfo = driveInfo,
            backups = backups,
            conversations = conversations,
            onBack = { destination = AppDestination.Settings }
        )
        AppDestination.ContactUs -> ContactUsScreen(
            profile = currentProfile,
            supportEmail = settings.contactEmail,
            onBack = { destination = AppDestination.Settings },
            onTicketCreated = {}
        )
        AppDestination.SupportHistory -> SupportHistoryScreen(
            tickets = tickets,
            onBack = { destination = AppDestination.Settings },
            onOpenTicket = { ticket -> destination = AppDestination.SupportThread(ticket) }
        )
        is AppDestination.SupportThread -> SupportThreadScreen(
            ticket = tickets.firstOrNull { it.ticketId == dest.ticket.ticketId } ?: dest.ticket,
            replies = activeReplies,
            onBack = { destination = AppDestination.SupportHistory }
        )
        AppDestination.PrivacyPolicy -> PrivacyPolicyScreen(
            customPolicyText = settings.privacyPolicyText,
            contactEmail = settings.contactEmail,
            onBack = { destination = AppDestination.Settings }
        )
        AppDestination.About -> AboutScreen(
            customAboutText = settings.aboutText,
            contactEmail = settings.contactEmail,
            websiteUrl = settings.appWebsiteUrl,
            onBack = { destination = AppDestination.Settings }
        )
        AppDestination.CreateGroup -> {
            var dirUsers by remember { mutableStateOf<List<DirectoryUser>>(emptyList()) }
            LaunchedEffect(Unit) {
                dirUsers = runCatching { CodeBihinRepository.listApprovedDirectory() }.getOrDefault(emptyList())
            }
            CreateGroupScreen(
                directoryUsers = dirUsers,
                currentUserName = currentProfile.displayName,
                groupRepository = groupRepo,
                onBack = { destination = AppDestination.Chats },
                onGroupCreated = { group ->
                    refreshConversations()
                    destination = AppDestination.GroupChat(group.groupId, group.name)
                }
            )
        }
        is AppDestination.GroupChat -> GroupChatScreen(
            groupId = dest.groupId,
            groupName = dest.groupName,
            myUid = currentProfile.uid,
            myName = currentProfile.displayName,
            isOnline = isOnline,
            groupRepository = groupRepo,
            onBack = {
                refreshConversations()
                destination = AppDestination.Chats
            },
            onStartGroupCall = { callId, isVideo ->
                destination = AppDestination.ActiveCall(callId, dest.groupId, dest.groupName, isVideo, isIncoming = false)
            },
            onOpenGroupInfo = { destination = AppDestination.GroupInfo(dest.groupId) }
        )
        is AppDestination.GroupInfo -> GroupInfoScreen(
            groupId = dest.groupId,
            myUid = currentProfile.uid,
            groupRepository = groupRepo,
            onBack = { destination = AppDestination.Chats },
            onLeftGroup = {
                refreshConversations()
                destination = AppDestination.Chats
            },
            onMessageMember = { peerUid, peerName ->
                scope.launch {
                    runCatching {
                        CodeBihinRepository.createOrGetConversation(peerUid, currentProfile.displayName)
                    }.onSuccess { conv ->
                        destination = AppDestination.Conversation(conv.conversationId, peerUid, peerName, conv.peerPhotoDriveId)
                    }
                }
            }
        )
        is AppDestination.DynamicPage -> {
            val dyn = dynamicScreens.firstOrNull { it.screenId == dest.screenId }
            if (dyn == null) {
                LaunchedEffect(dest.screenId) { destination = AppDestination.Chats }
            } else {
                DynamicScreenView(
                    screen = dyn,
                    isOnline = isOnline,
                    onBack = { destination = AppDestination.Chats },
                    onOpenScreen = { nextId -> destination = AppDestination.DynamicPage(nextId) },
                    onOpenChats = { destination = AppDestination.Chats },
                    onOpenContacts = { destination = AppDestination.Contacts },
                    onOpenSettings = { destination = AppDestination.Settings }
                )
            }
        }
        AppDestination.Status -> StatusFeedScreen(
            myUid = currentProfile.uid,
            myName = currentProfile.displayName,
            onBack = { destination = AppDestination.Chats }
        )
        AppDestination.WalkieTalkie -> WalkieTalkieScreen(
            myUid = currentProfile.uid,
            myName = currentProfile.displayName.ifBlank { currentProfile.email },
            walkieEnabled = settings.walkieEnabled || isOwner,
            isOwner = isOwner,
            onBack = { destination = AppDestination.Chats }
        )
        AppDestination.OwnerControl -> if (isOwner) {
            OwnerControlScreen(
                ownerUid = currentProfile.uid,
                settings = settings,
                onOpenLiveMap = { destination = AppDestination.SharedLocations },
                onBack = { destination = AppDestination.Chats }
            )
        } else {
            LaunchedEffect(Unit) { destination = AppDestination.Chats }
        }
        AppDestination.SharedLocations -> SharedLocationsScreen(
            myUid = currentProfile.uid,
            isOwner = isOwner,
            onBack = { destination = AppDestination.Chats }
        )
    }
}

private fun saveLastDestination(prefs: android.content.SharedPreferences, dest: AppDestination) {
    val e = prefs.edit()
    when (dest) {
        AppDestination.Chats -> e.putString("route", "Chats")
        AppDestination.Contacts -> e.putString("route", "Contacts")
        AppDestination.Notifications -> e.putString("route", "Notifications")
        AppDestination.Settings -> e.putString("route", "Settings")
        AppDestination.Profile -> e.putString("route", "Profile")
        AppDestination.BlockedUsers -> e.putString("route", "BlockedUsers")
        AppDestination.NotificationSettings -> e.putString("route", "NotificationSettings")
        AppDestination.CallSettings -> e.putString("route", "CallSettings")
        AppDestination.ChatBackup -> e.putString("route", "ChatBackup")
        AppDestination.ContactUs -> e.putString("route", "ContactUs")
        AppDestination.SupportHistory -> e.putString("route", "SupportHistory")
        AppDestination.PrivacyPolicy -> e.putString("route", "PrivacyPolicy")
        AppDestination.About -> e.putString("route", "About")
        AppDestination.CreateGroup -> e.putString("route", "CreateGroup")
        AppDestination.Status -> e.putString("route", "Status")
        AppDestination.WalkieTalkie -> e.putString("route", "WalkieTalkie")
        AppDestination.OwnerControl -> e.putString("route", "OwnerControl")
        AppDestination.SharedLocations -> e.putString("route", "SharedLocations")
        is AppDestination.Conversation -> e
            .putString("route", "Conversation")
            .putString("conv_id", dest.conversationId)
            .putString("peer_uid", dest.peerUid)
            .putString("peer_name", dest.peerName)
            .putString("peer_photo", dest.peerPhotoDriveId)
        is AppDestination.GroupChat -> e
            .putString("route", "GroupChat")
            .putString("group_id", dest.groupId)
            .putString("group_name", dest.groupName)
        is AppDestination.GroupInfo -> e
            .putString("route", "GroupInfo")
            .putString("group_id", dest.groupId)
        is AppDestination.DynamicPage -> e
            .putString("route", "DynamicPage")
            .putString("screen_id", dest.screenId)
        is AppDestination.ActiveCall -> e.putString("route", "Chats") // Do not reopen dead calls
        is AppDestination.SupportThread -> e.putString("route", "SupportHistory")
    }
    e.apply()
}

private fun loadLastDestination(prefs: android.content.SharedPreferences): AppDestination {
    return when (prefs.getString("route", "Chats")) {
        "Contacts" -> AppDestination.Contacts
        "Notifications" -> AppDestination.Notifications
        "Settings" -> AppDestination.Settings
        "Profile" -> AppDestination.Profile
        "BlockedUsers" -> AppDestination.BlockedUsers
        "NotificationSettings" -> AppDestination.NotificationSettings
        "CallSettings" -> AppDestination.CallSettings
        "ChatBackup" -> AppDestination.ChatBackup
        "ContactUs" -> AppDestination.ContactUs
        "SupportHistory" -> AppDestination.SupportHistory
        "PrivacyPolicy" -> AppDestination.PrivacyPolicy
        "About" -> AppDestination.About
        "CreateGroup" -> AppDestination.CreateGroup
        "Status" -> AppDestination.Status
        "WalkieTalkie" -> AppDestination.WalkieTalkie
        "OwnerControl" -> AppDestination.OwnerControl
        "SharedLocations" -> AppDestination.SharedLocations
        "Conversation" -> {
            val cid = prefs.getString("conv_id", "").orEmpty()
            val pUid = prefs.getString("peer_uid", "").orEmpty()
            val pName = prefs.getString("peer_name", "").orEmpty()
            val pPhoto = prefs.getString("peer_photo", "").orEmpty()
            if (cid.isNotBlank() && pUid.isNotBlank()) AppDestination.Conversation(cid, pUid, pName, pPhoto)
            else AppDestination.Chats
        }
        "GroupChat" -> {
            val gid = prefs.getString("group_id", "").orEmpty()
            val gName = prefs.getString("group_name", "").orEmpty()
            if (gid.isNotBlank()) AppDestination.GroupChat(gid, gName) else AppDestination.Chats
        }
        "GroupInfo" -> {
            val gid = prefs.getString("group_id", "").orEmpty()
            if (gid.isNotBlank()) AppDestination.GroupInfo(gid) else AppDestination.Chats
        }
        "DynamicPage" -> {
            val sid = prefs.getString("screen_id", "").orEmpty()
            if (sid.isNotBlank()) AppDestination.DynamicPage(sid) else AppDestination.Chats
        }
        else -> AppDestination.Chats
    }
}
