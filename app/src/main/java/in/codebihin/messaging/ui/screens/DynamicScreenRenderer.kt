package `in`.codebihin.messaging.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import `in`.codebihin.messaging.data.DibComponent
import `in`.codebihin.messaging.data.DibScreen
import `in`.codebihin.messaging.data.LiveUiConfig
import `in`.codebihin.messaging.ui.components.SimpleBackTopBar
import `in`.codebihin.messaging.ui.theme.CodeBihinColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * CB-DIB Schema-Driven Dynamic Screen Renderer.
 *
 * Security guarantee:
 * - Only renders preinstalled native Material 3 Jetpack Compose widgets.
 * - Executes strictly allowlisted actions (never executes JS, DEX, or arbitrary code).
 */
fun dibIconFor(name: String): ImageVector = when (name.trim().lowercase()) {
    "info" -> Icons.Filled.Info
    "bolt" -> Icons.Filled.Bolt
    "services", "apps" -> Icons.Filled.Apps
    "help", "support" -> Icons.Filled.HelpOutline
    "heart" -> Icons.Filled.Favorite
    "settings" -> Icons.Filled.Settings
    "bell" -> Icons.Filled.Notifications
    "shield" -> Icons.Filled.Shield
    "home" -> Icons.Filled.Home
    "shop", "store" -> Icons.Filled.Storefront
    "campaign", "announce" -> Icons.Filled.Campaign
    "chat" -> Icons.Filled.ChatBubbleOutline
    "groups" -> Icons.Filled.Groups
    else -> Icons.Filled.AutoAwesome
}

@Composable
fun DynamicScreenView(
    screen: DibScreen,
    isOnline: Boolean = true,
    onBack: () -> Unit,
    onOpenScreen: (String) -> Unit,
    onOpenChats: () -> Unit,
    onOpenContacts: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val screenBg = remember(screen.bgHex) { LiveUiConfig.parseHexColor(screen.bgHex, Color.White) }
    val accent = remember(screen.accentHex) { LiveUiConfig.parseHexColor(screen.accentHex, Color(0xFF19B5AF)) }
    var dialogTitle by remember { mutableStateOf("") }
    var dialogBody by remember { mutableStateOf("") }

    fun handleAction(c: DibComponent) {
        when (c.actionType) {
            "open_screen" -> if (c.actionTarget.isNotBlank()) onOpenScreen(c.actionTarget.trim().lowercase())
            "open_chats" -> onOpenChats()
            "open_contacts" -> onOpenContacts()
            "open_settings" -> onOpenSettings()
            "show_dialog" -> {
                dialogTitle = c.title.ifBlank { c.label.ifBlank { screen.name } }
                dialogBody = c.actionTarget.ifBlank { c.body.ifBlank { "Updated remotely via CodeBihin CB-DIB." } }
            }
            "open_url" -> {
                val url = c.actionTarget.trim()
                if (url.startsWith("https://") || url.startsWith("http://")) {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                }
            }
            else -> Unit
        }
    }

    Scaffold(
        containerColor = screenBg,
        topBar = {
            SimpleBackTopBar(
                title = screen.name,
                subtitle = screen.description.ifBlank { "Live Remote Screen • v${screen.version}" },
                onBack = onBack
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (!isOnline) {
                Surface(color = CodeBihinColors.WarningSoft, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.WifiOff, null, tint = CodeBihinColors.WarningAmber, modifier = Modifier.size(16.dp))
                        Text(
                            "Offline — showing cached screen. Reconnecting automatically…",
                            color = CodeBihinColors.WarningAmber,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }

            if (screen.components.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(accent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(dibIconFor(screen.icon), null, tint = accent, modifier = Modifier.size(30.dp))
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(screen.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        if (screen.description.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(screen.description, color = CodeBihinColors.TextSecondary, textAlign = TextAlign.Center)
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(screen.components, key = { it.id }) { comp ->
                        RenderDibComponent(
                            comp = comp,
                            accent = accent,
                            onAction = { handleAction(comp) }
                        )
                    }
                    item {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Rendered dynamically via CodeBihin CB-DIB • v${screen.version} (Safe Allowlist Engine)",
                            style = MaterialTheme.typography.labelSmall,
                            color = CodeBihinColors.TextSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }

    if (dialogBody.isNotBlank()) {
        AlertDialog(
            onDismissRequest = { dialogBody = "" },
            title = { Text(dialogTitle) },
            text = { Text(dialogBody) },
            confirmButton = {
                TextButton(onClick = { dialogBody = "" }) { Text("OK") }
            }
        )
    }
}

@Composable
private fun RenderDibComponent(
    comp: DibComponent,
    accent: Color,
    onAction: () -> Unit
) {
    val bg = remember(comp.bgHex) {
        if (comp.bgHex.isNotBlank()) LiveUiConfig.parseHexColor(comp.bgHex, Color.Transparent) else Color.Transparent
    }
    val txtColor = remember(comp.textHex) {
        if (comp.textHex.isNotBlank()) LiveUiConfig.parseHexColor(comp.textHex, CodeBihinColors.TextPrimary)
        else CodeBihinColors.TextPrimary
    }
    val align = when (comp.align) {
        "center" -> TextAlign.Center
        "end" -> TextAlign.End
        else -> TextAlign.Start
    }
    val hAlign = when (comp.align) {
        "center" -> Alignment.CenterHorizontally
        "end" -> Alignment.End
        else -> Alignment.Start
    }
    val pad = comp.paddingDp.coerceIn(4, 32).dp
    val rad = comp.radiusDp.coerceIn(0, 32).dp
    val clickableMod = if (comp.actionType != "none") Modifier.clickable(onClick = onAction) else Modifier

    when (comp.type) {
        "heading" -> Text(
            text = comp.title.ifBlank { comp.label.ifBlank { comp.body } },
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = if (comp.textHex.isNotBlank()) txtColor else CodeBihinColors.TextPrimary,
            textAlign = align,
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
        )

        "text", "rich_text" -> Surface(
            color = if (comp.bgHex.isNotBlank()) bg else Color.Transparent,
            shape = RoundedCornerShape(rad),
            modifier = Modifier.fillMaxWidth().then(clickableMod)
        ) {
            Column(modifier = Modifier.padding(if (comp.bgHex.isNotBlank()) pad else 2.dp), horizontalAlignment = hAlign) {
                if (comp.title.isNotBlank()) {
                    Text(comp.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = txtColor, textAlign = align)
                    Spacer(Modifier.height(3.dp))
                }
                if (comp.body.isNotBlank()) {
                    Text(
                        comp.body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (comp.textHex.isNotBlank()) txtColor else CodeBihinColors.TextSecondary,
                        textAlign = align
                    )
                }
            }
        }

        "banner", "announcement" -> {
            val isAnnounce = comp.type == "announcement"
            val surfaceColor = if (comp.bgHex.isNotBlank()) bg else if (isAnnounce) Color(0xFFFFFBEB) else accent.copy(alpha = 0.12f)
            val fgColor = if (comp.textHex.isNotBlank()) txtColor else if (isAnnounce) Color(0xFF92400E) else accent
            Surface(
                color = surfaceColor,
                shape = RoundedCornerShape(rad),
                modifier = Modifier.fillMaxWidth().then(clickableMod)
            ) {
                Row(
                    modifier = Modifier.padding(pad),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(fgColor.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (isAnnounce) Icons.Filled.Campaign else Icons.Filled.AutoAwesome,
                            null,
                            tint = fgColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        if (comp.title.isNotBlank()) {
                            Text(comp.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = fgColor)
                        }
                        if (comp.body.isNotBlank()) {
                            Text(comp.body, style = MaterialTheme.typography.bodySmall, color = fgColor.copy(alpha = 0.9f))
                        }
                    }
                }
            }
        }

        "card", "info_panel" -> Surface(
            color = if (comp.bgHex.isNotBlank()) bg else Color(0xFFF8FAFC),
            shape = RoundedCornerShape(rad),
            tonalElevation = 0.dp,
            shadowElevation = if (comp.type == "card") 2.dp else 0.dp,
            modifier = Modifier.fillMaxWidth().then(clickableMod)
        ) {
            Column(modifier = Modifier.padding(pad), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = hAlign) {
                if (comp.imageUrl.isNotBlank()) {
                    RemoteImageBox(url = comp.imageUrl, cornerRadiusDp = (comp.radiusDp - 4).coerceAtLeast(6))
                }
                if (comp.title.isNotBlank()) {
                    Text(comp.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = txtColor, textAlign = align)
                }
                if (comp.body.isNotBlank()) {
                    Text(
                        comp.body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (comp.textHex.isNotBlank()) txtColor.copy(alpha = 0.9f) else CodeBihinColors.TextSecondary,
                        textAlign = align
                    )
                }
                if (comp.label.isNotBlank() && comp.actionType != "none") {
                    TextButton(onClick = onAction, contentPadding = PaddingValues(0.dp)) {
                        Text(comp.label, color = accent, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        "image" -> if (comp.imageUrl.isNotBlank()) {
            Column(modifier = Modifier.fillMaxWidth().then(clickableMod)) {
                RemoteImageBox(url = comp.imageUrl, cornerRadiusDp = comp.radiusDp)
                if (comp.title.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(comp.title, style = MaterialTheme.typography.labelMedium, color = CodeBihinColors.TextSecondary)
                }
            }
        }

        "button" -> {
            val btnBg = if (comp.bgHex.isNotBlank()) bg else accent
            val btnFg = if (comp.textHex.isNotBlank()) txtColor else Color.White
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(rad),
                colors = ButtonDefaults.buttonColors(containerColor = btnBg, contentColor = btnFg),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Text(comp.label.ifBlank { comp.title.ifBlank { "Continue" } }, fontWeight = FontWeight.SemiBold)
            }
        }

        "web_link" -> Surface(
            color = if (comp.bgHex.isNotBlank()) bg else CodeBihinColors.PrimaryBlueLight,
            shape = RoundedCornerShape(rad),
            modifier = Modifier.fillMaxWidth().clickable(onClick = onAction)
        ) {
            Row(
                modifier = Modifier.padding(pad),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(comp.title.ifBlank { comp.label.ifBlank { "Open Link" } }, fontWeight = FontWeight.SemiBold, color = accent)
                    if (comp.body.isNotBlank()) {
                        Text(comp.body, style = MaterialTheme.typography.bodySmall, color = CodeBihinColors.TextSecondary)
                    }
                }
                Icon(Icons.AutoMirrored.Filled.OpenInNew, null, tint = accent, modifier = Modifier.size(18.dp))
            }
        }

        "expandable" -> {
            var expanded by remember { mutableStateOf(false) }
            Surface(
                color = if (comp.bgHex.isNotBlank()) bg else CodeBihinColors.SurfaceSoft,
                shape = RoundedCornerShape(rad),
                modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }
            ) {
                Column(modifier = Modifier.padding(pad)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            comp.title.ifBlank { "More details" },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = txtColor,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = accent)
                    }
                    AnimatedVisibility(visible = expanded) {
                        Text(
                            comp.body,
                            style = MaterialTheme.typography.bodySmall,
                            color = CodeBihinColors.TextSecondary,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            }
        }

        "progress" -> Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (comp.title.isNotBlank()) {
                Text(comp.title, style = MaterialTheme.typography.labelMedium, color = txtColor)
            }
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)), color = accent)
        }

        "divider" -> HorizontalDivider(color = CodeBihinColors.BorderLight, modifier = Modifier.padding(vertical = 4.dp))
    }
}

private val dibImageCache = object : LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean = size > 18
}

@Composable
private fun RemoteImageBox(url: String, cornerRadiusDp: Int = 14) {
    var bitmap by remember(url) { mutableStateOf(dibImageCache[url]) }
    var failed by remember(url) { mutableStateOf(false) }

    LaunchedEffect(url) {
        if (bitmap == null && url.startsWith("http")) {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 6000
                        readTimeout = 8000
                        instanceFollowRedirects = true
                    }
                    conn.inputStream.use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
            }
            if (loaded != null) {
                dibImageCache[url] = loaded
                bitmap = loaded
            } else {
                failed = true
            }
        }
    }

    val shape = RoundedCornerShape(cornerRadiusDp.dp)
    if (bitmap != null) {
        Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp, max = 240.dp)
                .clip(shape)
        )
    } else if (!failed) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .clip(shape)
                .background(CodeBihinColors.SurfaceSoft),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
        }
    }
}
