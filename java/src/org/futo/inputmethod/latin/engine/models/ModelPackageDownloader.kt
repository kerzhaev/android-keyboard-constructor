/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.models

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.network.HttpTransportRules
import org.futo.inputmethod.latin.network.NetworkPolicy
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.network.OfflineGuard
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URISyntaxException
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.coroutines.CoroutineContext

/**
 * A single GET request for a model payload.
 *
 * @property url the location of the payload.
 * @property rangeStart the first byte that is requested, inclusive. Null requests the
 *   complete resource.
 */
data class ModelDownloadRequest(
    val url: String,
    val rangeStart: Long? = null,
) {
    /** The value of the HTTP Range header for this request, or null when no range is needed. */
    val rangeHeader: String? get() = rangeStart?.let { "bytes=$it-" }
}

/**
 * The response of a [ModelPackageTransport] call.
 *
 * The body is a stream, so that a payload never has to be held in memory.
 */
interface ModelDownloadResponse : Closeable {

    /** The HTTP status code of the response. */
    val statusCode: Int

    /** The number of bytes the body carries, when the server declared it. */
    val contentLength: Long?

    /** The first byte of the body inside the complete resource, when the server declared it. */
    val contentRangeStart: Long?

    /** The length of the complete resource, when it is known. */
    val totalLength: Long?

    /** The body of the response. */
    fun bodyStream(): InputStream
}

/**
 * Performs the HTTP requests of the model package downloader.
 *
 * The downloader only depends on this interface, so unit tests can substitute a fake
 * transport and no real network access happens in the test suite.
 */
fun interface ModelPackageTransport {

    /**
     * Opens [request] and returns the response.
     *
     * @throws IOException when the request could not be delivered.
     */
    @Throws(IOException::class)
    fun open(request: ModelDownloadRequest): ModelDownloadResponse
}

/**
 * The transport used in production: a minimal HTTP client on top of [HttpURLConnection].
 *
 * It only supports GET, the Range header and the status codes the downloader needs
 * (200, 206 and 416).
 */
class UrlConnectionModelPackageTransport(
    private val connectTimeoutMs: Int = HttpTransportRules.PACKAGE_CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = HttpTransportRules.PACKAGE_READ_TIMEOUT_MS,
    /**
     * The policy that decides whether a request may leave the device.
     *
     * It follows the master switch of the application by default.
     */
    private val policy: NetworkPolicy = NetworkSwitch.policy(),
    /**
     * Opens the connection of the request.
     *
     * The seam exists for the unit tests, like the seam of the other two transports of
     * the tree: a test can count how many connections were opened without touching the
     * network.
     */
    private val connectionFactory: (ModelDownloadRequest) -> HttpURLConnection = { request ->
        URI(request.url).toURL().openConnection() as HttpURLConnection
    },
) : ModelPackageTransport {

    override fun open(request: ModelDownloadRequest): ModelDownloadResponse {
        if (!OfflineGuard.isAllowed(policy)) {
            // The request is refused before the connection is opened: no name resolution,
            // no socket and no DNS query happen at all.
            throw IOException("the keyboard works offline, the network is switched off")
        }
        val connection = connectionFactory(request)
        // The rules of the connection live in [HttpTransportRules]: the rule of the
        // redirects, the rule of the timeouts and the rule of the lifecycle are
        // decided there, once. The download hands the connection over to the caller:
        // the response becomes its owner and closes it exactly once.
        return HttpTransportRules.useConnectionHandingItOver(connection) { conn ->
            conn.requestMethod = "GET"
            val kind = HttpTransportRules.Kind.MODEL_PACKAGE_DOWNLOAD
            val budget = HttpTransportRules.TimeoutBudget(
                packageConnectTimeoutMs = connectTimeoutMs,
                packageReadTimeoutMs = readTimeoutMs,
            )
            conn.connectTimeout = HttpTransportRules.connectTimeoutMs(kind, budget)
            conn.readTimeout = HttpTransportRules.readTimeoutMs(kind, budget)
            conn.useCaches = false
            conn.instanceFollowRedirects = HttpTransportRules.followRedirects(kind)
            val range = request.rangeHeader
            if (range != null) {
                conn.setRequestProperty("Range", range)
            }
            val statusCode = conn.responseCode
            val body = if (statusCode in 200..299) {
                conn.inputStream
            } else {
                conn.errorStream
            }
            HttpUrlConnectionResponse(
                connection = conn,
                statusCode = statusCode,
                stream = body,
                contentRange = conn.getHeaderField("Content-Range"),
            )
        }
    }
}

/**
 * Reports the progress of a download.
 *
 * The callback is invoked while the payload is transferred and also when a download is
 * resumed, in which case the first call already carries the bytes that were downloaded
 * by an earlier attempt.
 */
fun interface ModelDownloadProgressListener {

    /**
     * @param downloadedBytes the number of bytes that are on disk.
     * @param totalBytes the expected size of the payload, zero when it is unknown.
     */
    fun onProgress(downloadedBytes: Long, totalBytes: Long)
}

/**
 * The logging hook of the downloader.
 *
 * The downloader must not depend on the Android framework, so it does not log itself;
 * the host application plugs its own logger in.
 */
fun interface ModelPackageLogger {

    /** Logs a single message. */
    fun log(message: String)

    companion object {
        /** Writes to the standard error stream, which Android maps into the log. */
        val STDERR: ModelPackageLogger = ModelPackageLogger { message ->
            System.err.println("[ModelPackageDownloader] " + message)
        }

        /** Drops every message. */
        val NONE: ModelPackageLogger = ModelPackageLogger { }
    }
}

/**
 * The outcome of a package download.
 */
sealed class ModelPackageDownloadResult {

    /** The payload was downloaded, verified and installed. */
    data class Installed(
        /** The installed package. */
        val pkg: ModelPackage,
        /** The number of bytes that this call transferred. */
        val bytesDownloaded: Long,
        /** The offset the download started at, zero for a fresh download. */
        val resumedFrom: Long,
        /** The expected size of the payload, zero when it is unknown. */
        val totalBytes: Long,
    ) : ModelPackageDownloadResult()

    /** The package was not installed. */
    data class Failed(
        /** Why the download failed. */
        val reason: Reason,
        /** A message that explains the failure. */
        val message: String,
        /** The HTTP status code, when the failure came from the server. */
        val httpStatus: Int? = null,
    ) : ModelPackageDownloadResult()

    /** Why a download failed. */
    enum class Reason {
        /** The request could not be delivered, or the connection broke. */
        TRANSPORT,

        /** The server answered with an unexpected status code. */
        HTTP_STATUS,

        /** The checksum of the downloaded file did not match the manifest. */
        CHECKSUM_MISMATCH,

        /** The private storage could not be written. */
        STORAGE,
    }

    /** True when the package was installed. */
    val isSuccess: Boolean get() = this is Installed

    /** The installed package, or null when the download failed. */
    val installedPackage: ModelPackage? get() = (this as? Installed)?.pkg
}

/**
 * Downloads model packages into the private storage of the application.
 *
 * The storage layout below [storageRoot] is:
 *
 * ```
 * <storageRoot>/<name@version>/manifest.json  the manifest of the package
 * <storageRoot>/<name@version>/<name>.<ext>    the payload of the package
 * <storageRoot>/<name@version>.part            the payload while it is downloaded
 * <storageRoot>/<name@version>.json.part       the manifest while it is installed
 * ```
 *
 * The payload is downloaded into a temporary file that lives in the storage root and
 * not inside the package directory: a package directory never holds a file that was
 * not verified yet. The temporary file only gets its final name after its checksum
 * matched the manifest, and the manifest is moved into the package directory last, so
 * that a directory without a manifest is never read as an installed package.
 *
 * The files of a package key are written and removed under the lock of that key:
 * a download and a deletion of the same package never work on the same files at the
 * same time, therefore a deleted package leaves no leftover in the storage.
 *
 * The class does not depend on the Android framework: the storage root is a plain
 * [File] and the network access goes through [ModelPackageTransport], so the whole
 * downloader can be tested on a plain JVM.
 */
class ModelPackageDownloader(
    private val storageRoot: File,
    private val transport: ModelPackageTransport = UrlConnectionModelPackageTransport(),
    private val logger: ModelPackageLogger = ModelPackageLogger.STDERR,
    /**
     * The policy that decides whether a download may leave the device.
     *
     * It follows the master switch of the application by default.
     */
    private val policy: NetworkPolicy = NetworkSwitch.policy(),
) {

    /**
     * The downloads that are running right now, by the key of the package.
     *
     * Two calls that download the same package at the same time must not write into
     * the same file: the second call waits for the first one and takes its result.
     * The entry is removed when the download is over, so that the registry never grows
     * without bound.
     */
    private val runningDownloads =
        ConcurrentHashMap<String, CompletableDeferred<ModelPackageDownloadResult>>()

    /**
     * The lock of every package key that is in use.
     *
     * The lock of a key is held while the files of that key are written or removed.
     * A download and a deletion of the same package therefore never touch the same
     * files at the same time: a download that runs while the package is deleted
     * waits for the deletion and cannot write its file back afterwards.
     *
     * The entries are removed when the last user of a key is gone, so that the map
     * does not grow without bound.
     */
    private val packageLocks = HashMap<String, PackageLock>()

    /** The monitor that guards [packageLocks]. */
    private val packageLocksMonitor = Any()

    /** The root of the private package storage. */
    val root: File get() = storageRoot

    /**
     * The key that identifies a package: its name and its version.
     *
     * Two versions of the same model are two different packages, therefore the version
     * is part of the key.
     */
    fun packageKey(manifest: ModelPackageManifest): String =
        manifest.name + "@" + manifest.version

    /** The directory that holds the package with the given key. */
    fun packageDir(key: String): File = File(storageRoot, key)

    /** The directory that holds the given package. */
    fun packageDir(manifest: ModelPackageManifest): File = packageDir(packageKey(manifest))

    /**
     * The name of the payload file inside the package directory.
     *
     * The name is derived from the manifest only, so that the registry finds the payload
     * of a package by reading its manifest.
     */
    fun payloadFileName(manifest: ModelPackageManifest): String =
        sanitizeName(manifest.name) + extensionOf(manifest.url)

    /** The payload file of the given package. */
    fun payloadFile(manifest: ModelPackageManifest): File =
        File(packageDir(manifest), payloadFileName(manifest))

    /**
     * The temporary file of the payload of the package with the given key.
     *
     * The file lives in the storage root and not in the package directory: a package
     * directory never holds a file that was not verified. Its name is the key of the
     * package, so that a download that was interrupted can be continued.
     */
    private fun tempPayloadFile(key: String): File = File(storageRoot, key + PART_SUFFIX)

    /**
     * The temporary file of the manifest of the package with the given key.
     *
     * It lives in the storage root as well: the manifest is moved into the package
     * directory when the payload is already in place.
     */
    private fun tempManifestFile(key: String): File =
        File(storageRoot, key + MANIFEST_TEMP_SUFFIX)

    /**
     * Downloads the payload of [manifest] and installs it into the private storage.
     *
     * The payload is fetched into a temporary file, its sha256 is compared with
     * [ModelPackageManifest.sha256] and only a payload that passed the check is moved to
     * its final name. A download that was interrupted can be continued: the bytes that
     * are already on disk are kept and the next call asks the server for the rest with
     * a Range request.
     *
     * The url may come from the built in catalog or may be given by the user; the
     * checksum always comes from the manifest, so that a user supplied url cannot
     * smuggle a different payload into the storage.
     *
     * The call is cancelled when the coroutine of the caller is cancelled. The
     * cancellation is never swallowed, and the package is never left installed.
     *
     * Two calls that download the same package at the same time never run at the
     * same time: the second call waits for the first one and takes its result, so
     * that the payload of a package is never written twice at the same time.
     */
    suspend fun download(
        manifest: ModelPackageManifest,
        url: String = manifest.url,
        progress: ModelDownloadProgressListener? = null,
    ): ModelPackageDownloadResult {
        val key = packageKey(manifest)
        val problem = packageKeyProblem(manifest, key)
        if (problem != null) {
            // The name of the package is not usable as a file name: the download is
            // refused before anything is written.
            return ModelPackageDownloadResult.Failed(
                reason = ModelPackageDownloadResult.Reason.STORAGE,
                message = problem,
            )
        }
        while (true) {
            val running = runningDownloads[key]
            if (running != null) {
                // Another download of the same package is already running: this call
                // waits for it and takes its result, so that two calls never write
                // into the same file.
                logger.log(
                    "the download of the package " + key
                        + " is already running, this call waits for it"
                )
                try {
                    return running.await()
                } catch (e: CancellationException) {
                    // The running download was cancelled: this call takes over.
                    currentCoroutineContext().ensureActive()
                    yield()
                    continue
                }
            }
            val own = CompletableDeferred<ModelPackageDownloadResult>()
            val previous = runningDownloads.putIfAbsent(key, own)
            if (previous != null) {
                // Another call won the race: it downloads the package.
                continue
            }
            try {
                val result = withContext(Dispatchers.IO) {
                    downloadBlocking(manifest, url, progress, coroutineContext)
                }
                own.complete(result)
                return result
            } catch (e: Throwable) {
                own.completeExceptionally(e)
                throw e
            } finally {
                // The registry of the running downloads must not grow without bound.
                runningDownloads.remove(key, own)
            }
        }
    }

    /**
     * All packages that are completely installed in the storage root.
     *
     * A directory without a readable manifest or without its payload is not installed
     * and is therefore not part of the registry.
     */
    fun installedPackages(): List<ModelPackage> {
        val children = storageRoot.listFiles() ?: return emptyList()
        return children
            .filter { it.isDirectory }
            .mapNotNull { readInstalled(it) }
            .sortedBy { packageKey(it.manifest) }
    }

    /** The installed packages that declare support for [language]. */
    fun installedPackagesForLanguage(language: String): List<ModelPackage> =
        installedPackages().filter { language in it.manifest.languages }

    /** The installed package with the given key, or null when it is not installed. */
    fun installedPackage(key: String): ModelPackage? =
        installedPackages().firstOrNull { packageKey(it.manifest) == key }

    /**
     * Deletes the package with the given key. Returns true when something was removed.
     *
     * The directory of the package and the temporary files of the key are removed:
     * the temporary files live in the storage root, therefore they are removed even
     * when the directory of the package is already gone. Every file is tried, so
     * that a deleted package leaves no leftover in the storage.
     *
     * The lock of the key is held while the files are removed: a download of the
     * same package that runs at the same time waits for the deletion and cannot
     * write its file back afterwards.
     *
     * The call does not throw when the key does not exist: it returns false.
     */
    fun deletePackage(key: String): Boolean {
        if (!isSafeDirectoryName(key)) {
            return false
        }
        val lock = takePackageLock(key)
        try {
            val dir = packageDir(key)
            var removed = false
            if (dir.isDirectory && dir.deleteRecursively()) {
                removed = true
            }
            // The temporary files of the package live in the storage root: they
            // are removed as well, whatever the state of the directory was.
            if (tempPayloadFile(key).delete()) {
                removed = true
            }
            if (tempManifestFile(key).delete()) {
                removed = true
            }
            return removed
        } finally {
            releasePackageLock(key, lock)
        }
    }

    /** Deletes the given package. Returns true when something was removed. */
    fun deletePackage(manifest: ModelPackageManifest): Boolean =
        deletePackage(packageKey(manifest))

    private fun downloadBlocking(
        manifest: ModelPackageManifest,
        url: String,
        progress: ModelDownloadProgressListener?,
        context: CoroutineContext,
    ): ModelPackageDownloadResult {
        val validation = ModelPackageValidator.validate(manifest)
        if (!validation.isValid) {
            return ModelPackageDownloadResult.Failed(
                reason = ModelPackageDownloadResult.Reason.STORAGE,
                message = "the manifest is not valid: " + validation.errors.joinToString("; "),
            )
        }
        val key = packageKey(manifest)
        if (!isSafeDirectoryName(key)) {
            return ModelPackageDownloadResult.Failed(
                reason = ModelPackageDownloadResult.Reason.STORAGE,
                message = "the package key '" + key + "' cannot be used as a directory name",
            )
        }
        // The lock of the key is held for the whole download: a deletion that
        // runs at the same time waits for the download and removes its files
        // afterwards, so that a download can never write its file back after the
        // deletion.
        val lock = takePackageLock(key)
        try {
            return installPackage(manifest, url, progress, context, key)
        } finally {
            releasePackageLock(key, lock)
        }
    }

    /**
     * Downloads the payload of [manifest] and installs it into the package
     * directory of the [key].
     *
     * The caller holds the lock of the key: the files of the package are only
     * written while no deletion of the same key is running.
     */
    private fun installPackage(
        manifest: ModelPackageManifest,
        url: String,
        progress: ModelDownloadProgressListener?,
        context: CoroutineContext,
        key: String,
    ): ModelPackageDownloadResult {
        if (!storageRoot.isDirectory && !storageRoot.mkdirs()) {
            return ModelPackageDownloadResult.Failed(
                reason = ModelPackageDownloadResult.Reason.STORAGE,
                message = "cannot create the storage root",
            )
        }
        val dir = packageDir(key)
        val payloadName = payloadFileName(manifest)
        // The temporary file lives in the storage root and not in the package
        // directory: a package directory never holds a file that was not verified.
        val partFile = tempPayloadFile(key)
        val finalFile = File(dir, payloadName)
        val manifestTmp = tempManifestFile(key)
        val manifestFile = File(dir, MANIFEST_FILE_NAME)
        val totalBytes = if (manifest.size > 0L) manifest.size else 0L

        val fetched = try {
            fetch(partFile, url, totalBytes, progress, context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: StorageException) {
            return ModelPackageDownloadResult.Failed(
                reason = ModelPackageDownloadResult.Reason.STORAGE,
                message = e.message ?: "cannot write the package",
            )
        } catch (e: IOException) {
            logger.log("the download of " + sanitizedUrlForLog(url) + " failed: " + e.message)
            return ModelPackageDownloadResult.Failed(
                reason = ModelPackageDownloadResult.Reason.TRANSPORT,
                message = "network error: " + (e.message ?: e.javaClass.simpleName),
            )
        } catch (e: RuntimeException) {
            logger.log("the download of " + sanitizedUrlForLog(url) + " failed: " + e.message)
            return ModelPackageDownloadResult.Failed(
                reason = ModelPackageDownloadResult.Reason.TRANSPORT,
                message = "transport error: " + (e.message ?: e.javaClass.simpleName),
            )
        }
        if (fetched is FetchOutcome.Failed) {
            return ModelPackageDownloadResult.Failed(
                reason = fetched.reason,
                message = fetched.message,
                httpStatus = fetched.httpStatus,
            )
        }
        val complete = fetched as FetchOutcome.Complete
        val fetchedBytes = complete.written

        val digest = try {
            sha256Of(partFile)
        } catch (e: IOException) {
            return ModelPackageDownloadResult.Failed(
                reason = ModelPackageDownloadResult.Reason.STORAGE,
                message = "cannot read the downloaded file: " + (e.message ?: "unknown error"),
            )
        }
        if (!digest.equals(manifest.sha256.trim(), ignoreCase = true)) {
            logger.log(
                "the checksum of " + sanitizedUrlForLog(url) + " does not match the manifest: "
                    + "expected " + manifest.sha256 + ", got " + digest
            )
            partFile.delete()
            return ModelPackageDownloadResult.Failed(
                reason = ModelPackageDownloadResult.Reason.CHECKSUM_MISMATCH,
                message = "sha256 mismatch: expected " + manifest.sha256 + ", got " + digest,
            )
        }

        // The payload is verified: it may now take its final name.
        // The manifest is prepared first, but it is moved into the package directory
        // last: a directory that holds a payload without a manifest is not an
        // installed package and is never read as one.
        try {
            manifestTmp.writeText(modelPackageManifestToJson(manifest).toString(), Charsets.UTF_8)
        } catch (e: IOException) {
            manifestTmp.delete()
            return ModelPackageDownloadResult.Failed(
                reason = ModelPackageDownloadResult.Reason.STORAGE,
                message = "cannot write the manifest: " + (e.message ?: "unknown error"),
            )
        }
        if (!dir.isDirectory && !dir.mkdirs()) {
            manifestTmp.delete()
            return ModelPackageDownloadResult.Failed(
                reason = ModelPackageDownloadResult.Reason.STORAGE,
                message = "cannot create the package directory",
            )
        }
        if (!replaceFile(partFile, finalFile)) {
            manifestTmp.delete()
            return ModelPackageDownloadResult.Failed(
                reason = ModelPackageDownloadResult.Reason.STORAGE,
                message = "cannot install the payload file",
            )
        }
        logger.log("the payload of " + key + " is in place, the manifest follows")
        if (!replaceFile(manifestTmp, manifestFile)) {
            return ModelPackageDownloadResult.Failed(
                reason = ModelPackageDownloadResult.Reason.STORAGE,
                message = "cannot install the manifest file",
            )
        }
        logger.log("installed the package " + key)
        return ModelPackageDownloadResult.Installed(
            pkg = ModelPackage(manifest, finalFile.absolutePath, installed = true),
            bytesDownloaded = fetchedBytes,
            resumedFrom = complete.resumedFrom,
            totalBytes = totalBytes,
        )
    }

    /**
     * Fetches the payload into [partFile].
     *
     * When [partFile] already holds bytes, the request asks the server for the rest with
     * a Range request. A server that does not support ranges answers with the complete
     * resource, and the partial data is dropped.
     */
    private fun fetch(
        partFile: File,
        url: String,
        totalBytes: Long,
        progress: ModelDownloadProgressListener?,
        context: CoroutineContext,
    ): FetchOutcome {
        if (!OfflineGuard.isAllowed(policy)) {
            // The master switch is on: the download is refused before the transport is
            // called, so nothing leaves the device.
            logger.log(
                "the download of " + sanitizedUrlForLog(url)
                    + " was refused: the keyboard works offline"
            )
            return FetchOutcome.Failed(
                reason = ModelPackageDownloadResult.Reason.TRANSPORT,
                message = "the keyboard works offline, the network is switched off",
            )
        }
        var offset = if (partFile.isFile) partFile.length() else 0L
        var restarted = false
        while (true) {
            context.ensureActive()
            val request = ModelDownloadRequest(url = url, rangeStart = if (offset > 0L) offset else null)
            logger.log(
                "requesting " + sanitizedUrlForLog(url)
                    + if (offset > 0L) " from byte " + offset else ""
            )
            val response = try {
                transport.open(request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                return FetchOutcome.Failed(
                    reason = ModelPackageDownloadResult.Reason.TRANSPORT,
                    message = "network error: " + (e.message ?: e.javaClass.simpleName),
                )
            } catch (e: RuntimeException) {
                return FetchOutcome.Failed(
                    reason = ModelPackageDownloadResult.Reason.TRANSPORT,
                    message = "transport error: " + (e.message ?: e.javaClass.simpleName),
                )
            }
            try {
                when (response.statusCode) {
                    HTTP_OK -> {
                        // The server answered with the complete resource: any partial
                        // data on disk is dropped and the download starts over.
                        val written = writeBody(
                            response = response,
                            partFile = partFile,
                            append = false,
                            alreadyHave = 0L,
                            totalBytes = totalBytes,
                            progress = progress,
                            context = context,
                        )
                        return FetchOutcome.Complete(resumedFrom = 0L, written = written)
                    }

                    HTTP_PARTIAL -> {
                        val rangeStart = response.contentRangeStart
                        if (rangeStart == null) {
                            // The server answered with a partial response but did not
                            // say which range it sent: the range request was not
                            // honoured, so the download starts over from zero.
                            if (restarted) {
                                return FetchOutcome.Failed(
                                    reason = ModelPackageDownloadResult.Reason.HTTP_STATUS,
                                    message = "the server answered with a partial response"
                                        + " without a content range",
                                    httpStatus = response.statusCode,
                                )
                            }
                            restarted = true
                            partFile.delete()
                            offset = 0L
                            continue
                        }
                        if (rangeStart != offset) {
                            return FetchOutcome.Failed(
                                reason = ModelPackageDownloadResult.Reason.HTTP_STATUS,
                                message = "the server answered with the range " + rangeStart
                                    + " but " + offset + " was requested",
                            )
                        }
                        val written = writeBody(
                            response = response,
                            partFile = partFile,
                            append = true,
                            alreadyHave = offset,
                            totalBytes = totalBytes,
                            progress = progress,
                            context = context,
                        )
                        return FetchOutcome.Complete(resumedFrom = offset, written = written)
                    }

                    HTTP_RANGE_NOT_SATISFIABLE -> {
                        if (totalBytes > 0L && offset == totalBytes) {
                            // The temporary file already holds the complete resource.
                            return FetchOutcome.Complete(resumedFrom = offset, written = 0L)
                        }
                        if (restarted) {
                            return FetchOutcome.Failed(
                                reason = ModelPackageDownloadResult.Reason.HTTP_STATUS,
                                message = "the server refused the range request",
                                httpStatus = response.statusCode,
                            )
                        }
                        restarted = true
                        partFile.delete()
                        offset = 0L
                        continue
                    }

                    else -> {
                        return FetchOutcome.Failed(
                            reason = ModelPackageDownloadResult.Reason.HTTP_STATUS,
                            message = "unexpected HTTP status " + response.statusCode,
                            httpStatus = response.statusCode,
                        )
                    }
                }
            } finally {
                response.close()
            }
        }
    }

    /**
     * Copies the body of [response] into [partFile].
     *
     * The output stream is closed even when the transfer breaks, so that the bytes that
     * arrived stay on disk and the next attempt can continue from there.
     */
    private fun writeBody(
        response: ModelDownloadResponse,
        partFile: File,
        append: Boolean,
        alreadyHave: Long,
        totalBytes: Long,
        progress: ModelDownloadProgressListener?,
        context: CoroutineContext,
    ): Long {
        val body = response.bodyStream()
        val buffer = ByteArray(BUFFER_SIZE)
        var written = 0L
        val out = try {
            FileOutputStream(partFile, append)
        } catch (e: IOException) {
            throw StorageException("cannot open the temporary file: " + (e.message ?: "unknown error"), e)
        }
        out.use { stream ->
            progress?.onProgress(alreadyHave, totalBytes)
            while (true) {
                context.ensureActive()
                val read = body.read(buffer)
                if (read < 0) {
                    break
                }
                if (read == 0) {
                    // A read that delivers nothing is a broken connection: the loop
                    // must end, otherwise it would spin until the process is killed.
                    throw IOException("the connection returned no data")
                }
                try {
                    stream.write(buffer, 0, read)
                } catch (e: IOException) {
                    throw StorageException("cannot write the temporary file: " + (e.message ?: "unknown error"), e)
                }
                written += read
                progress?.onProgress(alreadyHave + written, totalBytes)
            }
            // The transfer may have been cancelled while it was running.
            context.ensureActive()
            try {
                stream.flush()
            } catch (e: IOException) {
                throw StorageException("cannot write the temporary file: " + (e.message ?: "unknown error"), e)
            }
        }
        return written
    }

    /**
     * Reads the package of the given directory, or null when it is not installed.
     *
     * The checksum of the payload is not verified again here. The payload is
     * downloaded into a temporary file outside of the package directory and it only
     * gets its final name after it passed the check, so a payload that is in a
     * package directory is a payload that was verified. Verifying it again would
     * mean hashing hundreds of megabytes on every listing of the registry.
     */
    private fun readInstalled(dir: File): ModelPackage? {
        val manifestFile = File(dir, MANIFEST_FILE_NAME)
        if (!manifestFile.isFile) {
            return null
        }
        val text = try {
            manifestFile.readText(Charsets.UTF_8)
        } catch (e: IOException) {
            return null
        }
        val validation = ModelPackageValidator.parseAndValidate(text)
        if (validation !is ModelPackageValidation.Valid) {
            return null
        }
        val manifest = validation.manifest
        val payload = File(dir, payloadFileName(manifest))
        if (!payload.isFile) {
            return null
        }
        return ModelPackage(manifest, payload.absolutePath, installed = true)
    }

    private fun replaceFile(source: File, target: File): Boolean {
        if (source.renameTo(target)) {
            return true
        }
        // Some file systems refuse to rename onto an existing file.
        if (target.exists() && target.delete() && source.renameTo(target)) {
            return true
        }
        return false
    }

    /**
     * Takes the lock of the package with the given key.
     *
     * The caller must release the lock with [releasePackageLock], on the same
     * thread.
     */
    private fun takePackageLock(key: String): PackageLock {
        val lock = synchronized(packageLocksMonitor) {
            val existing = packageLocks[key]
            if (existing != null) {
                // The lock of the key is already known: the caller becomes a user
                // of it, so that the lock is not removed while it waits.
                existing.users++
                existing
            } else {
                val created = PackageLock()
                created.users = 1
                packageLocks[key] = created
                created
            }
        }
        // The lock is taken outside of the monitor: a thread that waits for the
        // lock must not keep the monitor of the map busy.
        lock.mutex.lock()
        return lock
    }

    /**
     * Releases the lock of the package with the given key.
     *
     * The lock of a key is removed from the map when its last user is gone, so
     * that the map does not grow without bound.
     */
    private fun releasePackageLock(key: String, lock: PackageLock) {
        lock.mutex.unlock()
        synchronized(packageLocksMonitor) {
            lock.users--
            if (lock.users <= 0 && packageLocks[key] === lock) {
                packageLocks.remove(key)
            }
        }
    }

    private companion object {
        const val MANIFEST_FILE_NAME = "manifest.json"
        const val PART_SUFFIX = ".part"
        const val MANIFEST_TEMP_SUFFIX = ".json.part"
        const val BUFFER_SIZE = 64 * 1024
        const val HTTP_OK = 200
        const val HTTP_PARTIAL = 206
        const val HTTP_RANGE_NOT_SATISFIABLE = 416
    }
}

/**
 * The outcome of a single fetch attempt.
 */
private sealed class FetchOutcome {

    /** The payload is completely on disk. */
    data class Complete(val resumedFrom: Long, val written: Long) : FetchOutcome()

    /** The payload could not be fetched. */
    data class Failed(
        val reason: ModelPackageDownloadResult.Reason,
        val message: String,
        val httpStatus: Int? = null,
    ) : FetchOutcome()
}

/**
 * Raised when the private storage cannot be written.
 */
private class StorageException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * The lock of a package key.
 *
 * The number of the users counts the threads that hold the lock and the threads
 * that wait for it: the lock of a key is removed from the registry when its last
 * user is gone.
 */
private class PackageLock {
    val mutex = ReentrantLock()
    var users = 0
}

/**
 * Serializes [manifest] into the JSON format of the package manifest.
 *
 * The format is the one that [ModelPackageValidator] reads back.
 */
fun modelPackageManifestToJson(manifest: ModelPackageManifest): JsonObject = buildJsonObject {
    put("name", JsonPrimitive(manifest.name))
    put("version", JsonPrimitive(manifest.version))
    put("url", JsonPrimitive(manifest.url))
    put("sha256", JsonPrimitive(manifest.sha256))
    put("size", JsonPrimitive(manifest.size))
    put("license", JsonPrimitive(manifest.license))
    put("author", JsonPrimitive(manifest.author))
    put("languages", JsonArray(manifest.languages.map { JsonPrimitive(it) }))
    put("features", JsonArray(manifest.features.map { JsonPrimitive(it) }))
    put("tokenizer", JsonPrimitive(manifest.tokenizer))
    put("base_model", manifest.baseModel?.let { JsonPrimitive(it) } ?: JsonNull)
    put("adapter", manifest.adapter?.let { JsonPrimitive(it) } ?: JsonNull)
    put("min_app_version", JsonPrimitive(manifest.minAppVersion))
}

/**
 * Returns the scheme and the host of [url].
 *
 * The path, the query and the user information are dropped, because a url of a model
 * package may carry a token that must never reach the log.
 */
fun sanitizedUrlForLog(url: String): String {
    val uri = try {
        URI(url)
    } catch (e: URISyntaxException) {
        return "<invalid url>"
    }
    val scheme = uri.scheme ?: return "<no scheme>"
    val host = uri.host ?: return scheme + "://<no host>"
    return scheme + "://" + host
}

/**
 * Replaces every character that must not appear in a file name.
 */
private fun sanitizeName(name: String): String {
    val sanitized = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
    return if (sanitized.isEmpty()) "package" else sanitized
}

/**
 * The extension of the path of [url], including the dot, or an empty string.
 */
private fun extensionOf(url: String): String {
    val path = url.substringBefore('?').substringBefore('#')
    val last = path.substringAfterLast('/')
    val dot = last.lastIndexOf('.')
    if (dot <= 0 || dot == last.length - 1) {
        return ""
    }
    val extension = last.substring(dot)
    return if (extension.matches(Regex("\\.[A-Za-z0-9]{1,8}"))) extension else ""
}

/**
 * The reason why the key of a package cannot be used, or null when it can be used.
 *
 * The validator of the manifest knows nothing about the file system: the downloader
 * protects itself and refuses a name that would address the parent directory.
 */
private fun packageKeyProblem(manifest: ModelPackageManifest, key: String): String? {
    val name = manifest.name
    if (name.isEmpty() || name == "." || name == "..") {
        return "the name of the package must not be empty, '.' or '..'"
    }
    if (!isSafeDirectoryName(key)) {
        return "the package key '" + key + "' cannot be used as a directory name"
    }
    return null
}

/**
 * True when [name] can be used as the name of a directory inside the storage root.
 */
private fun isSafeDirectoryName(name: String): Boolean {
    if (name.isEmpty() || name == "." || name == "..") {
        return false
    }
    return !name.contains('/') && !name.contains('\\') && !name.contains(':')
}

/**
 * The sha256 of the file, as a lower case hex string.
 */
private fun sha256Of(file: File): String {
    val digest = try {
        MessageDigest.getInstance("SHA-256")
    } catch (e: NoSuchAlgorithmException) {
        throw StorageException("sha256 is not available on this platform", e)
    }
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) {
                break
            }
            digest.update(buffer, 0, read)
        }
    }
    val bytes = digest.digest()
    val hex = StringBuilder(bytes.size * 2)
    for (byte in bytes) {
        val value = byte.toInt() and 0xFF
        hex.append(HEX_DIGITS[value ushr 4])
        hex.append(HEX_DIGITS[value and 0x0F])
    }
    return hex.toString()
}

private val HEX_DIGITS = "0123456789abcdef".toCharArray()

/**
 * The response of an [HttpURLConnection].
 */
private class HttpUrlConnectionResponse(
    private val connection: HttpURLConnection,
    override val statusCode: Int,
    private val stream: InputStream?,
    contentRange: String?,
) : ModelDownloadResponse {

    override val contentLength: Long? = connection.getContentLengthLong().takeIf { it >= 0L }

    override val contentRangeStart: Long? = parseContentRange(contentRange)?.first

    override val totalLength: Long? = parseContentRange(contentRange)?.second ?: contentLength

    override fun bodyStream(): InputStream = stream ?: ByteArrayInputStream(ByteArray(0))

    override fun close() {
        try {
            stream?.close()
        } finally {
            // The rule of the lifecycle: the owner of the connection closes it exactly
            // once.
            HttpTransportRules.closeHandedOverConnection(connection)
        }
    }
}

/**
 * Parses a Content-Range header, for example "bytes 100-199/1000".
 *
 * @return the first byte of the range and the total length, or null when the header is
 *   absent or malformed.
 */
private fun parseContentRange(value: String?): Pair<Long, Long?>? {
    if (value == null) {
        return null
    }
    val match = Regex("bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)").find(value) ?: return null
    val start = match.groupValues[1].toLongOrNull() ?: return null
    val total = match.groupValues[3].takeIf { it != "*" }?.toLongOrNull()
    return start to total
}
