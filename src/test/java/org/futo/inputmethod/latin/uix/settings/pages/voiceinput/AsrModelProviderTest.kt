/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.voiceinput

import java.io.File
import java.nio.file.Files
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.asr.AsrRegistry
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.modelPackageManifestToJson
import org.futo.voiceinput.shared.types.ModelFileFile
import org.futo.voiceinput.shared.types.ModelLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tests of the bridge between the choice of the ASR model and the voice input.
 *
 * They run on a plain JVM: the packages are written into a temporary directory and
 * the model of the device is a loader of a file, therefore no Android class is
 * needed here. No test reaches the network.
 */
class AsrModelProviderTest {

    // ------------------------------------------------- the choice of the user

    @Test
    fun theChosenPackageIsTheModelOfTheVoiceInput() {
        val root = tempRoot()
        val key = installPackage(root)
        val registry = AsrRegistry(packages = ModelPackageDownloader(root))
        val deviceModel = deviceModel()

        val model = AsrModelProvider.modelFor(
            snapshot = AsrSettingsSnapshot(localPackageKey = key),
            registry = registry,
            deviceModel = deviceModel,
        )

        // The package that the user chose is the model of the voice input: the loader
        // opens the payload of that package.
        assertNotNull(model)
        assertNotSame(deviceModel, model)
        assertTrue("the model must be the payload of the package", model is ModelFileFile)
        val payload = File(root, key).resolve(PAYLOAD_NAME)
        assertEquals(payload.absolutePath, (model as ModelFileFile).file.absolutePath)
    }

    @Test
    fun withoutAChoiceTheModelOfTheDeviceIsUsed() {
        val root = tempRoot()
        val registry = AsrRegistry(packages = ModelPackageDownloader(root))
        val deviceModel = deviceModel()

        val model = AsrModelProvider.modelFor(
            snapshot = AsrSettingsSnapshot(),
            registry = registry,
            deviceModel = deviceModel,
        )

        // Nothing was chosen: the behaviour is exactly the one of before the choice
        // of the model existed, the model of the device is used.
        assertSame(deviceModel, model)
    }

    @Test
    fun aPackageThatIsNotInstalledFallsBackToTheModelOfTheDevice() {
        val root = tempRoot()
        // The payload of the package is missing: the package is not installed.
        val key = installPackage(root, withPayload = false)
        val registry = AsrRegistry(packages = ModelPackageDownloader(root))
        val deviceModel = deviceModel()

        val model = AsrModelProvider.modelFor(
            snapshot = AsrSettingsSnapshot(localPackageKey = key),
            registry = registry,
            deviceModel = deviceModel,
        )

        assertSame(deviceModel, model)
    }

    @Test
    fun theServerModeDoesNotChangeTheModelOfTheVoiceInput() {
        val root = tempRoot()
        val key = installPackage(root)
        val registry = AsrRegistry(packages = ModelPackageDownloader(root))
        val deviceModel = deviceModel()

        val model = AsrModelProvider.modelFor(
            snapshot = AsrSettingsSnapshot(mode = "server", localPackageKey = key),
            registry = registry,
            deviceModel = deviceModel,
        )

        // The recognition on a server of the user is not connected yet: the speech is
        // recognized on the device, therefore the model of the device that the user
        // chose is used and the server of the user is never asked.
        assertNotNull(model)
        assertTrue(model is ModelFileFile)
        val payload = File(root, key).resolve(PAYLOAD_NAME)
        assertEquals(payload.absolutePath, (model as ModelFileFile).file.absolutePath)
    }

    @Test
    fun withoutAModelAtAllThereIsNoModel() {
        val registry = AsrRegistry(packages = ModelPackageDownloader(tempRoot()))

        val model = AsrModelProvider.modelFor(
            snapshot = AsrSettingsSnapshot(),
            registry = registry,
            deviceModel = null,
        )

        assertEquals(null, model)
    }

    // ----------------------------------------------------------------- helpers

    /**
     * The model of the device: the file of the built in model of the keyboard.
     */
    private fun deviceModel(): ModelLoader {
        val file = File(tempRoot(), "built-in.bin")
        file.writeText("the built in model", Charsets.UTF_8)
        return ModelFileFile(R.string.settings_external_model_name, file)
    }

    /**
     * Writes an ASR package into the storage of the packages.
     *
     * The layout is the one of the downloader: a directory per package, the manifest
     * and the payload in it.
     */
    private fun installPackage(root: File, withPayload: Boolean = true): String {
        val manifest = ModelPackageManifest(
            name = PACKAGE_NAME,
            version = 1,
            url = PACKAGE_URL,
            sha256 = SHA256,
            size = 1024L,
            license = "MIT",
            author = "someone",
            languages = listOf("en"),
            features = listOf("asr_v1"),
            tokenizer = "none",
        )
        val key = PACKAGE_NAME + "@" + manifest.version
        val dir = File(root, key)
        dir.mkdirs()
        File(dir, "manifest.json").writeText(
            modelPackageManifestToJson(manifest).toString(),
            Charsets.UTF_8,
        )
        if (withPayload) {
            File(dir, PAYLOAD_NAME).writeText("the payload of the package", Charsets.UTF_8)
        }
        return key
    }

    private fun tempRoot(): File {
        val root = Files.createTempDirectory("asr-model-provider-test").toFile()
        root.deleteOnExit()
        return root
    }

    private companion object {
        private const val SHA256 =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        private const val PACKAGE_NAME = "asr-en"
        private const val PACKAGE_URL = "https://example.org/models/asr-en.bin"
        private const val PAYLOAD_NAME = "asr-en.bin"
    }
}
