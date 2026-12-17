package com.drivereply.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.drivereply.app.DriveReplyApplication
import com.drivereply.app.service.DriveReplyService
import com.drivereply.app.util.DebugEventLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {

    internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    internal var lastWorkJob: Job? = null

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        val app = context.applicationContext as DriveReplyApplication
        val pendingResult = goAsync()

        lastWorkJob = CoroutineScope(ioDispatcher).launch {
            try {
                val shouldStart = when (action) {
                    Intent.ACTION_BOOT_COMPLETED -> app.preferencesManager.clearManualOverrideOnBoot()
                    else -> app.preferencesManager.isServiceEnabled.first()
                }
                if (shouldStart) {
                    DriveReplyService.start(context)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugEventLogger.w("BootReceiver", "Failed to process $action", e)
            } finally {
                pendingResult?.finish()
            }
        }
    }
}
