/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.constructor

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.futo.inputmethod.latin.engine.BuiltInCatalogIndex
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.models.ModelDownloadRequest
import org.futo.inputmethod.latin.engine.models.ModelDownloadResponse
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloadResult
import org.futo.inputmethod.latin.engine.models.ModelPackageTransport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * The built-in index of the model packages and the device check.
 *
 * A model goes into the built-in index only after EVERY check of the contract, and two of
 * those checks need a device: the model performs its function on the device, and the removal
 * of the model does not break the keyboard.
 *
 * ONE candidate of the wave 21 passed the device check: the model of the suggestions
 * `daen-xbu-q6_k` was installed on the device of the owner, it performed its function
 * there, and its removal did not break the keyboard. The built-in index of the product
 * therefore holds that model, and these tests prove it:
 *
 *  - the index of the product passes the strict check of the checker;
 *  - the number of the elements of the file is the number of the elements that the checker
 *    accepted: nothing is dropped silently;
 *  - the index holds every model that passed the device check, and nothing else;
 *  - the element of a verified model carries the data of the publisher: the address, the
 *    checksum and the size of the real file, the license and the author of the artifact;
 *  - the index declares no model that was not verified on a device, and no model whose
 *    license forbids the commercial use.
 *
 * The list of the candidates is REFRESHED by the task that verifies a candidate on a device:
 * the flag of the candidate is flipped and the element is written into the index. A model
 * that is added to the index without that refresh makes these tests fail, which is the point:
 * the product must not declare a model that was never verified.
 *
 * The two mutations of the card are the tests at the end of the file:
 *
 *  - the loss of ONE element of a COPY of the index is reported;
 *  - a manifest whose sha256 is NOT the sha256 of the file it names is reported.
 */
class ModelCatalogDeviceVerifiedIndexTest {

    private companion object {
        /** The built-in index of the product: the file that the application reads. */
        const val INDEX_FILE = "java/assets/model-catalog.json"

        /** The file that marks the root of the repository. */
        const val PRODUCT_FILE = "java/src/org/futo/inputmethod/latin/engine/ModelPackageManifest.kt"

        /** The name of the model of the fixture. */
        const val NAME = "ggml-tiny.en"

        /** The version of the model of the fixture. */
        const val VERSION = 1

        /** The source of the model of the fixture: HTTPS, pinned to a commit of the publisher. */
        const val URL =
            "https://huggingface.co/ggerganov/whisper.cpp/resolve/" +
                "5359861c739e955e79d9a303bcbc70fb988958b1/ggml-tiny.en.bin"

        /** The license of the model of the fixture. */
        const val LICENSE = "MIT"

        /** The author of the model of the fixture. */
        const val AUTHOR = "Georgi Gerganov (ggml / whisper.cpp)"

        /** The bytes of the file of the fixture: the payload that the server serves. */
        val PAYLOAD: ByteArray = ByteArray(4096) { ((it * 31) % 251).toByte() }
    }

    /**
     * A candidate of the wave 21: a model that the owner wants in the catalog.
     *
     * @property name the name of the model.
     * @property deviceCheckDone true when the model passed the device check: it performs its
     *   function on the device, and its removal does not break the keyboard.
     * @property commercialUseAllowed false when the license of the artifact forbids the
     *   commercial use. Such a model NEVER goes into the built-in index.
     */
    private class Candidate(
        val name: String,
        val deviceCheckDone: Boolean,
        val commercialUseAllowed: Boolean,
    )

    /**
     * The candidates of the wave 21 and the state of their checks.
     *
     * ONE of them passed the device check: `daen-xbu-q6_k` was installed on the device of
     * the owner, it performed its function there, and its removal did not break the
     * keyboard. One of them may NEVER go into the index because the license of its artifact
     * forbids the commercial use.
     */
    private val CANDIDATES = listOf(
        Candidate("ggml-tiny.en", deviceCheckDone = false, commercialUseAllowed = true),
        Candidate("ggml-tiny", deviceCheckDone = false, commercialUseAllowed = true),
        Candidate("daen-xbu-q6_k", deviceCheckDone = true, commercialUseAllowed = true),
        Candidate("nl-Q6_K", deviceCheckDone = false, commercialUseAllowed = false),
    )

    /**
     * The model that passed the device check: the manifest of the publisher.
     *
     * The data is the data of the artifact: the address is the HTTPS address of the
     * publisher, the checksum and the size are the checksum and the size of the real file,
     * the license and the author are named by the publisher.
     */
    private val VERIFIED_MODEL = ModelPackageManifest(
        name = "daen-xbu-q6_k",
        version = 1,
        url = "https://huggingface.co/MrBob1337/keyboard-lm-daen/resolve/" +
            "0bc4e92782575cdb324328c523a6649a7615ece4/daen-xbu-q6_k.gguf",
        sha256 = "47b3a97a80ab96df2c7148b8bb155f471d0fe74bffed392c0c4ea220d36ea5f8",
        size = 54763904L,
        license = "CC-BY-SA-4.0",
        author = "MrBob1337",
        languages = listOf("da", "en"),
        features = listOf("base_v1", "xbu_char_autocorrect_v1", "char_embed_mixing_v1"),
        tokenizer = "SentencePiece",
        baseModel = null,
        adapter = null,
        minAppVersion = 1,
    )

    private lateinit var root: File

    @Before
    fun setUp() {
        root = File(System.getProperty("java.io.tmpdir"), "kb-catalog-device-test-" + System.nanoTime())
        root.mkdirs()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    // ===================================================================================
    // The index of the product: the file itself is the proof.
    // ===================================================================================

    @Test
    fun theBuiltInIndexOfTheProductPassesTheStrictCheck() {
        val errors = BuiltInCatalogIndex.check(indexOfTheProduct())

        assertTrue(
            "the built-in index of the product is broken: " + errors.joinToString("; "),
            errors.isEmpty(),
        )
    }

    @Test
    fun theBuiltInIndexOfTheProductHoldsEveryModelThatPassedTheDeviceCheckAndNothingElse() {
        val verified = CANDIDATES.filter { it.deviceCheckDone }.map { it.name }.sorted()
        val declared = BuiltInCatalogIndex.manifests(indexOfTheProduct()).map { it.name }.sorted()

        assertEquals(
            "the built-in index must hold every model that passed the device check, " +
                "and nothing else",
            verified,
            declared,
        )
    }

    @Test
    fun theVerifiedModelIsDeclaredWithTheDataOfItsPublisher() {
        val declared = BuiltInCatalogIndex.manifests(indexOfTheProduct())
        val element = declared.firstOrNull {
            it.name == VERIFIED_MODEL.name && it.version == VERIFIED_MODEL.version
        }

        assertTrue(
            "the model that passed the device check is missing from the built-in index",
            element != null,
        )

        assertEquals(
            "the address of the element must be the address of the publisher",
            VERIFIED_MODEL.url,
            element!!.url,
        )
        assertEquals(
            "the checksum of the element must be the checksum of the real file",
            VERIFIED_MODEL.sha256,
            element.sha256,
        )
        assertEquals(
            "the size of the element must be the size of the real file",
            VERIFIED_MODEL.size,
            element.size,
        )
        assertEquals(
            "the license of the element must be the license of the artifact",
            VERIFIED_MODEL.license,
            element.license,
        )
        assertEquals(
            "the author of the element must be the author of the artifact",
            VERIFIED_MODEL.author,
            element.author,
        )
        assertEquals(
            "the languages of the element must be the languages of the file",
            VERIFIED_MODEL.languages,
            element.languages,
        )
        assertEquals(
            "the features of the element must be the features of the file",
            VERIFIED_MODEL.features,
            element.features,
        )
        assertEquals(
            "the tokenizer of the element must be the tokenizer of the file",
            VERIFIED_MODEL.tokenizer,
            element.tokenizer,
        )
    }

    @Test
    fun theNumberOfTheElementsOfTheFileIsTheNumberOfTheAcceptedElements() {
        val json = indexOfTheProduct()

        val elements = (Json.parseToJsonElement(json) as JsonObject)["packages"] as JsonArray
        val accepted = BuiltInCatalogIndex.manifests(json)

        assertEquals(elements.size, accepted.size)
    }

    @Test
    fun theIndexDeclaresNoModelThatWasNotVerifiedOnADevice() {
        val declared = BuiltInCatalogIndex.manifests(indexOfTheProduct()).map { it.name }

        for (candidate in CANDIDATES) {
            if (!candidate.deviceCheckDone) {
                assertTrue(
                    "the built-in index declares the model '" + candidate.name +
                        "', but it did not pass the device check",
                    !declared.contains(candidate.name),
                )
            }
        }
    }

    @Test
    fun theIndexDeclaresNoModelWhoseLicenseForbidsTheCommercialUse() {
        val declared = BuiltInCatalogIndex.manifests(indexOfTheProduct()).map { it.name }

        for (candidate in CANDIDATES) {
            if (!candidate.commercialUseAllowed) {
                assertTrue(
                    "the built-in index declares the model '" + candidate.name +
                        "', but the license of its artifact forbids the commercial use",
                    !declared.contains(candidate.name),
                )
            }
        }
    }

    // ===================================================================================
    // The witness of the index: it holds every verified model, and nothing else.
    // ===================================================================================

    @Test
    fun theLossOfAnElementOfTheIndexIsReported() {
        // The copy of the file of the product, in the state in which one model was verified
        // on a device. The file of the product is NOT touched.
        val copy = copyOfTheIndexOfTheProduct(listOf(element()))
        val verified = listOf(manifest())

        // The mutation: ONE element is deleted from the copy of the index.
        val mutated = JsonObject(
            mapOf("packages" to JsonArray(packagesOf(copy).dropLast(1)))
        ).toString()

        val errors = errorsOfTheIndex(mutated, verified)

        assertTrue(
            "the loss of an element of the index was not reported: " + errors.joinToString("; "),
            errors.any { it.contains(NAME + "@" + VERSION) && it.contains("missing") },
        )
    }

    @Test
    fun aModelThatWasNotVerifiedIsReportedWhenItIsDeclared() {
        val copy = copyOfTheIndexOfTheProduct(listOf(element()))

        val errors = errorsOfTheIndex(copy.toString(), emptyList())

        assertTrue(
            "the model that was not verified was not reported: " + errors.joinToString("; "),
            errors.any { it.contains(NAME + "@" + VERSION) && it.contains("not verified") },
        )
    }

    // ===================================================================================
    // The checksum of a manifest: the sha256 of the file, not the sha256 of the manifest.
    // ===================================================================================

    @Test
    fun aManifestWithABrokenChecksumIsReportedByTheCheckerOfTheIndex() {
        val copy = copyOfTheIndexOfTheProduct(listOf(element(sha256 = "abc123")))

        val errors = BuiltInCatalogIndex.check(copy.toString())

        assertTrue(
            "the broken checksum was not reported: " + errors.joinToString("; "),
            errors.any { it.contains("sha256") },
        )
    }

    @Test
    fun aManifestWhoseChecksumIsNotTheChecksumOfTheFileIsNotInstalled() = runBlocking {
        val wrong = "0".repeat(64)
        val downloader = ModelPackageDownloader(root, FakeTransport(PAYLOAD))

        // The manifest names a checksum that is NOT the checksum of the file it points at.
        val result = downloader.download(manifest(sha256 = wrong))

        assertFalse("the package must not be installed", result.isSuccess)
        val failure = result as ModelPackageDownloadResult.Failed
        assertEquals(ModelPackageDownloadResult.Reason.CHECKSUM_MISMATCH, failure.reason)
        assertTrue(
            "the failure must name the checksum: " + failure.message,
            failure.message.contains("sha256") || failure.message.contains("checksum"),
        )
        assertTrue("nothing may be installed", downloader.installedPackages().isEmpty())
        assertFalse(
            "no payload may be installed",
            File(downloader.packageDir(manifest()), "ggml-tiny.en.bin").exists(),
        )
    }

    @Test
    fun aManifestWhoseChecksumIsTheChecksumOfTheFileIsInstalled() = runBlocking {
        val downloader = ModelPackageDownloader(root, FakeTransport(PAYLOAD))

        // The control of the test above: the manifest names the checksum of the file.
        val result = downloader.download(manifest())

        assertTrue("the package must be installed", result.isSuccess)
        assertEquals(1, downloader.installedPackages().size)
    }

    // ===================================================================================
    // The helpers of the test.
    // ===================================================================================

    /**
     * The root of the repository, the one the sources of the product live in.
     */
    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, PRODUCT_FILE).isFile) {
                return dir
            }
            dir = dir.parentFile
        }
        throw AssertionError("the root of the repository was not found")
    }

    /**
     * The built-in index of the product: the file that the application reads.
     */
    private fun indexOfTheProduct(): String {
        val file = File(repoRoot(), INDEX_FILE)
        assertTrue("the built-in index of the product is missing: " + INDEX_FILE, file.isFile)
        return file.readText()
    }

    /**
     * A COPY of the built-in index of the product, with the given elements added to it.
     *
     * The file of the product is read and never written.
     */
    private fun copyOfTheIndexOfTheProduct(elements: List<Map<String, JsonElement>>): JsonObject {
        val document = Json.parseToJsonElement(indexOfTheProduct()) as JsonObject
        val packages = packagesOf(document)
        return JsonObject(
            mapOf(
                "packages" to JsonArray(
                    packages.toList() + elements.map { element -> JsonObject(element) }
                )
            )
        )
    }

    /**
     * The elements of an index document.
     */
    private fun packagesOf(document: JsonObject): JsonArray =
        document["packages"] as JsonArray

    /**
     * The witness of the built-in index: the index must hold every model that passed the
     * device check, and it must hold nothing else.
     *
     * The list of the errors is empty when the index speaks the truth. A model that is
     * missing from the index is reported, and so is a model that was not verified.
     */
    private fun errorsOfTheIndex(
        index: String,
        verified: List<ModelPackageManifest>,
    ): List<String> {
        val errors = mutableListOf<String>()
        val manifests = BuiltInCatalogIndex.manifests(index)
        for (manifest in verified) {
            val key = manifest.name + "@" + manifest.version
            if (manifests.none { it.name == manifest.name && it.version == manifest.version }) {
                errors += "the model '" + key + "' is missing from the built-in index"
            }
        }
        for (manifest in manifests) {
            val key = manifest.name + "@" + manifest.version
            if (verified.none { it.name == manifest.name && it.version == manifest.version }) {
                errors += "the built-in index declares the model '" + key +
                    "' that was not verified on a device"
            }
        }
        return errors
    }

    /**
     * The sha256 of the bytes of a file.
     */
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

    /**
     * The manifest of the model of the fixture.
     */
    private fun manifest(sha256: String = sha256Of(PAYLOAD)): ModelPackageManifest =
        ModelPackageManifest(
            name = NAME,
            version = VERSION,
            url = URL,
            sha256 = sha256,
            size = PAYLOAD.size.toLong(),
            license = LICENSE,
            author = AUTHOR,
            languages = listOf("en"),
            features = listOf("asr_v1"),
            tokenizer = "whisper-bpe",
            baseModel = null,
            adapter = null,
            minAppVersion = 1,
        )

    /**
     * The element of the index that describes the model of the fixture.
     */
    private fun element(
        name: String = NAME,
        version: Int = VERSION,
        sha256: String = sha256Of(PAYLOAD),
    ): Map<String, JsonElement> = linkedMapOf(
        "name" to JsonPrimitive(name),
        "version" to JsonPrimitive(version),
        "url" to JsonPrimitive(URL),
        "sha256" to JsonPrimitive(sha256),
        "size" to JsonPrimitive(PAYLOAD.size.toLong()),
        "license" to JsonPrimitive(LICENSE),
        "author" to JsonPrimitive(AUTHOR),
        "languages" to JsonArray(listOf(JsonPrimitive("en"))),
        "features" to JsonArray(listOf(JsonPrimitive("asr_v1"))),
        "tokenizer" to JsonPrimitive("whisper-bpe"),
        "base_model" to JsonPrimitive(null as String?),
        "adapter" to JsonPrimitive(null as String?),
        "min_app_version" to JsonPrimitive(1),
    )

    /**
     * The transport that serves the bytes of the file of the fixture.
     */
    private class FakeTransport(private val payload: ByteArray) : ModelPackageTransport {
        override fun open(request: ModelDownloadRequest): ModelDownloadResponse =
            object : ModelDownloadResponse {
                override val statusCode: Int = 200
                override val contentLength: Long? = payload.size.toLong()
                override val contentRangeStart: Long? = null
                override val totalLength: Long? = payload.size.toLong()
                override fun bodyStream(): InputStream = ByteArrayInputStream(payload)
                override fun close() {}
            }
    }
}
