/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */
package org.futo.inputmethod.latin.xlm

import org.futo.inputmethod.latin.BuildConfig
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.models.ModelPackage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The resolver of the models refuses a package that may not serve a language.
 *
 * The resolver answers which package serves a language: it never returns a package
 * whose purpose is not the language model of the keyboard, even when the stored
 * setting names such a package, and it never returns a package that needs a newer
 * version of the application.
 *
 * The tests run on a plain JVM: the packages are built in memory and the payload
 * files live in a temporary directory.
 */
class ModelPurposeResolverTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var storageRoot: File
    private lateinit var modelDirectory: File

    @Before
    fun setUp() {
        storageRoot = temporaryFolder.newFolder("model-packages")
        modelDirectory = temporaryFolder.newFolder("transformer-models")
    }

    /** A payload file of a package, inside the storage of the packages. */
    private fun payloadOf(name: String, version: Int): File =
        File(storageRoot, name + "@" + version + ".gguf").apply { writeBytes(byteArrayOf(1, 2, 3)) }

    private fun packageOf(
        name: String = "ml4_q6_k-en",
        version: Int = 1,
        features: List<String> = listOf("base_v1"),
        languages: List<String> = listOf("en"),
        minAppVersion: Int = 1,
        installed: Boolean = true,
    ): ModelPackage {
        val payload = payloadOf(name, version)
        return ModelPackage(
            manifest = ModelPackageManifest(
                name = name,
                version = version,
                url = "https://example.org/models/" + name + ".gguf",
                sha256 = "0".repeat(64),
                size = 1024L,
                license = "MIT",
                author = "someone",
                languages = languages,
                features = features,
                tokenizer = "SentencePiece",
                minAppVersion = minAppVersion,
            ),
            payloadPath = payload.absolutePath,
            installed = installed,
        )
    }

    // ------------------------------------------- the purpose of the package

    /**
     * The resolver never returns a package of the speech.
     */
    @Test
    fun theResolverNeverReturnsAPackageOfTheSpeech() {
        val speech = packageOf(name = "whisper", features = listOf("asr_v1"))
        val resolver = InstalledModelResolver(storageRoot, listOf(speech))

        val failure = runCatching { resolver.resolve("en", "whisper") }.exceptionOrNull()

        assertTrue("the package of the speech must not be served", failure is ModelNotInstalledException)
        assertTrue(failure!!.message!!.contains("not a package of the language model of the keyboard"))
    }

    /**
     * A stored setting that names a package of the speech does not make the resolver
     * return that package, and the language of the setting still works with the
     * built-in model.
     */
    @Test
    fun aStoredSettingThatNamesAPackageOfTheSpeechDoesNotBreakTheLanguage() {
        val builtIn = File(modelDirectory, "whisper.gguf").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val speech = packageOf(name = "whisper", features = listOf("asr_v1"))

        val resolved = ModelOptionsResolver.resolve(
            values = setOf("en:whisper"),
            modelDirectory = modelDirectory,
            storageRoot = storageRoot,
            installedPackages = { listOf(speech) },
        )

        assertNotNull("the language must still work", resolved["en"])
        assertEquals(
            "the built-in model must serve the language",
            builtIn.absolutePath,
            resolved["en"]!!.file.absolutePath,
        )
    }

    @Test
    fun theCandidatesOfALanguageAreOnlyThePackagesOfTheLanguageModel() {
        val speech = packageOf(name = "whisper", features = listOf("asr_v1"))
        val keyboard = packageOf(name = "ml4_q6_k-en", features = listOf("base_v1"))
        val resolver = InstalledModelResolver(storageRoot, listOf(speech, keyboard))

        assertEquals(
            listOf("ml4_q6_k-en"),
            resolver.candidates("en").map { it.manifest.name },
        )
    }

    /**
     * Two packages of different purposes may carry the same name: the purpose tells
     * them apart, the name alone decides nothing.
     */
    @Test
    fun twoPackagesOfTheSameNameAreToldApartByTheirPurpose() {
        val speech = packageOf(name = "whisper", version = 1, features = listOf("asr_v1"))
        val keyboard = packageOf(name = "whisper", version = 2, features = listOf("base_v1"))
        val resolver = InstalledModelResolver(storageRoot, listOf(speech, keyboard))

        val file = resolver.resolve("en", "whisper")

        assertEquals(keyboard.payloadPath, file.absolutePath)
    }

    // ------------------------------------------------------ the version

    @Test
    fun aPackageThatNeedsANewerVersionOfTheApplicationIsNotReturned() {
        val manifest = packageOf(minAppVersion = BuildConfig.VERSION_CODE + 1)
        val resolver = InstalledModelResolver(storageRoot, listOf(manifest))

        val failure = runCatching { resolver.resolve("en", "ml4_q6_k-en") }.exceptionOrNull()

        assertTrue("the package must not be served", failure is ModelNotInstalledException)
        assertTrue(failure!!.message!!.contains("newer version of the application"))
        assertTrue(resolver.candidates("en").isEmpty())
    }
}
