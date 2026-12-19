package com.example

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.quicksettings.TileService
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.capture.CaptureDispatcher
import com.example.capture.CaptureStore
import com.example.capture.ThreeFingerGestureDetector
import com.example.data.AppSettings
import com.example.data.ScreenshotAction
import com.example.service.ScreenshotAccessibilityService
import com.example.service.ScreenshotTileService
import com.example.ui.InAppFloatingPreviewHost
import com.example.ui.PermissionStatus
import com.example.ui.SettingsScreen
import com.example.ui.TutorialScreen
import com.example.ui.theme.AmoledBlack
import com.example.ui.theme.ScreenshotsTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var latestSettings: AppSettings = AppSettings()
    private var settingsLoaded: Boolean = false
    private var isTutorialVisible: Boolean = false
    private lateinit var gestureDetector: ThreeFingerGestureDetector

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK),
        )
        super.onCreate(savedInstanceState)

        val app = application as ScreenshotsApp

        gestureDetector = ThreeFingerGestureDetector(
            context = this,
            isSwipeDownEnabled = {
                settingsLoaded && !isTutorialVisible && latestSettings.gestureSwipeDownEnabled
            },
            isLongPressEnabled = {
                settingsLoaded && !isTutorialVisible && latestSettings.gestureLongPressEnabled
            },
            onSwipeDown = {
                app.feedbackHelper.vibrateCapture(latestSettings.hapticFeedbackEnabled)
                Toast.makeText(this, R.string.msg_gesture_full, Toast.LENGTH_SHORT).show()
                CaptureDispatcher.triggerCapture(this, ScreenshotAction.FULL_SCREEN, delayMs = 200L)
            },
            onLongPress = {
                app.feedbackHelper.vibrateCapture(latestSettings.hapticFeedbackEnabled)
                Toast.makeText(this, R.string.msg_gesture_partial, Toast.LENGTH_SHORT).show()
                CaptureDispatcher.triggerCapture(this, ScreenshotAction.PARTIAL, delayMs = 200L)
            },
        )

        setContent {
            ScreenshotsTheme {
                val repo = app.settingsRepository
                val scope = rememberCoroutineScope()
                val settingsState by repo.settingsFlow.collectAsStateWithLifecycle(
                    initialValue = null,
                )
                val accessibilityConnected by ScreenshotAccessibilityService.isConnected
                    .collectAsStateWithLifecycle()
                val inAppPreview by CaptureStore.inAppPreview.collectAsStateWithLifecycle()
                val pendingToast by CaptureStore.toastMessage.collectAsStateWithLifecycle()

                var showTutorial by remember { mutableStateOf(false) }
                var didInitTutorial by remember { mutableStateOf(false) }
                var requestedNotificationsOnce by remember { mutableStateOf(false) }
                var permissionRefreshTick by remember { mutableIntStateOf(0) }

                // Keep detector synced with latest user toggles and auto-open tutorial once on first launch
                LaunchedEffect(settingsState) {
                    settingsState?.let { loaded ->
                        latestSettings = loaded
                        settingsLoaded = true
                        app.feedbackHelper.preloadIfEnabled(loaded.screenshotSoundEnabled)
                        if (!didInitTutorial) {
                            didInitTutorial = true
                            if (!loaded.tutorialSeen) {
                                showTutorial = true
                            }
                        }
                    }
                }

                LaunchedEffect(showTutorial) {
                    isTutorialVisible = showTutorial
                    if (showTutorial) {
                        gestureDetector.cancel()
                    }
                }

                // Surface background capture / scrolling error messages cleanly
                LaunchedEffect(pendingToast) {
                    pendingToast?.let { msg ->
                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                        CaptureStore.clearToast()
                    }
                }

                // Refresh permissions when returning from system Settings screens
                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            permissionRefreshTick++
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                val notificationsLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) {
                    permissionRefreshTick++
                }

                val storageLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) {
                    permissionRefreshTick++
                }

                val permissionStatus = remember(
                    permissionRefreshTick,
                    accessibilityConnected,
                    requestedNotificationsOnce,
                ) {
                    val overlayOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                        Settings.canDrawOverlays(this@MainActivity)
                    val needsNotif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    val notifOk = !needsNotif || ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.POST_NOTIFICATIONS,
                    ) == PackageManager.PERMISSION_GRANTED
                    val notifPermanentlyDenied = needsNotif &&
                        !notifOk &&
                        requestedNotificationsOnce &&
                        !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
                    val needsStorage = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P
                    val storageOk = !needsStorage || ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE,
                    ) == PackageManager.PERMISSION_GRANTED

                    PermissionStatus(
                        overlayGranted = overlayOk,
                        notificationsGranted = notifOk,
                        legacyStorageGranted = storageOk,
                        needsNotificationsPermission = needsNotif,
                        needsLegacyStoragePermission = needsStorage,
                        accessibilityConnected = accessibilityConnected,
                        notificationsPermanentlyDenied = notifPermanentlyDenied,
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(AmoledBlack),
                ) {
                    val loadedSettings = settingsState
                    if (loadedSettings != null) {
                        Crossfade(
                            targetState = showTutorial,
                            label = "screen_crossfade",
                        ) { inTutorial ->
                            if (inTutorial) {
                                TutorialScreen(
                                    onClose = {
                                        showTutorial = false
                                        scope.launch { repo.setTutorialSeen(true) }
                                    },
                                )
                            } else {
                                SettingsScreen(
                                    settings = loadedSettings,
                                    permissions = permissionStatus,
                                    onTriggerCapture = { action ->
                                        CaptureDispatcher.triggerCapture(
                                            context = this@MainActivity,
                                            action = action,
                                            delayMs = 260L,
                                        )
                                    },
                                    onDefaultActionChange = { action ->
                                        scope.launch {
                                            repo.setDefaultAction(action)
                                            requestQuickSettingsTileRefresh()
                                        }
                                    },
                                    onFloatingPreviewChange = { enabled ->
                                        scope.launch { repo.setFloatingPreviewEnabled(enabled) }
                                    },
                                    onPreviewDurationChange = { duration ->
                                        scope.launch { repo.setPreviewDuration(duration) }
                                    },
                                    onSoundChange = { enabled ->
                                        scope.launch { repo.setScreenshotSoundEnabled(enabled) }
                                    },
                                    onHapticChange = { enabled ->
                                        scope.launch { repo.setHapticFeedbackEnabled(enabled) }
                                    },
                                    onSwipeDownGestureChange = { enabled ->
                                        scope.launch { repo.setGestureSwipeDownEnabled(enabled) }
                                    },
                                    onLongPressGestureChange = { enabled ->
                                        scope.launch { repo.setGestureLongPressEnabled(enabled) }
                                    },
                                    onRequestOverlayPermission = { openOverlaySettings() },
                                    onRequestNotificationsPermission = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            if (permissionStatus.notificationsPermanentlyDenied) {
                                                openNotificationSettings()
                                            } else {
                                                requestedNotificationsOnce = true
                                                notificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            }
                                        }
                                    },
                                    onRequestStoragePermission = {
                                        storageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                    },
                                    onOpenAccessibilitySettings = { openAccessibilitySettings() },
                                    onOpenTutorial = { showTutorial = true },
                                )
                            }
                        }
                    }

                    // Fallback left-side floating preview inside app window if overlay isn't allowed yet
                    InAppFloatingPreviewHost(preview = inAppPreview)
                }
            }
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        if (ev != null) {
            gestureDetector.onTouchEvent(ev)
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onDestroy() {
        gestureDetector.cancel()
        super.onDestroy()
    }

    private fun openOverlaySettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName"),
        )
        runCatching { startActivity(intent) }
    }

    private fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        runCatching { startActivity(intent) }
    }

    private fun openNotificationSettings() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            }
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName"),
            )
        }
        runCatching { startActivity(intent) }
    }

    private fun requestQuickSettingsTileRefresh() {
        runCatching {
            TileService.requestListeningState(
                this,
                ComponentName(this, ScreenshotTileService::class.java),
            )
        }
    }
}
