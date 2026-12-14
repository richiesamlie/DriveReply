package com.drivereply.app.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.drivereply.app.DriveReplyApplication
import com.drivereply.app.util.UpdateCheckUiState
import kotlinx.coroutines.flow.StateFlow

class UpdatesSettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val updateController = (application as DriveReplyApplication).updateController

    val updateCheckState: StateFlow<UpdateCheckUiState> = updateController.state

    fun checkForUpdates() {
        updateController.checkForUpdates()
    }

    fun startDownloadAndInstall() {
        updateController.startDownloadAndInstall()
    }

    fun installDownloadedApk() {
        updateController.installDownloadedApk()
    }

    fun cancelDownload() {
        updateController.cancelDownload()
    }
}
