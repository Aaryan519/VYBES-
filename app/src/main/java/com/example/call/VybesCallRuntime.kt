package com.example.call

import android.content.Context

/**
 * Lightweight process-level wiring for Phase 3.3 call infrastructure.
 * Phase 3.4 attaches its concrete `VybesCallMusicCoordinator` and media grant consumer
 * without altering any Phase 3.3 notification, Telecom, or FCM receiver code.
 */
object VybesCallRuntime {

    @Volatile
    private var coordinatorInstance: VybesIncomingCallCoordinator? = null

    @Volatile
    private var dualMusicInstance: DualMusicCallCoordinator? = null

    @Volatile
    private var engineInstance: VybesCallEngine? = null

    @Volatile
    private var sessionControllerInstance: VybesCallSessionController? = null

    @Volatile
    var musicCoordinator: VybesCallMusicCoordinator = NoOpCallMusicCoordinator

    @Volatile
    var mediaGrantConsumer: (JoinCallResult) -> Unit = {}

    fun isCallAudioActive(): Boolean = dualMusicInstance?.isPlaybackBlockedByCall() == true

    fun onUserManualPauseSocial() {
        dualMusicInstance?.notifyUserManualPauseSocial()
    }

    fun onUserManualPauseYouTube() {
        dualMusicInstance?.notifyUserManualPauseYouTube()
    }

    fun coordinator(context: Context): VybesIncomingCallCoordinator {
        coordinatorInstance?.let { return it }
        return synchronized(this) {
            coordinatorInstance ?: buildCoordinator(context.applicationContext).also {
                coordinatorInstance = it
            }
        }
    }

    fun callEngine(context: Context): VybesCallEngine {
        engineInstance?.let { return it }
        return synchronized(this) {
            engineInstance ?: buildEngine(context.applicationContext).also {
                engineInstance = it
            }
        }
    }

    fun sessionController(context: Context): VybesCallSessionController {
        sessionControllerInstance?.let { return it }
        return synchronized(this) {
            sessionControllerInstance ?: buildSessionController(context.applicationContext).also {
                sessionControllerInstance = it
            }
        }
    }

    private fun ensureDualMusic(appContext: Context): DualMusicCallCoordinator {
        dualMusicInstance?.let { return it }
        return DualMusicCallCoordinator.createAndroid(appContext).also {
            dualMusicInstance = it
            musicCoordinator = it
        }
    }

    private fun buildCoordinator(appContext: Context): VybesIncomingCallCoordinator {
        val music = ensureDualMusic(appContext)
        return VybesIncomingCallCoordinator(
            authoritativeReader = FirestoreCallAuthoritativeReader(appContext),
            signaling = VybesCallFunctionsClient(appContext),
            notifications = AndroidCallNotificationManager(appContext),
            telecom = AndroidXCoreTelecomGateway(appContext),
            serviceController = AndroidCallServiceController(appContext),
            musicCoordinator = object : VybesCallMusicCoordinator {
                override fun onIncomingCallStarted(callId: String) =
                    music.onIncomingCallStarted(callId)

                override fun onCallActivated(callId: String) =
                    music.onCallActivated(callId)

                override fun onCallEnded(callId: String) =
                    music.onCallEnded(callId)
            },
            onMediaGrantReady = { grant ->
                val session = sessionControllerInstance
                if (session != null) {
                    val hasMic = androidx.core.content.ContextCompat.checkSelfPermission(
                        appContext,
                        android.Manifest.permission.RECORD_AUDIO
                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    val hasCam = androidx.core.content.ContextCompat.checkSelfPermission(
                        appContext,
                        android.Manifest.permission.CAMERA
                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    session.onNotificationGrantReady(grant, CallEnginePermissions(hasMic, hasCam))
                }
                mediaGrantConsumer(grant)
            }
        )
    }

    private fun buildEngine(appContext: Context): VybesCallEngine {
        val music = ensureDualMusic(appContext)
        return VybesCallEngine(
            authoritativeReader = FirestoreCallAuthoritativeReader(appContext),
            signaling = VybesCallFunctionsClient(appContext),
            mediaTransport = LiveKitMediaTransport(appContext),
            audioController = AndroidCallAudioController(appContext),
            musicCoordinator = music,
            telecom = AndroidXCoreTelecomGateway(appContext),
            serviceController = AndroidCallServiceController(appContext),
            notifications = AndroidCallNotificationManager(appContext),
            connectivityObserver = AndroidCallConnectivityObserver(appContext)
        )
    }

    private fun buildSessionController(appContext: Context): VybesCallSessionController {
        val dbId = appContext.getString(com.example.R.string.firestore_database_id)
        return VybesCallSessionController(
            engine = callEngine(appContext),
            incomingCoordinator = coordinator(appContext),
            signaling = VybesCallFunctionsClient(appContext),
            authoritativeReader = FirestoreCallAuthoritativeReader(appContext),
            docObserver = FirestoreCallDocumentObserver {
                com.google.firebase.firestore.FirebaseFirestore.getInstance(dbId)
            }
        )
    }
}
