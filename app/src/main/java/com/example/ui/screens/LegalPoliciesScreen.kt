package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.MidnightBlack
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

enum class LegalDocumentType(val title: String) {
    PRIVACY_POLICY("Privacy Policy"),
    TERMS("Terms & Conditions"),
    COMMUNITY_GUIDELINES("Community Guidelines"),
    COPYRIGHT("Copyright Policy"),
    COOKIES("Cookie & Local Storage Policy"),
    DATA_DELETION("Data Deletion Policy")
}

private data class PolicySection(val heading: String, val body: String)

private object VybesLegalContent {
    const val DRAFT_NOTICE =
        "Draft — Requires Owner / Legal Review before public release. This document accurately summarizes VYBES's current Android technical behavior and makes no claim of external certification or completed legal review."

    const val LAST_UPDATED = "Draft template • Replace effective date & contact email prior to launch"

    fun sectionsFor(type: LegalDocumentType): List<PolicySection> = when (type) {
        LegalDocumentType.PRIVACY_POLICY -> listOf(
            PolicySection(
                "1. Information We Collect",
                "VYBES uses Firebase Authentication (Google Sign-In and Email/Password when enabled in the project console) to create your unique account ID. During registration we store your display name, case-insensitive unique username, email address (private), date of birth/age check (13+, private), optional bio, website, and avatar in Cloud Firestore."
            ),
            PolicySection(
                "2. Content & Social Activity",
                "Posts, multi-photo carousels, stories, reels, comments, likes, follows, highlights, direct messages, group chats, message reactions, reports, and support tickets you create are stored in Cloud Firestore under authenticated access controls."
            ),
            PolicySection(
                "3. Media Selection & Device Audio",
                "Photos and videos are selected through Android's zero-permission Photo Picker. When you explicitly enable Device Music inside VYBES Music, the app requests READ_MEDIA_AUDIO (or legacy READ_EXTERNAL_STORAGE on Android 12 and below) to list and play audio files locally. When you record a voice message in Direct Messages, the app requests RECORD_AUDIO only when you tap the microphone."
            ),
            PolicySection(
                "4. Third-Party Streaming & Metadata Providers",
                "VYBES Music streams full-length audio and fetches metadata or synced lyrics over HTTPS from external providers (such as Audius, JioSaavn, YouTube playback wrappers, and LRCLIB where available). Requests made to those services are governed by their respective terms and privacy policies."
            ),
            PolicySection(
                "5. Local Storage & Offline Vault",
                "Music preferences, theme choice, playback history, screen-time counter, accessibility settings, and AES-encrypted offline downloads are stored locally on your device using Android DataStore and internal app storage."
            ),
            PolicySection(
                "6. Retention & Deletion",
                "You can delete individual posts, stories, reels, messages, playlists, or your entire account directly inside Settings → Account → Delete Account. Private email and date of birth are never written to public profiles."
            )
        )

        LegalDocumentType.TERMS -> listOf(
            PolicySection(
                "1. Eligibility",
                "You must be at least 13 years old to create a VYBES account. Registration requires confirming a valid date of birth meeting the 13+ minimum age rule."
            ),
            PolicySection(
                "2. Account Responsibility",
                "You are responsible for activity performed through your account, keeping login credentials secure, and choosing a username that does not impersonate others or violate trademark rights."
            ),
            PolicySection(
                "3. User Content License",
                "You retain ownership of the photos, videos, captions, and playlists you share on VYBES. You grant VYBES a non-exclusive license to host, display, and deliver that content to other users in accordance with your chosen privacy settings."
            ),
            PolicySection(
                "4. Music Usage",
                "Full-length music playback is intended for personal, non-commercial listening. Offline encrypted downloads are bound to in-app playback on your device."
            ),
            PolicySection(
                "5. Enforcement & Suspension",
                "VYBES may remove content or suspend accounts that breach Community Guidelines, Copyright Policy, or applicable law. Before public launch, the app owner must insert governing jurisdiction and dispute-resolution terms."
            )
        )

        LegalDocumentType.COMMUNITY_GUIDELINES -> listOf(
            PolicySection(
                "1. Be Respectful",
                "Do not post harassment, threats, hate speech, doxxing, or targeted bullying. Use Mute, Restrict, Block, Hidden Words, and Report tools whenever needed."
            ),
            PolicySection(
                "2. Authentic Identity",
                "Impersonating creators, organizations, or private individuals is prohibited."
            ),
            PolicySection(
                "3. Safety First",
                "Illegal activity, self-harm promotion, violent extremism, and sexually explicit or non-consensual content are strictly prohibited."
            ),
            PolicySection(
                "4. Spam & Abuse",
                "Do not flood comments, direct messages, or hashtags with deceptive links, scams, or automated spam."
            )
        )

        LegalDocumentType.COPYRIGHT -> listOf(
            PolicySection(
                "1. Respect Intellectual Property",
                "Only upload photos, videos, and audio that you own or have permission to share."
            ),
            PolicySection(
                "2. External Music Providers",
                "VYBES Music uses external catalog sources rather than hosting unauthorized copies on VYBES servers. Rights remain with their respective artists and labels."
            ),
            PolicySection(
                "3. Takedown Requests",
                "Users can flag suspected infringement using the in-app Report menu (Intellectual property / copyright). Before commercial launch, the owner must publish a dedicated DMCA/designated agent contact address."
            )
        )

        LegalDocumentType.COOKIES -> listOf(
            PolicySection(
                "1. Native App Storage",
                "As a native Android application, VYBES does not rely on traditional browser advertising cookies. Instead, it uses Android DataStore Preferences, SharedPreferences, Firebase Auth session tokens, and local JSON/encrypted files."
            ),
            PolicySection(
                "2. Essential Data Stored Locally",
                "Stored keys include dark/light theme preference, language, accessibility toggles (reduce motion, high contrast, captions), data saver, autoplay preference, daily screen-time counter, and VYBES Music playback settings."
            ),
            PolicySection(
                "3. Clearing Local Data",
                "You can reset local music history inside VYBES Music Settings or clear all local app data via Android System Settings → Apps → VYBES → Storage."
            )
        )

        LegalDocumentType.DATA_DELETION -> listOf(
            PolicySection(
                "1. In-App Self-Service Deletion",
                "Go to Profile → Settings → Account → Delete Account. For Email/Password users, re-authentication with your current password is required."
            ),
            PolicySection(
                "2. What Gets Deleted",
                "VYBES releases your reserved username document, removes your private user profile and subcollections (liked tracks, recently played, downloads metadata, saved posts, saved reels, notifications, login sessions, search history), removes your public profile, and deletes your Firebase Authentication account."
            ),
            PolicySection(
                "3. Residual Copies & Timeline",
                "Shared messages, posts, or reports referenced by other users may require backend Cloud Function cleanup before public release to guarantee cascading deletion across all shared documents."
            ),
            PolicySection(
                "4. Contact Placeholder",
                "Before Play Store release, add a public web-based account deletion request URL and support email address matching Google Play's Data Safety declaration."
            )
        )
    }
}

@Composable
fun LegalPolicyScreen(
    type: LegalDocumentType,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val sections = VybesLegalContent.sectionsFor(type)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MidnightBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
            }
            Text(type.title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0x33F59E0B),
                    border = BorderStroke(1.dp, Color(0x99F59E0B)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("LEGAL REVIEW REQUIRED", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = Color(0xFFFCD34D))
                        Text(VybesLegalContent.DRAFT_NOTICE, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                        Text(VybesLegalContent.LAST_UPDATED, style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    }
                }
            }

            items(sections) { sec ->
                LiquidGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), borderColor = GlassBorder) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(sec.heading, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = SoftLavender)
                        Text(sec.body, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}
