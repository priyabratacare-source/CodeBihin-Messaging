package `in`.codebihin.messaging.ui.screens

import android.app.Activity
import android.util.Patterns
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.firebase.FirebaseException
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthProvider
import `in`.codebihin.messaging.data.CodeBihinRepository
import `in`.codebihin.messaging.data.PhoneUtils
import `in`.codebihin.messaging.ui.components.CodeBihinLogoBadge
import `in`.codebihin.messaging.ui.components.ErrorBanner
import `in`.codebihin.messaging.ui.components.InfoBanner
import `in`.codebihin.messaging.ui.theme.CodeBihinColors
import kotlinx.coroutines.launch

@Composable
fun SplashScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(CodeBihinColors.PrimaryBlueDark, CodeBihinColors.PrimaryBlue)
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CodeBihinLogoBadge(size = 76.dp)
            Spacer(Modifier.height(18.dp))
            Text(
                "CODEBIHIN",
                style = MaterialTheme.typography.headlineLarge,
                color = Color.White,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Official CodeBihin Messaging Platform",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.85f)
            )
            Spacer(Modifier.height(32.dp))
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@Composable
fun AuthScreen(
    onOpenPrivacyPolicy: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isRegister by remember { mutableStateOf(false) }
    var fullName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var acceptedTerms by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var infoMsg by remember { mutableStateOf("") }
    var showResetDialog by remember { mutableStateOf(false) }
    var resetEmail by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CodeBihinColors.PrimaryBlueDark)
    ) {
        // Blue brand header matching CodeBihin reference mockup
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 24.dp, vertical = 28.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CodeBihinLogoBadge(size = 40.dp)
                Text(
                    "CODEBIHIN",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold
                )
            }
            Spacer(Modifier.height(22.dp))
            Text(
                text = if (isRegister) "Create Your\nNew Account" else "Welcome Back!",
                style = MaterialTheme.typography.headlineLarge,
                color = Color.White
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (isRegister) "Join the official CodeBihin messaging platform."
                else "Sign in to continue your secure conversations.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.85f)
            )
        }

        // White rounded bottom sheet container
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            color = Color.White,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (isRegister) {
                    Text("Full Name", style = MaterialTheme.typography.labelLarge)
                    OutlinedTextField(
                        value = fullName,
                        onValueChange = { fullName = it; errorMsg = "" },
                        placeholder = { Text("Enter your full name") },
                        leadingIcon = { Icon(Icons.Filled.Person, null, tint = CodeBihinColors.TextSecondary) },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Text("Email Address", style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it.trim(); errorMsg = "" },
                    placeholder = { Text("Enter your email") },
                    leadingIcon = { Icon(Icons.Filled.Email, null, tint = CodeBihinColors.TextSecondary) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Password", style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; errorMsg = "" },
                    placeholder = { Text("Enter your password") },
                    leadingIcon = { Icon(Icons.Filled.Lock, null, tint = CodeBihinColors.TextSecondary) },
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = "Toggle password"
                            )
                        }
                    },
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                if (isRegister) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Checkbox(
                            checked = acceptedTerms,
                            onCheckedChange = { acceptedTerms = it }
                        )
                        Text(
                            "I agree to the ",
                            style = MaterialTheme.typography.bodySmall,
                            color = CodeBihinColors.TextSecondary
                        )
                        Text(
                            "Privacy Policy & Terms",
                            style = MaterialTheme.typography.bodySmall,
                            color = CodeBihinColors.PrimaryBlue,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { onOpenPrivacyPolicy() }
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Text(
                            "Forgot password?",
                            style = MaterialTheme.typography.labelMedium,
                            color = CodeBihinColors.PrimaryBlue,
                            modifier = Modifier.clickable {
                                resetEmail = email
                                showResetDialog = true
                            }
                        )
                    }
                }

                ErrorBanner(errorMsg)
                InfoBanner(infoMsg)

                Button(
                    onClick = {
                        errorMsg = ""
                        infoMsg = ""
                        when {
                            isRegister && fullName.trim().length < 2 ->
                                errorMsg = "Please enter your full name (at least 2 characters)."
                            !Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches() ->
                                errorMsg = "Please enter a valid email address."
                            password.length < 6 ->
                                errorMsg = "Password must be at least 6 characters."
                            isRegister && !acceptedTerms ->
                                errorMsg = "Please accept the Privacy Policy and Terms."
                            else -> {
                                busy = true
                                scope.launch {
                                    runCatching {
                                        if (isRegister) {
                                            CodeBihinRepository.registerWithEmail(fullName, email, password)
                                        } else {
                                            CodeBihinRepository.signInWithEmail(email, password)
                                        }
                                    }.onFailure { err ->
                                        errorMsg = err.localizedMessage ?: "Authentication failed."
                                    }
                                    busy = false
                                }
                            }
                        }
                    },
                    enabled = !busy,
                    shape = RoundedCornerShape(26.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CodeBihinColors.PrimaryBlueDark),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                    } else {
                        Text(
                            if (isRegister) "Create Account" else "Sign In",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HorizontalDivider(modifier = Modifier.weight(1f))
                    Text(
                        "  OR  ",
                        style = MaterialTheme.typography.labelSmall,
                        color = CodeBihinColors.TextSecondary
                    )
                    HorizontalDivider(modifier = Modifier.weight(1f))
                }

                OutlinedButton(
                    onClick = {
                        errorMsg = ""
                        infoMsg = ""
                        busy = true
                        scope.launch {
                            runCatching {
                                CodeBihinRepository.signInWithGoogleCredentialManager(context)
                            }.onFailure { err ->
                                errorMsg = err.localizedMessage ?: "Google Sign-In could not be completed."
                            }
                            busy = false
                        }
                    },
                    enabled = !busy,
                    shape = RoundedCornerShape(26.dp),
                    border = BorderStroke(1.dp, CodeBihinColors.BorderLight),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    Text(
                        "G",
                        color = CodeBihinColors.PrimaryBlue,
                        fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "Continue with Google",
                        color = CodeBihinColors.TextPrimary,
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (isRegister) "Already have an account? " else "Don't have an account? ",
                        style = MaterialTheme.typography.bodySmall,
                        color = CodeBihinColors.TextSecondary
                    )
                    Text(
                        if (isRegister) "Sign In" else "Sign Up",
                        style = MaterialTheme.typography.labelMedium,
                        color = CodeBihinColors.PrimaryBlue,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable {
                            isRegister = !isRegister
                            errorMsg = ""
                            infoMsg = ""
                        }
                    )
                }
            }
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Reset Password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Enter your registered email address to receive a password reset link.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedTextField(
                        value = resetEmail,
                        onValueChange = { resetEmail = it },
                        label = { Text("Email Address") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (!Patterns.EMAIL_ADDRESS.matcher(resetEmail.trim()).matches()) {
                        errorMsg = "Enter a valid email address."
                        showResetDialog = false
                    } else {
                        scope.launch {
                            runCatching { CodeBihinRepository.sendPasswordReset(resetEmail) }
                                .onSuccess { infoMsg = "Password reset link sent to $resetEmail." }
                                .onFailure { errorMsg = it.localizedMessage ?: "Reset failed." }
                            showResetDialog = false
                        }
                    }
                }) { Text("Send Link") }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun EmailVerificationScreen(
    email: String,
    onVerified: () -> Unit,
    onSignOut: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            color = CodeBihinColors.PrimaryBlueLight,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.size(84.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Filled.MarkEmailRead,
                    contentDescription = null,
                    tint = CodeBihinColors.PrimaryBlue,
                    modifier = Modifier.size(42.dp)
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Text("Verify Your Email", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            "We sent a verification link to\n$email\nVerify your email before completing mobile verification.",
            style = MaterialTheme.typography.bodyMedium,
            color = CodeBihinColors.TextSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(18.dp))
        ErrorBanner(error)
        InfoBanner(message)
        Spacer(Modifier.height(18.dp))
        Button(
            onClick = {
                busy = true; error = ""; message = ""
                scope.launch {
                    runCatching { CodeBihinRepository.reloadUser() }
                        .onSuccess { u ->
                            if (u?.isEmailVerified == true) onVerified()
                            else error = "Email is not verified yet. Check your inbox and try again."
                        }
                        .onFailure { error = it.localizedMessage ?: "Verification check failed." }
                    busy = false
                }
            },
            enabled = !busy,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth().height(50.dp)
        ) { Text("I Have Verified My Email") }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = {
                busy = true; error = ""; message = ""
                scope.launch {
                    runCatching { CodeBihinRepository.sendEmailVerification() }
                        .onSuccess { message = "Verification email sent again." }
                        .onFailure { error = it.localizedMessage ?: "Could not resend email." }
                    busy = false
                }
            },
            enabled = !busy,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) { Text("Resend Verification Email") }
        Spacer(Modifier.height(10.dp))
        TextButton(onClick = onSignOut) { Text("Sign Out") }
    }
}

@Composable
fun MobileVerificationScreen(
    initialName: String,
    email: String,
    onCompleted: () -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()

    var fullName by remember { mutableStateOf(initialName) }
    var countryCode by remember { mutableStateOf("+91") }
    var mobileRaw by remember { mutableStateOf("") }
    var otpCode by remember { mutableStateOf("") }
    var verificationId by remember { mutableStateOf<String?>(null) }
    var phoneVerified by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var infoMsg by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(Modifier.height(16.dp))
        Surface(
            color = CodeBihinColors.PrimaryBlueLight,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.size(64.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Filled.PhoneAndroid,
                    contentDescription = null,
                    tint = CodeBihinColors.PrimaryBlue,
                    modifier = Modifier.size(32.dp)
                )
            }
        }
        Text("Complete Your Profile", style = MaterialTheme.typography.headlineMedium)
        Text(
            "A unique mobile number in international E.164 format is mandatory to protect CodeBihin against duplicate accounts.",
            style = MaterialTheme.typography.bodyMedium,
            color = CodeBihinColors.TextSecondary
        )

        OutlinedTextField(
            value = fullName,
            onValueChange = { fullName = it; errorMsg = "" },
            label = { Text("Full Name") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = email,
            onValueChange = {},
            enabled = false,
            label = { Text("Verified Email") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = countryCode,
                onValueChange = { countryCode = it.take(5) },
                label = { Text("Code") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.width(96.dp)
            )
            OutlinedTextField(
                value = mobileRaw,
                onValueChange = { mobileRaw = it.filter { ch -> ch.isDigit() || ch == ' ' }; errorMsg = "" },
                label = { Text("Mobile Number") },
                placeholder = { Text("94XXXXXXXX") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f)
            )
        }

        val normalizedPreview = PhoneUtils.normalizeToE164(mobileRaw, countryCode)
        if (normalizedPreview != null) {
            Text(
                "E.164: $normalizedPreview • Packet ${PhoneUtils.computePrefixPacket(normalizedPreview)}",
                style = MaterialTheme.typography.labelSmall,
                color = CodeBihinColors.PrimaryBlue
            )
        }

        if (verificationId != null && !phoneVerified) {
            OutlinedTextField(
                value = otpCode,
                onValueChange = { otpCode = it.filter { ch -> ch.isDigit() }.take(6) },
                label = { Text("6-Digit OTP Code") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = {
                    val vId = verificationId ?: return@Button
                    if (otpCode.length != 6) {
                        errorMsg = "Enter the 6-digit OTP sent to your phone."
                        return@Button
                    }
                    busy = true; errorMsg = ""
                    scope.launch {
                        runCatching {
                            val cred = PhoneAuthProvider.getCredential(vId, otpCode)
                            CodeBihinRepository.linkPhoneCredential(cred)
                            phoneVerified = true
                            infoMsg = "Mobile number verified successfully."
                        }.onFailure {
                            errorMsg = it.localizedMessage ?: "Invalid OTP code."
                        }
                        busy = false
                    }
                },
                enabled = !busy,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) { Text("Verify OTP") }
        }

        if (phoneVerified) {
            Surface(
                color = CodeBihinColors.SuccessSoft,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.VerifiedUser, null, tint = CodeBihinColors.SuccessGreen)
                    Text(
                        "Mobile OTP verified",
                        color = CodeBihinColors.SuccessGreen,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        ErrorBanner(errorMsg)
        InfoBanner(infoMsg)

        if (!phoneVerified && verificationId == null) {
            OutlinedButton(
                onClick = {
                    val e164 = PhoneUtils.normalizeToE164(mobileRaw, countryCode)
                    if (e164 == null) {
                        errorMsg = "Enter a valid mobile number with country code."
                        return@OutlinedButton
                    }
                    if (activity == null) {
                        errorMsg = "Unable to launch phone verification from this context."
                        return@OutlinedButton
                    }
                    busy = true; errorMsg = ""; infoMsg = ""
                    scope.launch {
                        val available = runCatching {
                            CodeBihinRepository.checkPhoneAvailability(e164)
                        }.getOrElse {
                            errorMsg = it.localizedMessage ?: "Could not check number uniqueness."
                            busy = false
                            return@launch
                        }
                        if (!available) {
                            errorMsg = "This mobile number is already registered with another CodeBihin account."
                            busy = false
                            return@launch
                        }
                        CodeBihinRepository.startPhoneOtpVerification(
                            activity = activity,
                            e164Phone = e164,
                            callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                                override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                                    scope.launch {
                                        runCatching { CodeBihinRepository.linkPhoneCredential(credential) }
                                            .onSuccess {
                                                phoneVerified = true
                                                infoMsg = "Mobile number auto-verified."
                                            }
                                            .onFailure {
                                                errorMsg = it.localizedMessage ?: "Verification link failed."
                                            }
                                        busy = false
                                    }
                                }

                                override fun onVerificationFailed(e: FirebaseException) {
                                    errorMsg = e.localizedMessage ?: "OTP verification failed."
                                    busy = false
                                }

                                override fun onCodeSent(
                                    id: String,
                                    token: PhoneAuthProvider.ForceResendingToken
                                ) {
                                    verificationId = id
                                    infoMsg = "OTP sent to $e164."
                                    busy = false
                                }
                            }
                        )
                    }
                },
                enabled = !busy,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) { Text(if (busy) "Sending OTP…" else "Send Verification OTP") }
        }

        Button(
            onClick = {
                val e164 = PhoneUtils.normalizeToE164(mobileRaw, countryCode)
                when {
                    fullName.trim().length < 2 -> errorMsg = "Please enter your full name."
                    e164 == null -> errorMsg = "Enter a valid mobile number in E.164 format."
                    else -> {
                        busy = true; errorMsg = ""
                        scope.launch {
                            runCatching {
                                CodeBihinRepository.submitRegistration(
                                    fullName = fullName,
                                    e164Phone = e164,
                                    phoneVerified = phoneVerified
                                )
                            }.onSuccess {
                                onCompleted()
                            }.onFailure {
                                errorMsg = it.localizedMessage ?: "Registration submission failed."
                            }
                            busy = false
                        }
                    }
                }
            },
            enabled = !busy,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) {
            if (busy) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            } else {
                Text(if (phoneVerified) "Submit Registration" else "Submit (Pending OTP Verification)")
            }
        }

        TextButton(onClick = onSignOut, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Sign Out")
        }
    }
}
