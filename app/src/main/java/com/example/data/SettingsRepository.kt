package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "screenshots_preferences"
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val DEFAULT_ACTION = stringPreferencesKey("default_action")
        val FLOATING_PREVIEW = booleanPreferencesKey("floating_preview")
        val PREVIEW_DURATION_MS = longPreferencesKey("preview_duration_ms")
        val SCREENSHOT_SOUND = booleanPreferencesKey("screenshot_sound")
        val HAPTIC_FEEDBACK = booleanPreferencesKey("haptic_feedback")
        val GESTURE_SWIPE_DOWN = booleanPreferencesKey("gesture_swipe_down")
        val GESTURE_LONG_PRESS = booleanPreferencesKey("gesture_long_press")
        val TUTORIAL_SEEN = booleanPreferencesKey("tutorial_seen")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            AppSettings(
                defaultAction = ScreenshotAction.fromKey(prefs[Keys.DEFAULT_ACTION]),
                floatingPreviewEnabled = prefs[Keys.FLOATING_PREVIEW] ?: true,
                previewDuration = PreviewDuration.fromMillis(prefs[Keys.PREVIEW_DURATION_MS]),
                screenshotSoundEnabled = prefs[Keys.SCREENSHOT_SOUND] ?: true,
                hapticFeedbackEnabled = prefs[Keys.HAPTIC_FEEDBACK] ?: true,
                gestureSwipeDownEnabled = prefs[Keys.GESTURE_SWIPE_DOWN] ?: true,
                gestureLongPressEnabled = prefs[Keys.GESTURE_LONG_PRESS] ?: true,
                tutorialSeen = prefs[Keys.TUTORIAL_SEEN] ?: false,
            )
        }

    suspend fun getCurrentSettings(): AppSettings = settingsFlow.first()

    suspend fun setDefaultAction(action: ScreenshotAction) {
        context.settingsDataStore.edit { it[Keys.DEFAULT_ACTION] = action.key }
    }

    suspend fun setFloatingPreviewEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.FLOATING_PREVIEW] = enabled }
    }

    suspend fun setPreviewDuration(duration: PreviewDuration) {
        context.settingsDataStore.edit { it[Keys.PREVIEW_DURATION_MS] = duration.millis }
    }

    suspend fun setScreenshotSoundEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SCREENSHOT_SOUND] = enabled }
    }

    suspend fun setHapticFeedbackEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.HAPTIC_FEEDBACK] = enabled }
    }

    suspend fun setGestureSwipeDownEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.GESTURE_SWIPE_DOWN] = enabled }
    }

    suspend fun setGestureLongPressEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.GESTURE_LONG_PRESS] = enabled }
    }

    suspend fun setTutorialSeen(seen: Boolean) {
        context.settingsDataStore.edit { it[Keys.TUTORIAL_SEEN] = seen }
    }
}
