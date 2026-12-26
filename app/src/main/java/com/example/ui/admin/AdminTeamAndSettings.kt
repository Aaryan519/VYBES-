package com.example.ui.admin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.AdminAuthSession
import com.example.data.model.AdminInvite
import com.example.data.model.AdminPermission
import com.example.data.model.AdminRole
import com.example.data.model.AdminRoleRecord
import com.example.data.model.AuditLogEntry
import com.example.data.model.CustomRoleDefinition
import com.example.data.model.PlatformAnnouncement
import com.example.data.model.PlatformSettings
import com.example.ui.components.vybesTextFieldColors
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.MediaUtils

@Composable
fun AdminTeamSection(
    session: AdminAuthSession,
    members: List<AdminRoleRecord>,
    customRoles: List<CustomRoleDefinition>,
    invites: List<AdminInvite>,
    generatedInviteToken: Pair<String, String>?,
    isBusy: Boolean = false,
    onClearInviteToken: () -> Unit,
    onCreateInvite: (email: String, role: String, customRoleId: String, perms: List<String>, expiresHours: Int) -> Unit,
    onRevokeInvite: (inviteId: String, email: String) -> Unit,
    onUpdateMember: (target: AdminRoleRecord, newRole: String, newPerms: List<String>, newStatus: String, revokeSharedAuthSessions: Boolean) -> Unit,
    onRemoveMember: (target: AdminRoleRecord, revokeSharedAuthSessions: Boolean) -> Unit,
    onCreateCustomRole: (name: String, desc: String, perms: List<String>) -> Unit,
    onCopyToast: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var showInviteDialog by remember { mutableStateOf(false) }
    var showCustomRoleDialog by remember { mutableStateOf(false) }
    var editingMember by remember { mutableStateOf<AdminRoleRecord?>(null) }
    var removingMember by remember { mutableStateOf<AdminRoleRecord?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (session.isSuperAdmin) {
                    Button(
                        onClick = { showInviteDialog = true },
                        enabled = !isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                        modifier = Modifier.weight(1f).height(48.dp).testTag("admin_invite_member_btn")
                    ) {
                        Icon(Icons.Rounded.PersonAdd, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Invite Member")
                    }
                }
                if (session.can(AdminPermission.MANAGE_ROLES)) {
                    OutlinedButton(
                        onClick = { showCustomRoleDialog = true },
                        enabled = !isBusy,
                        border = BorderStroke(1.dp, GlassBorder),
                        modifier = Modifier.weight(1f).height(48.dp).testTag("admin_create_role_btn")
                    ) {
                        Icon(Icons.Rounded.Add, null, tint = SoftLavender, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Custom Role", color = SoftLavender)
                    }
                }
            }
        }

        generatedInviteToken?.let { (email, token) ->
            item {
                LiquidGlassCard(shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("One-Time Invite Token (shown once)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = EmeraldLive)
                        Text("Email: $email\nOnly a SHA-256 hash is stored in Firestore. Accepting requires deploying the acceptTeamInvite Cloud Function.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        Surface(shape = RoundedCornerShape(12.dp), color = ObsidianSurface, border = BorderStroke(1.dp, EmeraldLive.copy(alpha = 0.4f))) {
                            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(token, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = TextPrimary, modifier = Modifier.weight(1f))
                                IconButton(onClick = {
                                    clipboard.setText(AnnotatedString(token))
                                    onCopyToast("Invite token copied")
                                }) {
                                    Icon(Icons.Rounded.ContentCopy, "Copy invite token", tint = NeonCyan)
                                }
                            }
                        }
                        TextButton(onClick = onClearInviteToken) { Text("Dismiss token", color = TextSecondary) }
                    }
                }
            }
        }

        item { Text("TEAM MEMBERS (${members.size})", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = SoftLavender) }
        items(members, key = { it.userId }) { m ->
            LiquidGlassCard(shape = RoundedCornerShape(16.dp)) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(m.displayName.ifBlank { m.email.ifBlank { m.userId.take(10) } }, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.width(6.dp))
                            if (m.isSuperAdmin) {
                                Icon(Icons.Rounded.Lock, "Protected Super Admin", tint = AmberWarning, modifier = Modifier.size(16.dp))
                            }
                        }
                        Text("${m.role.replace('_', ' ')} • ${m.email.ifBlank { m.userId.take(12) }}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusPill(m.status, if (m.isActive) EmeraldLive else CoralError)
                            if (m.protectedOwner) StatusPill("OWNER LOCKED", AmberWarning)
                        }
                    }
                    if (session.isSuperAdmin && !m.isSuperAdmin) {
                        IconButton(enabled = !isBusy, onClick = { editingMember = m }) {
                            Icon(Icons.Rounded.Edit, "Edit team member", tint = SoftLavender)
                        }
                        IconButton(enabled = !isBusy, onClick = { removingMember = m }) {
                            Icon(Icons.Rounded.DeleteOutline, "Remove team member", tint = CoralError)
                        }
                    }
                }
            }
        }

        if (customRoles.isNotEmpty()) {
            item { Text("CUSTOM ROLES (${customRoles.size})", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = SoftLavender) }
            items(customRoles, key = { it.id }) { cr ->
                LiquidGlassCard(shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(cr.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        if (cr.description.isNotBlank()) Text(cr.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        Text("${cr.permissions.size} permissions: ${cr.permissions.joinToString(", ")}", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    }
                }
            }
        }

        item { Text("INVITATIONS (${invites.size})", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = SoftLavender) }
        if (invites.isEmpty()) {
            item { Text("No invitations sent yet.", color = TextSecondary, style = MaterialTheme.typography.bodySmall) }
        } else items(invites, key = { it.id }) { inv ->
            val expired = inv.isExpired()
            LiquidGlassCard(shape = RoundedCornerShape(16.dp)) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(inv.email, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        Text("${inv.role.replace('_', ' ')} • Token ${inv.tokenPreview}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        StatusPill(
                            if (inv.status == "PENDING" && expired) "EXPIRED" else inv.status,
                            when {
                                inv.status == "ACCEPTED" -> EmeraldLive
                                inv.status == "REVOKED" || expired -> CoralError
                                else -> AmberWarning
                            }
                        )
                    }
                    if (session.isSuperAdmin && inv.status == "PENDING" && !expired) {
                        TextButton(enabled = !isBusy, onClick = { onRevokeInvite(inv.id, inv.email) }) {
                            Text("Revoke", color = CoralError)
                        }
                    }
                }
            }
        }
    }

    if (showInviteDialog) {
        InviteMemberDialog(
            customRoles = customRoles,
            onCreate = { email, role, customId, perms, hours ->
                onCreateInvite(email, role, customId, perms, hours)
                showInviteDialog = false
            },
            onDismiss = { showInviteDialog = false }
        )
    }

    if (showCustomRoleDialog) {
        CustomRoleDialog(
            onCreate = { name, desc, perms ->
                onCreateCustomRole(name, desc, perms)
                showCustomRoleDialog = false
            },
            onDismiss = { showCustomRoleDialog = false }
        )
    }

    editingMember?.let { member ->
        EditMemberDialog(
            member = member,
            isBusy = isBusy,
            onSave = { role, perms, status, revokeSessions ->
                onUpdateMember(member, role, perms, status, revokeSessions)
                editingMember = null
            },
            onDismiss = { editingMember = null }
        )
    }

    removingMember?.let { member ->
        var revokeSharedSessions by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!isBusy) removingMember = null },
            containerColor = ObsidianSurface,
            title = { Text("Remove ${member.email.ifBlank { member.displayName }}?", color = CoralError) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Removes their VYBES admin role and clears VYBES-namespaced custom claims. Sibling app claims and login sessions remain untouched unless you opt in below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Checkbox(
                            checked = revokeSharedSessions,
                            onCheckedChange = { revokeSharedSessions = it },
                            modifier = Modifier.testTag("admin_remove_revoke_sessions_checkbox")
                        )
                        Text(
                            "Also revoke shared Firebase login sessions across connected apps",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (revokeSharedSessions) CoralError else TextSecondary
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isBusy,
                    onClick = {
                        onRemoveMember(member, revokeSharedSessions)
                        removingMember = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CoralError),
                    modifier = Modifier.testTag("admin_remove_member_confirm_btn")
                ) { Text("Remove") }
            },
            dismissButton = {
                TextButton(enabled = !isBusy, onClick = { removingMember = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InviteMemberDialog(
    customRoles: List<CustomRoleDefinition>,
    onCreate: (String, String, String, List<String>, Int) -> Unit,
    onDismiss: () -> Unit
) {
    val assignableRoles = AdminRole.entries.filter { it != AdminRole.SUPER_ADMIN }
    var email by remember { mutableStateOf("") }
    var selectedRole by remember { mutableStateOf(AdminRole.MODERATOR.id) }
    var selectedCustomId by remember { mutableStateOf("") }
    val selectedPerms = remember { mutableStateListOf<String>().apply { addAll(AdminRole.MODERATOR.defaultPermissions.map { it.key }) } }
    var expiryHours by remember { mutableStateOf(72) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text("Invite Team Member", color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(email, { email = it }, label = { Text("Invitee email") }, singleLine = true, colors = vybesTextFieldColors(), modifier = Modifier.fillMaxWidth())
                Text("Role", style = MaterialTheme.typography.labelMedium, color = SoftLavender)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(assignableRoles) { role ->
                        FilterChip(
                            selected = selectedRole == role.id && selectedCustomId.isBlank(),
                            onClick = {
                                selectedRole = role.id
                                selectedCustomId = ""
                                selectedPerms.clear()
                                selectedPerms.addAll(role.defaultPermissions.map { it.key })
                            },
                            label = { Text(role.displayName) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ElectricPurple, selectedLabelColor = TextPrimary),
                            modifier = Modifier.height(48.dp)
                        )
                    }
                    items(customRoles) { cr ->
                        FilterChip(
                            selected = selectedCustomId == cr.id,
                            onClick = {
                                selectedRole = "CUSTOM"
                                selectedCustomId = cr.id
                                selectedPerms.clear()
                                selectedPerms.addAll(cr.permissions)
                            },
                            label = { Text(cr.name) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = NeonCyan.copy(alpha = 0.35f), selectedLabelColor = TextPrimary),
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }
                Text("Expires in: ${expiryHours}h", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(24, 72, 168).forEach { h ->
                        FilterChip(
                            selected = expiryHours == h,
                            onClick = { expiryHours = h },
                            label = { Text("${h}h") },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }
                Text("${selectedPerms.size} permissions assigned", style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(email, selectedRole, selectedCustomId, selectedPerms.toList(), expiryHours) },
                enabled = email.contains("@"),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)
            ) { Text("Create Invite") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomRoleDialog(
    onCreate: (String, String, List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    val selected = remember { mutableStateListOf(AdminPermission.VIEW_OVERVIEW.key) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text("Create Custom Role", color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Role name") }, singleLine = true, colors = vybesTextFieldColors(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(desc, { desc = it }, label = { Text("Description") }, colors = vybesTextFieldColors(), modifier = Modifier.fillMaxWidth())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AdminPermission.entries.forEach { p ->
                        val active = p.key in selected
                        FilterChip(
                            selected = active,
                            onClick = { if (active) selected.remove(p.key) else selected.add(p.key) },
                            label = { Text(p.key.replace('_', ' '), style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ElectricPurple, selectedLabelColor = TextPrimary),
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name, desc, selected.toList()) },
                enabled = name.trim().length >= 2 && selected.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)
            ) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditMemberDialog(
    member: AdminRoleRecord,
    isBusy: Boolean,
    onSave: (String, List<String>, String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val roles = AdminRole.entries.filter { it != AdminRole.SUPER_ADMIN }
    var role by remember { mutableStateOf(member.role) }
    var status by remember { mutableStateOf(member.status) }
    var revokeSharedSessions by remember { mutableStateOf(false) }
    val perms = remember { mutableStateListOf<String>().apply { addAll(member.effectivePermissions().map { it.key }) } }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        containerColor = ObsidianSurface,
        title = { Text("Edit Team Member", color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(roles) { r ->
                        FilterChip(
                            selected = role == r.id,
                            onClick = {
                                role = r.id
                                perms.clear()
                                perms.addAll(r.defaultPermissions.map { it.key })
                            },
                            label = { Text(r.displayName) },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("ACTIVE", "SUSPENDED").forEach { st ->
                        FilterChip(
                            selected = status == st,
                            onClick = {
                                status = st
                                if (st != "SUSPENDED") revokeSharedSessions = false
                            },
                            label = { Text(st) },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }
                if (status == "SUSPENDED") {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Checkbox(
                            checked = revokeSharedSessions,
                            onCheckedChange = { revokeSharedSessions = it },
                            modifier = Modifier.testTag("admin_suspend_revoke_sessions_checkbox")
                        )
                        Text(
                            "Also revoke shared Firebase login sessions across connected apps",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (revokeSharedSessions) CoralError else TextSecondary
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    AdminPermission.entries.filter { it != AdminPermission.MANAGE_TEAM }.forEach { p ->
                        val active = p.key in perms
                        FilterChip(
                            selected = active,
                            onClick = { if (active) perms.remove(p.key) else perms.add(p.key) },
                            label = { Text(p.key.replace('_', ' '), style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isBusy,
                onClick = { onSave(role, perms.toList(), status, revokeSharedSessions) },
                colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)
            ) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(enabled = !isBusy, onClick = onDismiss) { Text("Cancel", color = TextSecondary) } }
    )
}

@Composable
fun AdminAnnouncementsSection(
    announcements: List<PlatformAnnouncement>,
    canManage: Boolean,
    onPublish: (title: String, msg: String, audience: String, priority: String) -> Unit,
    onToggleActive: (id: String, active: Boolean) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var audience by remember { mutableStateOf("ALL") }
    var priority by remember { mutableStateOf("NORMAL") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (canManage) {
            item {
                LiquidGlassCard(shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Publish Announcement", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                        Text(
                            "In-app delivery is live via Firestore. Background push alerts require deploying onNotificationCreated Cloud Function + FCM.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                        OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true, colors = vybesTextFieldColors(), modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(message, { message = it }, label = { Text("Message") }, minLines = 2, colors = vybesTextFieldColors(), modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("ALL", "CREATORS", "ADMINS").forEach { aud ->
                                FilterChip(selected = audience == aud, onClick = { audience = aud }, label = { Text(aud) }, modifier = Modifier.height(48.dp))
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("NORMAL", "HIGH").forEach { pr ->
                                FilterChip(selected = priority == pr, onClick = { priority = pr }, label = { Text(pr) }, modifier = Modifier.height(48.dp))
                            }
                        }
                        Button(
                            onClick = {
                                onPublish(title, message, audience, priority)
                                title = ""
                                message = ""
                            },
                            enabled = title.isNotBlank() && message.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("admin_publish_announcement_btn")
                        ) {
                            Icon(Icons.Rounded.Send, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Publish Live")
                        }
                    }
                }
            }
        }

        items(announcements, key = { it.id }) { a ->
            LiquidGlassCard(shape = RoundedCornerShape(16.dp)) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(a.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            StatusPill(a.priority, if (a.priority == "HIGH") CoralError else NeonCyan)
                        }
                        Text(a.message, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        Text("${a.audience} • ${MediaUtils.formatRelativeTime(a.createdAt)}", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    }
                    if (canManage) {
                        Switch(
                            checked = a.active,
                            onCheckedChange = { onToggleActive(a.id, it) },
                            colors = SwitchDefaults.colors(checkedTrackColor = ElectricPurple)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AdminPlatformSettingsSection(
    settings: PlatformSettings,
    canManage: Boolean,
    onSave: (PlatformSettings) -> Unit
) {
    var draft by remember(settings) { mutableStateOf(settings) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            LiquidGlassCard(shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SettingsSwitch("Maintenance Mode", "Display maintenance notice across VYBES", draft.maintenanceMode, canManage) { draft = draft.copy(maintenanceMode = it) }
                    SettingsSwitch("Open Registrations", "Allow new account sign-ups", draft.registrationsOpen, canManage) { draft = draft.copy(registrationsOpen = it) }
                    SettingsSwitch("Require Admin MFA", "Policy flag (requires Identity Platform MFA setup in Console)", draft.requireAdminMfa, canManage) { draft = draft.copy(requireAdminMfa = it) }
                    SettingsSwitch("Music Personalization Default", "Enable Taste Engine by default for listeners", draft.musicPersonalizationDefault, canManage) { draft = draft.copy(musicPersonalizationDefault = it) }

                    Text("Max Carousel Photos per Post: ${draft.maxCarouselPhotos}", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(3, 5, 8, 10).forEach { count ->
                            FilterChip(
                                selected = draft.maxCarouselPhotos == count,
                                onClick = { if (canManage) draft = draft.copy(maxCarouselPhotos = count) },
                                label = { Text("$count") },
                                modifier = Modifier.height(48.dp)
                            )
                        }
                    }

                    Text("Storage Quota: ${draft.storageQuotaMb} MB", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text(draft.storageNote, style = MaterialTheme.typography.bodySmall, color = TextMuted)

                    if (canManage) {
                        Button(
                            onClick = { onSave(draft) },
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("admin_save_settings_btn")
                        ) { Text("Save Platform Settings") }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSwitch(title: String, subtitle: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled, colors = SwitchDefaults.colors(checkedTrackColor = ElectricPurple))
    }
}

@Composable
fun AdminAuditLogsSection(logs: List<AuditLogEntry>) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(logs, query) {
        val q = query.trim().lowercase()
        if (q.isBlank()) logs else logs.filter {
            it.action.lowercase().contains(q) ||
                it.summary.lowercase().contains(q) ||
                it.actorName.lowercase().contains(q)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Filter immutable audit logs...") },
                leadingIcon = { Icon(Icons.Rounded.Search, "Filter logs", tint = TextMuted) },
                singleLine = true,
                colors = vybesTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
            Text("Append-only ledger: firestore.rules strictly denies updates & deletes.", style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (filtered.isEmpty()) {
                item { Text("No audit entries recorded yet.", color = TextSecondary, modifier = Modifier.padding(16.dp)) }
            } else items(filtered, key = { it.id }) { log ->
                LiquidGlassCard(shape = RoundedCornerShape(14.dp)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Rounded.History, null, tint = NeonCyan, modifier = Modifier.size(18.dp).padding(top = 2.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(log.action, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = SoftLavender, modifier = Modifier.weight(1f))
                                Text(MediaUtils.formatRelativeTime(log.createdAt), style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            }
                            Text(log.summary, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                            Text("By ${log.actorName.ifBlank { log.actorUid.take(8) }} (${log.actorRole})", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                    }
                }
            }
        }
    }
}
