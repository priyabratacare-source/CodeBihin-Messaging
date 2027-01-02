package `in`.codebihin.messaging.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.Verified
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import `in`.codebihin.messaging.ui.theme.CodeBihinColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Visual-only helper for rendering the verified badge beside the authorized CodeBihin Owner's name.
 * Never use this alone to grant privileged actions — always enforce owner custom claims on backend/actions.
 */
object OwnerIdentity {
    const val OWNER_UID = "hSh58t8r50XwkEpqyYxkMtYQdux2"
    const val OWNER_EMAIL = "priyabratapatra2007@gmail.com"

    fun isOwner(uid: String? = null, email: String? = null, role: String? = null): Boolean {
        if (!uid.isNullOrBlank() && uid == OWNER_UID) return true
        if (!role.isNullOrBlank() && role.equals("owner", ignoreCase = true)) return true
        if (!email.isNullOrBlank() && email.equals(OWNER_EMAIL, ignoreCase = true)) return true
        return false
    }
}

/**
 * In-memory cache of verified user badges loaded from `publicProfiles`.
 * Strictly for visual badge rendering; backend/owner rules govern actual privileges.
 */
object VerifiedUsersCache {
    data class BadgeInfo(
        val verified: Boolean = false,
        val reason: String = "",
        val verifiedAtMs: Long = 0L
    )

    private val map = java.util.concurrent.ConcurrentHashMap<String, BadgeInfo>()

    fun put(uid: String, verified: Boolean, reason: String = "", verifiedAtMs: Long = 0L) {
        if (uid.isBlank()) return
        map[uid] = BadgeInfo(verified, reason, verifiedAtMs)
    }

    fun isVerified(uid: String): Boolean = map[uid]?.verified == true
    fun reason(uid: String): String = map[uid]?.reason.orEmpty()
    fun verifiedAtMs(uid: String): Long = map[uid]?.verifiedAtMs ?: 0L
}

@Composable
fun OwnerVerifiedBadge(
    size: Dp = 16.dp,
    modifier: Modifier = Modifier,
    isOwnerBadge: Boolean = true,
    verifiedReason: String = "",
    verifiedAtMs: Long = 0L,
    displayName: String = ""
) {
    var showDialog by remember { mutableStateOf(false) }
    val tint = if (isOwnerBadge) Color(0xFFF59E0B) else Color(0xFF1D9BF0)
    val desc = if (isOwnerBadge) "Owner Verified" else "Official User Verified"

    Icon(
        imageVector = Icons.Filled.Verified,
        contentDescription = desc,
        tint = tint,
        modifier = modifier
            .size(size)
            .clickable { showDialog = true }
    )

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Filled.Verified,
                    contentDescription = desc,
                    tint = tint,
                    modifier = Modifier.size(36.dp)
                )
            },
            title = {
                Text(
                    if (isOwnerBadge) "Owner Verified" else "Official User Verified",
                    fontWeight = FontWeight.Bold,
                    color = if (isOwnerBadge) Color(0xFFB45309) else Color(0xFF0369A1)
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (displayName.isNotBlank()) {
                        Text(displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        if (isOwnerBadge)
                            "This is the official verified account of the CodeBihin Platform Owner."
                        else
                            "This account has been officially verified by CodeBihin administration.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CodeBihinColors.TextSecondary
                    )
                    if (!isOwnerBadge && verifiedReason.isNotBlank()) {
                        Surface(color = Color(0xFFE0F2FE), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "Reason: $verifiedReason",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFF0369A1),
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                    if (!isOwnerBadge && verifiedAtMs > 0L) {
                        Text(
                            "Verified on: ${formatFullDateTime(verifiedAtMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = CodeBihinColors.TextSecondary
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) { Text("Close") }
            }
        )
    }
}

@Composable
fun OwnerNameWithBadge(
    name: String,
    showBadge: Boolean,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleMedium,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    badgeSize: Dp = 16.dp,
    maxLines: Int = 1,
    isOwnerBadge: Boolean = true,
    verifiedReason: String = "",
    verifiedAtMs: Long = 0L
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = name,
            style = style,
            color = color,
            fontWeight = fontWeight,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (showBadge) {
            Spacer(Modifier.width(4.dp))
            OwnerVerifiedBadge(
                size = badgeSize,
                isOwnerBadge = isOwnerBadge,
                verifiedReason = verifiedReason,
                verifiedAtMs = verifiedAtMs,
                displayName = name
            )
        }
    }
}

@Composable
fun CodeBihinLogoBadge(size: Dp = 44.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Filled.ChatBubbleOutline,
            contentDescription = "CodeBihin",
            tint = Color.White,
            modifier = Modifier.size(size * 0.56f)
        )
    }
}

@Composable
fun AvatarCircle(
    name: String,
    size: Dp = 48.dp,
    online: Boolean = false,
    photoUrl: String = "",
    backgroundColor: Color = CodeBihinColors.PrimaryBlueLight,
    contentColor: Color = CodeBihinColors.PrimaryBlueDark
) {
    val initial = name.trim().take(1).uppercase(Locale.getDefault()).ifEmpty { "C" }
    var bmp by androidx.compose.runtime.remember(photoUrl) {
        androidx.compose.runtime.mutableStateOf(avatarBitmapCache[photoUrl])
    }
    androidx.compose.runtime.LaunchedEffect(photoUrl) {
        if (bmp == null && photoUrl.startsWith("http")) {
            val loaded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val conn = (java.net.URL(photoUrl).openConnection() as java.net.HttpURLConnection).apply {
                        connectTimeout = 5000
                        readTimeout = 7000
                        instanceFollowRedirects = true
                    }
                    conn.inputStream.use { android.graphics.BitmapFactory.decodeStream(it) }
                }.getOrNull()
            }
            if (loaded != null) {
                avatarBitmapCache[photoUrl] = loaded
                bmp = loaded
            }
        }
    }
    Box(modifier = Modifier.size(size)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(backgroundColor),
            contentAlignment = Alignment.Center
        ) {
            if (bmp != null) {
                androidx.compose.foundation.Image(
                    bitmap = bmp!!.asImageBitmap(),
                    contentDescription = name,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(CircleShape)
                )
            } else {
                Text(
                    text = initial,
                    color = contentColor,
                    style = if (size >= 56.dp) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        if (online) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(13.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(CodeBihinColors.SuccessGreen)
            )
        }
    }
}

private val avatarBitmapCache = object : LinkedHashMap<String, android.graphics.Bitmap>(32, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, android.graphics.Bitmap>?): Boolean = size > 40
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimpleBackTopBar(
    title: String,
    subtitle: String? = null,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {}
) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.White,
            titleContentColor = CodeBihinColors.TextPrimary,
            navigationIconContentColor = CodeBihinColors.TextPrimary,
            actionIconContentColor = CodeBihinColors.TextPrimary
        ),
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
        },
        title = {
            Column {
                Text(title, style = MaterialTheme.typography.titleLarge)
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = CodeBihinColors.TextSecondary
                    )
                }
            }
        },
        actions = actions
    )
}

@Composable
fun ErrorBanner(message: String, modifier: Modifier = Modifier) {
    if (message.isBlank()) return
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = CodeBihinColors.DangerSoft,
        shape = MaterialTheme.shapes.medium
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                Icons.Filled.ErrorOutline,
                contentDescription = null,
                tint = CodeBihinColors.DangerRed,
                modifier = Modifier.size(18.dp)
            )
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = CodeBihinColors.DangerRed
            )
        }
    }
}

@Composable
fun InfoBanner(message: String, modifier: Modifier = Modifier) {
    if (message.isBlank()) return
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = CodeBihinColors.PrimaryBlueLight,
        shape = MaterialTheme.shapes.medium
    ) {
        Text(
            text = message,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            style = MaterialTheme.typography.bodySmall,
            color = CodeBihinColors.PrimaryBlueDark
        )
    }
}

@Composable
fun EncryptionNoticeBanner(onLearnMore: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        color = Color(0xFFFFF8DB),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "🔒 Messages and calls are protected with CodeBihin security. Tap Learn more to read our Privacy Policy.",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF78350F),
                textAlign = TextAlign.Center
            )
            Text(
                "Learn more",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF0B4447),
                modifier = Modifier.clickable(onClick = onLearnMore).padding(top = 2.dp)
            )
        }
    }
}

@Composable
fun EmptyPlaceholder(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(CodeBihinColors.PrimaryBlueLight),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = CodeBihinColors.PrimaryBlue, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = CodeBihinColors.TextSecondary,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
fun LoadingScreen(label: String = "Loading CodeBihin…") {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = CodeBihinColors.PrimaryBlue)
            Spacer(Modifier.height(14.dp))
            Text(label, style = MaterialTheme.typography.bodyMedium, color = CodeBihinColors.TextSecondary)
        }
    }
}

fun formatTimestamp(ms: Long): String {
    if (ms <= 0L) return ""
    val now = Date()
    val date = Date(ms)
    val sameDay = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(now) ==
        SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(date)
    return if (sameDay) {
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(date)
    } else {
        SimpleDateFormat("d MMM", Locale.getDefault()).format(date)
    }
}

fun formatFullDateTime(ms: Long): String {
    if (ms <= 0L) return "—"
    return SimpleDateFormat("d MMM yyyy, h:mm a", Locale.getDefault()).format(Date(ms))
}

fun formatBytes(bytes: Long): String {
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
        else -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
    }
}
