package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.firebase.findActivity
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.VybesSmsMfaHelper
import kotlinx.coroutines.launch

/**
 * Real SMS Multi-Factor Authentication enrollment and management dialog backed by
 * Firebase Auth / Identity Platform. Surfaces honest errors when SMS MFA has not
 * yet been enabled by the project owner in Firebase Console.
 */
@Composable
fun SmsMfaEnrollmentDialog(
    onMfaStateChanged: (enabled: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var factors by remember { mutableStateOf(VybesSmsMfaHelper.enrolledFactors()) }
    var phoneInput by remember { mutableStateOf("") }
    var smsCode by remember { mutableStateOf("") }
    var verificationId by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = ElectricPurple,
        unfocusedBorderColor = SoftLavender.copy(alpha = 0.3f),
        focusedTextColor = TextPrimary,
        unfocusedTextColor = TextPrimary,
        focusedLabelColor = SoftLavender,
        unfocusedLabelColor = TextMuted
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text("SMS Two-Factor Authentication", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Protect your account with SMS verification. Requires Firebase Identity Platform SMS MFA to be enabled in Firebase Console.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

                if (factors.isNotEmpty()) {
                    factors.forEach { f ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = EmeraldLive.copy(alpha = 0.12f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(f.displayName, style = MaterialTheme.typography.labelLarge, color = EmeraldLive)
                                    Text(f.maskedPhone, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                }
                                TextButton(
                                    enabled = !busy,
                                    onClick = {
                                        scope.launch {
                                            busy = true
                                            statusMessage = null
                                            VybesSmsMfaHelper.unenrollFactor(f.uid)
                                                .onSuccess {
                                                    factors = VybesSmsMfaHelper.enrolledFactors()
                                                    onMfaStateChanged(factors.isNotEmpty())
                                                    isError = false
                                                    statusMessage = "SMS factor removed."
                                                }
                                                .onFailure {
                                                    isError = true
                                                    statusMessage = it.localizedMessage
                                                }
                                            busy = false
                                        }
                                    }
                                ) {
                                    Text("Remove", color = CoralError)
                                }
                            }
                        }
                    }
                } else {
                    Text(
                        "No SMS factor enrolled yet.",
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberWarning
                    )
                }

                if (verificationId == null) {
                    OutlinedTextField(
                        value = phoneInput,
                        onValueChange = { phoneInput = it },
                        label = { Text("Phone (+country code)") },
                        placeholder = { Text("+14155552671") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth().testTag("mfa_phone_input")
                    )
                } else {
                    OutlinedTextField(
                        value = smsCode,
                        onValueChange = { smsCode = it.filter(Char::isDigit).take(6) },
                        label = { Text("6-digit SMS Code") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth().testTag("mfa_code_input")
                    )
                }

                statusMessage?.let { msg ->
                    Text(
                        msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isError) CoralError else EmeraldLive
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy,
                onClick = {
                    val activity = context.findActivity()
                    if (verificationId == null) {
                        if (activity == null) {
                            isError = true
                            statusMessage = "Activity context unavailable for SMS verification."
                            return@Button
                        }
                        scope.launch {
                            busy = true
                            statusMessage = null
                            VybesSmsMfaHelper.startSmsEnrollment(
                                activity = activity,
                                e164PhoneNumber = phoneInput,
                                onCodeSent = { id ->
                                    verificationId = id
                                    isError = false
                                    statusMessage = "Verification code sent via SMS."
                                    busy = false
                                },
                                onError = { err ->
                                    isError = true
                                    statusMessage = err
                                    busy = false
                                }
                            )
                        }
                    } else {
                        scope.launch {
                            busy = true
                            statusMessage = null
                            VybesSmsMfaHelper.completeSmsEnrollment(verificationId!!, smsCode)
                                .onSuccess {
                                    factors = VybesSmsMfaHelper.enrolledFactors()
                                    verificationId = null
                                    smsCode = ""
                                    phoneInput = ""
                                    isError = false
                                    statusMessage = "SMS two-factor authentication enrolled."
                                    onMfaStateChanged(true)
                                }
                                .onFailure {
                                    isError = true
                                    statusMessage = it.localizedMessage
                                }
                            busy = false
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                modifier = Modifier.height(48.dp).testTag("mfa_submit_button")
            ) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = TextPrimary, strokeWidth = 2.dp)
                } else {
                    Text(if (verificationId == null) "Send Code" else "Verify & Enroll")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
                Text("Close", color = TextSecondary)
            }
        }
    )
}
