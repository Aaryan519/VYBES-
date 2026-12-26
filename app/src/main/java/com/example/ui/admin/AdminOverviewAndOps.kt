package com.example.ui.admin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.AdminAuthSession
import com.example.data.model.AdminDashboardStats
import com.example.data.model.AdminPermission
import com.example.data.model.Post
import com.example.data.model.PublicProfile
import com.example.data.model.Reel
import com.example.data.model.ReportItem
import com.example.data.model.Story
import com.example.data.model.SupportTicket
import com.example.ui.components.vybesTextFieldColors
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElevatedGlass
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VybesAvatar
import com.example.util.MediaUtils

@Composable
fun AdminOverviewSection(
    stats: AdminDashboardStats,
    session: AdminAuthSession,
    onJumpToSection: (AdminSection) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            LiquidGlassCard(shape = RoundedCornerShape(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.Shield,
                        contentDescription = "Platform health",
                        tint = if (stats.platformHealth == "Operational") EmeraldLive else AmberWarning,
                        modifier = Modifier.size(30.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Platform Health: ${stats.platformHealth}",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Text(
                            "Pending reports: ${stats.pendingReports} • Open tickets: ${stats.openSupportTickets} • Suspended: ${stats.suspendedUsers}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }
        }

        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AdminKpiCard("Total Users", stats.totalUsers.toString(), "+${stats.newRegistrations7d} (7d)", Icons.Rounded.Group, ElectricPurple, Modifier.weight(1f))
                AdminKpiCard("DAU / MAU", "${stats.dailyActiveUsers} / ${stats.monthlyActiveUsers}", "Active presence", Icons.Rounded.CheckCircle, NeonCyan, Modifier.weight(1f))
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AdminKpiCard("Content", (stats.totalPosts + stats.totalReels + stats.totalStories).toString(), "${stats.totalPosts}P • ${stats.totalReels}R • ${stats.totalStories}S", Icons.Rounded.Flag, SoftLavender, Modifier.weight(1f))
                AdminKpiCard("Music Plays", stats.estimatedMusicPlays.toString(), "${stats.totalPlaylists} public playlists", Icons.Rounded.LibraryMusic, EmeraldLive, Modifier.weight(1f))
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AdminKpiCard("Open Reports", stats.pendingReports.toString(), "Needs review", Icons.Rounded.Flag, if (stats.pendingReports > 0) AmberWarning else EmeraldLive, Modifier.weight(1f))
                AdminKpiCard("Support Queue", stats.openSupportTickets.toString(), "Metadata ${stats.mediaStorageEstimateKb} KB", Icons.Rounded.SupportAgent, if (stats.openSupportTickets > 0) CoralError else NeonCyan, Modifier.weight(1f))
            }
        }

        item {
            Text("Quick Operations", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = SoftLavender, modifier = Modifier.padding(top = 6.dp))
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (session.can(AdminPermission.MANAGE_REPORTS)) {
                    item {
                        QuickOpChip("Review Reports", "admin_quick_reports") { onJumpToSection(AdminSection.REPORTS) }
                    }
                }
                if (session.can(AdminPermission.MANAGE_USERS)) {
                    item {
                        QuickOpChip("Manage Users", "admin_quick_users") { onJumpToSection(AdminSection.USERS) }
                    }
                }
                if (session.can(AdminPermission.MANAGE_MUSIC)) {
                    item {
                        QuickOpChip("Tune Music", "admin_quick_music") { onJumpToSection(AdminSection.MUSIC) }
                    }
                }
                if (session.isSuperAdmin || session.can(AdminPermission.MANAGE_TEAM)) {
                    item {
                        QuickOpChip("Team Access", "admin_quick_team") { onJumpToSection(AdminSection.TEAM) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminKpiCard(
    label: String,
    value: String,
    sub: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier
) {
    LiquidGlassCard(shape = RoundedCornerShape(18.dp), modifier = modifier) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(label, style = MaterialTheme.typography.labelMedium, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(value, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun QuickOpChip(label: String, tag: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = ElevatedGlass,
        border = BorderStroke(1.dp, GlassBorder),
        modifier = Modifier.height(48.dp).testTag(tag)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 16.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = TextPrimary)
        }
    }
}

@Composable
fun AdminUsersSection(
    profiles: List<PublicProfile>,
    canManageUsers: Boolean,
    onToggleSuspend: (PublicProfile, Boolean) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("ALL") } // ALL | ACTIVE | SUSPENDED
    var pendingTarget by remember { mutableStateOf<Pair<PublicProfile, Boolean>?>(null) }

    val filtered = remember(profiles, query, filter) {
        val q = query.trim().lowercase()
        profiles.filter { p ->
            val matchesFilter = when (filter) {
                "SUSPENDED" -> p.suspended
                "ACTIVE" -> !p.suspended
                else -> true
            }
            val matchesQuery = q.isBlank() ||
                p.username.lowercase().contains(q) ||
                p.displayName.lowercase().contains(q) ||
                p.userId.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search users by @handle, name or UID") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = "Search users", tint = TextMuted) },
                singleLine = true,
                colors = vybesTextFieldColors(),
                modifier = Modifier.fillMaxWidth().testTag("admin_user_search")
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("ALL", "ACTIVE", "SUSPENDED").forEach { key ->
                    FilterChip(
                        selected = filter == key,
                        onClick = { filter = key },
                        label = { Text(key.lowercase().replaceFirstChar { it.uppercase() }) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ElectricPurple, selectedLabelColor = TextPrimary),
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
            Text(
                "Privacy note: private emails, passwords, DOB, and DM contents are never exposed in User Management.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filtered, key = { it.userId }) { user ->
                LiquidGlassCard(shape = RoundedCornerShape(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        VybesAvatar(user.avatarUrl, user.displayName, size = 44.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(user.displayName, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (user.suspended) {
                                    Spacer(Modifier.width(6.dp))
                                    StatusPill("SUSPENDED", CoralError)
                                }
                            }
                            Text("@${user.username} • ${user.followersCount} followers • ${user.postsCount} posts", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        if (canManageUsers) {
                            IconButton(
                                onClick = { pendingTarget = user to !user.suspended },
                                modifier = Modifier.testTag("admin_suspend_${user.userId}")
                            ) {
                                Icon(
                                    if (user.suspended) Icons.Rounded.Restore else Icons.Rounded.Block,
                                    contentDescription = if (user.suspended) "Restore user" else "Suspend user",
                                    tint = if (user.suspended) EmeraldLive else CoralError
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    pendingTarget?.let { (user, suspend) ->
        AlertDialog(
            onDismissRequest = { pendingTarget = null },
            containerColor = ObsidianSurface,
            title = { Text(if (suspend) "Suspend @${user.username}?" else "Restore @${user.username}?", color = TextPrimary) },
            text = {
                Text(
                    if (suspend) "Marks the account suspended in public_profiles and logs an immutable audit entry."
                    else "Restores normal account standing and logs an immutable audit entry.",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onToggleSuspend(user, suspend)
                        pendingTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = if (suspend) CoralError else EmeraldLive)
                ) { Text(if (suspend) "Suspend" else "Restore") }
            },
            dismissButton = { TextButton(onClick = { pendingTarget = null }) { Text("Cancel", color = TextSecondary) } }
        )
    }
}

@Composable
fun AdminModerationSection(
    posts: List<Post>,
    reels: List<Reel>,
    stories: List<Story>,
    canModerate: Boolean,
    isBusy: Boolean = false,
    onDeleteContent: (collection: String, docId: String, reason: String) -> Unit,
    onDeleteMediaPrefix: (prefix: String) -> Unit = {}
) {
    var tab by remember { mutableStateOf("POSTS") }
    var deleteTarget by remember { mutableStateOf<Triple<String, String, String>?>(null) }
    var deleteTargetSuggestedPrefix by remember { mutableStateOf("") }
    var purgePrefixTarget by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf("POSTS" to posts.size, "REELS" to reels.size, "STORIES" to stories.size).forEach { (key, count) ->
                FilterChip(
                    selected = tab == key,
                    onClick = { tab = key },
                    label = { Text("$key ($count)") },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ElectricPurple, selectedLabelColor = TextPrimary),
                    modifier = Modifier.height(48.dp)
                )
            }
        }
        if (canModerate) {
            TextButton(
                enabled = !isBusy,
                onClick = { purgePrefixTarget = "" },
                modifier = Modifier.padding(horizontal = 12.dp).testTag("admin_open_purge_prefix_btn")
            ) {
                Text("Purge Storage Prefix (Cloud Function)", color = CoralError)
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (tab) {
                "POSTS" -> items(posts, key = { it.id }) { p ->
                    ModerationRow(
                        title = "@${p.authorUsername} • ${p.mediaType}",
                        subtitle = p.caption.ifBlank { "(No caption)" },
                        meta = "${p.likesCount} likes • ${p.commentsCount} comments • ${MediaUtils.formatRelativeTime(p.createdAt)}",
                        canDelete = canModerate && !isBusy,
                        onDelete = {
                            deleteTargetSuggestedPrefix = if (p.authorId.isNotBlank() && p.id.isNotBlank()) "posts/${p.authorId}/${p.id}/" else ""
                            deleteTarget = Triple("posts", p.id, "Post by @${p.authorUsername}")
                        }
                    )
                }
                "REELS" -> items(reels, key = { it.id }) { r ->
                    ModerationRow(
                        title = "@${r.authorUsername} • Reel",
                        subtitle = r.caption.ifBlank { "(No caption)" },
                        meta = "${r.likesCount} likes • ${r.savesCount} saves • ${MediaUtils.formatRelativeTime(r.createdAt)}",
                        canDelete = canModerate && !isBusy,
                        onDelete = {
                            deleteTargetSuggestedPrefix = if (r.authorId.isNotBlank() && r.id.isNotBlank()) "reels/${r.authorId}/${r.id}/" else ""
                            deleteTarget = Triple("reels", r.id, "Reel by @${r.authorUsername}")
                        }
                    )
                }
                else -> items(stories, key = { it.id }) { s ->
                    ModerationRow(
                        title = "${s.authorName} • Story (${s.audience})",
                        subtitle = s.caption.ifBlank { "(Visual story)" },
                        meta = "${s.viewersCount} views • ${MediaUtils.formatRelativeTime(s.createdAt)}",
                        canDelete = canModerate && !isBusy,
                        onDelete = {
                            deleteTargetSuggestedPrefix = if (s.authorId.isNotBlank() && s.id.isNotBlank()) "stories/${s.authorId}/${s.id}/" else ""
                            deleteTarget = Triple("stories", s.id, "Story by ${s.authorName}")
                        }
                    )
                }
            }
        }
    }

    deleteTarget?.let { (collection, docId, label) ->
        var reason by remember { mutableStateOf("Community guidelines violation") }
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = ObsidianSurface,
            title = { Text("Remove $label?", color = CoralError) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text("Moderation reason (logged)") },
                        colors = vybesTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (deleteTargetSuggestedPrefix.isNotBlank()) {
                        TextButton(
                            enabled = !isBusy,
                            onClick = {
                                val pref = deleteTargetSuggestedPrefix
                                deleteTarget = null
                                purgePrefixTarget = pref
                            }
                        ) {
                            Text("Purge Storage Prefix Instead", color = CoralError)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isBusy,
                    onClick = {
                        onDeleteContent(collection, docId, reason)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CoralError)
                ) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel", color = TextSecondary) } }
        )
    }

    purgePrefixTarget?.let { initial ->
        var prefixInput by remember(initial) { mutableStateOf(initial) }
        AlertDialog(
            onDismissRequest = { if (!isBusy) purgePrefixTarget = null },
            containerColor = ObsidianSurface,
            title = { Text("Purge Storage Prefix?", color = CoralError) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Permanently deletes objects under the specified prefix inside the dedicated vybes-kxzpmr-media bucket via deleteMediaPrefix. Allowed roots: avatars/, posts/, reels/, stories/.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    OutlinedTextField(
                        value = prefixInput,
                        onValueChange = { prefixInput = it },
                        label = { Text("Storage prefix") },
                        placeholder = { Text("posts/{uid}/{postId}/") },
                        singleLine = true,
                        colors = vybesTextFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("admin_purge_prefix_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !isBusy && prefixInput.trim().isNotEmpty(),
                    onClick = {
                        onDeleteMediaPrefix(prefixInput.trim())
                        purgePrefixTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CoralError),
                    modifier = Modifier.testTag("admin_purge_prefix_confirm_btn")
                ) { Text("Purge Objects") }
            },
            dismissButton = {
                TextButton(enabled = !isBusy, onClick = { purgePrefixTarget = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun ModerationRow(
    title: String,
    subtitle: String,
    meta: String,
    canDelete: Boolean,
    onDelete: () -> Unit
) {
    LiquidGlassCard(shape = RoundedCornerShape(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(meta, style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
            if (canDelete) {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove content", tint = CoralError)
                }
            }
        }
    }
}

@Composable
fun AdminReportsSection(
    reports: List<ReportItem>,
    tickets: List<SupportTicket>,
    canManageReports: Boolean,
    canManageSupport: Boolean,
    onUpdateReport: (id: String, status: String, note: String) -> Unit,
    onUpdateTicket: (id: String, status: String, note: String) -> Unit
) {
    var mode by remember { mutableStateOf("REPORTS") } // REPORTS | TICKETS
    var activeReport by remember { mutableStateOf<ReportItem?>(null) }
    var activeTicket by remember { mutableStateOf<SupportTicket?>(null) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = mode == "REPORTS",
                onClick = { mode = "REPORTS" },
                label = { Text("Content Reports (${reports.size})") },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ElectricPurple, selectedLabelColor = TextPrimary),
                modifier = Modifier.height(48.dp)
            )
            FilterChip(
                selected = mode == "TICKETS",
                onClick = { mode = "TICKETS" },
                label = { Text("Support (${tickets.size})") },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ElectricPurple, selectedLabelColor = TextPrimary),
                modifier = Modifier.height(48.dp)
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (mode == "REPORTS") {
                if (reports.isEmpty()) {
                    item { Text("No content reports in queue.", color = TextSecondary, modifier = Modifier.padding(20.dp)) }
                } else items(reports, key = { it.id }) { rep ->
                    LiquidGlassCard(shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("${rep.targetType} • ${rep.reason}", style = MaterialTheme.typography.titleSmall, color = TextPrimary, modifier = Modifier.weight(1f))
                                StatusPill(rep.status, statusColor(rep.status))
                            }
                            if (rep.details.isNotBlank()) Text(rep.details, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            Text("Target ID: ${rep.targetId} • ${MediaUtils.formatRelativeTime(rep.createdAt)}", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            if (rep.resolutionNote.isNotBlank()) Text("Note: ${rep.resolutionNote}", style = MaterialTheme.typography.bodySmall, color = SoftLavender)
                            if (canManageReports) {
                                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(onClick = { activeReport = rep }, modifier = Modifier.height(48.dp)) {
                                        Text("Review", color = SoftLavender)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                if (tickets.isEmpty()) {
                    item { Text("No support tickets in queue.", color = TextSecondary, modifier = Modifier.padding(20.dp)) }
                } else items(tickets, key = { it.id }) { t ->
                    LiquidGlassCard(shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(t.subject, style = MaterialTheme.typography.titleSmall, color = TextPrimary, modifier = Modifier.weight(1f))
                                StatusPill(t.status, statusColor(t.status))
                            }
                            Text(t.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            Text("${t.category} • ${MediaUtils.formatRelativeTime(t.createdAt)}", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            if (t.resolutionNote.isNotBlank()) Text("Note: ${t.resolutionNote}", style = MaterialTheme.typography.bodySmall, color = SoftLavender)
                            if (canManageSupport || canManageReports) {
                                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(onClick = { activeTicket = t }, modifier = Modifier.height(48.dp)) {
                                        Text("Update", color = SoftLavender)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    activeReport?.let { rep ->
        StatusActionDialog(
            title = "Review Report",
            initialStatus = rep.status,
            options = listOf("REVIEWING", "RESOLVED", "DISMISSED"),
            initialNote = rep.resolutionNote,
            onConfirm = { s, note ->
                onUpdateReport(rep.id, s, note)
                activeReport = null
            },
            onDismiss = { activeReport = null }
        )
    }

    activeTicket?.let { t ->
        StatusActionDialog(
            title = "Update Support Ticket",
            initialStatus = t.status,
            options = listOf("IN_PROGRESS", "RESOLVED", "CLOSED"),
            initialNote = t.resolutionNote,
            onConfirm = { s, note ->
                onUpdateTicket(t.id, s, note)
                activeTicket = null
            },
            onDismiss = { activeTicket = null }
        )
    }
}

@Composable
private fun StatusActionDialog(
    title: String,
    initialStatus: String,
    options: List<String>,
    initialNote: String,
    onConfirm: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var selected by remember { mutableStateOf(if (initialStatus in options) initialStatus else options.first()) }
    var note by remember { mutableStateOf(initialNote) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text(title, color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(options) { opt ->
                        FilterChip(
                            selected = selected == opt,
                            onClick = { selected = opt },
                            label = { Text(opt) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ElectricPurple, selectedLabelColor = TextPrimary),
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Resolution note (logged)") },
                    minLines = 2,
                    colors = vybesTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(selected, note) }, colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) } }
    )
}

@Composable
fun StatusPill(label: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.18f))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = color)
    }
}

private fun statusColor(status: String): Color = when (status.uppercase()) {
    "OPEN" -> CoralError
    "REVIEWING", "IN_PROGRESS" -> AmberWarning
    "RESOLVED", "CLOSED", "ACTIVE" -> EmeraldLive
    else -> TextMuted
}
