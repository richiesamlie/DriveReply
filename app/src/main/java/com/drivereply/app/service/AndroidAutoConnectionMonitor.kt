package com.drivereply.app.service

import android.app.UiModeManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.drivereply.app.util.DebugEventLogger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class AndroidAutoConnectionSource {
    NONE,
    PROJECTION,
    NATIVE,
    UI_MODE_CAR,
    SIMULATED,
}

data class AndroidAutoConnectionSnapshot(
    val isConnected: Boolean,
    val source: AndroidAutoConnectionSource,
)

class AndroidAutoConnectionMonitor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onStateChanged: (AndroidAutoConnectionSnapshot) -> Unit,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val stateQuery: (Context) -> AndroidAutoConnectionSnapshot = ::queryConnectionState,
) {
    companion object {
        private const val TAG = "AndroidAutoMonitor"
        internal val CAR_CONNECTION_URI = "content://androidx.car.app.connection".toUri()
        internal const val CAR_CONNECTION_STATE_COLUMN = "CarConnectionState"
        internal const val ACTION_CAR_CONNECTION_UPDATED =
            "androidx.car.app.connection.action.CAR_CONNECTION_UPDATED"
        internal const val CONNECTION_TYPE_NOT_CONNECTED = 0
        internal const val CONNECTION_TYPE_NATIVE = 1
        internal const val CONNECTION_TYPE_PROJECTION = 2

        fun queryConnectionState(context: Context): AndroidAutoConnectionSnapshot {
            try {
                context.contentResolver.query(
                    CAR_CONNECTION_URI,
                    arrayOf(CAR_CONNECTION_STATE_COLUMN),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val columnIndex = cursor.getColumnIndex(CAR_CONNECTION_STATE_COLUMN)
                        if (columnIndex >= 0) {
                            return when (cursor.getInt(columnIndex)) {
                                CONNECTION_TYPE_PROJECTION -> AndroidAutoConnectionSnapshot(
                                    isConnected = true,
                                    source = AndroidAutoConnectionSource.PROJECTION,
                                )
                                CONNECTION_TYPE_NATIVE -> AndroidAutoConnectionSnapshot(
                                    isConnected = true,
                                    source = AndroidAutoConnectionSource.NATIVE,
                                )
                                else -> AndroidAutoConnectionSnapshot(
                                    isConnected = false,
                                    source = AndroidAutoConnectionSource.NONE,
                                )
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                DebugEventLogger.w(TAG, "CarConnection content provider query failed; falling back to UiModeManager", e)
            }

            val uiMode = try {
                context.getSystemService(UiModeManager::class.java)?.currentModeType
            } catch (_: Exception) {
                null
            }
            return if (uiMode == Configuration.UI_MODE_TYPE_CAR) {
                AndroidAutoConnectionSnapshot(
                    isConnected = true,
                    source = AndroidAutoConnectionSource.UI_MODE_CAR,
                )
            } else {
                AndroidAutoConnectionSnapshot(
                    isConnected = false,
                    source = AndroidAutoConnectionSource.NONE,
                )
            }
        }
    }

    private var receiver: BroadcastReceiver? = null
    private var refreshJob: Job? = null
    private val stateLock = Any()
    private var lastEmittedSnapshot: AndroidAutoConnectionSnapshot? = null

    fun start() {
        synchronized(stateLock) {
            if (receiver != null) return
            val connectionReceiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    refresh()
                }
            }
            val filter = IntentFilter().apply {
                addAction(ACTION_CAR_CONNECTION_UPDATED)
                addAction(UiModeManager.ACTION_ENTER_CAR_MODE)
                addAction(UiModeManager.ACTION_EXIT_CAR_MODE)
            }
            try {
                ContextCompat.registerReceiver(
                    context,
                    connectionReceiver,
                    filter,
                    ContextCompat.RECEIVER_EXPORTED,
                )
                receiver = connectionReceiver
            } catch (e: Exception) {
                DebugEventLogger.w(TAG, "Failed to register Android Auto receiver", e)
            }
        }
        refresh()
    }

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = scope.launch(ioDispatcher) {
            val snapshot = stateQuery(context)
            val shouldNotify = synchronized(stateLock) {
                if (snapshot != lastEmittedSnapshot) {
                    lastEmittedSnapshot = snapshot
                    true
                } else {
                    false
                }
            }
            if (shouldNotify) {
                DebugEventLogger.log(
                    TAG,
                    "Android Auto connection state changed connected=${snapshot.isConnected} source=${snapshot.source}",
                )
                onStateChanged(snapshot)
            }
        }
    }

    fun stop() {
        refreshJob?.cancel()
        refreshJob = null
        val activeReceiver = synchronized(stateLock) {
            lastEmittedSnapshot = null
            receiver.also { receiver = null }
        }
        if (activeReceiver != null) {
            try {
                context.unregisterReceiver(activeReceiver)
            } catch (_: IllegalArgumentException) {
                // Receiver already unregistered.
            }
        }
    }
}
