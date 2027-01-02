package `in`.codebihin.messaging.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import `in`.codebihin.messaging.data.CodeBihinRepository
import `in`.codebihin.messaging.data.DirectoryUser
import `in`.codebihin.messaging.data.PhoneUtils
import `in`.codebihin.messaging.ui.components.AvatarCircle
import `in`.codebihin.messaging.ui.components.EmptyPlaceholder
import `in`.codebihin.messaging.ui.components.ErrorBanner
import `in`.codebihin.messaging.ui.components.SimpleBackTopBar
import `in`.codebihin.messaging.ui.theme.CodeBihinColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ContactsScreen(
    myDisplayName: String,
    onBack: () -> Unit,
    onStartChat: (conversationId: String, peerUid: String, peerName: String, peerPhotoDriveId: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hasContactsPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var searchQuery by remember { mutableStateOf("") }
    var matchedUsers by remember { mutableStateOf<List<DirectoryUser>>(emptyList()) }
    var directoryUsers by remember { mutableStateOf<List<DirectoryUser>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }

    suspend fun loadMatchesAndDirectory() {
        loading = true
        errorMsg = ""
        runCatching {
            directoryUsers = CodeBihinRepository.listApprovedDirectory()
            if (hasContactsPermission) {
                val numbers = readDevicePhoneNumbers(context)
                if (numbers.isNotEmpty()) {
                    matchedUsers = CodeBihinRepository.matchContacts(numbers)
                }
            }
        }.onFailure { err ->
            errorMsg = err.localizedMessage ?: "Could not load contacts."
        }
        loading = false
    }

    val contactsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasContactsPermission = granted
        scope.launch { loadMatchesAndDirectory() }
    }

    LaunchedEffect(Unit) {
        loadMatchesAndDirectory()
    }

    val allUsers = remember(matchedUsers, directoryUsers, searchQuery) {
        val merged = (matchedUsers + directoryUsers).distinctBy { it.uid }
        if (searchQuery.isBlank()) merged
        else merged.filter { it.displayName.contains(searchQuery, ignoreCase = true) }
    }

    Scaffold(
        containerColor = Color.White,
        topBar = {
            SimpleBackTopBar(
                title = "Contacts",
                subtitle = "Private mobile numbers stay hidden",
                onBack = onBack
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color.White)
        ) {
            if (!hasContactsPermission) {
                Surface(
                    color = CodeBihinColors.PrimaryBlueLight,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Filled.Contacts, null, tint = CodeBihinColors.PrimaryBlue)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Discover Contacts", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Allow contacts access to securely find friends on CodeBihin.",
                                style = MaterialTheme.typography.bodySmall,
                                color = CodeBihinColors.TextSecondary
                            )
                        }
                        Button(
                            onClick = { contactsLauncher.launch(Manifest.permission.READ_CONTACTS) },
                            shape = RoundedCornerShape(14.dp)
                        ) { Text("Allow") }
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search by name…") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )

            ErrorBanner(errorMsg, modifier = Modifier.padding(horizontal = 16.dp))

            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = CodeBihinColors.PrimaryBlue)
                }
            } else if (allUsers.isEmpty()) {
                EmptyPlaceholder(
                    icon = Icons.Filled.Contacts,
                    title = "No registered users found",
                    subtitle = "Approved CodeBihin accounts will appear here when available."
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(allUsers, key = { it.uid }) { user ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        loading = true
                                        runCatching {
                                            CodeBihinRepository.createOrGetConversation(user.uid, myDisplayName)
                                        }.onSuccess { conv ->
                                            onStartChat(conv.conversationId, conv.peerUid, conv.peerName, conv.peerPhotoDriveId)
                                        }.onFailure { err ->
                                            errorMsg = err.localizedMessage ?: "Cannot start conversation."
                                        }
                                        loading = false
                                    }
                                }
                                .padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AvatarCircle(name = user.displayName, size = 46.dp, online = user.online)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                val uIsOwner = `in`.codebihin.messaging.ui.components.OwnerIdentity.isOwner(uid = user.uid)
                                `in`.codebihin.messaging.ui.components.OwnerNameWithBadge(
                                    name = user.displayName,
                                    showBadge = uIsOwner || user.verified,
                                    isOwnerBadge = uIsOwner,
                                    verifiedReason = user.verifiedReason,
                                    verifiedAtMs = user.verifiedAtMs,
                                    style = MaterialTheme.typography.titleMedium,
                                    badgeSize = 15.dp
                                )
                                Text(
                                    "Tap to start conversation",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CodeBihinColors.PrimaryBlue
                                )
                            }
                        }
                        HorizontalDivider(
                            color = CodeBihinColors.BorderLight.copy(alpha = 0.6f),
                            modifier = Modifier.padding(start = 76.dp, end = 16.dp)
                        )
                    }
                }
            }
        }
    }
}

private suspend fun readDevicePhoneNumbers(context: Context): List<String> = withContext(Dispatchers.IO) {
    val set = linkedSetOf<String>()
    val cursor = context.contentResolver.query(
        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
        arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
        null,
        null,
        null
    ) ?: return@withContext emptyList()
    cursor.use { c ->
        val idx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
        while (c.moveToNext() && set.size < 200) {
            if (idx < 0) continue
            val raw = c.getString(idx) ?: continue
            val e164 = PhoneUtils.normalizeToE164(raw) ?: continue
            set.add(e164)
        }
    }
    set.toList()
}
