package com.drivereply.app.util

import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import com.drivereply.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class UpdateCheckUiState(
    val installedTag: String = "",
    val isChecking: Boolean = false,
    val latestTag: String? = null,
    val hasUpdate: Boolean = false,
    val downloadUrl: String? = null,
    val apkAssetName: String? = null,
    val checksumsUrl: String? = null,
    val releaseUrl: String? = null,
    val message: String? = null,
    val isDownloading: Boolean = false,
    val isVerifying: Boolean = false,
    val downloadPercent: Int = 0,
    val downloadedApk: File? = null,
    val downloadError: String? = null,
    val certificateSha256: String? = null,
) {
    val canStartDownload: Boolean
        get() = hasUpdate && !isDownloading && !isVerifying && !downloadUrl.isNullOrBlank() && downloadedApk == null

    val canInstallDownloaded: Boolean
        get() = !isDownloading && !isVerifying && downloadedApk != null
}

class AppUpdateController(
    private val app: Application,
    private val appScope: CoroutineScope,
) {
    private val apkInstaller = ApkUpdateInstaller(app)
    private var downloadJob: Job? = null

    private val _state = MutableStateFlow(
        UpdateCheckUiState(installedTag = computeInstalledGitHubStyleTag())
    )
    val state: StateFlow<UpdateCheckUiState> = _state.asStateFlow()

    fun checkForUpdates() {
        val current = _state.value
        if (current.isChecking || current.isDownloading || current.isVerifying) return
        val installedTag = current.installedTag
        _state.value = current.copy(
            isChecking = true,
            message = null,
            downloadError = null,
            downloadedApk = null,
            downloadPercent = 0,
        )

        appScope.launch {
            val result = GitHubReleaseChecker.checkForUpdates(installedTag)
            result.fold(
                onSuccess = { update ->
                    _state.value = _state.value.copy(
                        isChecking = false,
                        latestTag = update.latestTag,
                        hasUpdate = update.hasUpdate,
                        downloadUrl = update.apkDownloadUrl,
                        apkAssetName = update.apkAssetName,
                        checksumsUrl = update.checksumsDownloadUrl,
                        releaseUrl = update.releaseUrl,
                        message = if (update.hasUpdate) {
                            app.getString(R.string.updates_status_update_available)
                        } else {
                            app.getString(R.string.updates_status_up_to_date)
                        }
                    )
                },
                onFailure = { error ->
                    _state.value = _state.value.copy(
                        isChecking = false,
                        message = app.getString(
                            R.string.updates_status_check_failed,
                            error.message ?: "Unknown error"
                        )
                    )
                }
            )
        }
    }

    fun startDownloadAndInstall() {
        val current = _state.value
        val url = current.downloadUrl ?: return
        val tag = current.latestTag ?: "latest"
        val assetName = current.apkAssetName
        val checksumsUrl = current.checksumsUrl
        val previousJob = downloadJob

        downloadJob = appScope.launch {
            if (previousJob != null) {
                withContext(Dispatchers.IO) {
                    apkInstaller.cancel(targetTag = tag)
                }
                previousJob.cancelAndJoin()
            }
            _state.value = _state.value.copy(
                isDownloading = true,
                isVerifying = false,
                downloadPercent = 0,
                downloadError = null,
                downloadedApk = null,
                certificateSha256 = null,
            )
            apkInstaller.downloadAndVerify(
                url = url,
                targetTag = tag,
                expectedAssetName = assetName,
                checksumsUrl = checksumsUrl,
            ).collect { event ->
                when (event) {
                    is ApkUpdateInstaller.UpdateEvent.Preparing -> {
                        DebugEventLogger.log("Updates", "Preparing download to ${event.target.name}")
                    }
                    is ApkUpdateInstaller.UpdateEvent.Progress -> {
                        _state.value = _state.value.copy(
                            downloadPercent = event.percent
                        )
                    }
                    is ApkUpdateInstaller.UpdateEvent.Verifying -> {
                        DebugEventLogger.log("Updates", "Verifying signature and checksum of ${event.target.name}")
                        _state.value = _state.value.copy(
                            isVerifying = true
                        )
                    }
                    is ApkUpdateInstaller.UpdateEvent.Ready -> {
                        DebugEventLogger.log(
                            "Updates",
                            "Download ready: ${event.target.name} (sha256=${event.certificateSha256})"
                        )
                        _state.value = _state.value.copy(
                            isDownloading = false,
                            isVerifying = false,
                            downloadedApk = event.target,
                            certificateSha256 = event.certificateSha256,
                        )
                        val result = withContext(Dispatchers.Main) {
                            apkInstaller.launchInstaller(event.target)
                        }
                        result.onFailure { err ->
                            _state.value = _state.value.copy(
                                downloadError = err.message ?: "Could not launch installer"
                            )
                        }
                    }
                    is ApkUpdateInstaller.UpdateEvent.Failed -> {
                        DebugEventLogger.log("Updates", "Download failed: ${event.error.message}")
                        val errorText = when (event.error) {
                            is ApkUpdateInstaller.UpdateError.SignatureMismatch ->
                                app.getString(R.string.updates_install_signature_mismatch)
                            is ApkUpdateInstaller.UpdateError.ChecksumMismatch ->
                                app.getString(R.string.updates_install_checksum_mismatch)
                            else -> event.error.message
                        }
                        _state.value = _state.value.copy(
                            isDownloading = false,
                            isVerifying = false,
                            downloadError = errorText
                        )
                    }
                }
            }
        }
    }

    fun installDownloadedApk() {
        val apk = _state.value.downloadedApk ?: return
        if (!apk.exists()) {
            _state.value = _state.value.copy(downloadedApk = null)
            startDownloadAndInstall()
            return
        }
        val result = apkInstaller.launchInstaller(apk)
        result.onFailure { err ->
            _state.value = _state.value.copy(
                downloadError = err.message ?: "Could not launch installer"
            )
        }
    }

    fun cancelDownload() {
        val tag = _state.value.latestTag ?: "latest"
        val jobToCancel = downloadJob
        downloadJob = null
        appScope.launch(Dispatchers.IO) {
            apkInstaller.cancel(targetTag = tag)
        }
        jobToCancel?.cancel()
        _state.value = _state.value.copy(
            isDownloading = false,
            isVerifying = false,
            downloadPercent = 0,
        )
    }

    private fun computeInstalledGitHubStyleTag(): String {
        return try {
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                app.packageManager.getPackageInfo(
                    app.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                app.packageManager.getPackageInfo(app.packageName, 0)
            }
            formatInstalledGitHubStyleTag(packageInfo.versionName, packageInfo.longVersionCode)
        } catch (_: Exception) {
            "v0.0.0"
        }
    }

    companion object {
        internal fun formatInstalledGitHubStyleTag(rawVersionName: String?, versionCode: Long): String {
            val versionName = (rawVersionName ?: "0.0").trim().removePrefix("v").removePrefix("V")
            if (versionName.isBlank()) return "v0.0.$versionCode"
            val segments = versionName.split('.').filter { it.isNotBlank() }
            return if (segments.size >= 3) {
                "v$versionName"
            } else {
                "v$versionName.$versionCode"
            }
        }
    }
}
