package `in`.codebihin.messaging.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.SettingsVoice
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import `in`.codebihin.messaging.BuildConfig
import `in`.codebihin.messaging.data.*
import `in`.codebihin.messaging.ui.components.*
import `in`.codebihin.messaging.ui.theme.CodeBihinColors
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun SettingsScreen(
    profile: UserProfile,
    isOwner: Boolean = false,
    onBack: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenCallSettings: () -> Unit = {},
    onOpenWalkieTalkie: () -> Unit = {},
    onOpenSharedLocations: () -> Unit = {},
    onOpenOwnerControl: () -> Unit = {},
    onOpenBlockedUsers: () -> Unit,
    onOpenChatBackup: () -> Unit,
    onOpenContactUs: () -> Unit,
    onOpenSupportHistory: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onOpenAbout: () -> Unit,
    onSignOut: () -> Unit
) {
    val ctx = LocalContext.current
    var showChangePwd by remember { mutableStateOf(false) }
    var oldPwd by remember { mutableStateOf("") }
    var newPwd by remember { mutableStateOf("") }
    var confirmPwd by remember { mutableStateOf("") }
    var pwdBusy by remember { mutableStateOf(false) }
    var pwdErr by remember { mutableStateOf("") }

    Scaffold(
        containerColor = Color.White,
        topBar = { SimpleBackTopBar(title = "Settings", onBack = onBack) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .background(Color.White)
        ) {
            // Centered clean profile header matching image.png mockup
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenProfile() }
                    .padding(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(modifier = Modifier.size(92.dp)) {
                    AvatarCircle(
                        name = profile.displayName.ifBlank { "C" },
                        size = 92.dp,
                        photoUrl = profile.photoUrl,
                        backgroundColor = CodeBihinColors.PrimaryBlueLight,
                        contentColor = CodeBihinColors.PrimaryBlueDark
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .offset(y = 6.dp)
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(CodeBihinColors.TextPrimary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.CameraAlt,
                            contentDescription = "Profile photo",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                val selfIsOwner = isOwner || OwnerIdentity.isOwner(uid = profile.uid, email = profile.email)
                OwnerNameWithBadge(
                    name = profile.displayName.ifBlank { "CodeBihin User" },
                    showBadge = selfIsOwner || profile.verified,
                    isOwnerBadge = selfIsOwner,
                    verifiedReason = profile.verifiedReason,
                    verifiedAtMs = profile.verifiedAtMs,
                    style = MaterialTheme.typography.headlineSmall,
                    badgeSize = 20.dp
                )
                Text(
                    profile.email,
                    style = MaterialTheme.typography.bodySmall,
                    color = CodeBihinColors.TextSecondary
                )
            }

            HorizontalDivider(color = CodeBihinColors.SurfaceSoft, thickness = 8.dp)

            if (isOwner) {
                Text(
                    "OWNER ADMINISTRATION",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF0F766E),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                )
                SettingsRow(
                    Icons.Filled.AdminPanelSettings,
                    "Owner Control (Block / Maintenance / Settings)",
                    tint = Color(0xFF0B4447),
                    onClick = onOpenOwnerControl
                )
                HorizontalDivider(color = CodeBihinColors.SurfaceSoft, thickness = 8.dp)
            }

            Text(
                "SETTINGS",
                style = MaterialTheme.typography.labelSmall,
                color = CodeBihinColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
            )
            SettingsRow(Icons.Filled.Person, "Account & Profile", onClick = onOpenProfile)
            SettingsRow(Icons.Filled.Lock, "Change Password", onClick = { pwdErr = ""; showChangePwd = true })
            SettingsRow(Icons.Filled.Notifications, "Notifications", onClick = onOpenNotifications)
            SettingsRow(Icons.Filled.Call, "Call Settings", onClick = onOpenCallSettings)
            SettingsRow(Icons.Filled.SettingsVoice, "Walkie-Talkie (Push-to-Talk)", onClick = onOpenWalkieTalkie)
            SettingsRow(Icons.Filled.LocationOn, "Live Shared Locations", onClick = onOpenSharedLocations)
            SettingsRow(Icons.Filled.BatteryChargingFull, "Background Live Sync (Battery)", onClick = {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                    runCatching {
                        val intent = Intent(
                            android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:${ctx.packageName}")
                        )
                        ctx.startActivity(intent)
                    }.onFailure {
                        runCatching { ctx.startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                    }
                }
            })
            SettingsRow(Icons.Filled.Block, "Blocked Users", onClick = onOpenBlockedUsers)
            SettingsRow(Icons.Filled.Backup, "Chat Backup (Google Drive)", onClick = onOpenChatBackup)

            HorizontalDivider(color = CodeBihinColors.SurfaceSoft, thickness = 8.dp)

            Text(
                "SUPPORT & LEGAL",
                style = MaterialTheme.typography.labelSmall,
                color = CodeBihinColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
            )
            SettingsRow(Icons.Filled.SupportAgent, "Contact Us", onClick = onOpenContactUs)
            SettingsRow(Icons.Filled.History, "My Support Requests", onClick = onOpenSupportHistory)
            SettingsRow(Icons.Filled.PrivacyTip, "Privacy Policy", onClick = onOpenPrivacyPolicy)
            SettingsRow(Icons.Filled.Info, "About CodeBihin", onClick = onOpenAbout)

            HorizontalDivider(color = CodeBihinColors.SurfaceSoft, thickness = 8.dp)

            SettingsRow(
                Icons.AutoMirrored.Filled.Logout,
                "Sign Out",
                tint = CodeBihinColors.DangerRed,
                onClick = onSignOut
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showChangePwd) {
        AlertDialog(
            onDismissRequest = { if (!pwdBusy) showChangePwd = false },
            title = { Text("Change Password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = oldPwd,
                        onValueChange = { oldPwd = it },
                        label = { Text("Current Password") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newPwd,
                        onValueChange = { newPwd = it },
                        label = { Text("New Password (min 6 chars)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirmPwd,
                        onValueChange = { confirmPwd = it },
                        label = { Text("Confirm New Password") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (pwdErr.isNotBlank()) {
                        Text(pwdErr, color = CodeBihinColors.DangerRed, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            dismissButton = { TextButton(enabled = !pwdBusy, onClick = { showChangePwd = false }) { Text("Cancel") } },
            confirmButton = {
                Button(
                    enabled = !pwdBusy,
                    onClick = {
                        when {
                            oldPwd.isBlank() -> pwdErr = "Enter your current password."
                            newPwd.length < 6 -> pwdErr = "New password must be at least 6 characters."
                            newPwd != confirmPwd -> pwdErr = "New passwords do not match."
                            else -> {
                                val u = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
                                val em = u?.email.orEmpty()
                                if (u == null || em.isBlank()) {
                                    pwdErr = "Not signed in with email/password."
                                } else {
                                    pwdBusy = true; pwdErr = ""
                                    val cred = com.google.firebase.auth.EmailAuthProvider.getCredential(em, oldPwd)
                                    u.reauthenticate(cred).addOnCompleteListener { re ->
                                        if (!re.isSuccessful) {
                                            pwdBusy = false
                                            pwdErr = re.exception?.localizedMessage ?: "Current password is incorrect."
                                        } else {
                                            u.updatePassword(newPwd).addOnCompleteListener { upd ->
                                                pwdBusy = false
                                                if (upd.isSuccessful) {
                                                    oldPwd = ""; newPwd = ""; confirmPwd = ""
                                                    showChangePwd = false
                                                    android.widget.Toast.makeText(ctx, "Password updated successfully!", android.widget.Toast.LENGTH_SHORT).show()
                                                } else {
                                                    pwdErr = upd.exception?.localizedMessage ?: "Could not update password."
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                ) { Text(if (pwdBusy) "Updating…" else "Update") }
            }
        )
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    tint: Color = CodeBihinColors.TextPrimary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(title, style = MaterialTheme.typography.bodyLarge, color = tint, modifier = Modifier.weight(1f))
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = CodeBihinColors.TextSecondary
        )
    }
    HorizontalDivider(color = CodeBihinColors.BorderLight.copy(alpha = 0.5f), modifier = Modifier.padding(start = 58.dp))
}

@Composable
fun ProfileScreen(
    profile: UserProfile,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var displayName by remember(profile.displayName) { mutableStateOf(profile.displayName) }
    var photoUrlInput by remember(profile.photoUrl) { mutableStateOf(profile.photoUrl) }
    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var infoMsg by remember { mutableStateOf("") }
    var pendingPhotoBytes by remember { mutableStateOf<ByteArray?>(null) }

    val supabasePhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        if (bytes == null || bytes.isEmpty()) {
            errorMsg = "Could not read selected image."
            return@rememberLauncherForActivityResult
        }
        if (bytes.size > 5 * 1024 * 1024) {
            errorMsg = "Image must be under 5 MB."
            return@rememberLauncherForActivityResult
        }
        val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
        val ext = if (mime.contains("png")) "png" else if (mime.contains("webp")) "webp" else "jpg"
        busy = true; errorMsg = ""; infoMsg = ""
        scope.launch {
            runCatching {
                val res = SupabaseHelper.uploadBytes(
                    bucket = "profile-pics",
                    folder = profile.uid,
                    fileName = "avatar.$ext",
                    mimeType = mime,
                    bytes = bytes
                )
                CodeBihinRepository.updateProfilePhotoUrl(res.publicUrl)
                photoUrlInput = res.publicUrl
            }.onSuccess {
                infoMsg = "Profile photo uploaded to Supabase & saved!"
            }.onFailure { err ->
                errorMsg = err.localizedMessage ?: "Supabase upload failed."
            }
            busy = false
        }
    }

    val driveAuthLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val data = result.data ?: return@rememberLauncherForActivityResult
        runCatching {
            val authResult = Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)
            val token = authResult.accessToken
            val bytes = pendingPhotoBytes
            if (!token.isNullOrBlank() && bytes != null) {
                busy = true
                scope.launch {
                    runCatching {
                        val uploaded = GoogleDriveHelper.uploadBytesToDrive(
                            accessToken = token,
                            fileName = "codebihin_profile_${profile.uid}.jpg",
                            mimeType = "image/jpeg",
                            bytes = bytes,
                            appTag = "codebihin_profile_photo"
                        )
                        GoogleDriveHelper.cacheProfileImageLocally(context, profile.uid, bytes)
                        CodeBihinRepository.saveDriveConnection(true, profile.email)
                        CodeBihinRepository.updateProfilePhotoDriveId(uploaded.fileId)
                    }.onSuccess {
                        infoMsg = "Profile photo saved to your personal Google Drive."
                    }.onFailure { err ->
                        errorMsg = err.localizedMessage ?: "Drive upload failed."
                    }
                    pendingPhotoBytes = null
                    busy = false
                }
            }
        }.onFailure { err ->
            errorMsg = err.localizedMessage ?: "Drive authorization canceled."
        }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull()
        if (bytes == null || bytes.isEmpty()) {
            errorMsg = "Could not read selected image."
            return@rememberLauncherForActivityResult
        }
        if (bytes.size > 5 * 1024 * 1024) {
            errorMsg = "Please choose an image smaller than 5 MB."
            return@rememberLauncherForActivityResult
        }
        pendingPhotoBytes = bytes
        val req = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(GoogleDriveHelper.DRIVE_FILE_SCOPE)))
            .build()
        Identity.getAuthorizationClient(context).authorize(req)
            .addOnSuccessListener { res ->
                if (res.hasResolution()) {
                    val intentSender = res.pendingIntent?.intentSender ?: return@addOnSuccessListener
                    driveAuthLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                } else {
                    val token = res.accessToken ?: return@addOnSuccessListener
                    busy = true
                    scope.launch {
                        runCatching {
                            val uploaded = GoogleDriveHelper.uploadBytesToDrive(
                                accessToken = token,
                                fileName = "codebihin_profile_${profile.uid}.jpg",
                                mimeType = "image/jpeg",
                                bytes = bytes,
                                appTag = "codebihin_profile_photo"
                            )
                            CodeBihinRepository.saveDriveConnection(true, profile.email)
                            CodeBihinRepository.updateProfilePhotoDriveId(uploaded.fileId)
                        }.onSuccess {
                            infoMsg = "Profile photo updated in your personal Google Drive."
                        }.onFailure { err ->
                            errorMsg = err.localizedMessage ?: "Upload failed."
                        }
                        busy = false
                    }
                }
            }
            .addOnFailureListener { err ->
                errorMsg = err.localizedMessage ?: "Could not authorize Google Drive (drive.file scope)."
            }
    }

    Scaffold(
        containerColor = Color.White,
        topBar = { SimpleBackTopBar("Profile", onBack = onBack) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                AvatarCircle(name = profile.displayName, size = 84.dp)
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { supabasePhotoPicker.launch("image/*") },
                    enabled = !busy,
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Icon(Icons.Filled.CameraAlt, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Upload Profile Photo (Supabase)")
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { imagePicker.launch("image/*") },
                    enabled = !busy,
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text("Or Save to Personal Google Drive")
                }
                if (profile.drivePhotoFileId.isNotBlank()) {
                    Text(
                        "Drive File ID linked",
                        style = MaterialTheme.typography.labelSmall,
                        color = CodeBihinColors.SuccessGreen
                    )
                }
            }

            ErrorBanner(errorMsg)
            InfoBanner(infoMsg)

            OutlinedTextField(
                value = photoUrlInput,
                onValueChange = { photoUrlInput = it },
                label = { Text("Hosted Profile Image URL (optional)") },
                placeholder = { Text("https://drive.google.com/... or Supabase URL") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(
                onClick = {
                    busy = true; errorMsg = ""; infoMsg = ""
                    scope.launch {
                        runCatching { CodeBihinRepository.updateProfilePhotoUrl(photoUrlInput) }
                            .onSuccess { infoMsg = "Profile image URL saved!" }
                            .onFailure { errorMsg = it.localizedMessage ?: "Failed to save URL." }
                        busy = false
                    }
                },
                enabled = !busy,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Save Profile Photo URL") }

            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = { Text("Display Name") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = profile.email,
                onValueChange = {},
                enabled = false,
                label = { Text("Registered Email") },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = profile.phoneE164Masked.ifBlank { "Not set" },
                onValueChange = {},
                enabled = false,
                label = { Text("Verified Mobile (${if (profile.phoneVerified) "Verified" else "Pending"})") },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = profile.accountStatus.raw,
                onValueChange = {},
                enabled = false,
                label = { Text("Account Status") },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = formatFullDateTime(profile.createdAtMs),
                onValueChange = {},
                enabled = false,
                label = { Text("Registration Date") },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = {
                    busy = true; errorMsg = ""; infoMsg = ""
                    scope.launch {
                        runCatching { CodeBihinRepository.updateDisplayName(displayName) }
                            .onSuccess { infoMsg = "Display name updated." }
                            .onFailure { errorMsg = it.localizedMessage ?: "Failed to update name." }
                        busy = false
                    }
                },
                enabled = !busy && displayName.trim().length >= 2,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) { Text("Save Display Name") }
        }
    }
}

@Composable
fun BlockedUsersScreen(
    blockedUsers: List<BlockedUserRecord>,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var confirmTarget by remember { mutableStateOf<BlockedUserRecord?>(null) }
    var errorMsg by remember { mutableStateOf("") }
    var infoMsg by remember { mutableStateOf("") }

    Scaffold(
        containerColor = Color.White,
        topBar = { SimpleBackTopBar("Blocked Users", "${blockedUsers.size} blocked", onBack = onBack) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            ErrorBanner(errorMsg, modifier = Modifier.padding(16.dp))
            InfoBanner(infoMsg, modifier = Modifier.padding(16.dp))
            if (blockedUsers.isEmpty()) {
                EmptyPlaceholder(
                    icon = Icons.Filled.Block,
                    title = "No blocked users",
                    subtitle = "Users you block cannot send you new messages or start conversations with you."
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(blockedUsers, key = { it.blockedUid }) { record ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AvatarCircle(name = record.blockedDisplayName, size = 46.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(record.blockedDisplayName, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Blocked ${formatTimestamp(record.createdAtMs)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CodeBihinColors.TextSecondary
                                )
                            }
                            OutlinedButton(
                                onClick = { confirmTarget = record },
                                shape = RoundedCornerShape(18.dp)
                            ) { Text("Unblock") }
                        }
                        HorizontalDivider(color = CodeBihinColors.BorderLight.copy(alpha = 0.5f))
                    }
                }
            }
        }
    }

    confirmTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmTarget = null },
            title = { Text("Unblock ${target.blockedDisplayName}?") },
            text = { Text("Communication will be restored if no administrative restriction applies.") },
            confirmButton = {
                Button(onClick = {
                    confirmTarget = null
                    scope.launch {
                        runCatching { CodeBihinRepository.unblockUser(target.blockedUid) }
                            .onSuccess { infoMsg = "${target.blockedDisplayName} unblocked." }
                            .onFailure { errorMsg = it.localizedMessage ?: "Unblock failed." }
                    }
                }) { Text("Unblock") }
            },
            dismissButton = {
                TextButton(onClick = { confirmTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun NotificationSettingsScreen(
    prefs: NotificationPreferences,
    onRequestSystemNotifications: () -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var state by remember(prefs) { mutableStateOf(prefs) }
    var savedMsg by remember { mutableStateOf("") }

    Scaffold(
        containerColor = Color.White,
        topBar = { SimpleBackTopBar("Notifications", onBack = onBack) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            InfoBanner("Message push notifications do NOT include sensitive plaintext message previews by default.")
            SwitchRow("New message alerts", state.messages) { state = state.copy(messages = it) }
            SwitchRow("Support ticket updates", state.support) { state = state.copy(support = it) }
            SwitchRow("Account status updates", state.accountStatus) { state = state.copy(accountStatus = it) }
            InfoBanner(savedMsg)
            Button(
                onClick = {
                    scope.launch {
                        runCatching { CodeBihinRepository.updateNotificationPreferences(state) }
                            .onSuccess { savedMsg = "Notification preferences saved." }
                    }
                },
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) { Text("Save Preferences") }
            OutlinedButton(
                onClick = onRequestSystemNotifications,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) { Text("Open Android Notification Settings") }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun ChatBackupScreen(
    uid: String,
    email: String,
    driveInfo: DriveConnectionInfo,
    backups: List<BackupRecord>,
    conversations: List<ConversationItem>,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val previousBackupGmail = remember(backups, driveInfo) {
        backups.firstOrNull { it.driveEmail.isNotBlank() }?.driveEmail?.ifBlank { null }
            ?: driveInfo.driveEmail.takeIf { it.isNotBlank() }
            ?: ""
    }
    var customDriveGmail by remember(email, previousBackupGmail) {
        mutableStateOf(previousBackupGmail.ifBlank { email })
    }
    var skippedPreviousPrompt by remember { mutableStateOf(false) }
    val backupGmailToUse = customDriveGmail.trim().ifBlank { email }

    var passphrase by remember { mutableStateOf("") }
    var schedule by remember { mutableStateOf("Manual only") }
    var busy by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf("") }
    var pendingAction by remember { mutableStateOf("") } // "connect", "backup", "restore"
    var restoreFileId by remember { mutableStateOf("") }

    suspend fun performWithToken(token: String) {
        busy = true; errorMsg = ""; statusMsg = ""
        try {
            when (pendingAction) {
                "connect" -> {
                    CodeBihinRepository.saveDriveConnection(true, backupGmailToUse)
                    statusMsg = "Personal Google Drive connected ($backupGmailToUse, drive.file scope)."
                }
                "backup" -> {
                    val exportArr = JSONArray()
                    var msgCount = 0
                    for (conv in conversations) {
                        val resp = CodeBihinRepository.getConversationMessages(conv.conversationId)
                        val convJson = JSONObject().apply {
                            put("conversationId", conv.conversationId)
                            put("peerName", conv.peerName)
                            put("messages", JSONArray().apply {
                                resp.messages.forEach { m ->
                                    msgCount++
                                    put(JSONObject().apply {
                                        put("senderUid", m.senderUid)
                                        put("text", m.text)
                                        put("createdAtMs", m.createdAtMs)
                                    })
                                }
                            })
                        }
                        exportArr.put(convJson)
                    }
                    val plainJson = JSONObject().apply {
                        put("uid", uid)
                        put("exportedAtMs", System.currentTimeMillis())
                        put("conversations", exportArr)
                    }.toString()
                    val encrypted = GoogleDriveHelper.encryptBackupPayload(plainJson, passphrase)
                    val upload = GoogleDriveHelper.uploadBytesToDrive(
                        accessToken = token,
                        fileName = "codebihin_backup_${System.currentTimeMillis()}.cbenc",
                        mimeType = "application/octet-stream",
                        bytes = encrypted,
                        appTag = "codebihin_backup"
                    )
                    CodeBihinRepository.saveDriveConnection(true, backupGmailToUse)
                    CodeBihinRepository.recordBackupMetadata(
                        driveFileId = upload.fileId,
                        sizeBytes = upload.sizeBytes,
                        messageCount = msgCount,
                        sha256Checksum = upload.sha256Checksum,
                        driveEmail = backupGmailToUse
                    )
                    statusMsg = "Encrypted backup uploaded to Google Drive ($backupGmailToUse, $msgCount messages)."
                }
                "restore" -> {
                    val encrypted = GoogleDriveHelper.downloadFileFromDrive(token, restoreFileId)
                    val plain = GoogleDriveHelper.decryptBackupPayload(encrypted, passphrase)
                    val json = JSONObject(plain)
                    val count = json.optJSONArray("conversations")?.length() ?: 0
                    statusMsg = "Backup verified & decrypted successfully ($count conversations)."
                }
            }
        } catch (err: Exception) {
            errorMsg = err.localizedMessage ?: "Google Drive operation failed."
        } finally {
            busy = false
            pendingAction = ""
        }
    }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val data = result.data ?: return@rememberLauncherForActivityResult
        runCatching {
            val token = Identity.getAuthorizationClient(context)
                .getAuthorizationResultFromIntent(data).accessToken
            if (!token.isNullOrBlank()) scope.launch { performWithToken(token) }
        }.onFailure { errorMsg = it.localizedMessage ?: "Authorization canceled." }
    }

    fun requestDriveAndRun(action: String) {
        pendingAction = action
        val req = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(GoogleDriveHelper.DRIVE_FILE_SCOPE)))
            .build()
        Identity.getAuthorizationClient(context).authorize(req)
            .addOnSuccessListener { res ->
                if (res.hasResolution()) {
                    val sender = res.pendingIntent?.intentSender ?: return@addOnSuccessListener
                    launcher.launch(IntentSenderRequest.Builder(sender).build())
                } else {
                    val token = res.accessToken ?: return@addOnSuccessListener
                    scope.launch { performWithToken(token) }
                }
            }
            .addOnFailureListener { err ->
                errorMsg = err.localizedMessage ?: "Google Drive authorization failed."
            }
    }

    Scaffold(
        containerColor = Color.White,
        topBar = { SimpleBackTopBar("Chat Backup", "Personal Google Drive", onBack = onBack) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (previousBackupGmail.isNotBlank() && !skippedPreviousPrompt) {
                Surface(
                    color = CodeBihinColors.PrimaryBlueLight,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Previous Backup Gmail Found",
                            style = MaterialTheme.typography.titleSmall,
                            color = CodeBihinColors.PrimaryBlueDark,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Your previous backup used $previousBackupGmail. Select this Gmail to keep syncing there, or skip to choose another Drive account.",
                            style = MaterialTheme.typography.bodySmall,
                            color = CodeBihinColors.TextPrimary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                customDriveGmail = previousBackupGmail
                                skippedPreviousPrompt = true
                                statusMsg = "Selected $previousBackupGmail for backup."
                            }) { Text("Select This Gmail") }
                            OutlinedButton(onClick = {
                                customDriveGmail = ""
                                skippedPreviousPrompt = true
                            }) { Text("Skip") }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = customDriveGmail,
                onValueChange = { customDriveGmail = it },
                label = { Text("Drive Backup Gmail (any Gmail, even if not registered)") },
                placeholder = { Text("example@gmail.com") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )

            // Last backup card matching image_4.png structure
            Surface(color = CodeBihinColors.SurfaceSoft, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Last Backup", style = MaterialTheme.typography.titleMedium, color = CodeBihinColors.PrimaryBlue)
                    val latest = backups.firstOrNull()
                    if (latest != null) {
                        Text("Google Drive: ${formatFullDateTime(latest.createdAtMs)}", style = MaterialTheme.typography.bodySmall)
                        if (latest.driveEmail.isNotBlank()) {
                            Text("Backup Gmail: ${latest.driveEmail}", style = MaterialTheme.typography.bodySmall)
                        }
                        Text("Size: ${formatBytes(latest.sizeBytes)} • ${latest.messageCount} messages", style = MaterialTheme.typography.bodySmall)
                        Text("Encryption: ${latest.encryptionMethod}", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text("No backups recorded yet.", style = MaterialTheme.typography.bodySmall, color = CodeBihinColors.TextSecondary)
                    }
                    Text(
                        "Drive Account: ${if (driveInfo.connected) driveInfo.driveEmail else "Not connected"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (driveInfo.connected) CodeBihinColors.SuccessGreen else CodeBihinColors.TextSecondary
                    )
                }
            }

            Text(
                "Backups are encrypted on your device with AES-256-GCM before uploading to YOUR own Google Drive. Never stored in the owner's Drive.",
                style = MaterialTheme.typography.bodySmall,
                color = CodeBihinColors.TextSecondary
            )

            OutlinedTextField(
                value = passphrase,
                onValueChange = { passphrase = it },
                label = { Text("Backup Encryption Passphrase (min 6 chars)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )

            ErrorBanner(errorMsg)
            InfoBanner(statusMsg)

            Button(
                onClick = {
                    if (passphrase.length < 6) errorMsg = "Enter a backup passphrase of at least 6 characters."
                    else requestDriveAndRun("backup")
                },
                enabled = !busy,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) { Text(if (busy) "Working…" else "BACK UP NOW") }

            OutlinedButton(
                onClick = { requestDriveAndRun("connect") },
                enabled = !busy,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) { Text(if (driveInfo.connected) "Reconnect Personal Google Drive" else "Connect Personal Google Drive") }

            // Schedule preference label
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Backup Schedule", style = MaterialTheme.typography.titleSmall)
                listOf("Manual only", "Weekly", "Monthly").forEach { opt ->
                    FilterChip(
                        selected = schedule == opt,
                        onClick = { schedule = opt },
                        label = { Text(opt, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }

            if (backups.isNotEmpty()) {
                Text("Backup History", style = MaterialTheme.typography.titleMedium)
                backups.forEach { rec ->
                    Surface(
                        color = CodeBihinColors.SurfaceSoft,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(formatFullDateTime(rec.createdAtMs), style = MaterialTheme.typography.labelLarge)
                                Text(
                                    "${formatBytes(rec.sizeBytes)} • ${rec.messageCount} msgs • ${rec.status}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CodeBihinColors.TextSecondary
                                )
                            }
                            TextButton(onClick = {
                                if (passphrase.length < 6) errorMsg = "Enter your backup passphrase to restore."
                                else {
                                    restoreFileId = rec.driveFileId
                                    requestDriveAndRun("restore")
                                }
                            }) { Text("Restore") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ContactUsScreen(
    profile: UserProfile,
    supportEmail: String = "",
    onBack: () -> Unit,
    onTicketCreated: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val effectiveEmail = supportEmail.trim().ifBlank { BuildConfig.SUPPORT_EMAIL }

    var subject by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var successMsg by remember { mutableStateOf("") }

    Scaffold(
        containerColor = Color.White,
        topBar = { SimpleBackTopBar("Contact Us", effectiveEmail, onBack = onBack) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Option A: Mail intent (no automatic sending, no SMTP)
            Surface(color = CodeBihinColors.SurfaceSoft, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Option A: Mail Us", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Opens your default email app addressed to $effectiveEmail.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CodeBihinColors.TextSecondary
                    )
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(Intent.ACTION_SENDTO).apply {
                                data = Uri.parse("mailto:$effectiveEmail")
                                putExtra(Intent.EXTRA_SUBJECT, "CodeBihin Support Request")
                            }
                            runCatching { context.startActivity(intent) }
                        },
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Icon(Icons.Filled.Email, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open Email App")
                    }
                }
            }

            // Option B: Firebase-backed in-app support ticket
            Surface(color = CodeBihinColors.PrimaryBlueLight.copy(alpha = 0.45f), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Option B: Message CodeBihin Support", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Saved directly in CodeBihin Support Inbox. Attached automatically: ${profile.displayName} (${profile.email}).",
                        style = MaterialTheme.typography.bodySmall,
                        color = CodeBihinColors.TextSecondary
                    )
                    OutlinedTextField(
                        value = subject,
                        onValueChange = { subject = it; errorMsg = "" },
                        label = { Text("Subject") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = message,
                        onValueChange = { message = it; errorMsg = "" },
                        label = { Text("Message") },
                        minLines = 4,
                        maxLines = 8,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    ErrorBanner(errorMsg)
                    InfoBanner(successMsg)
                    Button(
                        onClick = {
                            busy = true; errorMsg = ""; successMsg = ""
                            scope.launch {
                                runCatching { CodeBihinRepository.createSupportTicket(subject, message) }
                                    .onSuccess { id ->
                                        subject = ""; message = ""
                                        successMsg = "Support ticket submitted (ID: $id)."
                                        onTicketCreated(id)
                                    }
                                    .onFailure { err ->
                                        errorMsg = err.localizedMessage ?: "Failed to submit ticket."
                                    }
                                busy = false
                            }
                        },
                        enabled = !busy && subject.trim().length >= 3 && message.trim().length >= 5,
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) { Text(if (busy) "Submitting…" else "Send Message") }
                }
            }
        }
    }
}

@Composable
fun SupportHistoryScreen(
    tickets: List<SupportTicket>,
    onBack: () -> Unit,
    onOpenTicket: (SupportTicket) -> Unit
) {
    Scaffold(
        containerColor = Color.White,
        topBar = { SimpleBackTopBar("My Support Requests", "${tickets.size} tickets", onBack = onBack) }
    ) { padding ->
        if (tickets.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding)) {
                EmptyPlaceholder(
                    icon = Icons.AutoMirrored.Filled.HelpOutline,
                    title = "No support requests yet",
                    subtitle = "Submit a question from Contact Us and track replies here."
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(tickets, key = { it.ticketId }) { ticket ->
                    Surface(
                        color = CodeBihinColors.SurfaceSoft,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().clickable { onOpenTicket(ticket) }
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(ticket.subject, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                StatusChip(ticket.status.raw)
                            }
                            Text(ticket.message, maxLines = 2, style = MaterialTheme.typography.bodySmall, color = CodeBihinColors.TextSecondary)
                            Text(formatFullDateTime(ticket.updatedAtMs), style = MaterialTheme.typography.labelSmall, color = CodeBihinColors.TextSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SupportThreadScreen(
    ticket: SupportTicket,
    replies: List<TicketReply>,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var replyText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }

    Scaffold(
        containerColor = Color.White,
        topBar = { SimpleBackTopBar(ticket.subject, "Status: ${ticket.status.raw}", onBack = onBack) },
        bottomBar = {
            if (ticket.status != TicketStatus.CLOSED) {
                Row(
                    modifier = Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = replyText,
                        onValueChange = { replyText = it },
                        placeholder = { Text("Write a follow-up…") },
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.weight(1f)
                    )
                    FilledIconButton(
                        onClick = {
                            busy = true; errorMsg = ""
                            scope.launch {
                                runCatching { CodeBihinRepository.replySupportTicket(ticket.ticketId, replyText) }
                                    .onSuccess { replyText = "" }
                                    .onFailure { errorMsg = it.localizedMessage ?: "Reply failed." }
                                busy = false
                            }
                        },
                        enabled = !busy && replyText.isNotBlank()
                    ) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send") }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                ErrorBanner(errorMsg)
                Surface(color = CodeBihinColors.PrimaryBlueLight, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("You • ${formatFullDateTime(ticket.createdAtMs)}", style = MaterialTheme.typography.labelSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(ticket.message, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            items(replies, key = { it.replyId }) { rep ->
                val isOwner = rep.senderRole == "OWNER"
                Surface(
                    color = if (isOwner) CodeBihinColors.SuccessSoft else CodeBihinColors.SurfaceSoft,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            "${if (isOwner) "CodeBihin Support" else "You"} • ${formatFullDateTime(rep.createdAtMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isOwner) CodeBihinColors.SuccessGreen else CodeBihinColors.TextSecondary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(rep.message, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusChip(status: String) {
    val (bg, fg) = when (status) {
        "OPEN" -> CodeBihinColors.PrimaryBlueLight to CodeBihinColors.PrimaryBlueDark
        "IN_PROGRESS" -> CodeBihinColors.WarningSoft to CodeBihinColors.WarningAmber
        "RESOLVED" -> CodeBihinColors.SuccessSoft to CodeBihinColors.SuccessGreen
        else -> CodeBihinColors.SurfaceSoft to CodeBihinColors.TextSecondary
    }
    Surface(color = bg, shape = RoundedCornerShape(10.dp)) {
        Text(status, color = fg, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
    }
}

@Composable
fun PrivacyPolicyScreen(
    customPolicyText: String = "",
    contactEmail: String = "",
    onBack: () -> Unit
) {
    val effectiveEmail = contactEmail.trim().ifBlank { BuildConfig.SUPPORT_EMAIL }
    Scaffold(
        containerColor = Color.White,
        topBar = { SimpleBackTopBar("Privacy Policy", onBack = onBack) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("CodeBihin Messaging Privacy Policy", style = MaterialTheme.typography.titleLarge)
            if (customPolicyText.isNotBlank()) {
                Text(
                    customPolicyText.trim(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = CodeBihinColors.TextSecondary
                )
            } else {
                PolicyParagraph("Identity & Verification", "We use Firebase Authentication and your verified email and mandatory mobile number (E.164 format) to prevent duplicate accounts. Mobile numbers are protected using HMAC-SHA256 hashing and are never exposed in public profiles or contact discovery.")
                PolicyParagraph("Message Security Disclosure", "Messages are encrypted at the application layer using Google Cloud KMS envelope encryption (AES-256-GCM) before storage in Cloud Firestore. This is NOT end-to-end encryption. CodeBihin's trusted server-side backend processes encrypted messages during authorized delivery and permitted moderation.")
                PolicyParagraph("Google Drive Data", "Profile pictures and encrypted chat backups are stored solely inside your own personal Google Drive using the narrow drive.file scope. CodeBihin never stores access tokens or backups in the owner's Drive.")
                PolicyParagraph("Blocking & Administration", "Users can block other users directionally. CodeBihin administration can restrict communication between accounts or block accounts to maintain platform safety, with actions recorded in audit logs.")
            }
            PolicyParagraph("Contact & Support", "Support inquiries are managed inside CodeBihin via Firestore or by emailing $effectiveEmail using your own email client. We do not send automated emails via third-party SMTP services.")
        }
    }
}

@Composable
private fun PolicyParagraph(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = CodeBihinColors.PrimaryBlueDark)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = CodeBihinColors.TextSecondary)
    }
}

@Composable
fun AboutScreen(
    customAboutText: String = "",
    contactEmail: String = "",
    websiteUrl: String = "",
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val effectiveEmail = contactEmail.trim().ifBlank { BuildConfig.SUPPORT_EMAIL }
    val effectiveWebsite = websiteUrl.trim().takeIf { it.startsWith("https://") } ?: "https://codebihin.in"
    Scaffold(
        containerColor = Color.White,
        topBar = { SimpleBackTopBar("About CodeBihin", onBack = onBack) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Spacer(Modifier.height(20.dp))
            Surface(color = CodeBihinColors.PrimaryBlue, shape = RoundedCornerShape(22.dp), modifier = Modifier.size(72.dp)) {
                Box(contentAlignment = Alignment.Center) { CodeBihinLogoBadge(size = 64.dp) }
            }
            Text("CodeBihin", style = MaterialTheme.typography.headlineMedium)
            Text(
                customAboutText.trim().ifBlank { "Official CodeBihin Messaging Platform" },
                style = MaterialTheme.typography.bodyMedium,
                color = CodeBihinColors.TextSecondary,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            InfoBanner("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) • Package: in.codebihin.messaging")
            Text("Official Support: $effectiveEmail", style = MaterialTheme.typography.bodySmall)
            Text(
                "Website: $effectiveWebsite",
                style = MaterialTheme.typography.bodySmall,
                color = CodeBihinColors.PrimaryBlue,
                modifier = Modifier.clickable {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(effectiveWebsite))) }
                }
            )
            Text("Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} (SDK ${android.os.Build.VERSION.SDK_INT})", style = MaterialTheme.typography.bodySmall, color = CodeBihinColors.TextSecondary)
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    val latestApk = `in`.codebihin.messaging.data.OwnerUpdatesApi.latestReleaseFlow.value?.apkUrl.orEmpty()
                    val shareText = buildString {
                        append("Join me on CodeBihin Messaging (v${BuildConfig.VERSION_NAME})!\n")
                        if (latestApk.startsWith("https://")) append("Android APK: $latestApk\n")
                        append("Website: $effectiveWebsite\n")
                        append("Web Messaging: https://priyabratacare-source.github.io/CodeBihin-Owner/chat.html")
                    }
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "CodeBihin Messaging App")
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    runCatching { context.startActivity(Intent.createChooser(share, "Share CodeBihin App")) }
                },
                colors = ButtonDefaults.buttonColors(containerColor = CodeBihinColors.PrimaryBlue)
            ) {
                Text("Share CodeBihin App & Link")
            }
        }
    }
}
