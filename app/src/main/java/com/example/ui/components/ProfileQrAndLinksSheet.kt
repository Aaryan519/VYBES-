package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.PublicProfile
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElevatedGlass
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.QrMatrixGenerator
import com.example.util.VybesDeepLink
import com.example.util.VybesDeepLinks

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileQrAndLinksSheet(
    profile: PublicProfile,
    onOpenDeepLink: (VybesDeepLink) -> Unit,
    onNotify: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val configuredHost = remember(context) {
        runCatching { context.getString(R.string.vybes_app_link_host) }
            .getOrDefault(VybesDeepLinks.DEFAULT_PLACEHOLDER_HOST)
    }
    val profileLink = remember(profile.username, profile.userId, configuredHost) {
        VybesDeepLinks.buildShareableProfileUrl(
            usernameOrUid = profile.username.ifBlank { profile.userId },
            configuredHost = configuredHost
        )
    }
    val qrMatrix = remember(profileLink) { QrMatrixGenerator.encode(profileLink) }
    var pastedLink by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.QrCode2, null, tint = NeonCyan)
                Text("@${profile.username} QR & Links", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            }

            if (qrMatrix != null) {
                Box(
                    modifier = Modifier
                        .size(212.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.White)
                        .padding(14.dp)
                        .testTag("profile_qr_code"),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.size(184.dp)) {
                        val n = qrMatrix.size
                        val cell = size.width / n.toFloat()
                        for (r in 0 until n) {
                            for (c in 0 until n) {
                                if (qrMatrix[r][c]) {
                                    drawRect(
                                        color = Color(0xFF0A0912),
                                        topLeft = Offset(c * cell, r * cell),
                                        size = Size(cell + 0.5f, cell + 0.5f)
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                Surface(shape = RoundedCornerShape(16.dp), color = ElevatedGlass) {
                    Text(
                        "Profile link exceeds compact QR capacity.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }

            Text(
                profileLink,
                style = MaterialTheme.typography.labelMedium,
                color = SoftLavender,
                textAlign = TextAlign.Center
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("VYBES Profile Link", profileLink))
                        onNotify("Profile link copied")
                    },
                    border = BorderStroke(1.dp, GlassBorder),
                    modifier = Modifier.weight(1f).testTag("qr_copy_link_btn")
                ) {
                    Icon(Icons.Rounded.ContentCopy, null, tint = SoftLavender, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy Link", color = TextPrimary)
                }
                Button(
                    onClick = {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "Connect with @${profile.username} on VYBES: $profileLink")
                        }
                        runCatching { context.startActivity(Intent.createChooser(intent, "Share profile link")) }
                            .onFailure { onNotify("No app available to share") }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                    modifier = Modifier.weight(1f).testTag("qr_share_link_btn")
                ) {
                    Icon(Icons.Rounded.Share, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share", fontWeight = FontWeight.Bold)
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = ElevatedGlass,
                border = BorderStroke(1.dp, GlassBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Link, null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                        Text("Open VYBES Deep Link", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    }
                    OutlinedTextField(
                        value = pastedLink,
                        onValueChange = { pastedLink = it },
                        placeholder = { Text("vybes://profile/username or post/id") },
                        singleLine = true,
                        colors = vybesTextFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("deep_link_input")
                    )
                    Button(
                        enabled = pastedLink.trim().isNotEmpty(),
                        onClick = {
                            val parsed = VybesDeepLinks.parse(pastedLink)
                            if (parsed != null) {
                                onOpenDeepLink(parsed)
                                onDismiss()
                            } else {
                                onNotify("Invalid VYBES link format.")
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Open Link") }
                    Text(
                        "Live camera QR scanning requires adding ML Kit Barcode Scanning. HTTPS App Links remain unverified until a production domain and signing SHA-256 are configured in assetlinks.json.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}
