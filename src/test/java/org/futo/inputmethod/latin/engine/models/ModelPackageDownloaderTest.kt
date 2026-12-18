/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.models

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Tests of the model package downloader.
 *
 * The tests run on a plain JVM: the network is replaced by a fake transport and the
 * private storage is a temporary directory.
 */
class ModelPackageDownloaderTest {

    private companion object {
        const val NAME = "ml4_q6_k-en"
        const val VERSION = 3
        const val URL = "https://example.org/models/ml4_q6_k-en.gguf"
        const val KEY = "ml4_q6_k-en@3"
        const val PAYLOAD_NAME = "ml4_q6_k-en.gguf"
        const val PART_NAME = "ml4_q6_k-en.gguf.part"
        const val MANIFEST_NAME = "manifest.json"

        /** The temporary file of the payload, in the storage root. */
        const val TEMP_NAME = "ml4_q6_k-en@3.part"
    }

    private val payload: ByteArray = ByteArray(4096) { ((it * 31) % 251).toByte() }

    private lateinit var root: File

    @Before
    fun setUp() {
        root = File(System.getProperty("java.io.tmpdir"), "kb-model-package-test-" + System.nanoTime())
        root.mkdirs()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    // ---------------------------------------------------------------- helpers

    private fun sha256Of(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val hex = StringBuilder()
        for (byte in digest) {
            val value = byte.toInt() and 0xFF
            hex.append("0123456789abcdef"[value ushr 4])
            hex.append("0123456789abcdef"[value and 0x0F])
        }
        return hex.toString()
    }

    private fun manifest(
        name: String = NAME,
        version: Int = VERSION,
        url: String = URL,
        sha256: String = sha256Of(payload),
        size: Long = payload.size.toLong(),
    ): ModelPackageManifest = ModelPackageManifest(
        name = name,
        version = version,
        url = url,
        sha256 = sha256,
        size = size,
        license = "MIT",
        author = "someone",
        languages = listOf("en"),
        features = listOf("base_v1"),
        tokenizer = "SentencePiece",
        baseModel = "ml4_q6_k",
        adapter = null,
        minAppVersion = 1,
    )

    // ------------------------------------------------------- acceptance tests

    @Test
    fun aWrongChecksumIsRejectedAndNothingIsInstalled() = runBlocking {
        val downloader = ModelPackageDownloader(root, FakeTransport(payload))
        val broken = manifest(sha256 = "0".repeat(64))

        val result = downloader.download(broken)

        assertFalse("the download must fail", result.isSuccess)
        val failure = result as ModelPackageDownloadResult.Failed
        assertEquals(ModelPackageDownloadResult.Reason.CHECKSUM_MISMATCH, failure.reason)
        val dir = downloader.packageDir(broken)
        assertFalse("the payload must not be installed", File(dir, PAYLOAD_NAME).exists())
        assertFalse("the temporary file must be removed", File(root, TEMP_NAME).exists())
        assertFalse("no manifest may be written", File(dir, MANIFEST_NAME).exists())
        assertTrue("the registry must stay empty", downloader.installedPackages().isEmpty())
    }

    @Test
    fun anInterruptedDownloadCanBeContinued() = runBlocking {
        val cut = 1000
        val downloader = ModelPackageDownloader(root, FakeTransport(payload, interruptAfter = cut))

        val first = downloader.download(manifest())

        assertFalse("the interrupted download must fail", first.isSuccess)
        assertEquals(
            ModelPackageDownloadResult.Reason.TRANSPORT,
            (first as ModelPackageDownloadResult.Failed).reason,
        )
        val part = File(root, TEMP_NAME)
        assertTrue("the downloaded part must be kept", part.isFile)
        assertEquals(cut.toLong(), part.length())
        assertFalse(
            "nothing may be installed yet",
            File(downloader.packageDir(manifest()), PAYLOAD_NAME).exists(),
        )

        val resumed = FakeTransport(payload)
        val downloader2 = ModelPackageDownloader(root, resumed)
        val second = downloader2.download(manifest())

        assertTrue("the continued download must succeed", second.isSuccess)
        assertEquals(
            "the download must continue at the offset of the break",
            cut.toLong(),
            resumed.requests[0].rangeStart,
        )
        assertFalse("the temporary file must be gone", part.exists())
        assertArrayEquals(payload, File(downloader2.packageDir(manifest()), PAYLOAD_NAME).readBytes())
        assertEquals(cut.toLong(), (second as ModelPackageDownloadResult.Installed).resumedFrom)
    }

    @Test
    fun thePayloadOnlyGetsItsFinalNameAfterTheChecksumWasChecked() = runBlocking {
        var partWasThere = false
        var finalWasThere = false
        val transport = FakeTransport(payload, onBodyEnd = {
            val dir = File(root, KEY)
            // The payload is downloaded into the temporary file of the storage root.
            partWasThere = File(root, TEMP_NAME).isFile
            finalWasThere = File(dir, PAYLOAD_NAME).exists()
        })
        val downloader = ModelPackageDownloader(root, transport)

        val result = downloader.download(manifest())

        assertTrue(result.isSuccess)
        assertTrue("the payload must be a temporary file while it is checked", partWasThere)
        assertFalse(
            "the payload must not appear under its final name before the check",
            finalWasThere,
        )
        assertTrue("the payload must be installed afterwards", File(root, KEY + "/" + PAYLOAD_NAME).isFile)
    }

    @Test
    fun aSuccessfulDownloadInstallsThePackageAndRegistersIt() = runBlocking {
        val downloader = ModelPackageDownloader(root, FakeTransport(payload))
        val target = manifest()

        val result = downloader.download(target)

        assertTrue(result.isSuccess)
        val dir = downloader.packageDir(target)
        assertTrue("the payload must be on disk", File(dir, PAYLOAD_NAME).isFile)
        assertTrue("the manifest must be next to the payload", File(dir, MANIFEST_NAME).isFile)
        assertArrayEquals(payload, File(dir, PAYLOAD_NAME).readBytes())

        val registry = downloader.installedPackages()
        assertEquals(1, registry.size)
        val installed = registry[0]
        assertTrue("the package must be installed", installed.installed)
        assertEquals(NAME, installed.manifest.name)
        assertEquals(VERSION, installed.manifest.version)
        assertEquals(File(dir, PAYLOAD_NAME).absolutePath, installed.payloadPath)
        assertEquals(1, downloader.installedPackagesForLanguage("en").size)
        assertTrue(downloader.installedPackage(KEY) != null)

        val stored = ModelPackageValidator.parseAndValidate(File(dir, MANIFEST_NAME).readText())
        assertTrue("the stored manifest must be valid", stored is ModelPackageValidation.Valid)
        assertEquals(target, (stored as ModelPackageValidation.Valid).manifest)
    }

    @Test
    fun theRegistrySkipsPackagesWithoutPayloadOrManifest() = runBlocking {
        val downloader = ModelPackageDownloader(root, FakeTransport(payload))
        downloader.download(manifest())

        val withoutPayload = File(root, "broken@1")
        withoutPayload.mkdirs()
        File(withoutPayload, MANIFEST_NAME).writeText(
            modelPackageManifestToJson(manifest(name = "broken", version = 1)).toString()
        )

        val withoutManifest = File(root, "orphan@1")
        withoutManifest.mkdirs()
        File(withoutManifest, "orphan.gguf").writeBytes(payload)

        val registry = downloader.installedPackages()
        assertEquals("only the complete package may be registered", 1, registry.size)
        assertEquals(KEY, downloader.packageKey(registry[0].manifest))
    }

    @Test
    fun aTransportErrorIsReportedAsAFailureWithoutThrowing() = runBlocking {
        val transport = ModelPackageTransport { throw IOException("the network is unreachable") }
        val downloader = ModelPackageDownloader(root, transport)

        val result = downloader.download(manifest())

        assertFalse(result.isSuccess)
        val failure = result as ModelPackageDownloadResult.Failed
        assertEquals(ModelPackageDownloadResult.Reason.TRANSPORT, failure.reason)
        assertTrue("nothing may be installed", downloader.installedPackages().isEmpty())
        assertFalse(
            "no payload may be installed",
            File(downloader.packageDir(manifest()), PAYLOAD_NAME).exists(),
        )
    }

    @Test
    fun anInstalledPackageCanBeDeleted() = runBlocking {
        val downloader = ModelPackageDownloader(root, FakeTransport(payload))
        downloader.download(manifest())
        assertEquals(1, downloader.installedPackages().size)

        assertTrue(downloader.deletePackage(KEY))

        assertTrue("the package must be gone", downloader.installedPackages().isEmpty())
        assertFalse("the directory must be gone", File(root, KEY).exists())
    }

    @Test
    fun thePackageKeyIsTheNameAndTheVersion() {
        val downloader = ModelPackageDownloader(root, FakeTransport(payload))
        assertEquals("ml4_q6_k-en@3", downloader.packageKey(manifest()))
        assertEquals("ml4_q6_k-en@4", downloader.packageKey(manifest(version = 4)))
        assertNotEquals(
            "two versions of a model are two packages",
            downloader.packageDir(manifest()),
            downloader.packageDir(manifest(version = 4)),
        )
    }

    @Test
    fun thePackageDirectoryIsNamedAfterTheKey() = runBlocking {
        val downloader = ModelPackageDownloader(root, FakeTransport(payload))

        downloader.download(manifest())

        assertTrue(File(root, KEY).isDirectory)
        assertTrue(File(root, KEY + "/" + MANIFEST_NAME).isFile)
        assertTrue(File(root, KEY + "/" + PAYLOAD_NAME).isFile)
    }

    @Test
    fun aServerWithoutRangeSupportMakesTheDownloadStartOver() = runBlocking {
        val cut = 1000
        ModelPackageDownloader(root, FakeTransport(payload, interruptAfter = cut)).download(manifest())
        assertEquals(cut.toLong(), File(root, TEMP_NAME).length())

        val withoutRange = FakeTransport(payload, supportsRange = false)
        val downloader = ModelPackageDownloader(root, withoutRange)

        val result = downloader.download(manifest())

        assertTrue(result.isSuccess)
        assertEquals("the range must be asked for", cut.toLong(), withoutRange.requests[0].rangeStart)
        assertEquals("the server ignored the range", 200, withoutRange.statuses[0])
        assertArrayEquals(payload, File(root, KEY + "/" + PAYLOAD_NAME).readBytes())
    }

    @Test
    fun anHttpErrorIsReportedAsAFailure() = runBlocking {
        val downloader = ModelPackageDownloader(root, FakeTransport(payload, statusCode = 404))

        val result = downloader.download(manifest())

        assertFalse(result.isSuccess)
        val failure = result as ModelPackageDownloadResult.Failed
        assertEquals(ModelPackageDownloadResult.Reason.HTTP_STATUS, failure.reason)
        assertEquals(404, failure.httpStatus)
        assertTrue(downloader.installedPackages().isEmpty())
    }

    @Test
    fun anInstalledPayloadIsOnlyReplacedAfterTheNewPayloadWasChecked() = runBlocking {
        val downloader = ModelPackageDownloader(root, FakeTransport(payload))
        downloader.download(manifest())
        val payloadFile = File(root, KEY + "/" + PAYLOAD_NAME)
        val installed = payloadFile.readBytes()

        val broken = ModelPackageDownloader(root, FakeTransport(payload))
        val result = broken.download(manifest(sha256 = "0".repeat(64)))

        assertFalse(result.isSuccess)
        assertArrayEquals(
            "the installed payload must not be touched",
            installed,
            payloadFile.readBytes(),
        )
    }

    @Test
    fun aCancelledDownloadPropagatesAndInstallsNothing() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val transport = ModelPackageTransport { _ ->
            object : ModelDownloadResponse {
                override val statusCode: Int = 200
                override val contentLength: Long? = null
                override val contentRangeStart: Long? = null
                override val totalLength: Long? = null
                override fun bodyStream(): InputStream = object : InputStream() {
                    override fun read(): Int = -1
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        started.countDown()
                        release.await(10, TimeUnit.SECONDS)
                        return -1
                    }
                }
                override fun close() {}
            }
        }
        val downloader = ModelPackageDownloader(root, transport)

        var cause: Throwable? = null
        val job = launch(Dispatchers.Default) { downloader.download(manifest()) }
        job.invokeOnCompletion { cause = it }

        assertTrue("the download must start", started.await(10, TimeUnit.SECONDS))
        job.cancel()
        release.countDown()
        job.join()

        assertTrue("the cancellation must not be swallowed", cause is CancellationException)
        assertTrue("nothing may be installed", downloader.installedPackages().isEmpty())
        assertFalse(
            "no payload may be installed",
            File(downloader.packageDir(manifest()), PAYLOAD_NAME).exists(),
        )
        assertFalse(
            "no manifest may be written",
            File(downloader.packageDir(manifest()), MANIFEST_NAME).exists(),
        )
    }

    @Test
    fun theProgressIsReportedWhileThePayloadIsTransferred() = runBlocking {
        val reported = mutableListOf<Pair<Long, Long>>()
        val downloader = ModelPackageDownloader(root, FakeTransport(payload))

        val result = downloader.download(manifest()) { downloaded, total -> reported.add(downloaded to total) }

        assertTrue(result.isSuccess)
        assertTrue("the progress must be reported", reported.isNotEmpty())
        assertEquals(0L, reported.first().first)
        assertEquals(payload.size.toLong(), reported.last().first)
        assertEquals(payload.size.toLong(), reported.last().second)
    }

    @Test
    fun theProgressIsReportedWhenTheDownloadIsContinued() = runBlocking {
        val cut = 1000
        ModelPackageDownloader(root, FakeTransport(payload, interruptAfter = cut)).download(manifest())
        val reported = mutableListOf<Pair<Long, Long>>()
        val downloader = ModelPackageDownloader(root, FakeTransport(payload))

        val result = downloader.download(manifest()) { downloaded, total -> reported.add(downloaded to total) }

        assertTrue(result.isSuccess)
        assertEquals(
            "the first report must carry the bytes that are already on disk",
            cut.toLong(),
            reported.first().first,
        )
        assertEquals(payload.size.toLong(), reported.last().first)
    }

    @Test
    fun aUserSuppliedUrlIsUsedButTheChecksumOfTheManifestIsEnforced() = runBlocking {
        val transport = FakeTransport(payload)
        val downloader = ModelPackageDownloader(root, transport)
        val userUrl = "https://mirror.example.net/model.gguf?token=secret"

        val result = downloader.download(manifest(), url = userUrl)

        assertTrue(result.isSuccess)
        assertEquals(userUrl, transport.requests[0].url)

        val other = ModelPackageDownloader(root, FakeTransport(payload))
        val rejected = other.download(manifest(sha256 = "0".repeat(64)), url = userUrl)
        assertFalse(rejected.isSuccess)
        assertEquals(
            ModelPackageDownloadResult.Reason.CHECKSUM_MISMATCH,
            (rejected as ModelPackageDownloadResult.Failed).reason,
        )
    }

    @Test
    fun theLogNeverContainsTheQueryOfTheUrl() = runBlocking {
        val logged = StringBuilder()
        val logger = ModelPackageLogger { logged.append(it).append('\n') }
        val downloader = ModelPackageDownloader(root, FakeTransport(payload), logger)

        downloader.download(manifest(), url = "https://mirror.example.net/model.gguf?token=SECRET")

        assertFalse("the token must not reach the log", logged.contains("SECRET"))
        assertTrue("the host must reach the log", logged.contains("mirror.example.net"))
        assertEquals(
            "https://mirror.example.net",
            sanitizedUrlForLog("https://mirror.example.net/model.gguf?token=SECRET"),
        )
    }

    // ------------------------------------------------ the fixes of the review (T16F)

    @Test
    fun twoConcurrentDownloadsOfTheSamePackageDownloadThePayloadOnlyOnce() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val messages = CopyOnWriteArrayList<String>()
        val transport = FakeTransport(payload, gate = release, onOpen = { started.countDown() })
        val downloader = ModelPackageDownloader(
            root,
            transport,
            ModelPackageLogger { messages += it },
        )

        val first = async(Dispatchers.Default) { downloader.download(manifest()) }
        assertTrue("the download must start", started.await(10, TimeUnit.SECONDS))
        val second = async(Dispatchers.Default) { downloader.download(manifest()) }

        // The second call must wait for the running download. The log tells when it
        // does, so that the test does not depend on a sleep.
        val deadline = System.currentTimeMillis() + 10_000L
        while (
            !messages.any { it.contains("waits for it") } &&
            System.currentTimeMillis() < deadline
        ) {
            delay(20)
        }
        assertTrue(
            "the second call must wait for the running download",
            messages.any { it.contains("waits for it") },
        )

        release.countDown()
        val firstResult = first.await()
        val secondResult = second.await()

        assertTrue("the first call must succeed", firstResult.isSuccess)
        assertTrue("the second call must not report an error", secondResult.isSuccess)
        assertEquals("the payload must be requested once", 1, transport.requests.size)
        assertEquals("the package must be installed once", 1, downloader.installedPackages().size)
        assertArrayEquals(
            "the payload must be complete",
            payload,
            File(root, KEY + "/" + PAYLOAD_NAME).readBytes(),
        )
        val installed = secondResult.installedPackage
        assertTrue("the second call must return the installed package", installed != null)
        assertEquals(KEY, downloader.packageKey(installed!!.manifest))
    }

    @Test
    fun aPartialAnswerWithoutAContentRangeMakesTheDownloadStartOver() = runBlocking {
        val cut = 1000
        ModelPackageDownloader(root, FakeTransport(payload, interruptAfter = cut)).download(manifest())
        assertEquals(cut.toLong(), File(root, TEMP_NAME).length())

        // The server answers with a partial response but does not say which range it
        // sent: the range request was not honoured and the download starts over.
        val transport = FakeTransport(payload, partialWithoutContentRange = true)
        val downloader = ModelPackageDownloader(root, transport)

        val result = downloader.download(manifest())

        assertTrue("the download must succeed", result.isSuccess)
        assertEquals("the range must be asked for", cut.toLong(), transport.requests[0].rangeStart!!)
        assertNull("the download must start over", transport.requests[1].rangeStart)
        assertEquals(
            "the download must not claim to be a continuation",
            0L,
            (result as ModelPackageDownloadResult.Installed).resumedFrom,
        )
        assertArrayEquals(
            "the payload must be complete",
            payload,
            File(root, KEY + "/" + PAYLOAD_NAME).readBytes(),
        )
    }

    @Test
    fun theTemporaryFileIsNotInsideThePackageDirectory() = runBlocking {
        var filesInThePackageDir: List<String> = emptyList()
        var tempInTheRoot = false
        var tempInThePackageDir = false
        val transport = FakeTransport(payload, onBodyEnd = {
            val dir = File(root, KEY)
            filesInThePackageDir = dir.listFiles()?.map { it.name } ?: emptyList<String>()
            tempInTheRoot = File(root, TEMP_NAME).isFile
            tempInThePackageDir = File(dir, PART_NAME).isFile
        })
        val downloader = ModelPackageDownloader(root, transport)

        val result = downloader.download(manifest())

        assertTrue(result.isSuccess)
        assertEquals(
            "the package directory must hold nothing while the payload is downloaded",
            emptyList<String>(),
            filesInThePackageDir,
        )
        assertTrue("the temporary file must live in the storage root", tempInTheRoot)
        assertFalse(
            "the temporary file must not live in the package directory",
            tempInThePackageDir,
        )
        assertFalse(
            "the temporary file must be gone after the install",
            File(root, TEMP_NAME).exists(),
        )
    }

    @Test
    fun theTemporaryFileInTheStorageRootIsNotAPackage() = runBlocking {
        val downloader = ModelPackageDownloader(root, FakeTransport(payload))
        File(root, TEMP_NAME).writeBytes(ByteArray(16))

        assertTrue(
            "the temporary file must not be registered as a package",
            downloader.installedPackages().isEmpty(),
        )
        assertNull(downloader.installedPackage(KEY))
    }

    @Test
    fun theNameDotDotIsRejectedWithoutLeavingAnythingBehind() = runBlocking {
        for (name in listOf("..", ".", "")) {
            val transport = FakeTransport(payload)
            val downloader = ModelPackageDownloader(root, transport)

            val result = downloader.download(manifest(name = name))

            assertFalse("the download of '" + name + "' must fail", result.isSuccess)
            assertEquals(
                "the download of '" + name + "' must fail cleanly",
                ModelPackageDownloadResult.Reason.STORAGE,
                (result as ModelPackageDownloadResult.Failed).reason,
            )
            assertEquals("the transport must not be called", 0, transport.requests.size)
            assertEquals(
                "the storage root must stay empty",
                emptyList<String>(),
                root.listFiles()?.map { it.name } ?: emptyList<String>(),
            )
            assertTrue(downloader.installedPackages().isEmpty())
        }
    }

    @Test
    fun aTransportThatDeliversNoBytesFailsTheDownload() = runBlocking {
        val transport = ModelPackageTransport { EmptyResponse() }
        val downloader = ModelPackageDownloader(root, transport)

        val started = System.currentTimeMillis()
        val result = downloader.download(manifest())
        val elapsed = System.currentTimeMillis() - started

        assertFalse("the download must fail", result.isSuccess)
        assertEquals(
            ModelPackageDownloadResult.Reason.TRANSPORT,
            (result as ModelPackageDownloadResult.Failed).reason,
        )
        assertTrue("the download must not spin", elapsed < 10_000L)
        assertTrue(downloader.installedPackages().isEmpty())
    }

    @Test
    fun theManifestIsWrittenAfterThePayloadIsInPlace() = runBlocking {
        var payloadWasThere = false
        var manifestWasThere = false
        val downloader = ModelPackageDownloader(
            root,
            FakeTransport(payload),
            ModelPackageLogger { message ->
                if (message.contains("the manifest follows")) {
                    // The log is written between the two moves: the payload must be
                    // in place and the manifest must not be there yet.
                    payloadWasThere = File(root, KEY + "/" + PAYLOAD_NAME).isFile
                    manifestWasThere = File(root, KEY + "/" + MANIFEST_NAME).exists()
                }
            },
        )

        val result = downloader.download(manifest())

        assertTrue(result.isSuccess)
        assertTrue("the payload must be in place before the manifest", payloadWasThere)
        assertFalse(
            "the manifest must not be there before the payload is in place",
            manifestWasThere,
        )
        assertTrue("the manifest must be installed", File(root, KEY + "/" + MANIFEST_NAME).isFile)
    }

    @Test
    fun aPackageDirectoryWithoutAManifestIsNotInstalled() = runBlocking {
        // The state of a download that was interrupted between the two moves.
        val dir = File(root, KEY)
        dir.mkdirs()
        File(dir, PAYLOAD_NAME).writeBytes(payload)
        val downloader = ModelPackageDownloader(root, FakeTransport(payload))

        assertTrue(
            "a half installed package must not be registered",
            downloader.installedPackages().isEmpty(),
        )
        assertNull(downloader.installedPackage(KEY))
    }

    // ------------------------------------------------ the fixes of the review (T16G)

    @Test
    fun theDeletionOfAnInstalledPackageRemovesTheTemporaryFilesAsWell() = runBlocking {
        val downloader = ModelPackageDownloader(root, FakeTransport(payload))
        downloader.download(manifest())
        assertEquals(1, downloader.installedPackages().size)
        // The temporary files of a partial download of the same key live in the
        // storage root.
        val tempPayload = File(root, TEMP_NAME)
        val tempManifest = File(root, KEY + ".json.part")
        tempPayload.writeBytes(ByteArray(16))
        tempManifest.writeText("{}")

        assertTrue(downloader.deletePackage(KEY))

        assertTrue("the package must be gone", downloader.installedPackages().isEmpty())
        assertFalse("the directory must be gone", File(root, KEY).exists())
        assertFalse("the temporary payload must be gone", tempPayload.exists())
        assertFalse("the temporary manifest must be gone", tempManifest.exists())
        assertEquals(
            "the storage must not keep a leftover of the deleted package",
            emptyList<String>(),
            root.listFiles()?.map { it.name } ?: emptyList<String>(),
        )
    }

    @Test
    fun theDeletionOfAKeyThatWasNeverInstalledRemovesNothing() {
        val downloader = ModelPackageDownloader(root, FakeTransport(payload))

        assertFalse(
            "the deletion must report that nothing was removed",
            downloader.deletePackage("never@1"),
        )

        assertEquals(
            "the storage root must stay empty",
            emptyList<String>(),
            root.listFiles()?.map { it.name } ?: emptyList<String>(),
        )
    }

    @Test
    fun theDeletionRefusesTheNamesDotAndDotDot() {
        val downloader = ModelPackageDownloader(root, FakeTransport(payload))
        val sentinel = File(root, "sentinel.txt")
        sentinel.writeText("keep")

        assertFalse("the name '.' must be refused", downloader.deletePackage("."))
        assertFalse("the name '..' must be refused", downloader.deletePackage(".."))

        assertTrue("the storage must not be touched", sentinel.isFile)
        assertEquals(
            "only the sentinel may stay",
            listOf("sentinel.txt"),
            root.listFiles()?.map { it.name } ?: emptyList<String>(),
        )
    }

    @Test
    fun theDeletionDoesNotTouchTheFilesOfAnotherPackage() = runBlocking {
        val downloader = ModelPackageDownloader(root, FakeTransport(payload))
        downloader.download(manifest())
        val otherPayload = File(root, "other@1.part")
        val otherManifest = File(root, "other@1.json.part")
        otherPayload.writeBytes(ByteArray(8))
        otherManifest.writeText("{}")

        assertTrue(downloader.deletePackage(KEY))

        assertTrue("the temporary payload of the other package must stay", otherPayload.isFile)
        assertTrue("the temporary manifest of the other package must stay", otherManifest.isFile)
        assertFalse("the directory of the package must be gone", File(root, KEY).exists())
    }

    @Test
    fun aDownloadThatRunsWhileThePackageIsDeletedLeavesNoFileBehind() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val transport = FakeTransport(payload, gate = release, onOpen = { started.countDown() })
        val downloader = ModelPackageDownloader(root, transport)

        val downloadFinished = CountDownLatch(1)
        val downloadThread = Thread {
            try {
                runBlocking { downloader.download(manifest()) }
            } finally {
                downloadFinished.countDown()
            }
        }
        downloadThread.start()
        assertTrue("the download must start", started.await(10, TimeUnit.SECONDS))

        val deleted = AtomicBoolean(false)
        val deletionFinished = CountDownLatch(1)
        val deletionThread = Thread {
            try {
                deleted.set(downloader.deletePackage(KEY))
            } finally {
                deletionFinished.countDown()
            }
        }
        deletionThread.start()

        // The deletion waits for the download that holds the lock of the key: it
        // cannot finish while the download is running.
        assertFalse(
            "the deletion must not finish while the download is running",
            deletionFinished.await(500, TimeUnit.MILLISECONDS),
        )

        release.countDown()
        assertTrue("the download must finish", downloadFinished.await(10, TimeUnit.SECONDS))
        assertTrue("the deletion must finish", deletionFinished.await(10, TimeUnit.SECONDS))
        downloadThread.join(10_000L)
        deletionThread.join(10_000L)

        assertTrue("the deletion must report the removal", deleted.get())
        assertFalse("the directory must be gone", File(root, KEY).exists())
        assertFalse("the temporary payload must be gone", File(root, TEMP_NAME).exists())
        assertFalse("the temporary manifest must be gone", File(root, KEY + ".json.part").exists())
        assertEquals(
            "the storage must not keep a leftover of the deleted package",
            emptyList<String>(),
            root.listFiles()?.map { it.name } ?: emptyList<String>(),
        )
    }
    // --------------------------------------------------------------- fakes

    /**
     * A transport that serves a fixed payload, with an optional Range support and an
     * optional break in the middle of the body.
     */
    private class FakeTransport(
        private val content: ByteArray,
        private val supportsRange: Boolean = true,
        private val interruptAfter: Int? = null,
        private val statusCode: Int = 200,
        private val onBodyEnd: (() -> Unit)? = null,
        private val onOpen: (() -> Unit)? = null,
        private val partialWithoutContentRange: Boolean = false,
        private val gate: CountDownLatch? = null,
    ) : ModelPackageTransport {

        val requests = CopyOnWriteArrayList<ModelDownloadRequest>()
        val statuses = CopyOnWriteArrayList<Int>()

        override fun open(request: ModelDownloadRequest): ModelDownloadResponse {
            requests += request
            onOpen?.invoke()
            if (gate != null) {
                try {
                    gate.await(10, TimeUnit.SECONDS)
                } catch (e: InterruptedException) {
                    throw IOException("the test interrupted the transport")
                }
            }
            if (statusCode !in 200..299) {
                statuses += statusCode
                return FakeResponse(statusCode, ByteArray(0), null, null, null, null)
            }
            val ranged = request.rangeStart != null && supportsRange
            val start = if (ranged) request.rangeStart!!.toInt() else 0
            val body = if (start >= content.size) {
                ByteArray(0)
            } else {
                content.copyOfRange(start, content.size)
            }
            val code = if (ranged) 206 else 200
            statuses += code
            return FakeResponse(
                statusCode = code,
                body = body,
                totalLength = content.size.toLong(),
                contentRangeStart = if (ranged && !partialWithoutContentRange) start.toLong() else null,
                interruptAfter = interruptAfter,
                onBodyEnd = onBodyEnd,
            )
        }
    }

    private class FakeResponse(
        override val statusCode: Int,
        private val body: ByteArray,
        override val totalLength: Long?,
        override val contentRangeStart: Long?,
        private val interruptAfter: Int? = null,
        private val onBodyEnd: (() -> Unit)? = null,
    ) : ModelDownloadResponse {

        override val contentLength: Long? = body.size.toLong()

        override fun bodyStream(): InputStream = object : InputStream() {
            private var position = 0
            private var ended = false

            override fun read(): Int {
                val single = ByteArray(1)
                if (read(single, 0, 1) <= 0) {
                    return -1
                }
                return single[0].toInt() and 0xFF
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (interruptAfter != null && position >= interruptAfter) {
                    throw IOException("the connection was reset")
                }
                if (position >= body.size) {
                    if (!ended) {
                        ended = true
                        onBodyEnd?.invoke()
                    }
                    return -1
                }
                var count = minOf(length, body.size - position)
                if (interruptAfter != null) {
                    count = minOf(count, interruptAfter - position)
                }
                System.arraycopy(body, position, buffer, offset, count)
                position += count
                return count
            }
        }

        override fun close() {}
    }

    /**
     * A response whose body never delivers a byte: every read returns zero.
     */
    private class EmptyResponse : ModelDownloadResponse {

        override val statusCode: Int = 200

        override val contentLength: Long? = null

        override val contentRangeStart: Long? = null

        override val totalLength: Long? = null

        override fun bodyStream(): InputStream = object : InputStream() {
            override fun read(): Int = 0

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = 0
        }

        override fun close() {}
    }
}
