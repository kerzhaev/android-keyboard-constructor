/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */
package org.futo.inputmethod.constructor

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.futo.inputmethod.latin.BuildConfig
import org.futo.inputmethod.latin.engine.BuiltInCatalogIndex
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.models.ModelPackage
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.AsrPackageItem
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.DownloaderAsrPackageSource
import org.futo.inputmethod.latin.xlm.InstalledModelResolver
import org.futo.inputmethod.latin.xlm.ModelNotInstalledException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * A package has a purpose: the paths of the product, seen from the outside.
 *
 * The rule of the wave 20 is checked on the paths that the user goes through: the
 * resolver of the models never serves a language with a package of the speech, the
 * screen of the speech never offers a model of the suggestions, and the built-in
 * index of the product keeps every one of its elements.
 *
 * The tests run on a plain JVM: the packages are built in memory and the storage of
 * the packages is a temporary directory.
 */
class ModelPackagePurposeAcceptanceTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private fun packageOf(
        name: String = "whisper",
        version: Int = 1,
        features: List<String> = listOf("asr_v1"),
        minAppVersion: Int = 1,
    ): ModelPackage = ModelPackage(
        manifest = ModelPackageManifest(
            name = name,
            version = version,
            url = "https://example.org/models/" + name + ".gguf",
            sha256 = "0".repeat(64),
            size = 1024L,
            license = "MIT",
            author = "someone",
            languages = listOf("en"),
            features = features,
            tokenizer = "Whisper",
            minAppVersion = minAppVersion,
        ),
        payloadPath = "/tmp/" + name + ".gguf",
        installed = true,
    )

    /**
     * The resolver of the models never serves a language with a package of the
     * speech, even when the stored setting names it.
     */
    @Test
    fun theResolverOfTheProductNeverServesALanguageWithAPackageOfTheSpeech() {
        val root = temporaryFolder.newFolder("model-packages")
        val speech = packageOf(features = listOf("asr_v1"))
        val resolver = InstalledModelResolver(root, listOf(speech))

        val failure = runCatching { resolver.resolve("en", "whisper") }.exceptionOrNull()

        assertTrue("the package of the speech must not be served", failure is ModelNotInstalledException)
    }

    /**
     * The screen of the speech never offers a model of the suggestions.
     */
    @Test
    fun theScreenOfTheSpeechNeverOffersAModelOfTheSuggestions() {
        val root = temporaryFolder.newFolder("model-packages")
        val source = DownloaderAsrPackageSource(
            downloader = ModelPackageDownloader(root),
            packages = { listOf(packageOf(features = listOf("base_v1"))) },
        )

        val offered: List<AsrPackageItem> = source.installed()

        assertTrue(offered.isEmpty())
    }

    /**
     * A package that needs a newer version of the application is never used.
     */
    @Test
    fun aPackageThatNeedsANewerVersionOfTheApplicationIsNeverUsed() {
        val root = temporaryFolder.newFolder("model-packages")
        val source = DownloaderAsrPackageSource(
            downloader = ModelPackageDownloader(root),
            packages = {
                listOf(packageOf(minAppVersion = BuildConfig.VERSION_CODE + 1))
            },
        )

        assertTrue(source.installed().isEmpty())
    }

    /**
     * The built-in index of the product keeps every one of its elements: an element
     * that cannot be parsed is reported, it is never dropped silently.
     */
    @Test
    fun theBuiltInIndexOfTheProductKeepsEveryElement() {
        val file = File(repoRoot(), INDEX_FILE)
        assertTrue("the built-in index of the product is missing: " + INDEX_FILE, file.isFile)
        val json = file.readText()

        val elements = (Json.parseToJsonElement(json) as JsonObject)["packages"] as JsonArray
        val accepted = BuiltInCatalogIndex.manifests(json)

        assertEquals(elements.size, accepted.size)
    }

    /** The root of the repository, the one the sources of the product live in. */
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

    private companion object {

        /** The built-in index of the product: the file that the application reads. */
        const val INDEX_FILE = "java/assets/model-catalog.json"

        /** The file that marks the root of the repository. */
        const val PRODUCT_FILE = "java/src/org/futo/inputmethod/latin/engine/ModelPackageManifest.kt"
    }
}
