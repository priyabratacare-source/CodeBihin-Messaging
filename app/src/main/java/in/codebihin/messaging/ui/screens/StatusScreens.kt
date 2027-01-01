package `in`.codebihin.messaging.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import `in`.codebihin.messaging.ui.theme.CodeBihinColors

@Composable
private fun AccountStatusScaffold(
    icon: ImageVector,
    tint: Color,
    bgTint: Color,
    title: String,
    body: String,
    detail: String = "",
    primaryLabel: String? = null,
    onPrimary: (() -> Unit)? = null,
    onSignOut: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            color = bgTint,
            shape = RoundedCornerShape(26.dp),
            modifier = Modifier.size(88.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(44.dp))
            }
        }
        Spacer(Modifier.height(22.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodyLarge,
            color = CodeBihinColors.TextSecondary,
            textAlign = TextAlign.Center
        )
        if (detail.isNotBlank()) {
            Spacer(Modifier.height(14.dp))
            Surface(color = bgTint, shape = RoundedCornerShape(14.dp)) {
                Text(
                    detail,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = tint,
                    textAlign = TextAlign.Center
                )
            }
        }
        Spacer(Modifier.height(28.dp))
        if (primaryLabel != null && onPrimary != null) {
            Button(
                onClick = onPrimary,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) { Text(primaryLabel) }
            Spacer(Modifier.height(10.dp))
        }
        OutlinedButton(
            onClick = onSignOut,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) { Text("Sign Out") }
    }
}

@Composable
fun ApprovalPendingScreen(
    email: String,
    phoneMasked: String,
    onSignOut: () -> Unit
) {
    AccountStatusScaffold(
        icon = Icons.Filled.HourglassTop,
        tint = CodeBihinColors.WarningAmber,
        bgTint = CodeBihinColors.WarningSoft,
        title = "Owner Approval Pending",
        body = "Your CodeBihin registration has been submitted and is waiting for owner approval. Messaging access unlocks automatically once approved.",
        detail = buildString {
            if (email.isNotBlank()) append("Email: $email")
            if (phoneMasked.isNotBlank()) {
                if (isNotEmpty()) append(" • ")
                append("Mobile: $phoneMasked")
            }
        },
        onSignOut = onSignOut
    )
}

@Composable
fun RejectedAccountScreen(reason: String, onContactMail: () -> Unit, onSignOut: () -> Unit) {
    AccountStatusScaffold(
        icon = Icons.Filled.Cancel,
        tint = CodeBihinColors.DangerRed,
        bgTint = CodeBihinColors.DangerSoft,
        title = "Registration Not Approved",
        body = "Your CodeBihin account registration was rejected by administration.",
        detail = if (reason.isNotBlank()) "Reason: $reason" else "",
        primaryLabel = "Mail Support (admin@codebihin.in)",
        onPrimary = onContactMail,
        onSignOut = onSignOut
    )
}

@Composable
fun SuspendedAccountScreen(reason: String, onContactMail: () -> Unit, onSignOut: () -> Unit) {
    AccountStatusScaffold(
        icon = Icons.Filled.PauseCircle,
        tint = CodeBihinColors.WarningAmber,
        bgTint = CodeBihinColors.WarningSoft,
        title = "Account Suspended",
        body = "Your CodeBihin account is temporarily suspended. Please contact administration for assistance.",
        detail = if (reason.isNotBlank()) "Reason: $reason" else "",
        primaryLabel = "Mail Support (admin@codebihin.in)",
        onPrimary = onContactMail,
        onSignOut = onSignOut
    )
}

@Composable
fun BlockedAccountScreen(reason: String, onContactMail: () -> Unit, onSignOut: () -> Unit) {
    AccountStatusScaffold(
        icon = Icons.Filled.Block,
        tint = CodeBihinColors.DangerRed,
        bgTint = CodeBihinColors.DangerSoft,
        title = "Account Blocked",
        body = "Your CodeBihin account has been blocked by administration. Contact CodeBihin Support for assistance.",
        detail = if (reason.isNotBlank()) "Reason: $reason" else "",
        primaryLabel = "Mail Support (admin@codebihin.in)",
        onPrimary = onContactMail,
        onSignOut = onSignOut
    )
}

@Composable
fun MaintenanceScreen(
    message: String = "CodeBihin is currently undergoing scheduled maintenance. Please check back shortly.",
    showSignOut: Boolean = true,
    onSignOut: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            color = CodeBihinColors.PrimaryBlueLight,
            shape = RoundedCornerShape(26.dp),
            modifier = Modifier.size(88.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Build, contentDescription = null, tint = CodeBihinColors.PrimaryBlue, modifier = Modifier.size(44.dp))
            }
        }
        Spacer(Modifier.height(22.dp))
        Text("Maintenance Mode", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text(
            message.ifBlank { "CodeBihin is currently undergoing scheduled maintenance. Please check back shortly." },
            style = MaterialTheme.typography.bodyLarge,
            color = CodeBihinColors.TextSecondary,
            textAlign = TextAlign.Center
        )
        if (showSignOut) {
            Spacer(Modifier.height(28.dp))
            OutlinedButton(
                onClick = onSignOut,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) { Text("Sign Out") }
        }
    }
}

@Composable
fun MandatoryUpdateScreen(
    currentVersion: String,
    currentCode: Int,
    requiredVersion: String,
    requiredCode: Int,
    summary: String,
    changedParts: List<String>,
    deltaNote: String = "",
    onUpdateNow: () -> Unit,
    onSignOut: () -> Unit
) {
    val progress by `in`.codebihin.messaging.data.DeltaApkUpdater.progressFlow.collectAsState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF062124))
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            color = Color(0xFF0B4447),
            shape = RoundedCornerShape(26.dp),
            modifier = Modifier.size(88.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Filled.Build,
                    contentDescription = null,
                    tint = Color(0xFFFDE047),
                    modifier = Modifier.size(44.dp)
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            "Mandatory Update Required",
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Your installed version ($currentVersion • Build $currentCode) must be updated to $requiredVersion (Build $requiredCode) before continuing to use CodeBihin.",
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFFCCFBF1),
            textAlign = TextAlign.Center
        )
        if (changedParts.isNotEmpty() || summary.isNotBlank() || deltaNote.isNotBlank()) {
            Spacer(Modifier.height(14.dp))
            Surface(color = Color(0xFF0B4447), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (deltaNote.isNotBlank()) {
                        Text(
                            deltaNote,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFFFDE047)
                        )
                    }
                    if (changedParts.isNotEmpty()) {
                        Text(
                            "Updated: ${changedParts.joinToString(", ")}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF5EEAD4)
                        )
                    }
                    if (summary.isNotBlank()) {
                        Text(
                            summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFE2E8F0)
                        )
                    }
                }
            }
        }
        if (progress.active || progress.stage.isNotBlank()) {
            Spacer(Modifier.height(14.dp))
            LinearProgressIndicator(
                progress = { (progress.percent / 100f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(6.dp),
                color = Color(0xFFFDE047),
                trackColor = Color(0xFF0B4447)
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "${progress.stage} ${if (progress.percent > 0) "${progress.percent}%" else ""}",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF5EEAD4)
            )
        }
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onUpdateNow,
            enabled = !progress.active,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFDE047), contentColor = Color(0xFF052023)),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) { Text(if (progress.active) "Updating…" else "Download & Install Update") }
        Spacer(Modifier.height(10.dp))
        Text(
            "Only changed files download when a delta patch matches your version. All chats stay safe.",
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFF94A3B8),
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        OutlinedButton(
            onClick = onSignOut,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth().height(46.dp)
        ) { Text("Sign Out", color = Color.White) }
    }
}

