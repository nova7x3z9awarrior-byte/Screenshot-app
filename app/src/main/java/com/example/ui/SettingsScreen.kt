package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AppSettings
import com.example.data.PreviewDuration
import com.example.data.ScreenshotAction
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.AmoledBlack
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.MutedGray
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SolidDivider
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.SubtleGray

data class PermissionStatus(
    val overlayGranted: Boolean,
    val notificationsGranted: Boolean,
    val legacyStorageGranted: Boolean,
    val needsNotificationsPermission: Boolean,
    val needsLegacyStoragePermission: Boolean,
    val accessibilityConnected: Boolean,
    val notificationsPermanentlyDenied: Boolean = false,
)

@Composable
fun SettingsScreen(
    settings: AppSettings,
    permissions: PermissionStatus,
    onTriggerCapture: (ScreenshotAction) -> Unit,
    onDefaultActionChange: (ScreenshotAction) -> Unit,
    onFloatingPreviewChange: (Boolean) -> Unit,
    onPreviewDurationChange: (PreviewDuration) -> Unit,
    onSoundChange: (Boolean) -> Unit,
    onHapticChange: (Boolean) -> Unit,
    onSwipeDownGestureChange: (Boolean) -> Unit,
    onLongPressGestureChange: (Boolean) -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestNotificationsPermission: () -> Unit,
    onRequestStoragePermission: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenTutorial: () -> Unit,
) {
    var showActionDialog by remember { mutableStateOf(false) }
    var showDurationDialog by remember { mutableStateOf(false) }
    var showAccessibilityDialog by remember { mutableStateOf(false) }

    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(scrollState),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // Clean Header
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineLarge,
                color = PureWhite,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 2.dp),
            )

            // Quick Capture Trigger Row (3 requested modes only)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(stringResource(R.string.section_capture_now))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CaptureModeButton(
                        icon = painterResource(R.drawable.ic_fullscreen),
                        label = stringResource(R.string.action_full_screen_short),
                        selected = settings.defaultAction == ScreenshotAction.FULL_SCREEN,
                        onClick = { onTriggerCapture(ScreenshotAction.FULL_SCREEN) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("capture_full_button"),
                    )
                    CaptureModeButton(
                        icon = painterResource(R.drawable.ic_crop_free),
                        label = stringResource(R.string.action_partial_short),
                        selected = settings.defaultAction == ScreenshotAction.PARTIAL,
                        onClick = { onTriggerCapture(ScreenshotAction.PARTIAL) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("capture_partial_button"),
                    )
                    CaptureModeButton(
                        icon = painterResource(R.drawable.ic_scroll_vertical),
                        label = stringResource(R.string.action_scrolling_short),
                        selected = settings.defaultAction == ScreenshotAction.SCROLLING,
                        onClick = { onTriggerCapture(ScreenshotAction.SCROLLING) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("capture_scrolling_button"),
                    )
                }
            }

            // Missing required permissions prompt (hidden once granted)
            val showPermissionGroup = !permissions.overlayGranted ||
                (permissions.needsNotificationsPermission && !permissions.notificationsGranted) ||
                (permissions.needsLegacyStoragePermission && !permissions.legacyStorageGranted)

            if (showPermissionGroup) {
                SettingsGroupCard {
                    if (!permissions.overlayGranted) {
                        PermissionRow(
                            icon = painterResource(R.drawable.ic_layers),
                            title = stringResource(R.string.perm_overlay_title),
                            subtitle = stringResource(R.string.perm_overlay_desc),
                            actionLabel = stringResource(R.string.perm_open_settings),
                            onAction = onRequestOverlayPermission,
                            tag = "grant_overlay_button",
                        )
                    }
                    if (permissions.needsNotificationsPermission && !permissions.notificationsGranted) {
                        if (!permissions.overlayGranted) GroupDivider()
                        PermissionRow(
                            icon = rememberVectorPainter(Icons.Outlined.Notifications),
                            title = stringResource(R.string.perm_notifications_title),
                            subtitle = stringResource(R.string.perm_notifications_desc),
                            actionLabel = stringResource(
                                if (permissions.notificationsPermanentlyDenied) {
                                    R.string.perm_open_settings
                                } else {
                                    R.string.perm_grant
                                }
                            ),
                            onAction = onRequestNotificationsPermission,
                            tag = "grant_notifications_button",
                        )
                    }
                    if (permissions.needsLegacyStoragePermission && !permissions.legacyStorageGranted) {
                        if (!permissions.overlayGranted || (permissions.needsNotificationsPermission && !permissions.notificationsGranted)) {
                            GroupDivider()
                        }
                        PermissionRow(
                            icon = painterResource(R.drawable.ic_storage),
                            title = stringResource(R.string.perm_storage_title),
                            subtitle = stringResource(R.string.perm_storage_desc),
                            actionLabel = stringResource(R.string.perm_grant),
                            onAction = onRequestStoragePermission,
                            tag = "grant_storage_button",
                        )
                    }
                }
            }

            // 1. Screenshot Settings
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(stringResource(R.string.section_screenshot_settings))
                SettingsGroupCard {
                    NavigationSettingRow(
                        icon = painterResource(R.drawable.ic_qs_screenshot),
                        title = stringResource(R.string.setting_default_action),
                        subtitle = stringResource(settings.defaultAction.labelRes),
                        accentSubtitle = true,
                        onClick = { showActionDialog = true },
                        tag = "setting_default_action_row",
                    )
                    GroupDivider()
                    SwitchSettingRow(
                        icon = painterResource(R.drawable.ic_preview_frame),
                        title = stringResource(R.string.setting_floating_preview),
                        subtitle = stringResource(R.string.setting_floating_preview_desc),
                        checked = settings.floatingPreviewEnabled,
                        onCheckedChange = onFloatingPreviewChange,
                        tag = "setting_floating_preview_switch",
                    )
                    GroupDivider()
                    NavigationSettingRow(
                        icon = painterResource(R.drawable.ic_timer),
                        title = stringResource(R.string.setting_preview_duration),
                        subtitle = settings.previewDuration.label,
                        accentSubtitle = settings.floatingPreviewEnabled,
                        onClick = { showDurationDialog = true },
                        tag = "setting_preview_duration_row",
                    )
                    GroupDivider()
                    SwitchSettingRow(
                        icon = painterResource(R.drawable.ic_volume_up),
                        title = stringResource(R.string.setting_screenshot_sound),
                        subtitle = stringResource(R.string.setting_screenshot_sound_desc),
                        checked = settings.screenshotSoundEnabled,
                        onCheckedChange = onSoundChange,
                        tag = "setting_sound_switch",
                    )
                    GroupDivider()
                    SwitchSettingRow(
                        icon = painterResource(R.drawable.ic_vibration),
                        title = stringResource(R.string.setting_haptic_feedback),
                        subtitle = stringResource(R.string.setting_haptic_feedback_desc),
                        checked = settings.hapticFeedbackEnabled,
                        onCheckedChange = onHapticChange,
                        tag = "setting_haptic_switch",
                    )
                }
            }

            // 2. Gesture Settings
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(stringResource(R.string.section_gesture_settings))
                SettingsGroupCard {
                    SwitchSettingRow(
                        icon = painterResource(R.drawable.ic_swipe_down),
                        title = stringResource(R.string.setting_gesture_swipe_down),
                        subtitle = stringResource(R.string.setting_gesture_swipe_down_desc),
                        checked = settings.gestureSwipeDownEnabled,
                        onCheckedChange = onSwipeDownGestureChange,
                        tag = "setting_swipe_down_switch",
                    )
                    GroupDivider()
                    SwitchSettingRow(
                        icon = painterResource(R.drawable.ic_touch_app),
                        title = stringResource(R.string.setting_gesture_long_press),
                        subtitle = stringResource(R.string.setting_gesture_long_press_desc),
                        checked = settings.gestureLongPressEnabled,
                        onCheckedChange = onLongPressGestureChange,
                        tag = "setting_long_press_switch",
                    )
                    GroupDivider()
                    NavigationSettingRow(
                        icon = painterResource(R.drawable.ic_accessibility),
                        title = stringResource(R.string.gesture_service_title),
                        subtitle = stringResource(
                            if (permissions.accessibilityConnected) {
                                R.string.gesture_service_enabled
                            } else {
                                R.string.gesture_service_disabled
                            }
                        ),
                        statusDotColor = if (permissions.accessibilityConnected) StatusGreen else SubtleGray,
                        onClick = { showAccessibilityDialog = true },
                        tag = "setting_accessibility_row",
                    )
                }
                Text(
                    text = stringResource(R.string.gesture_system_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedGray,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }

            // 3. Quick Settings
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(stringResource(R.string.section_quick_settings))
                SettingsGroupCard {
                    NavigationSettingRow(
                        icon = painterResource(R.drawable.ic_quick_settings),
                        title = stringResource(R.string.qs_configured_action),
                        subtitle = stringResource(settings.defaultAction.labelRes),
                        accentSubtitle = true,
                        onClick = { showActionDialog = true },
                        tag = "qs_default_action_row",
                    )
                    GroupDivider()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.qs_instructions_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = PureWhite,
                        )
                        Text(
                            text = stringResource(R.string.qs_instructions_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedGray,
                        )
                    }
                }
            }

            // 4. Tutorial
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(stringResource(R.string.section_tutorial))
                SettingsGroupCard {
                    NavigationSettingRow(
                        icon = painterResource(R.drawable.ic_tutorial),
                        title = stringResource(R.string.tutorial_open),
                        subtitle = stringResource(R.string.tutorial_open_desc),
                        onClick = onOpenTutorial,
                        tag = "open_tutorial_row",
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    // Default Screenshot Action Picker Dialog (solid flat colors)
    if (showActionDialog) {
        AlertDialog(
            onDismissRequest = { showActionDialog = false },
            containerColor = CharcoalSurface,
            titleContentColor = PureWhite,
            textContentColor = PureWhite,
            shape = RoundedCornerShape(20.dp),
            title = {
                Text(
                    text = stringResource(R.string.setting_default_action),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ScreenshotAction.entries.forEach { action ->
                        val selected = settings.defaultAction == action
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) CharcoalElevated else Color.Transparent)
                                .clickable {
                                    onDefaultActionChange(action)
                                    showActionDialog = false
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp)
                                .testTag("action_option_${action.key}"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = AccentBlue,
                                    unselectedColor = MutedGray,
                                ),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = stringResource(action.labelRes),
                                style = MaterialTheme.typography.bodyLarge,
                                color = PureWhite,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showActionDialog = false }) {
                    Text(stringResource(R.string.dialog_close), color = AccentBlue)
                }
            },
        )
    }

    // Preview Duration Picker Dialog (3.0s, 3.5s, 4.0s)
    if (showDurationDialog) {
        AlertDialog(
            onDismissRequest = { showDurationDialog = false },
            containerColor = CharcoalSurface,
            titleContentColor = PureWhite,
            textContentColor = PureWhite,
            shape = RoundedCornerShape(20.dp),
            title = {
                Text(
                    text = stringResource(R.string.setting_preview_duration),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    PreviewDuration.entries.forEach { duration ->
                        val selected = settings.previewDuration == duration
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) CharcoalElevated else Color.Transparent)
                                .clickable {
                                    onPreviewDurationChange(duration)
                                    showDurationDialog = false
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = duration.label,
                                style = MaterialTheme.typography.bodyLarge,
                                color = PureWhite,
                            )
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = AccentBlue,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDurationDialog = false }) {
                    Text(stringResource(R.string.dialog_close), color = AccentBlue)
                }
            },
        )
    }

    // Accessibility Service Disclosure & Consent Dialog
    if (showAccessibilityDialog) {
        AlertDialog(
            onDismissRequest = { showAccessibilityDialog = false },
            containerColor = CharcoalSurface,
            titleContentColor = PureWhite,
            textContentColor = MutedGray,
            shape = RoundedCornerShape(20.dp),
            title = {
                Text(
                    text = stringResource(R.string.dialog_accessibility_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = PureWhite,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.dialog_accessibility_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedGray,
                )
            },
            dismissButton = {
                TextButton(onClick = { showAccessibilityDialog = false }) {
                    Text(stringResource(R.string.dialog_not_now), color = MutedGray)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showAccessibilityDialog = false
                        onOpenAccessibilitySettings()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentBlue,
                        contentColor = PureWhite,
                    ),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(stringResource(R.string.dialog_enable))
                }
            },
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = AccentBlue,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 6.dp),
    )
}

@Composable
private fun SettingsGroupCard(
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CharcoalSurface)
            .border(1.dp, SolidDivider, RoundedCornerShape(18.dp)),
        content = content,
    )
}

@Composable
private fun GroupDivider() {
    HorizontalDivider(
        color = SolidDivider,
        thickness = 1.dp,
        modifier = Modifier.padding(start = 56.dp, end = 16.dp),
    )
}

@Composable
private fun CaptureModeButton(
    icon: Painter,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (selected) AccentBlue else CharcoalSurface
    val borderColor = if (selected) AccentBlue else SolidDivider

    Column(
        modifier = modifier
            .height(82.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            painter = icon,
            contentDescription = label,
            tint = PureWhite,
            modifier = Modifier.size(24.dp),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = PureWhite,
            maxLines = 1,
        )
    }
}

@Composable
private fun NavigationSettingRow(
    icon: Painter,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    tag: String,
    accentSubtitle: Boolean = false,
    statusDotColor: Color? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = icon,
            contentDescription = null,
            tint = PureWhite,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(18.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = PureWhite,
                )
                if (statusDotColor != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(statusDotColor),
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = if (accentSubtitle) AccentBlue else MutedGray,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MutedGray,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun SwitchSettingRow(
    icon: Painter,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = icon,
            contentDescription = null,
            tint = PureWhite,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(18.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = PureWhite,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MutedGray,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = PureWhite,
                checkedTrackColor = AccentBlue,
                uncheckedThumbColor = MutedGray,
                uncheckedTrackColor = CharcoalElevated,
                uncheckedBorderColor = SolidDivider,
            ),
        )
    }
}

@Composable
private fun PermissionRow(
    icon: Painter,
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit,
    tag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = icon,
            contentDescription = null,
            tint = AccentBlue,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = PureWhite,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MutedGray,
            )
        }
        Button(
            onClick = onAction,
            colors = ButtonDefaults.buttonColors(
                containerColor = AccentBlue,
                contentColor = PureWhite,
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.testTag(tag),
        ) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}
