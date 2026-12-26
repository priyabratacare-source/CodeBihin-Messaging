package `in`.codebihin.messaging

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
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
import androidx.compose.runtime.*
import androidx.core.app.NotificationManagerCompat
import `in`.codebihin.messaging.data.*
import `in`.codebihin.messaging.ui.components.LoadingScreen
import `in`.codebihin.messaging.ui.screens.*
import `in`.codebihin.messaging.ui.theme.CodeBihinTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Result read dynamically from system NotificationManagerCompat */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createMessageNotificationChannel()

        setContent {
            CodeBihinTheme {
                CodeBihinApp(
                    onRequestSystemNotifications = ::requestNotificationPermission,
                    onMailSupport = ::openSupportEmailIntent
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Mark user online best-effort when foregrounded (if signed in)
        if (CodeBihinRepository.currentUser != null) {
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                CodeBihinRepository.setPresence(true)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (CodeBihinRepository.currentUser != null) {
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                CodeBihinRepository.setPresence(false)
            }
        }
    }

    private fun createMessageNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "codebihin_messages",
                "CodeBihin Messages & Support",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Privacy-safe alerts for new messages and support updates"
                enableVibration(true)
                setShowBadge(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            }
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(channel)
        }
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
}

@Composable
private fun CodeBihinApp(
    onRequestSystemNotifications: () -> Unit,
    onMailSupport: () -> Unit
) {
    val scope = rememberCoroutineScope()

    var showSplash by remember { mutableStateOf(true) }
    var firebaseUser by remember { mutableStateOf(CodeBihinRepository.currentUser) }
    var profile by remember { mutableStateOf<UserProfile?>(null) }
    var profileLoaded by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(SystemSettings()) }
    var showPreAuthPrivacy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        delay(850)
        showSplash = false
    }

    DisposableEffect(Unit) {
        val authListener = CodeBihinRepository.observeAuthState { user ->
            firebaseUser = user
            if (user == null) {
                profile = null
                profileLoaded = false
            } else {
                CodeBihinRepository.syncDeviceToken()
            }
        }
        val settingsListener = CodeBihinRepository.listenSystemSettings { settings = it }
        onDispose {
            CodeBihinRepository.removeAuthListener(authListener)
            settingsListener.remove()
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
            }
            onDispose { reg.remove() }
        }
    }

    if (showSplash) {
        SplashScreen()
        return
    }

    // Signed out
    val user = firebaseUser
    if (user == null) {
        if (showPreAuthPrivacy) {
            BackHandler { showPreAuthPrivacy = false }
            PrivacyPolicyScreen(onBack = { showPreAuthPrivacy = false })
        } else {
            AuthScreen(onOpenPrivacyPolicy = { showPreAuthPrivacy = true })
        }
        return
    }

    // Wait for initial profile snapshot
    if (!profileLoaded) {
        LoadingScreen("Loading your account…")
        return
    }

    val currentEmail = user.email.orEmpty()
    val signOutAction: () -> Unit = { CodeBihinRepository.signOut() }

    // Email verification gate for password accounts
    val isGoogleProvider = user.providerData.any { it.providerId == "google.com" }
    if (!isGoogleProvider && !user.isEmailVerified) {
        EmailVerificationScreen(
            email = currentEmail,
            onVerified = {
                scope.launch { firebaseUser = CodeBihinRepository.reloadUser() }
            },
            onSignOut = signOutAction
        )
        return
    }

    // Mandatory profile + mobile number collection if not yet submitted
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

    // Enforce account status gates before granting messaging access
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

    if (settings.maintenanceMode) {
        MaintenanceScreen(onSignOut = signOutAction)
        return
    }

    // Approved user navigation stack
    var destination by remember { mutableStateOf<AppDestination>(AppDestination.Chats) }
    var conversations by remember { mutableStateOf<List<ConversationItem>>(emptyList()) }
    var convLoading by remember { mutableStateOf(true) }
    var convError by remember { mutableStateOf("") }
    var blockedUsers by remember { mutableStateOf<List<BlockedUserRecord>>(emptyList()) }
    var tickets by remember { mutableStateOf<List<SupportTicket>>(emptyList()) }
    var activeReplies by remember { mutableStateOf<List<TicketReply>>(emptyList()) }
    var driveInfo by remember { mutableStateOf(DriveConnectionInfo()) }
    var backups by remember { mutableStateOf<List<BackupRecord>>(emptyList()) }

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
            convLoading = false
        }
    }

    LaunchedEffect(currentProfile.uid) {
        refreshConversations()
        CodeBihinRepository.setPresence(true)
    }

    DisposableEffect(currentProfile.uid) {
        val blockReg = CodeBihinRepository.listenBlockedUsers(currentProfile.uid) { blockedUsers = it }
        val ticketReg = CodeBihinRepository.listenSupportTickets(currentProfile.uid) { tickets = it }
        val driveReg = CodeBihinRepository.listenDriveConnection(currentProfile.uid) { driveInfo = it }
        val backupReg = CodeBihinRepository.listenBackupRecords(currentProfile.uid) { backups = it }
        onDispose {
            blockReg.remove()
            ticketReg.remove()
            driveReg.remove()
            backupReg.remove()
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

    // Back navigation
    if (destination != AppDestination.Chats) {
        BackHandler {
            destination = when (destination) {
                is AppDestination.Conversation,
                AppDestination.Contacts,
                AppDestination.Settings -> AppDestination.Chats
                is AppDestination.SupportThread -> AppDestination.SupportHistory
                AppDestination.Profile,
                AppDestination.BlockedUsers,
                AppDestination.NotificationSettings,
                AppDestination.ChatBackup,
                AppDestination.ContactUs,
                AppDestination.SupportHistory,
                AppDestination.PrivacyPolicy,
                AppDestination.About -> AppDestination.Settings
                AppDestination.Chats -> AppDestination.Chats
            }
        }
    }

    when (val dest = destination) {
        AppDestination.Chats -> MainDashboardScreen(
            conversations = conversations,
            loading = convLoading,
            errorMessage = convError,
            messagingEnabled = settings.messagingEnabled,
            onRefresh = ::refreshConversations,
            onOpenConversation = { item ->
                destination = AppDestination.Conversation(
                    conversationId = item.conversationId,
                    peerUid = item.peerUid,
                    peerName = item.peerName,
                    peerPhotoDriveId = item.peerPhotoDriveId
                )
            },
            onOpenContacts = { destination = AppDestination.Contacts },
            onOpenSettings = { destination = AppDestination.Settings }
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
            messagingEnabled = settings.messagingEnabled,
            onBack = {
                refreshConversations()
                destination = AppDestination.Chats
            },
            onOpenBlockedUsers = { destination = AppDestination.BlockedUsers }
        )

        AppDestination.Settings -> SettingsScreen(
            profile = currentProfile,
            onBack = { destination = AppDestination.Chats },
            onOpenProfile = { destination = AppDestination.Profile },
            onOpenNotifications = { destination = AppDestination.NotificationSettings },
            onOpenBlockedUsers = { destination = AppDestination.BlockedUsers },
            onOpenChatBackup = { destination = AppDestination.ChatBackup },
            onOpenContactUs = { destination = AppDestination.ContactUs },
            onOpenSupportHistory = { destination = AppDestination.SupportHistory },
            onOpenPrivacyPolicy = { destination = AppDestination.PrivacyPolicy },
            onOpenAbout = { destination = AppDestination.About },
            onSignOut = signOutAction
        )

        AppDestination.Profile -> ProfileScreen(
            profile = currentProfile,
            onBack = { destination = AppDestination.Settings }
        )

        AppDestination.BlockedUsers -> BlockedUsersScreen(
            blockedUsers = blockedUsers,
            onBack = { destination = AppDestination.Settings }
        )

        AppDestination.NotificationSettings -> NotificationSettingsScreen(
            prefs = currentProfile.notificationPreferences,
            onRequestSystemNotifications = onRequestSystemNotifications,
            onBack = { destination = AppDestination.Settings }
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
            onBack = { destination = AppDestination.Settings },
            onTicketCreated = { /* stay and show confirmation, user can open Support History */ }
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

        AppDestination.PrivacyPolicy -> PrivacyPolicyScreen(onBack = { destination = AppDestination.Settings })
        AppDestination.About -> AboutScreen(onBack = { destination = AppDestination.Settings })
    }
}
