package com.drivereply.app

import android.app.Application
import com.drivereply.app.data.AppDatabase
import com.drivereply.app.data.PreferencesManager
import com.drivereply.app.service.AndroidAutoAudioCuePlayer
import com.drivereply.app.service.AndroidAutoCompanionCoordinator
import com.drivereply.app.service.AndroidAutoCueConfig
import com.drivereply.app.service.AndroidAutoSummaryNotifier
import com.drivereply.app.service.DriveReplyService
import com.drivereply.app.util.AppUpdateController
import com.drivereply.app.util.DebugEventLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class DriveReplyApplication : Application() {

    val database: AppDatabase by lazy { AppDatabase.getInstance(this) }
    val preferencesManager: PreferencesManager by lazy { PreferencesManager(this) }
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val updateController: AppUpdateController by lazy { AppUpdateController(this, appScope) }
    val androidAutoCompanion: AndroidAutoCompanionCoordinator by lazy {
        AndroidAutoCompanionCoordinator(
            context = this,
            audioPlayer = AndroidAutoAudioCuePlayer(this, appScope),
            summaryPoster = AndroidAutoSummaryNotifier(this),
        )
    }

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            preferencesManager.debugLogsEnabled.collectLatest { enabled ->
                DebugEventLogger.setEnabled(enabled)
            }
        }
        appScope.launch {
            preferencesManager.activityRecognitionEnabled.collectLatest { enabled ->
                DriveReplyService.isActivityRecognitionEnabled = enabled
            }
        }
        appScope.launch {
            combine(
                preferencesManager.androidAutoCueMode,
                preferencesManager.androidAutoAnnounceSenderName,
                preferencesManager.androidAutoTripSummaryEnabled,
            ) { cueMode, announceSenderName, tripSummaryEnabled ->
                AndroidAutoCueConfig(
                    cueMode = cueMode,
                    announceSenderName = announceSenderName,
                    tripSummaryEnabled = tripSummaryEnabled,
                )
            }.collectLatest { config ->
                androidAutoCompanion.updateConfig(config)
            }
        }
        appScope.launch(Dispatchers.IO) {
            val days = preferencesManager.logRetentionDays.first()
            if (days > 0) {
                val threshold = System.currentTimeMillis() - (days.toLong() * 24 * 60 * 60 * 1000L)
                database.replyLogDao().deleteOlderThan(threshold)
            }
        }
    }
}
