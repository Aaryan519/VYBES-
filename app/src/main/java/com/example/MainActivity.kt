package com.example

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.firebase.VybesRepository
import com.example.data.firebase.attemptAutoSignIn
import com.example.data.firebase.signOutUser
import com.example.music.MusicPlayerController
import com.example.ui.VybesApp
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ProfileSetupScreen
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.MidnightBlack
import com.example.ui.theme.VybesTheme
import com.example.ui.viewmodel.MusicDiscoveryViewModel
import com.example.ui.viewmodel.SocialViewModel
import com.example.util.VybesFcmTokenManager
import com.example.util.VybesNotificationChannels
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.Transparent.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(Color.Transparent.toArgb())
        )
        super.onCreate(savedInstanceState)
        VybesNotificationChannels.ensureCreated(this)
        setContent {
            VybesTheme {
                VybesRoot()
            }
        }
    }
}

private enum class ProfileGateState { LOADING, NEEDS_SETUP, READY }

@Composable
private fun VybesRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val db = remember(context) {
        val dbId = context.getString(R.string.firestore_database_id)
        FirebaseFirestore.getInstance(dbId)
    }
    val authRepository = remember(db) { VybesRepository(db) }

    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    var gateState by remember(currentUser?.uid) {
        mutableStateOf(if (currentUser == null) ProfileGateState.LOADING else ProfileGateState.LOADING)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* graceful: playback still runs cleanly */ }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    LaunchedEffect(Unit) {
        if (currentUser == null) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                scope = scope,
                onAuthSuccess = { currentUser = Firebase.auth.currentUser },
                onUnauthenticated = { /* stay on AuthScreen */ }
            )
        }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(
            repository = authRepository,
            onAuthSuccess = { currentUser = Firebase.auth.currentUser }
        )
    } else {
        LaunchedEffect(user.uid) {
            gateState = ProfileGateState.LOADING
            val result = authRepository.checkProfileCompleted(user.uid)
            gateState = if (result.getOrDefault(false)) {
                ProfileGateState.READY
            } else {
                ProfileGateState.NEEDS_SETUP
            }
        }

        when (gateState) {
            ProfileGateState.LOADING -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MidnightBlack),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = ElectricPurpleBright)
            }

            ProfileGateState.NEEDS_SETUP -> ProfileSetupScreen(
                repository = authRepository,
                initialDisplayName = user.displayName.orEmpty().ifBlank {
                    user.email?.substringBefore('@').orEmpty()
                },
                initialAvatarUrl = user.photoUrl?.toString().orEmpty(),
                onCompleted = { gateState = ProfileGateState.READY },
                onSignOut = {
                    scope.launch {
                        VybesFcmTokenManager.unregisterToken(context, user.uid)
                        signOutUser(credentialManager, scope, onSignOutComplete = { currentUser = null })
                    }
                }
            )

            ProfileGateState.READY -> {
                LaunchedEffect(user.uid) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    VybesFcmTokenManager.syncToken(context, user.uid)
                }
                key(user.uid) {
                    val uid = user.uid
                    val socialVm: SocialViewModel = viewModel(
                        key = "social_$uid",
                        factory = viewModelFactory {
                            initializer {
                                val app = checkNotNull(this[APPLICATION_KEY])
                                val dbId = app.getString(R.string.firestore_database_id)
                                val userDb = FirebaseFirestore.getInstance(dbId)
                                SocialViewModel(VybesRepository(userDb), uid)
                            }
                        }
                    )
                    val musicVm: MusicDiscoveryViewModel = viewModel(
                        key = "music_$uid",
                        factory = viewModelFactory {
                            initializer { MusicDiscoveryViewModel() }
                        }
                    )
                    val playerController = remember(context) { MusicPlayerController.getInstance(context) }

                    VybesApp(
                        socialVm = socialVm,
                        musicVm = musicVm,
                        playerController = playerController,
                        onSignedOut = { currentUser = null }
                    )
                }
            }
        }
    }
}
