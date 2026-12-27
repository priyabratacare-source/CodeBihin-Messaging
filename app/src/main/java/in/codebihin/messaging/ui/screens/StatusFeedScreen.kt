package `in`.codebihin.messaging.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.FirebaseFirestore
import `in`.codebihin.messaging.ui.components.AvatarCircle
import `in`.codebihin.messaging.ui.components.EmptyPlaceholder
import `in`.codebihin.messaging.ui.components.SimpleBackTopBar
import `in`.codebihin.messaging.ui.components.formatTimestamp
import `in`.codebihin.messaging.ui.theme.CodeBihinColors
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

data class StatusPost(
    val id: String = "",
    val uid: String = "",
    val displayName: String = "",
    val type: String = "TEXT",
    val text: String = "",
    val mediaUrl: String = "",
    val viewers: List<String> = emptyList(),
    val createdAtMs: Long = 0L,
    val expiresAtMs: Long = 0L
)

@Composable
fun StatusFeedScreen(
    myUid: String,
    myName: String,
    onBack: () -> Unit
) {
    val db = remember { FirebaseFirestore.getInstance() }
    val scope = rememberCoroutineScope()
    var statuses by remember { mutableStateOf<List<StatusPost>>(emptyList()) }
    var showPostDialog by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("") }
    var viewingStatus by remember { mutableStateOf<StatusPost?>(null) }

    DisposableEffect(Unit) {
        val reg = db.collection("statuses").addSnapshotListener { snap, _ ->
            val now = System.currentTimeMillis()
            statuses = snap?.documents?.mapNotNull { d ->
                val exp = d.getLong("expiresAtMs") ?: 0L
                if (exp in 1..now) return@mapNotNull null
                StatusPost(
                    id = d.id,
                    uid = d.getString("uid").orEmpty(),
                    displayName = d.getString("displayName").orEmpty(),
                    type = d.getString("type") ?: "TEXT",
                    text = d.getString("text").orEmpty(),
                    mediaUrl = d.getString("mediaUrl").orEmpty(),
                    viewers = (d.get("viewers") as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                    createdAtMs = d.getLong("createdAtMs") ?: 0L,
                    expiresAtMs = exp
                )
            }?.sortedByDescending { it.createdAtMs } ?: emptyList()
        }
        onDispose { reg.remove() }
    }

    Scaffold(
        containerColor = Color.White,
        topBar = { SimpleBackTopBar(title = "Status", subtitle = "24-hour updates", onBack = onBack) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showPostDialog = true },
                containerColor = Color(0xFF0B4447),
                contentColor = Color.White,
                shape = CircleShape
            ) { Icon(Icons.Filled.Add, "Post Status") }
        }
    ) { padding ->
        if (statuses.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding)) {
                EmptyPlaceholder(
                    icon = Icons.Filled.AutoAwesome,
                    title = "No status updates yet",
                    subtitle = "Share a 24-hour text update with your CodeBihin contacts.",
                    actionLabel = "Post Status",
                    onAction = { showPostDialog = true }
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(statuses, key = { it.id }) { st ->
                    Surface(
                        color = Color(0xFFF8FAFC),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().clickable { viewingStatus = st }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AvatarCircle(
                                name = st.displayName.ifBlank { "U" },
                                size = 48.dp,
                                backgroundColor = Color(0xFFD1FAE5),
                                contentColor = Color(0xFF065F46)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (st.uid == myUid) "My Status" else st.displayName.ifBlank { "User" },
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    st.text.ifBlank { "Photo status" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CodeBihinColors.TextSecondary,
                                    maxLines = 1
                                )
                            }
                            Text(
                                formatTimestamp(st.createdAtMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = CodeBihinColors.TextSecondary
                            )
                            if (st.uid == myUid) {
                                IconButton(onClick = {
                                    scope.launch { runCatching { db.collection("statuses").document(st.id).delete().await() } }
                                }) {
                                    Icon(Icons.Filled.Delete, "Delete", tint = CodeBihinColors.DangerRed)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPostDialog) {
        AlertDialog(
            onDismissRequest = { showPostDialog = false },
            title = { Text("Post 24h Status") },
            text = {
                OutlinedTextField(
                    value = statusText,
                    onValueChange = { statusText = it.take(300) },
                    label = { Text("What's on your mind?") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            dismissButton = { TextButton(onClick = { showPostDialog = false }) { Text("Cancel") } },
            confirmButton = {
                Button(onClick = {
                    val txt = statusText.trim()
                    if (txt.isEmpty()) return@Button
                    showPostDialog = false
                    statusText = ""
                    val now = System.currentTimeMillis()
                    scope.launch {
                        runCatching {
                            db.collection("statuses").add(
                                mapOf(
                                    "uid" to myUid,
                                    "displayName" to myName,
                                    "type" to "TEXT",
                                    "text" to txt,
                                    "bgColor" to "#0B4447",
                                    "mediaUrl" to "",
                                    "viewers" to listOf(myUid),
                                    "createdAtMs" to now,
                                    "expiresAtMs" to (now + 86_400_000L)
                                )
                            ).await()
                        }
                    }
                }) { Text("Post") }
            }
        )
    }

    viewingStatus?.let { st ->
        AlertDialog(
            onDismissRequest = { viewingStatus = null },
            title = { Text(st.displayName.ifBlank { "Status" }) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF0B4447))
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(st.text.ifBlank { "Photo Status" }, color = Color.White, style = MaterialTheme.typography.titleMedium)
                    }
                    Text("Posted ${formatTimestamp(st.createdAtMs)} • ${st.viewers.size} views", style = MaterialTheme.typography.labelSmall)
                }
            },
            confirmButton = { TextButton(onClick = { viewingStatus = null }) { Text("Close") } }
        )
    }
}
