package com.drivereply.app

import android.app.Application
import com.drivereply.app.data.AppDatabase
import com.drivereply.app.data.PreferencesManager
import com.drivereply.app.service.DriveReplyService
import com.drivereply.app.util.AppUpdateController
import com.drivereply.app.util.DebugEventLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class DriveReplyApplication : Application() {

    val database: AppDatabase by lazy { AppDatabase.getInstance(this) }
    val preferencesManager: PreferencesManager by lazy { PreferencesManager(this) }
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val updateController: AppUpdateController by lazy { AppUpdateController(this, appScope) }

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
        appScope.launch(Dispatchers.IO) {
            val days = preferencesManager.logRetentionDays.first()
            if (days > 0) {
                val threshold = System.currentTimeMillis() - (days.toLong() * 24 * 60 * 60 * 1000L)
                database.replyLogDao().deleteOlderThan(threshold)
            }
        }
    }
}
