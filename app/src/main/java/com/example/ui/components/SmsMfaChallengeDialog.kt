package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.firebase.findActivity
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.MfaErrorInfo
import com.example.util.MfaSignInException
import com.example.util.PendingMfaChallenge
import com.example.util.VybesSmsMfaHelper
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Second-factor SMS OTP verification dialog displayed when email/password sign-in throws
 * FirebaseAuthMultiFactorException. Fails closed: onVerified is invoked ONLY after Firebase
 * confirms the second-factor assertion and returns a valid authenticated UID.
 */
@Composable
fun SmsMfaChallengeDialog(
    challenge: PendingMfaChallenge,
    onVerified: () -> Unit,
    onCancel: (message: String?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedFactorUid by remember(challenge) {
        mutableStateOf(challenge.smsHints.firstOrNull()?.uid.orEmpty())
    }
    var verificationId by remember(challenge) { mutableStateOf<String?>(null) }
    var resendToken by remember(challenge) { mutableStateOf<PhoneAuthProvider.ForceResendingToken?>(null) }
    var otpCode by remember(challenge) { mutableStateOf("") }
    var resendCooldownSec by remember(challenge) { mutableIntStateOf(0) }
    var busy by remember(challenge) { mutableStateOf(false) }
    var sessionExpired by remember(challenge) { mutableStateOf(false) }
    var statusMessage by remember(challenge) { mutableStateOf<String?>(null) }
    var isError by remember(challenge) { mutableStateOf(false) }

    LaunchedEffect(resendCooldownSec) {
        if (resendCooldownSec > 0) {
            delay(1000L)
            resendCooldownSec -= 1
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = ElectricPurple,
        unfocusedBorderColor = SoftLavender.copy(alpha = 0.3f),
        focusedTextColor = TextPrimary,
        unfocusedTextColor = TextPrimary,
        focusedLabelColor = SoftLavender,
        unfocusedLabelColor = TextMuted
    )

    fun handleChallengeError(info: MfaErrorInfo) {
        isError = true
        statusMessage = info.message
        if (info.requiresReauth) {
            sessionExpired = true
            verificationId = null
            resendToken = null
        } else if (info.requiresResend) {
            verificationId = null
        }
    }

    fun sendCode(isResend: Boolean) {
        val activity = context.findActivity()
        if (activity == null) {
            isError = true
            statusMessage = "Activity context unavailable for SMS verification."
            return
        }
        busy = true
        statusMessage = null
        isError = false
        VybesSmsMfaHelper.startSmsSignInChallenge(
            activity = activity,
            resolver = challenge.resolver,
            factorUid = selectedFactorUid,
            forceResendingToken = if (isResend) resendToken else null,
            onCodeSent = { id, token ->
                verificationId = id
                resendToken = token
                otpCode = ""
                resendCooldownSec = 30
                isError = false
                statusMessage = if (isResend) {
                    "A new 6-digit verification code was sent."
                } else {
                    "Verification code sent via SMS."
                }
                busy = false
            },
            onAutoVerified = { credential ->
                scope.launch {
                    busy = true
                    VybesSmsMfaHelper.completeSmsSignInWithCredential(challenge.resolver, credential)
                        .onSuccess {
                            busy = false
                            onVerified()
                        }
                        .onFailure { err ->
                            busy = false
                            val info = (err as? MfaSignInException)?.errorInfo
                            if (info != null) {
                                handleChallengeError(info)
                            } else {
                                isError = true
                                statusMessage = err.localizedMessage ?: "Verification failed."
                            }
                        }
                }
            },
            onError = { info ->
                busy = false
                handleChallengeError(info)
            }
        )
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onCancel(null) },
        containerColor = ObsidianSurface,
        title = {
            Text(
                text = "Two-Factor Verification",
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (verificationId == null) {
                        "Select your enrolled phone number to receive a 6-digit SMS code."
                    } else {
                        "Enter the 6-digit SMS code sent to verify your sign-in."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

                if (verificationId == null && !sessionExpired) {
                    challenge.smsHints.forEach { hint ->
                        val selected = hint.uid == selectedFactorUid
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) ElectricPurple.copy(alpha = 0.16f) else ObsidianSurface,
                            border = BorderStroke(
                                1.dp,
                                if (selected) ElectricPurple else SoftLavender.copy(alpha = 0.25f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !busy) { selectedFactorUid = hint.uid }
                                .testTag("mfa_factor_option_${hint.uid}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = { if (!busy) selectedFactorUid = hint.uid },
                                    colors = RadioButtonDefaults.colors(selectedColor = ElectricPurple)
                                )
                                Column {
                                    Text(
                                        text = hint.displayName,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = hint.maskedPhone,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                        }
                    }
                } else if (!sessionExpired) {
                    OutlinedTextField(
                        value = otpCode,
                        onValueChange = { otpCode = it.filter(Char::isDigit).take(VybesSmsMfaHelper.OTP_LENGTH) },
                        label = { Text("6-digit SMS Code") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.NumberPassword,
                            imeAction = ImeAction.Done
                        ),
                        colors = fieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("mfa_login_otp_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            enabled = !busy && resendCooldownSec == 0,
                            onClick = { sendCode(isResend = true) },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("mfa_login_resend_button")
                        ) {
                            Text(
                                text = if (resendCooldownSec > 0) {
                                    "Resend in ${resendCooldownSec}s"
                                } else {
                                    "Resend Code"
                                },
                                color = if (resendCooldownSec > 0) TextMuted else NeonCyan
                            )
                        }
                    }
                }

                statusMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isError) CoralError else EmeraldLive,
                        modifier = Modifier.testTag("mfa_login_status_text")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && (sessionExpired || selectedFactorUid.isNotBlank()),
                onClick = {
                    when {
                        sessionExpired -> onCancel(statusMessage)
                        verificationId == null -> sendCode(isResend = resendToken != null)
                        else -> {
                            scope.launch {
                                busy = true
                                statusMessage = null
                                isError = false
                                VybesSmsMfaHelper.completeSmsSignInChallenge(
                                    resolver = challenge.resolver,
                                    verificationId = verificationId.orEmpty(),
                                    smsCode = otpCode
                                )
                                    .onSuccess {
                                        busy = false
                                        onVerified()
                                    }
                                    .onFailure { err ->
                                        busy = false
                                        val info = (err as? MfaSignInException)?.errorInfo
                                        if (info != null) {
                                            handleChallengeError(info)
                                        } else {
                                            isError = true
                                            statusMessage = err.localizedMessage ?: "Verification failed."
                                        }
                                    }
                            }
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("mfa_login_verify_button")
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = TextPrimary,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text(
                        when {
                            sessionExpired -> "Back to Login"
                            verificationId == null -> "Send Code"
                            else -> "Verify & Sign In"
                        }
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                enabled = !busy,
                onClick = { onCancel("Two-factor verification cancelled.") },
                modifier = Modifier
                    .height(48.dp)
                    .testTag("mfa_login_cancel_button")
            ) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}
