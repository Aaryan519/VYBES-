package com.example.ui.screens

import android.app.DatePickerDialog
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.firebase.AccountValidation
import com.example.data.firebase.VybesRepository
import com.example.data.firebase.VybesStorageRepository
import com.example.data.firebase.VybesStorageRules
import com.example.ui.components.vybesTextFieldColors
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.MidnightBlack
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VybesAvatar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

@Composable
fun ProfileSetupScreen(
    repository: VybesRepository,
    initialDisplayName: String,
    initialAvatarUrl: String,
    onCompleted: () -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var displayName by remember { mutableStateOf(initialDisplayName) }
    var username by remember {
        val suggested = AccountValidation.normalizeUsername(
            initialDisplayName.replace(Regex("[^a-zA-Z0-9_.]"), "").take(22)
        )
        mutableStateOf(suggested)
    }
    var dob by remember { mutableStateOf("") }
    var bio by remember { mutableStateOf("") }
    val storageRepo = remember(context) { VybesStorageRepository(context) }
    var avatarUrl by remember { mutableStateOf(initialAvatarUrl) }
    var pendingAvatarUri by remember { mutableStateOf<Uri?>(null) }
    var usernameState by remember { mutableStateOf<UsernameAvailability>(UsernameAvailability.Idle) }
    var isSaving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val avatarPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val (mime, size) = storageRepo.inspectUri(uri)
            VybesStorageRules.validateUploadSpec(
                VybesStorageRules.MediaCategory.AVATAR,
                mime,
                size.coerceAtLeast(0L)
            ).onSuccess {
                pendingAvatarUri = uri
                avatarUrl = uri.toString()
                errorMessage = null
            }.onFailure { err ->
                errorMessage = err.message ?: "Selected image is not supported."
            }
        }
    }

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
            .onSuccess { ok ->
                usernameState = if (ok) UsernameAvailability.Available(cleaned)
                else UsernameAvailability.Taken(cleaned)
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
                        listOf(
                            MidnightBlack.copy(alpha = 0.72f),
                            MidnightBlack.copy(alpha = 0.88f),
                            MidnightBlack
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth()) {
                Text(
                    text = "Complete your profile",
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Pick your unique @username and verify your age. Your birthday and email stay completely private.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(22.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(contentAlignment = Alignment.BottomEnd) {
                        VybesAvatar(avatarUrl, displayName.ifBlank { "V" }, size = 76.dp, showRing = true)
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = ElectricPurple,
                            modifier = Modifier
                                .size(28.dp)
                                .clickable {
                                    avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.CameraAlt, "Pick profile photo", tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    Column {
                        Text("Profile photo", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        TextButton(
                            onClick = {
                                avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                        ) {
                            Text("Choose from gallery", color = NeonCyan)
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Display name") },
                    leadingIcon = { Icon(Icons.Rounded.Person, null, tint = SoftLavender) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    shape = RoundedCornerShape(16.dp),
                    colors = vybesTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("setup_display_name_input")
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
                            modifier = Modifier.testTag("setup_check_username_btn")
                        ) {
                            Text("Check", color = NeonCyan, style = MaterialTheme.typography.labelMedium)
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    shape = RoundedCornerShape(16.dp),
                    colors = vybesTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("setup_username_input")
                )
                UsernameStatusIndicator(usernameState)
                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = dob,
                    onValueChange = { dob = it },
                    label = { Text("Date of birth (YYYY-MM-DD)") },
                    placeholder = { Text("Tap Pick or enter YYYY-MM-DD") },
                    leadingIcon = { Icon(Icons.Rounded.Cake, null, tint = SoftLavender) },
                    trailingIcon = {
                        TextButton(onClick = ::openDobPicker) {
                            Text("Pick", color = NeonCyan, style = MaterialTheme.typography.labelMedium)
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next
                    ),
                    shape = RoundedCornerShape(16.dp),
                    colors = vybesTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { openDobPicker() }
                        .testTag("setup_dob_input")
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
                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = bio,
                    onValueChange = { bio = it },
                    label = { Text("Bio (optional)") },
                    maxLines = 3,
                    shape = RoundedCornerShape(16.dp),
                    colors = vybesTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("setup_bio_input")
                )

                Spacer(Modifier.height(16.dp))
                AuthErrorBanner(errorMessage)
                Spacer(Modifier.height(8.dp))

                Button(
                    onClick = {
                        val validUser = AccountValidation.validateUsernameFormat(username)
                        if (validUser.isFailure) {
                            errorMessage = validUser.exceptionOrNull()?.message
                            return@Button
                        }
                        val validAge = AccountValidation.validateDateOfBirth(dob)
                        if (validAge.isFailure) {
                            errorMessage = validAge.exceptionOrNull()?.message
                            return@Button
                        }
                        errorMessage = null
                        isSaving = true
                        scope.launch {
                            var uploadedAvatar: VybesStorageRules.UploadedMedia? = null
                            val resolvedAvatarUrl = if (pendingAvatarUri != null) {
                                val uploadRes = storageRepo.uploadAndAwait(
                                    uri = pendingAvatarUri!!,
                                    category = VybesStorageRules.MediaCategory.AVATAR
                                )
                                uploadRes.getOrElse { err ->
                                    isSaving = false
                                    errorMessage = err.message ?: "Could not upload profile photo."
                                    return@launch
                                }.also { uploadedAvatar = it }.downloadUrl
                            } else {
                                avatarUrl
                            }
                            repository.completeRegistrationTransaction(
                                displayName = displayName.ifBlank { validUser.getOrThrow() },
                                rawUsername = validUser.getOrThrow(),
                                dateOfBirth = dob,
                                bio = bio,
                                avatarUrl = resolvedAvatarUrl
                            ).onSuccess {
                                isSaving = false
                                onCompleted()
                            }.onFailure { err ->
                                uploadedAvatar?.let { storageRepo.deleteObject(it.storagePath) }
                                isSaving = false
                                errorMessage = err.message ?: "Could not save profile. Try another username."
                            }
                        }
                    },
                    enabled = !isSaving && usernameState !is UsernameAvailability.Taken,
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple, contentColor = TextPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("setup_finish_button")
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = TextPrimary, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Setting up...")
                    } else {
                        Text("Finish Setup", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    }
                }

                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = onSignOut,
                    enabled = !isSaving,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text("Use a different account", color = TextSecondary)
                }
            }
        }
    }
}
