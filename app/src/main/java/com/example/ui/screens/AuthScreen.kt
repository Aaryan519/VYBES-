package com.example.ui.screens

import android.app.DatePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.R
import com.example.data.firebase.AccountValidation
import com.example.data.firebase.EmailSignInOutcome
import com.example.data.firebase.VybesRepository
import com.example.data.firebase.onGoogleSignInClicked
import com.example.data.firebase.signInWithEmailOutcome
import com.example.data.firebase.signUpWithEmail
import com.example.ui.components.SmsMfaChallengeDialog
import com.example.ui.components.vybesTextFieldColors
import com.example.util.PendingMfaChallenge
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.MidnightBlack
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VybesBrandGradient
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

private enum class AuthMode { WELCOME, LOGIN, SIGN_UP }

sealed interface UsernameAvailability {
    data object Idle : UsernameAvailability
    data object Checking : UsernameAvailability
    data class Available(val username: String) : UsernameAvailability
    data class Taken(val username: String) : UsernameAvailability
    data class Invalid(val message: String) : UsernameAvailability
}

@Composable
fun AuthScreen(
    repository: VybesRepository,
    onAuthSuccess: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var mode by remember { mutableStateOf(AuthMode.WELCOME) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var pendingMfaChallenge by remember { mutableStateOf<PendingMfaChallenge?>(null) }

    if (mode != AuthMode.WELCOME) {
        BackHandler {
            pendingMfaChallenge = null
            errorMessage = null
            mode = AuthMode.WELCOME
        }
    }

    fun launchGoogleAuth() {
        errorMessage = null
        isLoading = true
        onGoogleSignInClicked(
            context = context,
            credentialManager = credentialManager,
            scope = scope,
            onAuthSuccess = {
                isLoading = false
                onAuthSuccess()
            },
            onAuthError = { msg ->
                isLoading = false
                errorMessage = msg
            },
            onAuthCancelled = {
                isLoading = false
                errorMessage = "Sign-in was cancelled. Select an account to continue."
            },
            onMfaRequired = { challenge ->
                isLoading = false
                errorMessage = null
                pendingMfaChallenge = challenge
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MidnightBlack)
    ) {
        Image(
            painter = painterResource(id = R.drawable.vybes_auth_bg),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MidnightBlack.copy(alpha = 0.55f),
                            MidnightBlack.copy(alpha = 0.30f),
                            MidnightBlack.copy(alpha = 0.86f),
                            MidnightBlack
                        )
                    )
                )
        )

        AnimatedContent(
            targetState = mode,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "authModeTransition",
            modifier = Modifier.fillMaxSize()
        ) { target ->
            when (target) {
                AuthMode.WELCOME -> WelcomeContent(
                    isLoading = isLoading,
                    errorMessage = errorMessage,
                    onGoogleSignIn = ::launchGoogleAuth,
                    onOpenSignUp = {
                        errorMessage = null
                        mode = AuthMode.SIGN_UP
                    },
                    onOpenLogin = {
                        errorMessage = null
                        mode = AuthMode.LOGIN
                    }
                )

                AuthMode.LOGIN -> LoginContent(
                    isLoading = isLoading,
                    errorMessage = errorMessage,
                    onBack = {
                        errorMessage = null
                        mode = AuthMode.WELCOME
                    },
                    onSwitchToSignUp = {
                        errorMessage = null
                        mode = AuthMode.SIGN_UP
                    },
                    onGoogleSignIn = ::launchGoogleAuth,
                    onSubmitLogin = { email, password ->
                        val validEmail = AccountValidation.validateEmail(email)
                        if (validEmail.isFailure) {
                            errorMessage = validEmail.exceptionOrNull()?.message
                            return@LoginContent
                        }
                        if (password.isBlank()) {
                            errorMessage = "Enter your password."
                            return@LoginContent
                        }
                        errorMessage = null
                        isLoading = true
                        scope.launch {
                            when (val outcome = signInWithEmailOutcome(validEmail.getOrThrow(), password)) {
                                is EmailSignInOutcome.Success -> {
                                    pendingMfaChallenge = null
                                    isLoading = false
                                    onAuthSuccess()
                                }
                                is EmailSignInOutcome.MfaRequired -> {
                                    isLoading = false
                                    errorMessage = null
                                    pendingMfaChallenge = outcome.challenge
                                }
                                is EmailSignInOutcome.Failure -> {
                                    pendingMfaChallenge = null
                                    isLoading = false
                                    errorMessage = outcome.message
                                }
                            }
                        }
                    }
                )

                AuthMode.SIGN_UP -> SignUpContent(
                    repository = repository,
                    isLoading = isLoading,
                    errorMessage = errorMessage,
                    onBack = {
                        errorMessage = null
                        mode = AuthMode.WELCOME
                    },
                    onSwitchToLogin = {
                        errorMessage = null
                        mode = AuthMode.LOGIN
                    },
                    onGoogleSignIn = ::launchGoogleAuth,
                    onSubmitSignUp = { email, password, displayName, rawUsername, dob ->
                        val validEmail = AccountValidation.validateEmail(email)
                        if (validEmail.isFailure) {
                            errorMessage = validEmail.exceptionOrNull()?.message
                            return@SignUpContent
                        }
                        val validPass = AccountValidation.validatePassword(password)
                        if (validPass.isFailure) {
                            errorMessage = validPass.exceptionOrNull()?.message
                            return@SignUpContent
                        }
                        val validUsername = AccountValidation.validateUsernameFormat(rawUsername)
                        if (validUsername.isFailure) {
                            errorMessage = validUsername.exceptionOrNull()?.message
                            return@SignUpContent
                        }
                        val validAge = AccountValidation.validateDateOfBirth(dob)
                        if (validAge.isFailure) {
                            errorMessage = validAge.exceptionOrNull()?.message
                            return@SignUpContent
                        }
                        errorMessage = null
                        isLoading = true
                        scope.launch {
                            val normalizedUser = validUsername.getOrThrow()
                            val avail = repository.checkUsernameAvailable(normalizedUser)
                            if (avail.isSuccess && avail.getOrNull() == false) {
                                isLoading = false
                                errorMessage = "@$normalizedUser is already taken. Please choose another username."
                                return@launch
                            }
                            signUpWithEmail(validEmail.getOrThrow(), validPass.getOrThrow())
                                .onSuccess {
                                    // Atomically reserve username + create private DOB/email doc + public profile.
                                    // If another user raced for the username, MainActivity will route cleanly to ProfileSetupScreen.
                                    repository.completeRegistrationTransaction(
                                        displayName = displayName.ifBlank { normalizedUser },
                                        rawUsername = normalizedUser,
                                        dateOfBirth = dob
                                    ).onSuccess {
                                        isLoading = false
                                        onAuthSuccess()
                                    }.onFailure { err ->
                                        isLoading = false
                                        errorMessage = err.message
                                        onAuthSuccess()
                                    }
                                }
                                .onFailure { err ->
                                    isLoading = false
                                    errorMessage = err.message ?: "Unable to create account."
                                }
                        }
                    }
                )
            }
        }

        pendingMfaChallenge?.let { challenge ->
            SmsMfaChallengeDialog(
                challenge = challenge,
                onVerified = {
                    pendingMfaChallenge = null
                    errorMessage = null
                    onAuthSuccess()
                },
                onCancel = { cancelMessage ->
                    pendingMfaChallenge = null
                    if (!cancelMessage.isNullOrBlank()) {
                        errorMessage = cancelMessage
                    }
                }
            )
        }
    }
}

@Composable
private fun WelcomeContent(
    isLoading: Boolean,
    errorMessage: String?,
    onGoogleSignIn: () -> Unit,
    onOpenSignUp: () -> Unit,
    onOpenLogin: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 460.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Spacer(Modifier.height(24.dp))

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(
                    modifier = Modifier.size(86.dp),
                    shape = RoundedCornerShape(28.dp),
                    color = Color(0xFF07060F),
                    border = BorderStroke(1.5.dp, VybesBrandGradient)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.vybes_icon_fg),
                        contentDescription = "VYBES Logo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(28.dp))
                    )
                }
                Spacer(Modifier.height(22.dp))
                Text(
                    text = "VYBES",
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontWeight = FontWeight.Bold,
                        brush = VybesBrandGradient
                    )
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Your Life, Your Music, Your VYBES.",
                    style = MaterialTheme.typography.titleMedium,
                    color = SoftLavender,
                    textAlign = TextAlign.Center
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                AuthErrorBanner(errorMessage)

                Button(
                    onClick = onGoogleSignIn,
                    enabled = !isLoading,
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricPurple,
                        contentColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("google_sign_in_button")
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = TextPrimary,
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("Connecting...", style = MaterialTheme.typography.titleSmall)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Login,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Continue with Google",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                }

                OrDivider()

                OutlinedButton(
                    onClick = onOpenSignUp,
                    enabled = !isLoading,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.2.dp, ElectricPurpleBright.copy(alpha = 0.7f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color(0x66121022),
                        contentColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("welcome_sign_up_button")
                ) {
                    Text(
                        text = "Create Account",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    Text(
                        text = "Already have an account?",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    TextButton(
                        onClick = onOpenLogin,
                        enabled = !isLoading,
                        modifier = Modifier.testTag("welcome_login_button")
                    ) {
                        Text(
                            text = "Log In",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                            color = NeonCyan
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LoginContent(
    isLoading: Boolean,
    errorMessage: String?,
    onBack: () -> Unit,
    onSwitchToSignUp: () -> Unit,
    onGoogleSignIn: () -> Unit,
    onSubmitLogin: (String, String) -> Unit
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth()) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("login_back_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Welcome back",
                style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Log in with your email and password or Google.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            Spacer(Modifier.height(24.dp))

            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email address") },
                leadingIcon = { Icon(Icons.Rounded.Email, null, tint = SoftLavender) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next
                ),
                shape = RoundedCornerShape(16.dp),
                colors = vybesTextFieldColors(),
                modifier = Modifier.fillMaxWidth().testTag("login_email_input")
            )
            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password") },
                leadingIcon = { Icon(Icons.Rounded.Lock, null, tint = SoftLavender) },
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (showPassword) "Hide password" else "Show password",
                            tint = TextSecondary
                        )
                    }
                },
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done
                ),
                shape = RoundedCornerShape(16.dp),
                colors = vybesTextFieldColors(),
                modifier = Modifier.fillMaxWidth().testTag("login_password_input")
            )

            Spacer(Modifier.height(16.dp))
            AuthErrorBanner(errorMessage)
            Spacer(Modifier.height(8.dp))

            Button(
                onClick = { onSubmitLogin(email, password) },
                enabled = !isLoading,
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple, contentColor = TextPrimary),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("login_submit_button")
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = TextPrimary, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Logging in...")
                } else {
                    Text("Log In", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                }
            }

            Spacer(Modifier.height(14.dp))
            OrDivider()
            Spacer(Modifier.height(14.dp))

            OutlinedButton(
                onClick = onGoogleSignIn,
                enabled = !isLoading,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, GlassBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Color(0x66121022),
                    contentColor = TextPrimary
                ),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Icon(Icons.Rounded.Login, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Continue with Google")
            }

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("New to VYBES?", color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onSwitchToSignUp, enabled = !isLoading) {
                    Text("Create Account", color = NeonCyan, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun SignUpContent(
    repository: VybesRepository,
    isLoading: Boolean,
    errorMessage: String?,
    onBack: () -> Unit,
    onSwitchToLogin: () -> Unit,
    onGoogleSignIn: () -> Unit,
    onSubmitSignUp: (email: String, password: String, displayName: String, username: String, dob: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var displayName by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var dob by remember { mutableStateOf("") }
    var usernameState by remember { mutableStateOf<UsernameAvailability>(UsernameAvailability.Idle) }

    // Debounced case-insensitive availability check
    LaunchedEffect(username) {
        val cleaned = AccountValidation.normalizeUsername(username)
        if (cleaned.isEmpty()) {
            usernameState = UsernameAvailability.Idle
            return@LaunchedEffect
        }
        val fmt = AccountValidation.validateUsernameFormat(cleaned)
        if (fmt.isFailure) {
            usernameState = UsernameAvailability.Invalid(fmt.exceptionOrNull()?.message.orEmpty())
            return@LaunchedEffect
        }
        usernameState = UsernameAvailability.Checking
        delay(450L)
        repository.checkUsernameAvailable(cleaned)
            .onSuccess { available ->
                usernameState = if (available) {
                    UsernameAvailability.Available(cleaned)
                } else {
                    UsernameAvailability.Taken(cleaned)
                }
            }
            .onFailure {
                usernameState = UsernameAvailability.Idle
            }
    }

    val ageResult = remember(dob) {
        if (dob.isBlank()) null else AccountValidation.validateDateOfBirth(dob)
    }

    fun openDobPicker() {
        val cal = Calendar.getInstance()
        val initialYear = dob.take(4).toIntOrNull() ?: (cal.get(Calendar.YEAR) - 18)
        val initialMonth = dob.drop(5).take(2).toIntOrNull()?.minus(1)?.coerceIn(0, 11) ?: cal.get(Calendar.MONTH)
        val initialDay = dob.drop(8).take(2).toIntOrNull()?.coerceIn(1, 28) ?: cal.get(Calendar.DAY_OF_MONTH)
        DatePickerDialog(
            context,
            { _, year, month, day ->
                dob = AccountValidation.formatDob(year, month, day)
            },
            initialYear,
            initialMonth,
            initialDay
        ).apply {
            datePicker.maxDate = System.currentTimeMillis()
        }.show()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth()) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("signup_back_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Create your account",
                style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Join VYBES with a unique username. Your email and birthday stay private.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            Spacer(Modifier.height(20.dp))

            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email address") },
                leadingIcon = { Icon(Icons.Rounded.Email, null, tint = SoftLavender) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next
                ),
                shape = RoundedCornerShape(16.dp),
                colors = vybesTextFieldColors(),
                modifier = Modifier.fillMaxWidth().testTag("signup_email_input")
            )
            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password (min 6 characters)") },
                leadingIcon = { Icon(Icons.Rounded.Lock, null, tint = SoftLavender) },
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (showPassword) "Hide password" else "Show password",
                            tint = TextSecondary
                        )
                    }
                },
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Next
                ),
                shape = RoundedCornerShape(16.dp),
                colors = vybesTextFieldColors(),
                modifier = Modifier.fillMaxWidth().testTag("signup_password_input")
            )
            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = { Text("Display name (optional)") },
                leadingIcon = { Icon(Icons.Rounded.Person, null, tint = SoftLavender) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                shape = RoundedCornerShape(16.dp),
                colors = vybesTextFieldColors(),
                modifier = Modifier.fillMaxWidth().testTag("signup_display_name_input")
            )
            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = username,
                onValueChange = { raw -> username = raw.replace(" ", "") },
                label = { Text("Unique username") },
                leadingIcon = { Icon(Icons.Rounded.AlternateEmail, null, tint = SoftLavender) },
                trailingIcon = {
                    TextButton(
                        onClick = {
                            val cleaned = AccountValidation.normalizeUsername(username)
                            val fmt = AccountValidation.validateUsernameFormat(cleaned)
                            if (fmt.isFailure) {
                                usernameState = UsernameAvailability.Invalid(fmt.exceptionOrNull()?.message.orEmpty())
                            } else {
                                usernameState = UsernameAvailability.Checking
                                scope.launch {
                                    repository.checkUsernameAvailable(cleaned)
                                        .onSuccess { ok ->
                                            usernameState = if (ok) UsernameAvailability.Available(cleaned)
                                            else UsernameAvailability.Taken(cleaned)
                                        }
                                        .onFailure {
                                            usernameState = UsernameAvailability.Invalid("Couldn't check right now.")
                                        }
                                }
                            }
                        },
                        modifier = Modifier.testTag("signup_check_username_btn")
                    ) {
                        Text("Check", color = NeonCyan, style = MaterialTheme.typography.labelMedium)
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                shape = RoundedCornerShape(16.dp),
                colors = vybesTextFieldColors(),
                modifier = Modifier.fillMaxWidth().testTag("signup_username_input")
            )
            UsernameStatusIndicator(usernameState)
            Spacer(Modifier.height(12.dp))

            // Date of Birth selector
            OutlinedTextField(
                value = dob,
                onValueChange = { dob = it },
                label = { Text("Date of birth (YYYY-MM-DD)") },
                placeholder = { Text("Tap calendar or enter YYYY-MM-DD") },
                leadingIcon = { Icon(Icons.Rounded.Cake, null, tint = SoftLavender) },
                trailingIcon = {
                    TextButton(onClick = ::openDobPicker) {
                        Text("Pick", color = NeonCyan, style = MaterialTheme.typography.labelMedium)
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done
                ),
                shape = RoundedCornerShape(16.dp),
                colors = vybesTextFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { openDobPicker() }
                    .testTag("signup_dob_input")
            )
            if (ageResult != null) {
                if (ageResult.isSuccess) {
                    Text(
                        text = "Age verified: ${ageResult.getOrNull()} years old (kept private)",
                        style = MaterialTheme.typography.bodySmall,
                        color = NeonCyan,
                        modifier = Modifier.padding(start = 6.dp, top = 4.dp)
                    )
                } else {
                    Text(
                        text = ageResult.exceptionOrNull()?.message.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = CoralError,
                        modifier = Modifier.padding(start = 6.dp, top = 4.dp)
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            AuthErrorBanner(errorMessage)
            Spacer(Modifier.height(8.dp))

            Button(
                onClick = { onSubmitSignUp(email, password, displayName, username, dob) },
                enabled = !isLoading && usernameState !is UsernameAvailability.Taken,
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple, contentColor = TextPrimary),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("signup_submit_button")
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = TextPrimary, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Creating account...")
                } else {
                    Text("Create Account", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                }
            }

            Spacer(Modifier.height(14.dp))
            OrDivider()
            Spacer(Modifier.height(12.dp))

            OutlinedButton(
                onClick = onGoogleSignIn,
                enabled = !isLoading,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, GlassBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Color(0x66121022),
                    contentColor = TextPrimary
                ),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Icon(Icons.Rounded.Login, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Sign up with Google")
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Already have an account?", color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onSwitchToLogin, enabled = !isLoading) {
                    Text("Log In", color = NeonCyan, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun UsernameStatusIndicator(state: UsernameAvailability) {
    when (state) {
        UsernameAvailability.Idle -> Unit
        UsernameAvailability.Checking -> Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 6.dp, top = 4.dp)
        ) {
            CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.5.dp, color = SoftLavender)
            Spacer(Modifier.width(6.dp))
            Text("Checking username availability…", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }

        is UsernameAvailability.Available -> Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 6.dp, top = 4.dp)
        ) {
            Icon(Icons.Rounded.CheckCircle, null, tint = Color(0xFF34D399), modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text("@${state.username} is available", style = MaterialTheme.typography.bodySmall, color = Color(0xFF34D399))
        }

        is UsernameAvailability.Taken -> Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 6.dp, top = 4.dp)
        ) {
            Icon(Icons.Rounded.ErrorOutline, null, tint = CoralError, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text("@${state.username} is already taken. Try another.", style = MaterialTheme.typography.bodySmall, color = CoralError)
        }

        is UsernameAvailability.Invalid -> Text(
            text = state.message,
            style = MaterialTheme.typography.bodySmall,
            color = CoralError,
            modifier = Modifier.padding(start = 6.dp, top = 4.dp)
        )
    }
}

@Composable
fun AuthErrorBanner(errorMessage: String?) {
    if (errorMessage.isNullOrBlank()) return
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = CoralError.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, CoralError.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = errorMessage,
            style = MaterialTheme.typography.bodySmall,
            color = TextPrimary,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun OrDivider() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f), color = GlassBorder)
        Text(
            text = "OR",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
        HorizontalDivider(modifier = Modifier.weight(1f), color = GlassBorder)
    }
}
