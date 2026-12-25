/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.voicepostprocess

import java.io.File
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.models.ModelPackage
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.ModelPackageLogger
import org.futo.inputmethod.latin.engine.models.ModelPackageValidator
import org.futo.inputmethod.latin.engine.voicepostprocess.VoicePostProcessPolicy.REASON_LOCAL_FILE_MISSING
import org.futo.inputmethod.latin.engine.voicepostprocess.VoicePostProcessPolicy.REASON_LOCAL_FILE_OUTSIDE
import org.futo.inputmethod.latin.engine.voicepostprocess.VoicePostProcessPolicy.REASON_LOCAL_MODEL_NOT_INSTALLED
import org.futo.inputmethod.latin.engine.voicepostprocess.VoicePostProcessPolicy.REASON_LOCAL_PACKAGE_NEEDS_NEWER_APP
import org.futo.inputmethod.latin.engine.voicepostprocess.VoicePostProcessPolicy.REASON_LOCAL_PACKAGE_NOT_INSTALLED
import org.futo.inputmethod.latin.engine.voicepostprocess.VoicePostProcessPolicy.REASON_LOCAL_PACKAGE_WRONG_FEATURE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Where the instruct model of the device is found: the packages of the
 * constructor and the files the user imported.
 */
class PackageOrImportedModelSourceTest {

    @get:Rule
    val folder = TemporaryFolder()

    private var importedDirectories = 0
    private var packageDirectories = 0

    private fun manifest(name: String = "tiny-chat", version: Int = 1, features: List<String> = listOf(VOICE_POST_PROCESS_FEATURE), minAppVersion: Int = 1) =
        ModelPackageManifest(
            name = name,
            version = version,
            url = "https://example.invalid/$name.gguf",
            sha256 = "0".repeat(64),
            size = 1000,
            license = "Apache-2.0",
            author = "someone",
            languages = listOf("en", "ru"),
            features = features,
            tokenizer = "SentencePiece",
            minAppVersion = minAppVersion,
        )

    private fun importedDirectory(): File = folder.newFolder("imported-" + importedDirectories++)

    private fun source(packages: List<ModelPackage>, imported: File = importedDirectory()) =
        PackageOrImportedModelSource(
            downloader = ModelPackageDownloader(folder.newFolder("packages-" + packageDirectories++), logger = ModelPackageLogger.NONE),
            packages = { packages },
            appVersionCode = 100,
            importedDirectory = imported,
        )

    private fun payload(): File = GgufTestFiles.acceptedModel(File(folder.root, "payload-${System.nanoTime()}.gguf"))

    @Test
    fun nothingChosenMeansNoModel() {
        val lookup = source(emptyList()).lookup("  ")
        assertEquals(LocalInstructModel.Missing(REASON_LOCAL_MODEL_NOT_INSTALLED), lookup)
    }

    @Test
    fun anInstalledPackageOfThePurposeIsAModel() {
        val payload = payload()
        val pkg = ModelPackage(manifest(), payload.absolutePath, installed = true)
        val lookup = source(listOf(pkg)).lookup("tiny-chat@1")
        assertEquals(LocalInstructModel.Installed(payload.absolutePath, payload.length()), lookup)
    }

    @Test
    fun aPackageThatIsNotInstalledAnyMoreIsMissing() {
        assertEquals(
            LocalInstructModel.Missing(REASON_LOCAL_PACKAGE_NOT_INSTALLED),
            source(emptyList()).lookup("tiny-chat@1"),
        )
        assertEquals(
            LocalInstructModel.Missing(REASON_LOCAL_PACKAGE_NOT_INSTALLED),
            source(listOf(ModelPackage(manifest(), "/nowhere/x.gguf", installed = false))).lookup("tiny-chat@1"),
        )
    }

    @Test
    fun aPackageOfAnotherPurposeIsNotAModel() {
        val pkg = ModelPackage(manifest(features = listOf("base_v1")), payload().absolutePath, installed = true)
        assertEquals(
            LocalInstructModel.Missing(REASON_LOCAL_PACKAGE_WRONG_FEATURE),
            source(listOf(pkg)).lookup("tiny-chat@1"),
        )
    }

    @Test
    fun aPackageThatNeedsANewerApplicationIsMissing() {
        val pkg = ModelPackage(manifest(minAppVersion = 101), payload().absolutePath, installed = true)
        assertEquals(
            LocalInstructModel.Missing(REASON_LOCAL_PACKAGE_NEEDS_NEWER_APP),
            source(listOf(pkg)).lookup("tiny-chat@1"),
        )
    }

    @Test
    fun anImportedFileInsideTheDirectoryIsAModel() {
        val imported = importedDirectory()
        val file = GgufTestFiles.acceptedModel(File(imported, "my-model.gguf"))
        val lookup = source(emptyList(), imported).lookup(file.absolutePath)
        assertEquals(LocalInstructModel.Installed(file.absolutePath, file.length()), lookup)
    }

    @Test
    fun anImportedFileThatIsNotThereIsMissing() {
        val imported = importedDirectory()
        assertEquals(
            LocalInstructModel.Missing(REASON_LOCAL_FILE_MISSING),
            source(emptyList(), imported).lookup(File(imported, "gone.gguf").absolutePath),
        )
    }

    @Test
    fun aPathOutsideTheDirectoryIsNeverFollowed() {
        val outside = payload()
        assertEquals(
            LocalInstructModel.Missing(REASON_LOCAL_FILE_OUTSIDE),
            source(emptyList(), importedDirectory()).lookup(outside.absolutePath),
        )
        // A path that climbs out of the directory is outside as well.
        assertEquals(
            LocalInstructModel.Missing(REASON_LOCAL_FILE_OUTSIDE),
            source(emptyList(), importedDirectory()).lookup("../" + outside.name),
        )
    }

    @Test
    fun theFeatureOfTheVoicePostProcessingIsAKnownFeatureOfAPackage() {
        // A manifest that declares the feature passes the validator of the packages.
        val json = """{"name":"tiny-chat","version":1,"url":"https://example.invalid/tiny-chat.gguf",""" +
            """"sha256":"${"0".repeat(64)}","size":1000,"license":"Apache-2.0","author":"someone",""" +
            """"languages":["en"],"features":["voice_postprocess_v1"],"tokenizer":"SentencePiece"}"""
        val validation = ModelPackageValidator.parseAndValidate(json)
        assertTrue(validation.errors.toString(), validation is org.futo.inputmethod.latin.engine.models.ModelPackageValidation.Valid)
    }
}
