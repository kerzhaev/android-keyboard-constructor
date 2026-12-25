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
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.engine.models.GgufMetadataGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The engine of the instruct model of the device, with a fake generator: no
 * test needs the native library, and no test reads the source of the
 * implementation. The files are the ones the test writes itself.
 */
class LocalLlmVoiceCleanerTest {

    @get:Rule
    val folder = TemporaryFolder()

    /** The generator of the test: it answers what it is told and remembers what it was asked. */
    private class FakeGenerator(private val answer: () -> LocalInstructAnswer) : LocalInstructGenerator {
        var calls = 0
        var lastPath: String? = null
        var lastSystem: String? = null
        var lastUser: String? = null
        var lastMaxTokens = 0
        var lastTimeoutMs = 0
        var releases = 0

        override fun generate(
            modelPath: String,
            systemPrompt: String,
            userText: String,
            maxTokens: Int,
            timeoutMs: Int,
        ): LocalInstructAnswer {
            calls += 1
            lastPath = modelPath
            lastSystem = systemPrompt
            lastUser = userText
            lastMaxTokens = maxTokens
            lastTimeoutMs = timeoutMs
            return answer()
        }

        override fun release() {
            releases += 1
        }
    }

    /** An installed model whose file does not exist. */
    private val ghost = LocalInstructModel.Installed("/nowhere/ghost.gguf", 1000L)

    private fun acceptedModel(): Pair<File, LocalInstructModel.Installed> {
        val file = GgufTestFiles.acceptedModel(File(folder.root, "tiny.gguf"))
        return file to LocalInstructModel.Installed(file.absolutePath, file.length())
    }

    // ------------------------------------------------------------------ the model that is not there

    @Test
    fun noChosenModelIsAFallbackAndTheGeneratorIsNotCalled() = runBlocking {
        val generator = FakeGenerator { LocalInstructAnswer.Text("x") }
        val cleaner = LocalLlmVoiceCleaner(LocalInstructModel.Missing("local_model_not_installed"), generator)

        val outcome = cleaner.clean("привет", "", 8000)

        assertEquals(VoiceCleanOutcome.Fallback("local_model_not_installed"), outcome)
        assertEquals(0, generator.calls)
    }

    @Test
    fun aFileThatIsNotThereIsAFallback() = runBlocking {
        val generator = FakeGenerator { LocalInstructAnswer.Text("x") }
        val cleaner = LocalLlmVoiceCleaner(ghost, generator)

        val outcome = cleaner.clean("привет", "", 8000)

        assertEquals(VoiceCleanOutcome.Fallback("local_file_missing"), outcome)
        assertEquals(0, generator.calls)
    }

    // ------------------------------------------------------------------ the size

    @Test
    fun aModelTooBigForTheDeviceIsRefusedBeforeItIsLoaded() = runBlocking {
        val (file, model) = acceptedModel()
        val generator = FakeGenerator { LocalInstructAnswer.Text("x") }
        val cleaner = LocalLlmVoiceCleaner(model, generator, maxModelBytes = file.length() - 1)

        val outcome = cleaner.clean("привет", "", 8000)

        assertEquals(VoiceCleanOutcome.Fallback("local_model_too_large"), outcome)
        assertEquals(0, generator.calls)
    }

    // ------------------------------------------------------------------ the guard of the header

    @Test
    fun aFileTheGuardRefusesNeverReachesTheGenerator() = runBlocking {
        val file = GgufTestFiles.refusedFile(File(folder.root, "broken.gguf"))
        val generator = FakeGenerator { LocalInstructAnswer.Text("x") }
        val cleaner = LocalLlmVoiceCleaner(
            LocalInstructModel.Installed(file.absolutePath, file.length()),
            generator,
        )

        val outcome = cleaner.clean("привет", "", 8000)

        val fallback = outcome as VoiceCleanOutcome.Fallback
        assertTrue(fallback.reason, fallback.reason.startsWith("local_model_refused: "))
        // The reason is the one of the guard: it names the magic.
        assertTrue(fallback.reason, fallback.reason.contains("GGUF"))
        assertEquals(0, generator.calls)
    }

    @Test
    fun theDefaultGuardIsTheGuardOfTheInstructModel() {
        // The guard of the instruct model builds on the guard of the metadata of
        // the tree, which the test reaches directly: both accept the file of the test.
        val (file, _) = acceptedModel()
        assertEquals(GgufMetadataGuard.Result.Valid, GgufMetadataGuard.validate(file))
        assertEquals(VoicePostProcessModelGuard.Result.Valid, VoicePostProcessModelGuard.validate(file))
    }

    @Test
    fun aModelTheEngineWouldStopTheProcessOnIsRefusedByTheDefaultGuard() = runBlocking {
        // The header of the format is well formed; the rope scaling is one the
        // engine does not know, and it stops the process on it.
        val file = GgufTestFiles.acceptedModel(
            File(folder.root, "llama3.gguf"),
            GgufTestFiles.keysOf(GgufTestFiles.LLAMA_KEYS, "llama.rope.scaling.type" to GgufValue.Str("llama3")),
        )
        val generator = FakeGenerator { LocalInstructAnswer.Text("x") }
        val cleaner = LocalLlmVoiceCleaner(LocalInstructModel.Installed(file.absolutePath, file.length()), generator)

        val outcome = cleaner.clean("привет", "", 8000)

        val fallback = outcome as VoiceCleanOutcome.Fallback
        assertTrue(fallback.reason, fallback.reason.startsWith("local_model_refused: the key llama.rope.scaling.type says 'llama3'"))
        assertEquals(0, generator.calls)
    }

    @Test
    fun aModelOfAnotherArchitectureIsRefusedBeforeTheEngineSeesIt() = runBlocking {
        val file = GgufTestFiles.acceptedModel(
            File(folder.root, "qwen.gguf"),
            GgufTestFiles.keysOf(GgufTestFiles.LLAMA_KEYS, "general.architecture" to GgufValue.Str("qwen2")),
        )
        val generator = FakeGenerator { LocalInstructAnswer.Text("x") }
        val cleaner = LocalLlmVoiceCleaner(LocalInstructModel.Installed(file.absolutePath, file.length()), generator)

        val outcome = cleaner.clean("привет", "", 8000)

        val fallback = outcome as VoiceCleanOutcome.Fallback
        assertTrue(fallback.reason, fallback.reason.startsWith("local_model_refused: the architecture 'qwen2'"))
        assertEquals(0, generator.calls)
    }

    // ------------------------------------------------------------------ the answer of the generator

    @Test
    fun anAcceptedModelIsGivenToTheGeneratorWithTheBuiltInInstruction() = runBlocking {
        val (file, model) = acceptedModel()
        val generator = FakeGenerator { LocalInstructAnswer.Text("Привет.") }
        val cleaner = LocalLlmVoiceCleaner(model, generator)

        val outcome = cleaner.clean("ну привет", "", 8000)

        assertEquals(VoiceCleanOutcome.Success("Привет.", "local_llm"), outcome)
        assertEquals(1, generator.calls)
        assertEquals(file.absolutePath, generator.lastPath)
        assertEquals(VoicePostProcessPolicy.DEFAULT_INSTRUCTION, generator.lastSystem)
        assertEquals("ну привет", generator.lastUser)
        assertEquals(VoicePostProcessPolicy.MAX_OUTPUT_TOKENS, generator.lastMaxTokens)
        assertEquals(8000, generator.lastTimeoutMs)
    }

    @Test
    fun theInstructionOfTheUserAndTheHeldDeadlineAreGivenToTheGenerator() = runBlocking {
        val (_, model) = acceptedModel()
        val generator = FakeGenerator { LocalInstructAnswer.Text("Привет.") }
        val cleaner = LocalLlmVoiceCleaner(model, generator)

        cleaner.clean("привет", "  Сделай короче ", 100_000)
        val system = generator.lastSystem
        val firstTimeout = generator.lastTimeoutMs
        cleaner.clean("привет", "", 5)

        assertEquals("Сделай короче", system)
        assertEquals(listOf(30_000, 1000), listOf(firstTimeout, generator.lastTimeoutMs))
    }

    @Test
    fun aDeadlineOfTheGeneratorIsAFallback() = runBlocking {
        val (_, model) = acceptedModel()
        val generator = FakeGenerator { LocalInstructAnswer.Failure("deadline") }
        val cleaner = LocalLlmVoiceCleaner(model, generator)

        assertEquals(VoiceCleanOutcome.Fallback("deadline"), cleaner.clean("привет", "", 8000))
    }

    @Test
    fun aBlankAnswerOfTheGeneratorIsAFallback() = runBlocking {
        val (_, model) = acceptedModel()
        val generator = FakeGenerator { LocalInstructAnswer.Text(" \n ") }
        val cleaner = LocalLlmVoiceCleaner(model, generator)

        assertEquals(VoiceCleanOutcome.Fallback("empty_answer"), cleaner.clean("привет", "", 8000))
    }

    // ------------------------------------------------------------------ what the native boundary raises

    @Test
    fun anOutOfMemoryErrorOfTheGeneratorIsAFallbackNotACrash() = runBlocking {
        val (_, model) = acceptedModel()
        val generator = FakeGenerator { throw OutOfMemoryError("heap") }
        val cleaner = LocalLlmVoiceCleaner(model, generator)

        assertEquals(VoiceCleanOutcome.Fallback("error:OutOfMemoryError"), cleaner.clean("привет", "", 8000))
    }

    @Test
    fun aLinkErrorOfTheNativeLibraryIsAFallback() = runBlocking {
        val (_, model) = acceptedModel()
        val generator = FakeGenerator { throw UnsatisfiedLinkError("no native") }
        val cleaner = LocalLlmVoiceCleaner(model, generator)

        assertEquals(VoiceCleanOutcome.Fallback("error:UnsatisfiedLinkError"), cleaner.clean("привет", "", 8000))
    }

    @Test
    fun aGuardThatCannotReadTheFileIsAFallback() = runBlocking {
        val (_, model) = acceptedModel()
        val generator = FakeGenerator { LocalInstructAnswer.Text("x") }
        val cleaner = LocalLlmVoiceCleaner(
            model,
            generator,
            headerGuard = { throw IOException("disk") },
        )

        assertEquals(VoiceCleanOutcome.Fallback("local_header_unreadable"), cleaner.clean("привет", "", 8000))
        assertEquals(0, generator.calls)
    }

    // ------------------------------------------------------------------ the bridge to the native code

    @Test
    fun theBridgeWithoutTheNativeLibraryIsAFallback() {
        // The generator of the product with a library that is not there: the methods
        // are not registered, and the bridge turns it into a failure.
        val generator = LocalInstructNative(loadLibrary = {})

        val answer = generator.generate("/nowhere/ghost.gguf", "system", "user", 256, 8000)

        assertEquals(LocalInstructAnswer.Failure("error:UnsatisfiedLinkError"), answer)
        assertEquals(false, generator.isLoaded())
        // A release that cannot reach the native code is swallowed.
        generator.release()
    }

    @Test
    fun theDefaultSizeOfAModelIsOneGigabyte() {
        assertEquals(1024L * 1024L * 1024L, LocalLlmVoiceCleaner.DEFAULT_MAX_MODEL_BYTES)
    }

    @Test
    fun theFeatureOfAPackageOfTheVoicePostProcessingIsDeclaredOnce() {
        assertEquals("voice_postprocess_v1", VOICE_POST_PROCESS_FEATURE)
        assertTrue(org.futo.inputmethod.latin.engine.models.ModelPackageValidator.SUPPORTED_FEATURES.contains(VOICE_POST_PROCESS_FEATURE))
    }
}
