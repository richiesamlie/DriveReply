package com.drivereply.app

import android.content.Intent
import android.os.Bundle
import android.service.quicksettings.TileService
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.drivereply.app.service.AndroidAutoSummaryNotifier
import com.drivereply.app.theme.DriveReplyTheme
import com.drivereply.app.ui.settings.SettingsPane
import com.drivereply.app.util.ApkUpdateInstaller

class MainActivity : ComponentActivity() {
  companion object {
    private const val STATE_OPEN_SETTINGS_TOKEN = "state_open_settings_token"
    private const val STATE_TARGET_SETTINGS_PANE = "state_target_settings_pane"
    private const val STATE_OPEN_ACTIVITY_TOKEN = "state_open_activity_token"
  }

  private var openSettingsToken by mutableIntStateOf(0)
  private var targetSettingsPane by mutableStateOf<SettingsPane?>(null)
  private var openActivityToken by mutableIntStateOf(0)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    openSettingsToken = savedInstanceState?.getInt(STATE_OPEN_SETTINGS_TOKEN, 0) ?: 0
    targetSettingsPane = savedInstanceState
      ?.getString(STATE_TARGET_SETTINGS_PANE)
      ?.let { savedName -> SettingsPane.entries.firstOrNull { it.name == savedName } }
    openActivityToken = savedInstanceState?.getInt(STATE_OPEN_ACTIVITY_TOKEN, 0) ?: 0
    consumeTargetSettingsPane(intent)?.let { pane ->
      targetSettingsPane = pane
      openSettingsToken += 1
    }
    if (consumeOpenActivityLog(intent)) {
      openActivityToken += 1
    }

    enableEdgeToEdge()
    setContent {
      DriveReplyTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          MainNavigation(
              targetSettingsPane = targetSettingsPane,
              openSettingsToken = openSettingsToken,
              onOpenSettingsConsumed = {
                openSettingsToken = 0
                targetSettingsPane = null
              },
              openActivityToken = openActivityToken,
              onOpenActivityConsumed = {
                openActivityToken = 0
              },
          )
        }
      }
    }
  }

  override fun onSaveInstanceState(outState: Bundle) {
    super.onSaveInstanceState(outState)
    outState.putInt(STATE_OPEN_SETTINGS_TOKEN, openSettingsToken)
    targetSettingsPane?.let { outState.putString(STATE_TARGET_SETTINGS_PANE, it.name) }
    outState.putInt(STATE_OPEN_ACTIVITY_TOKEN, openActivityToken)
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    consumeTargetSettingsPane(intent)?.let { pane ->
      targetSettingsPane = pane
      openSettingsToken += 1
    }
    if (consumeOpenActivityLog(intent)) {
      openActivityToken += 1
    }
  }

  private fun consumeOpenActivityLog(intent: Intent?): Boolean {
    if (intent?.getBooleanExtra(AndroidAutoSummaryNotifier.EXTRA_OPEN_ACTIVITY_LOG, false) == true) {
      intent.removeExtra(AndroidAutoSummaryNotifier.EXTRA_OPEN_ACTIVITY_LOG)
      return true
    }
    return false
  }

  private fun consumeTargetSettingsPane(intent: Intent?): SettingsPane? {
    if (intent?.getBooleanExtra(ApkUpdateInstaller.EXTRA_OPEN_UPDATES, false) == true) {
      intent.removeExtra(ApkUpdateInstaller.EXTRA_OPEN_UPDATES)
      return SettingsPane.UPDATES_ABOUT
    }
    if (intent?.action == TileService.ACTION_QS_TILE_PREFERENCES) {
      intent.action = null
      return SettingsPane.AUTOMATION
    }
    return null
  }
}
