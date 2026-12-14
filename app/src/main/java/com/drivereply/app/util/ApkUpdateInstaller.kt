package com.drivereply.app.util

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.drivereply.app.MainActivity
import com.drivereply.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.Base64

/**
 * Streams an APK from a remote URL into the app cache, verifies it is a
 * newer signed-by-us build, optionally posts a system progress
 * notification, and launches the system package installer via a
 * FileProvider URI.
 *
 * Public surface (intentionally small):
 *   - [downloadAndVerify]  : Flow<UpdateEvent> — emit progress, then
 *                            complete with the local APK file on success
 *                            or a typed [UpdateError] on failure.
 *   - [launchInstaller]    : Result<Unit> — fires the system install
 *                            intent for a previously-downloaded APK.
 *   - [cancel]             : void — aborts the in-flight download.
 *
 * Everything else is `private` or `internal` so tests can swap out the
 * transport, archive inspector, signature store, and notifier.
 */
class ApkUpdateInstaller internal constructor(
    private val context: Context,
    private val transport: UpdateTransport = HttpUrlConnectionTransport,
    private val archiveInspector: ArchiveInspector = PackageManagerArchiveInspector(context),
    private val signatureStore: SignatureStore = PackageManagerSignatureStore(context),
    private val notifier: UpdateNotifier = SystemUpdateNotifier(context),
    private val updatesDirOverride: File? = null,
) {

    constructor(context: Context) : this(
        context = context,
        transport = HttpUrlConnectionTransport,
        archiveInspector = PackageManagerArchiveInspector(context),
        signatureStore = PackageManagerSignatureStore(context),
        notifier = SystemUpdateNotifier(context),
        updatesDirOverride = null,
    )

    /** Where downloaded APKs live. Wiped on cache clear or app uninstall. */
    private val updatesDir: File
        get() = (updatesDirOverride ?: File(context.cacheDir, "updates")).apply { mkdirs() }

    @Volatile
    private var currentConnection: HttpURLConnection? = null

    /**
     * Download [url] into the cache and verify it is a newer build signed
     * by the same certificate as the installed app. Emits progress
     * events for the UI to render.
     */
    fun downloadAndVerify(
        url: String,
        targetTag: String,
        channelId: String = DEFAULT_CHANNEL_ID,
        expectedAssetName: String? = null,
        checksumsUrl: String? = null,
    ): Flow<UpdateEvent> = flow<UpdateEvent> {
        val safeTag = sanitizeTag(targetTag)
        val canonicalUpdatesDir = updatesDir.canonicalFile
        val targetFile = File(canonicalUpdatesDir, "DriveReply-$safeTag.apk")
        val partFile = File.createTempFile("DriveReply-$safeTag-", ".apk.part", canonicalUpdatesDir)
        if (targetFile.canonicalFile.parentFile != canonicalUpdatesDir ||
            partFile.canonicalFile.parentFile != canonicalUpdatesDir
        ) {
            if (partFile.exists()) partFile.delete()
            val err = UpdateError.Unknown("Invalid update target path for tag '$targetTag'")
            notifier.onFailed(channelId, safeTag, err.message)
            emit(UpdateEvent.Failed(err))
            return@flow
        }

        if (targetFile.exists() && targetFile.length() == 0L) targetFile.delete()
        cleanupStaleDownloads(keepCanonical = targetFile.name, keepPart = partFile.name)
        notifier.onPreparing(channelId, safeTag)
        emit(UpdateEvent.Preparing(targetFile))

        val maxAttempts = MAX_DOWNLOAD_ATTEMPTS
        var attempt = 0
        while (true) {
            attempt++
            val transient: IOException = try {
                val outcome = downloadAndVerifyOnce(
                    url = url,
                    partFile = partFile,
                    targetFile = targetFile,
                    channelId = channelId,
                    targetTag = safeTag,
                    expectedAssetName = expectedAssetName,
                    checksumsUrl = checksumsUrl,
                    publish = { event -> emit(event) },
                )
                when (outcome) {
                    is DownloadOnceOutcome.Done -> {
                        notifier.onReady(channelId, safeTag, outcome.certificateSha256)
                        emit(UpdateEvent.Ready(targetFile, outcome.certificateSha256))
                        return@flow
                    }
                    is DownloadOnceOutcome.PermanentFailure -> {
                        if (partFile.exists()) partFile.delete()
                        if (targetFile.exists()) targetFile.delete()
                        notifier.onFailed(channelId, safeTag, outcome.error.message)
                        emit(UpdateEvent.Failed(outcome.error))
                        return@flow
                    }
                    is DownloadOnceOutcome.TransientFailure -> outcome.cause
                }
            } catch (e: IOException) {
                e
            } catch (e: SecurityException) {
                if (partFile.exists()) partFile.delete()
                notifier.onFailed(channelId, safeTag, e.message ?: "Permission denied")
                emit(UpdateEvent.Failed(UpdateError.PermissionDenied(e.message ?: "Permission denied")))
                return@flow
            } catch (e: kotlinx.coroutines.CancellationException) {
                if (partFile.exists()) partFile.delete()
                notifier.onFailed(channelId, safeTag, "Cancelled")
                throw e
            } catch (e: Exception) {
                if (partFile.exists()) partFile.delete()
                notifier.onFailed(channelId, safeTag, e.message ?: "Unknown error")
                emit(UpdateEvent.Failed(UpdateError.Unknown(e.message ?: "Unknown error")))
                return@flow
            }
            if (partFile.exists()) partFile.delete()
            if (attempt >= maxAttempts) {
                val transientMsg = transient.message ?: "I/O error"
                notifier.onFailed(
                    channelId, safeTag,
                    "Network failed after $maxAttempts attempts: $transientMsg"
                )
                emit(UpdateEvent.Failed(UpdateError.Io(
                    "Network failed after $maxAttempts attempts: $transientMsg"
                )))
                return@flow
            }
            val backoffMs = computeBackoffMs(attempt)
            notifier.onPreparing(channelId, safeTag)
            // Cancellable: if the user hits Cancel during the backoff
            // window, kotlinx.coroutines.delay throws
            // CancellationException and the flow unwinds cleanly.
            kotlinx.coroutines.delay(backoffMs)
        }
    }.flowOn(Dispatchers.IO)

    /** One pass of the download + verify pipeline. */
    internal sealed interface DownloadOnceOutcome {
        data class Done(val certificateSha256: String) : DownloadOnceOutcome
        data class PermanentFailure(val error: UpdateError) : DownloadOnceOutcome
        data class TransientFailure(val cause: IOException) : DownloadOnceOutcome
    }

    internal suspend fun downloadAndVerifyOnce(
        url: String,
        partFile: File,
        targetFile: File,
        channelId: String,
        targetTag: String,
        expectedAssetName: String? = null,
        checksumsUrl: String? = null,
        publish: suspend (UpdateEvent) -> Unit,
    ): DownloadOnceOutcome {
        val conn = transport.open(url)
        try {
            currentConnection = conn
            val responseCode = conn.responseCode
            if (responseCode !in 200..299) {
                partFile.delete()
                // Redirects are handled by HttpUrlConnectionTransport; a 3xx here means an
                // unsafe redirect target or non-HTTPS downgrade was returned directly.
                if (responseCode in 300..399 ||
                    (responseCode in 400..499 && responseCode != 408 && responseCode != 429)
                ) {
                    return DownloadOnceOutcome.PermanentFailure(
                        UpdateError.HttpStatus(responseCode)
                    )
                }
                return DownloadOnceOutcome.TransientFailure(
                    IOException("HTTP $responseCode")
                )
            }
            val totalBytes = conn.contentLengthLong.takeIf { it > 0 }
            if (totalBytes != null && totalBytes > MAX_APK_BYTES) {
                partFile.delete()
                return DownloadOnceOutcome.PermanentFailure(
                    UpdateError.Io("APK size ($totalBytes bytes) exceeds limit ($MAX_APK_BYTES bytes)")
                )
            }
            val sha256Digest = MessageDigest.getInstance("SHA-256")
            conn.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var written = 0L
                    var lastEmittedPercent = -1
                    var lastIndeterminateAtMs = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        written += read
                        if (written > MAX_APK_BYTES) {
                            output.close()
                            partFile.delete()
                            return DownloadOnceOutcome.PermanentFailure(
                                UpdateError.Io("APK download exceeded maximum allowed size ($MAX_APK_BYTES bytes)")
                            )
                        }
                        sha256Digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                        if (totalBytes != null) {
                            val percent = ((written * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            if (percent != lastEmittedPercent) {
                                lastEmittedPercent = percent
                                notifier.onProgress(channelId, targetTag, percent)
                                publish(UpdateEvent.Progress(percent, written, totalBytes))
                            }
                        } else {
                            val now = System.currentTimeMillis()
                            if (now - lastIndeterminateAtMs >= 500L) {
                                lastIndeterminateAtMs = now
                                publish(UpdateEvent.Progress(0, written, -1L))
                            }
                        }
                    }
                    output.flush()
                }
            }
            publish(UpdateEvent.Verifying(targetFile))
            notifier.onVerifying(channelId, targetTag)

            // Gate #0: verify SHA-256 against SHA256SUMS.txt when available from the release.
            if (!checksumsUrl.isNullOrBlank()) {
                val actualSha256Hex = sha256Digest.digest().joinToString(separator = "") { "%02x".format(it) }
                val assetName = expectedAssetName?.trim()?.takeIf { it.isNotEmpty() }
                    ?: "DriveReply-$targetTag-release.apk"
                val checksumFailure = verifySha256Sums(
                    checksumsUrl = checksumsUrl,
                    assetName = assetName,
                    actualSha256Hex = actualSha256Hex,
                )
                if (checksumFailure != null) {
                    partFile.delete()
                    return checksumFailure
                }
            }

            // Gate #1: parse the downloaded APK manifest from partFile before exposing as .apk.
            val inspection = archiveInspector.inspectDownloadedApk(partFile).getOrElse { e ->
                partFile.delete()
                return DownloadOnceOutcome.PermanentFailure(
                    UpdateError.Unknown("Could not parse APK manifest: ${e.message}")
                )
            }

            // Gate #1b: package name must match the installed app.
            val expectedPkg = archiveInspector.expectedPackageName
            if (inspection.packageName != expectedPkg) {
                partFile.delete()
                return DownloadOnceOutcome.PermanentFailure(
                    UpdateError.WrongPackage(
                        expected = expectedPkg,
                        actual = inspection.packageName,
                    )
                )
            }

            // Gate #2: versionCode direction.
            val installedVersion = archiveInspector.installedVersionCode().getOrElse { e ->
                partFile.delete()
                return DownloadOnceOutcome.PermanentFailure(
                    UpdateError.Unknown("Could not read installed info: ${e.message}")
                )
            }
            when (val versionCheck = compareVersionCodes(
                downloaded = inspection.versionCode,
                installed = installedVersion,
            )) {
                VersionCheckResult.Newer -> { /* proceed to signature check */ }
                VersionCheckResult.AlreadyCurrent -> {
                    partFile.delete()
                    return DownloadOnceOutcome.PermanentFailure(
                        UpdateError.AlreadyCurrent
                    )
                }
                is VersionCheckResult.Downgrade -> {
                    partFile.delete()
                    return DownloadOnceOutcome.PermanentFailure(
                        UpdateError.Downgrade(versionCheck.downloaded, versionCheck.installed)
                    )
                }
            }

            // Gate #3: signing certificate must match the installed app.
            val verification = signatureStore.verifyMatchesInstalledApp(partFile, inspection.apkInfo)
            if (verification !is SignatureMatchResult.Matches) {
                partFile.delete()
                return DownloadOnceOutcome.PermanentFailure(
                    UpdateError.SignatureMismatch(verification.javaClass.simpleName)
                )
            }

            // Atomically promote verified partFile to targetFile.
            if (targetFile.exists() && !targetFile.delete()) {
                partFile.delete()
                return DownloadOnceOutcome.PermanentFailure(
                    UpdateError.Io("Could not replace existing APK file")
                )
            }
            if (!partFile.renameTo(targetFile)) {
                partFile.delete()
                return DownloadOnceOutcome.PermanentFailure(
                    UpdateError.Io("Could not finalize verified APK file")
                )
            }
            return DownloadOnceOutcome.Done(verification.certificateSha256)
        } finally {
            currentConnection = null
            conn.disconnect()
        }
    }

    private suspend fun verifySha256Sums(
        checksumsUrl: String,
        assetName: String,
        actualSha256Hex: String,
    ): DownloadOnceOutcome? {
        val conn = transport.open(checksumsUrl)
        try {
            currentConnection = conn
            val responseCode = conn.responseCode
            if (responseCode !in 200..299) {
                return if (responseCode in 300..399 ||
                    (responseCode in 400..499 && responseCode != 408 && responseCode != 429)
                ) {
                    DownloadOnceOutcome.PermanentFailure(UpdateError.HttpStatus(responseCode))
                } else {
                    DownloadOnceOutcome.TransientFailure(IOException("Checksum fetch HTTP $responseCode"))
                }
            }

            val body = conn.inputStream.use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                val out = java.io.ByteArrayOutputStream()
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read == -1) break
                    if (out.size().toLong() + read > MAX_CHECKSUMS_BYTES) {
                        return DownloadOnceOutcome.PermanentFailure(
                            UpdateError.Io("SHA256SUMS.txt exceeds maximum allowed size ($MAX_CHECKSUMS_BYTES bytes)")
                        )
                    }
                    out.write(buffer, 0, read)
                }
                out.toString(Charsets.UTF_8.name())
            }

            val expectedHex = GitHubReleaseChecker.parseExpectedSha256(body, assetName)
                ?: return DownloadOnceOutcome.PermanentFailure(
                    UpdateError.Unknown("SHA256SUMS.txt did not contain a checksum for $assetName")
                )

            val matches = MessageDigest.isEqual(
                expectedHex.toByteArray(Charsets.UTF_8),
                actualSha256Hex.lowercase().toByteArray(Charsets.UTF_8),
            )
            return if (matches) {
                null
            } else {
                DownloadOnceOutcome.PermanentFailure(
                    UpdateError.ChecksumMismatch(expectedSha256 = expectedHex, actualSha256 = actualSha256Hex)
                )
            }
        } finally {
            currentConnection = null
            conn.disconnect()
        }
    }

    /**
     * Fire the system install intent for [apk]. The user sees the standard
     * Android install confirmation dialog; the update is *not* silent.
     */
    fun launchInstaller(apk: File): Result<Unit> {
        if (!apk.exists() || apk.length() == 0L) {
            return Result.failure(IllegalStateException("APK file missing or empty"))
        }
        if (!context.packageManager.canRequestPackageInstalls()) {
            val permissionIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = "package:${context.packageName}".toUri()
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(permissionIntent)
            } catch (_: ActivityNotFoundException) {
                // Fall back to returning the instructional error message below.
            }
            return Result.failure(
                SecurityException("Allow \"Install unknown apps\" for DriveReply, then tap Install again.")
            )
        }
        val authority = "${context.packageName}.updater.fileprovider"
        val uri: Uri = try {
            FileProvider.getUriForFile(context, authority, apk)
        } catch (e: IllegalArgumentException) {
            return Result.failure(IllegalStateException(
                "FileProvider misconfigured: ${e.message}", e
            ))
        }
        // ACTION_INSTALL_PACKAGE is marked deprecated since API 29, while
        // PackageInstaller.Session requires incremental streaming + callback receivers.
        @Suppress("DEPRECATION")
        val intent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            NotificationManagerCompat.from(context).cancel(DEFAULT_NOTIFICATION_ID)
            Result.success(Unit)
        } catch (e: ActivityNotFoundException) {
            Result.failure(
                ActivityNotFoundException(context.getString(R.string.updates_install_no_activity))
                    .apply { initCause(e) }
            )
        }
    }

    fun cancel(channelId: String = DEFAULT_CHANNEL_ID, targetTag: String = "latest") {
        val conn = currentConnection
        currentConnection = null
        if (conn != null) {
            val onMainThread = try {
                Looper.getMainLooper() != null && Looper.myLooper() == Looper.getMainLooper()
            } catch (_: Exception) {
                false
            }
            if (onMainThread) {
                Thread { runCatching { conn.disconnect() } }.start()
            } else {
                runCatching { conn.disconnect() }
            }
        }
        notifier.onFailed(channelId, sanitizeTag(targetTag), "Cancelled")
    }

    fun cleanupStaleDownloads(keepCanonical: String? = null, keepPart: String? = null) {
        if (!updatesDir.isDirectory) return
        val files = updatesDir.listFiles() ?: return
        for (f in files) {
            if (keepCanonical != null && f.name == keepCanonical) continue
            if (keepPart != null && f.name == keepPart) continue
            try {
                f.delete() // best effort
            } catch (_: SecurityException) {
                // ignore
            }
        }
    }

    // ---------------------------------------------------------------------
    //  Version check (pure, testable)
    // ---------------------------------------------------------------------

    /**
     * Compare the versionCode of a downloaded APK against the installed
     * one. Used internally by [downloadAndVerify] before the signature
     * check runs, so a downgrade or "already current" build is rejected
     * without surfacing an install dialog the OS would also block.
     *
     * Exposed as a static so the pure logic is unit-testable without
     * an Android Context or any platform dependency.
     */
    sealed interface VersionCheckResult {
        data object Newer : VersionCheckResult
        data object AlreadyCurrent : VersionCheckResult
        data class Downgrade(val downloaded: Long, val installed: Long) : VersionCheckResult {
            constructor(downloaded: Int, installed: Int) : this(downloaded.toLong(), installed.toLong())
        }
    }

    // ---------------------------------------------------------------------
    //  Events
    // ---------------------------------------------------------------------

    sealed interface UpdateEvent {
        data class Preparing(val target: File) : UpdateEvent
        data class Progress(val percent: Int, val bytesRead: Long, val totalBytes: Long) : UpdateEvent
        data class Verifying(val target: File) : UpdateEvent
        data class Ready(val target: File, val certificateSha256: String) : UpdateEvent
        data class Failed(val error: UpdateError) : UpdateEvent
    }

    sealed class UpdateError(open val message: String) {
        data class HttpStatus(val code: Int) : UpdateError("HTTP $code")
        data class Io(override val message: String) : UpdateError(message)
        data class PermissionDenied(override val message: String) : UpdateError(message)
        data class SignatureMismatch(val verifier: String) :
            UpdateError("Signing certificate mismatch (verifier=$verifier)")
        data class ChecksumMismatch(val expectedSha256: String, val actualSha256: String) :
            UpdateError("Downloaded APK checksum mismatch")
        data class Downgrade(val downloaded: Long, val installed: Long) :
            UpdateError("Refusing to install older build: downloaded=$downloaded, installed=$installed") {
            constructor(downloaded: Int, installed: Int) : this(downloaded.toLong(), installed.toLong())
        }
        data object AlreadyCurrent :
            UpdateError("Downloaded build has the same versionCode as the installed app")
        data class WrongPackage(val expected: String, val actual: String?) :
            UpdateError("Downloaded APK is for package '$actual' but this installation is '$expected'")
        data class Unknown(override val message: String) : UpdateError(message)
    }

    // ---------------------------------------------------------------------
    //  Pluggable surface for tests
    // ---------------------------------------------------------------------

    /** Anything that can produce a single HTTP-GET connection. */
    fun interface UpdateTransport {
        fun open(url: String): HttpURLConnection
    }

    object HttpUrlConnectionTransport : UpdateTransport {
        private const val MAX_REDIRECTS = 5

        override fun open(url: String): HttpURLConnection {
            var currentUrl = url.trim()
            for (hop in 0..MAX_REDIRECTS) {
                if (!isTrustedUpdateUrl(currentUrl)) {
                    throw SecurityException("Untrusted or non-HTTPS update URL")
                }
                val baseUrl = URL(currentUrl)
                val urlConnection = baseUrl.openConnection()
                val conn = (urlConnection as? HttpURLConnection
                    ?: throw SecurityException("Unsupported URL connection type")).apply {
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/vnd.android.package-archive")
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = false
                }
                val code = conn.responseCode
                if (code !in 300..308 || code == 304 || code == 305 || code == 306) {
                    return conn
                }
                val location = conn.getHeaderField("Location")?.trim()
                conn.disconnect()
                if (location.isNullOrEmpty()) {
                    throw IOException("Redirect ($code) missing Location header")
                }
                val resolved = URL(baseUrl, location).toExternalForm()
                if (!isTrustedUpdateUrl(resolved)) {
                    throw SecurityException("Redirected to untrusted or non-HTTPS URL")
                }
                currentUrl = resolved
            }
            throw IOException("Too many HTTP redirects while fetching update")
        }
    }

    internal data class ArchiveInspection(
        val packageName: String?,
        val versionCode: Long,
        val apkInfo: PackageInfo?,
    )

    internal interface ArchiveInspector {
        val expectedPackageName: String
        fun inspectDownloadedApk(apk: File): Result<ArchiveInspection>
        fun installedVersionCode(): Result<Long>
    }

    internal class PackageManagerArchiveInspector(private val context: Context) : ArchiveInspector {
        override val expectedPackageName: String
            get() = context.packageName

        override fun inspectDownloadedApk(apk: File): Result<ArchiveInspection> = runCatching {
            val pm = context.packageManager
            val apkInfo = getPackageArchiveInfoCompat(pm, apk.absolutePath)
                ?: throw IllegalStateException("PackageManager returned null for APK")
            ArchiveInspection(
                packageName = apkInfo.packageName,
                versionCode = apkInfo.longVersionCode,
                apkInfo = apkInfo,
            )
        }

        override fun installedVersionCode(): Result<Long> = runCatching {
            val installedInfo = getPackageInfoCompat(context.packageManager, context.packageName, 0)
            installedInfo.longVersionCode
        }
    }

    /** Outcome of comparing the downloaded APK's signer to the installed app. */
    sealed interface SignatureMatchResult {
        /**
         * Downloaded APK is signed by the same certificate as the installed app.
         * [certificateSha256] is the base64-NOPAD SHA-256 of the raw signer bytes,
         * suitable for logging / diagnostics only.
         */
        data class Matches(val certificateSha256: String) : SignatureMatchResult
        data object NoSigners : SignatureMatchResult
        data object NoInstalledSigners : SignatureMatchResult
        data object Mismatch : SignatureMatchResult
        data class Error(val message: String) : SignatureMatchResult
    }

    /**
     * Compares a downloaded APK to the installed app. The [apkInfo] is
     * pre-parsed by the caller (avoids re-reading the same archive).
     */
    fun interface SignatureStore {
        fun verifyMatchesInstalledApp(
            apk: File,
            apkInfo: PackageInfo?,
        ): SignatureMatchResult
    }

    /**
     * Default [SignatureStore] backed by the platform PackageManager.
     * Uses `GET_SIGNING_CERTIFICATES` (API 28+) — minSdk is 29, so this is
     * always available.
     */
    class PackageManagerSignatureStore(private val context: Context) : SignatureStore {
        override fun verifyMatchesInstalledApp(
            apk: File,
            apkInfo: PackageInfo?,
        ): SignatureMatchResult {
            val pm = context.packageManager
            return try {
                val apkSigningInfo = apkInfo?.signingInfo ?: return SignatureMatchResult.NoSigners
                val apkContentsSigners = apkSigningInfo.apkContentsSigners
                    ?.map { it.toByteArray() }
                    .orEmpty()
                val apkHistorySigners = apkSigningInfo.signingCertificateHistory
                    ?.map { it.toByteArray() }
                    .orEmpty()

                val installed: PackageInfo = getPackageInfoCompat(
                    pm,
                    context.packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES,
                )
                val installedSigningInfo = installed.signingInfo
                    ?: return SignatureMatchResult.NoInstalledSigners
                val installedContentsSigners = installedSigningInfo.apkContentsSigners
                    ?.map { it.toByteArray() }
                    .orEmpty()

                verifySignerBytesMatch(
                    apkContentsSigners = apkContentsSigners,
                    apkHistorySigners = apkHistorySigners,
                    apkHasMultipleSigners = apkSigningInfo.hasMultipleSigners(),
                    installedContentsSigners = installedContentsSigners,
                    installedHasMultipleSigners = installedSigningInfo.hasMultipleSigners(),
                )
            } catch (e: Exception) {
                SignatureMatchResult.Error(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /**
     * Pluggable notifier. The default [SystemUpdateNotifier] posts a real
     * Notification; tests can pass a no-op or a recording implementation.
     */
    interface UpdateNotifier {
        fun onPreparing(channelId: String, targetTag: String)
        fun onProgress(channelId: String, targetTag: String, percent: Int)
        fun onVerifying(channelId: String, targetTag: String)
        fun onReady(channelId: String, targetTag: String, certificateSha256: String)
        fun onFailed(channelId: String, targetTag: String, reason: String)
    }

    /**
     * Real notifier. Posts a single notification under
     * [DEFAULT_NOTIFICATION_ID], updates it on each progress event, and
     * dismisses it on Ready or Failed. The notification tap deep-links to
     * MainActivity, which is responsible for navigating the user into
     * Settings → Updates if appropriate.
     *
     * If the app has not been granted `POST_NOTIFICATIONS` (API 33+),
     * `NotificationManagerCompat.notify` is a silent no-op — the in-app
     * progress UI remains the source of truth.
     */
    class SystemUpdateNotifier(private val context: Context) : UpdateNotifier {
        private val manager: NotificationManagerCompat =
            NotificationManagerCompat.from(context)

        @SuppressLint("MissingPermission")
        private fun post(n: Notification) {
            manager.notify(DEFAULT_NOTIFICATION_ID, n)
        }

        @SuppressLint("MissingPermission")
        private fun canPost(): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
            return ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        }

        override fun onPreparing(channelId: String, targetTag: String) {
            ensureChannel(channelId)
            if (!canPost()) return
            val n = baseBuilder(channelId, targetTag)
                .setContentText(context.getString(R.string.updates_install_in_progress))
                .setProgress(100, 0, true)
                .build()
            post(n)
        }

        override fun onProgress(channelId: String, targetTag: String, percent: Int) {
            if (!canPost()) return
            val n = baseBuilder(channelId, targetTag)
                .setContentText(context.getString(R.string.updates_install_in_progress))
                .setProgress(100, percent.coerceIn(0, 100), false)
                .build()
            post(n)
        }

        override fun onVerifying(channelId: String, targetTag: String) {
            if (!canPost()) return
            val n = baseBuilder(channelId, targetTag)
                .setContentText(context.getString(R.string.updates_install_pending_signature))
                .setProgress(100, 100, true)
                .build()
            post(n)
        }

        @SuppressLint("MissingPermission")
        override fun onReady(channelId: String, targetTag: String, certificateSha256: String) {
            if (!canPost()) {
                manager.cancel(DEFAULT_NOTIFICATION_ID)
                return
            }
            ensureChannel(channelId)
            val contentIntent = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(EXTRA_OPEN_UPDATES, true)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val n = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(context.getString(R.string.updates_notification_ready_title, targetTag))
                .setContentText(context.getString(R.string.updates_notification_ready_text))
                .setContentIntent(contentIntent)
                .setOngoing(false)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setProgress(0, 0, false)
                .build()
            post(n)
        }

        override fun onFailed(channelId: String, targetTag: String, reason: String) {
            // Errors are surfaced in-app; dismiss the progress notification
            // so the user is not left looking at a 0% bar.
            manager.cancel(DEFAULT_NOTIFICATION_ID)
        }

        private fun baseBuilder(channelId: String, targetTag: String): NotificationCompat.Builder {
            val title = context.getString(R.string.updates_notification_title, targetTag)
            val contentIntent = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(EXTRA_OPEN_UPDATES, true)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            return NotificationCompat.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        }

        private fun ensureChannel(channelId: String) {
            // NotificationChannel is API 26+; minSdk is 29 so always available.
            val channel = NotificationChannel(
                channelId,
                context.getString(R.string.updates_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.updates_channel_description)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val DEFAULT_CHANNEL_ID = "drive_reply_updates"
        const val DEFAULT_NOTIFICATION_ID = 4701
        const val EXTRA_OPEN_UPDATES = "com.drivereply.app.extra.OPEN_UPDATES"
        const val MAX_APK_BYTES: Long = 100L * 1024L * 1024L
        const val MAX_CHECKSUMS_BYTES: Long = 64L * 1024L

        /**
         * Maximum number of download attempts before we surface a
         * permanent `UpdateError.Io`. Three attempts allow two retries
         * (1s + 2s = 3s total backoff) before giving up.
         */
        const val MAX_DOWNLOAD_ATTEMPTS = 3

        private val SAFE_TAG_REGEX = Regex("[^A-Za-z0-9._-]")
        private const val EXPECTED_GITHUB_REPO_PREFIX = "/richiesamlie/DriveReply/"
        private val ALLOWED_UPDATE_HOSTS = setOf(
            "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
            "api.github.com"
        )

        internal fun sanitizeTag(tag: String): String {
            val cleaned = tag.trim().replace(SAFE_TAG_REGEX, "_").trim('.', '_')
            return cleaned.ifEmpty { "latest" }
        }

        internal fun isTrustedUpdateUrl(url: String): Boolean {
            if (url.isBlank()) return false
            return try {
                val uri = URI(url.trim())
                val scheme = uri.scheme?.lowercase()
                val host = uri.host?.lowercase()
                val path = uri.rawPath ?: ""
                if (scheme != "https" || host == null) return false
                if (uri.userInfo != null || uri.port != -1) return false
                if (host !in ALLOWED_UPDATE_HOSTS) return false
                if (host == "github.com" && !path.startsWith(EXPECTED_GITHUB_REPO_PREFIX)) return false
                true
            } catch (_: Exception) {
                false
            }
        }

        /**
         * Pure-JVM verification of APK signer certificate byte arrays,
         * supporting multi-signer APKs and key rotation (`signingCertificateHistory`).
         */
        internal fun verifySignerBytesMatch(
            apkContentsSigners: List<ByteArray>,
            apkHistorySigners: List<ByteArray> = emptyList(),
            apkHasMultipleSigners: Boolean = apkContentsSigners.size > 1,
            installedContentsSigners: List<ByteArray>,
            installedHasMultipleSigners: Boolean = installedContentsSigners.size > 1,
        ): SignatureMatchResult {
            if (apkContentsSigners.isEmpty()) return SignatureMatchResult.NoSigners
            if (installedContentsSigners.isEmpty()) return SignatureMatchResult.NoInstalledSigners

            if (apkHasMultipleSigners != installedHasMultipleSigners) {
                return SignatureMatchResult.Mismatch
            }

            if (apkHasMultipleSigners) {
                if (apkContentsSigners.size != installedContentsSigners.size) {
                    return SignatureMatchResult.Mismatch
                }
                val allMatch = apkContentsSigners.all { apkCert ->
                    installedContentsSigners.any { instCert -> MessageDigest.isEqual(apkCert, instCert) }
                } && installedContentsSigners.all { instCert ->
                    apkContentsSigners.any { apkCert -> MessageDigest.isEqual(apkCert, instCert) }
                }
                return if (allMatch) {
                    SignatureMatchResult.Matches(fingerprintBytes(installedContentsSigners.first()))
                } else {
                    SignatureMatchResult.Mismatch
                }
            }

            val apkActive = apkContentsSigners.first()
            val installedActive = installedContentsSigners.first()
            if (MessageDigest.isEqual(apkActive, installedActive)) {
                return SignatureMatchResult.Matches(fingerprintBytes(installedActive))
            }

            // Support official Android key rotation: if the downloaded APK has
            // a signing certificate lineage containing the installed app's active
            // certificate, and its current active certificate is the head of that lineage.
            if (apkHistorySigners.isNotEmpty() &&
                MessageDigest.isEqual(apkHistorySigners.last(), apkActive) &&
                apkHistorySigners.any { histCert -> MessageDigest.isEqual(histCert, installedActive) }
            ) {
                return SignatureMatchResult.Matches(fingerprintBytes(apkActive))
            }

            return SignatureMatchResult.Mismatch
        }

        private fun getPackageArchiveInfoCompat(
            pm: PackageManager,
            archivePath: String,
        ): PackageInfo? {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    archivePath,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(archivePath, PackageManager.GET_SIGNING_CERTIFICATES)
            }
        }

        private fun getPackageInfoCompat(
            pm: PackageManager,
            packageName: String,
            flags: Int,
        ): PackageInfo {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(flags.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, flags)
            }
        }

        /**
         * Exponential backoff, in milliseconds.
         *   attempt 1 (just failed) -> 1_000 ms before retry
         *   attempt 2 (just failed) -> 2_000 ms before retry
         *   attempt 3 (just failed) -> give up (caller checks the
         *   attempt counter before calling this)
         */
        internal fun computeBackoffMs(attempt: Int): Long =
            (1L shl (attempt - 1).coerceAtLeast(0)) * 1_000L

        /**
         * Compare the versionCode of a downloaded APK against the
         * installed one. Used internally by [downloadAndVerify] before
         * the signature check runs, so a downgrade or "already current"
         * build is rejected without surfacing an install dialog the OS
         * would also block.
         *
         * Exposed as a static so the pure logic is unit-testable without
         * an Android Context or any platform dependency.
         */
        internal fun compareVersionCodes(downloaded: Long, installed: Long): VersionCheckResult =
            when {
                downloaded < installed ->
                    VersionCheckResult.Downgrade(downloaded = downloaded, installed = installed)
                downloaded == installed -> VersionCheckResult.AlreadyCurrent
                else -> VersionCheckResult.Newer
            }

        internal fun compareVersionCodes(downloaded: Int, installed: Int): VersionCheckResult =
            compareVersionCodes(downloaded = downloaded.toLong(), installed = installed.toLong())

        /**
         * Base64-NOPAD SHA-256 of raw certificate bytes. Exposed as `internal`
         * so unit tests can exercise the production implementation on JVM.
         */
        internal fun fingerprintBytes(bytes: ByteArray): String {
            val md = MessageDigest.getInstance("SHA-256")
            val digest = md.digest(bytes)
            return Base64.getEncoder().withoutPadding().encodeToString(digest)
        }

        /**
         * Base64-NOPAD SHA-256 of a Signature's bytes. Exposed for the
         * notification/debug-log path; not used in the equality check.
         */
        fun fingerprint(signature: Signature): String =
            fingerprintBytes(signature.toByteArray())
    }
}
