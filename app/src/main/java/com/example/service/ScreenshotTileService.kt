package com.example.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.R
import com.example.ScreenshotsApp
import com.example.capture.CaptureDispatcher
import com.example.capture.CaptureRequestActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Native Android Quick Settings TileService.
 * Executes the user's configured Default Screenshot Action (Full-Screen, Partial, or Scrolling).
 */
class ScreenshotTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartListening() {
        super.onStartListening()
        val repo = ScreenshotsApp.instance.settingsRepository
        val cached = repo.getCachedSettingsOrNull()
        if (cached != null) {
            applyTileIfChanged(cached.defaultAction.shortLabelRes)
            return
        }
        scope.launch {
            val action = repo.getCurrentSettings().defaultAction
            applyTileIfChanged(action.shortLabelRes)
        }
    }

    private fun applyTileIfChanged(shortLabelRes: Int) {
        val tile = qsTile ?: return
        val newLabel = getString(R.string.tile_label)
        val newSubtitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            getString(shortLabelRes)
        } else {
            null
        }
        val subtitleChanged = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && tile.subtitle != newSubtitle
        if (tile.state != Tile.STATE_INACTIVE || tile.label != newLabel || subtitleChanged) {
            tile.state = Tile.STATE_INACTIVE
            tile.label = newLabel
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = newSubtitle
            }
            runCatching { tile.updateTile() }
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        scope.launch {
            val action = ScreenshotsApp.instance.settingsRepository.getCurrentSettings().defaultAction
            val launchIntent = Intent(this@ScreenshotTileService, CaptureRequestActivity::class.java).apply {
                putExtra(CaptureDispatcher.EXTRA_ACTION_KEY, action.key)
                putExtra(CaptureRequestActivity.EXTRA_FROM_TILE, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pendingIntent = PendingIntent.getActivity(
                    this@ScreenshotTileService,
                    REQUEST_CODE_TILE,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                startActivityAndCollapse(pendingIntent)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(launchIntent)
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_CODE_TILE = 9001
    }
}
