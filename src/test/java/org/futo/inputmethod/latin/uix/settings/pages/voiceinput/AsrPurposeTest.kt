/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */
package org.futo.inputmethod.latin.uix.settings.pages.voiceinput

import org.futo.inputmethod.latin.BuildConfig
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.models.ModelPackage
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The screen of the speech recognition only offers the packages whose purpose is
 * the speech.
 *
 * A model of the suggestions cannot be chosen for the speech, and a package of a
 * contradictory purpose is offered nowhere.
 *
 * The tests run on a plain JVM: the packages are built in memory and the storage of
 * the packages is a temporary directory.
 */
class AsrPurposeTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private fun packageOf(
        name: String = "whisper",
        version: Int = 1,
        features: List<String> = listOf("asr_v1"),
        minAppVersion: Int = 1,
        installed: Boolean = true,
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
        installed = installed,
    )

    /** The source of the packages of the speech, with the packages of the test. */
    private fun sourceOf(vararg packages: ModelPackage): DownloaderAsrPackageSource {
        val root: File = temporaryFolder.newFolder("model-packages")
        return DownloaderAsrPackageSource(
            downloader = ModelPackageDownloader(root),
            packages = { packages.toList() },
        )
    }

    // ------------------------------------------------------ the purpose

    @Test
    fun aPackageOfTheSpeechIsOffered() {
        val source = sourceOf(packageOf(features = listOf("asr_v1")))

        val offered = source.installed()

        assertEquals(1, offered.size)
        assertEquals("whisper", offered[0].name)
        assertEquals("whisper@1", offered[0].key)
    }

    @Test
    fun aModelOfTheSuggestionsIsNotOfferedForTheSpeech() {
        val source = sourceOf(packageOf(features = listOf("base_v1")))

        assertTrue(source.installed().isEmpty())
    }

    @Test
    fun aPackageOfAContraversivePurposeIsOfferedNowhere() {
        val source = sourceOf(packageOf(features = listOf("base_v1", "asr_v1")))

        assertTrue(source.installed().isEmpty())
    }

    @Test
    fun aPackageOfAnUndefinedPurposeIsOfferedNowhere() {
        val source = sourceOf(packageOf(features = emptyList()))

        assertTrue(source.installed().isEmpty())
    }

    /**
     * Two packages of different purposes may carry the same name: the purpose tells
     * them apart, the name alone decides nothing.
     */
    @Test
    fun twoPackagesOfTheSameNameAreToldApartByTheirPurpose() {
        val source = sourceOf(
            packageOf(name = "whisper", version = 1, features = listOf("asr_v1")),
            packageOf(name = "whisper", version = 2, features = listOf("base_v1")),
        )

        val offered = source.installed()

        // The package of the speech is the one that is offered, the model of the
        // suggestions of the same name is not.
        assertEquals(1, offered.size)
        assertEquals(1, offered[0].version)
    }

    // ------------------------------------------------------ the version

    @Test
    fun aPackageThatNeedsANewerVersionOfTheApplicationIsNotOffered() {
        val source = sourceOf(packageOf(minAppVersion = BuildConfig.VERSION_CODE + 1))

        assertTrue(source.installed().isEmpty())
    }
}
