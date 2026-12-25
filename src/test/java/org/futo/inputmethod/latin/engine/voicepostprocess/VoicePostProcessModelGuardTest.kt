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
import org.futo.inputmethod.latin.engine.models.GgufMetadataGuard
import org.futo.inputmethod.latin.engine.voicepostprocess.GgufTestFiles.keysOf
import org.futo.inputmethod.latin.engine.voicepostprocess.GgufValue.Bool
import org.futo.inputmethod.latin.engine.voicepostprocess.GgufValue.Ints
import org.futo.inputmethod.latin.engine.voicepostprocess.GgufValue.Floats
import org.futo.inputmethod.latin.engine.voicepostprocess.GgufValue.RawStrings
import org.futo.inputmethod.latin.engine.voicepostprocess.GgufValue.Str
import org.futo.inputmethod.latin.engine.voicepostprocess.GgufValue.Strings
import org.futo.inputmethod.latin.engine.voicepostprocess.GgufValue.U32
import org.futo.inputmethod.latin.engine.voicepostprocess.GgufValue.U32s
import org.futo.inputmethod.latin.engine.voicepostprocess.GgufValue.U64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The guard of the instruct model: what it lets through to the engine, and the
 * reason it gives for what it keeps. The files are the ones the test writes
 * itself; no test needs the native library.
 */
class VoicePostProcessModelGuardTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun fileOf(name: String): File = File(folder.root, "$name-${System.nanoTime()}.gguf")

    private fun refusalOf(vararg changes: Pair<String, GgufValue?>): String {
        val file = GgufTestFiles.acceptedModel(fileOf("model"), keysOf(GgufTestFiles.LLAMA_KEYS, *changes))
        val verdict = VoicePostProcessModelGuard.validate(file)
        return (verdict as VoicePostProcessModelGuard.Result.Invalid).reason
    }

    private fun gpt2RefusalOf(vararg changes: Pair<String, GgufValue?>): String {
        val file = GgufTestFiles.acceptedModel(fileOf("gpt2"), keysOf(GgufTestFiles.GPT2_KEYS, *changes), tensorRows = 4)
        val verdict = VoicePostProcessModelGuard.validate(file)
        return (verdict as VoicePostProcessModelGuard.Result.Invalid).reason
    }

    // ------------------------------------------------------------------ what is accepted

    @Test
    fun theStandardInstructModelIsAccepted() {
        val file = GgufTestFiles.acceptedModel(fileOf("standard"))
        assertEquals(VoicePostProcessModelGuard.Result.Valid, VoicePostProcessModelGuard.validate(file))
        assertNull(VoicePostProcessModelGuard.refusalReasonOf(file))
        // The guard of the header alone accepts it as well: the two guards agree.
        assertEquals(GgufMetadataGuard.Result.Valid, GgufMetadataGuard.validate(file))
    }

    @Test
    fun aModelOfTheBytePairTokenizerIsAccepted() {
        val file = GgufTestFiles.gpt2Model(fileOf("gpt2"))
        assertEquals(VoicePostProcessModelGuard.Result.Valid, VoicePostProcessModelGuard.validate(file))
    }

    @Test
    fun aGroupedQueryAttentionModelIsAccepted() {
        val reason = VoicePostProcessModelGuard.refusalReasonOf(
            GgufTestFiles.acceptedModel(fileOf("gqa"), keysOf(GgufTestFiles.LLAMA_KEYS, "llama.attention.head_count_kv" to U32(1))),
        )
        assertNull(reason)
    }

    @Test
    fun onlyTheFirstOccurrenceOfAKeyCounts() {
        // The engine finds the first key of a name: the second one says nothing.
        val keys = GgufTestFiles.LLAMA_KEYS + ("llama.attention.head_count" to U32(0))
        val file = GgufTestFiles.acceptedModel(fileOf("twice"), keys)
        assertEquals(VoicePostProcessModelGuard.Result.Valid, VoicePostProcessModelGuard.validate(file))
    }

    @Test
    fun aKeyThatIsNotTextIsPassedOver() {
        // A key that is not text is a key the engine never names: its value is
        // passed over, and it is never compared with a key of the rules.
        val file = GgufTestFiles.acceptedModel(
            fileOf("nottext"),
            rawKeys = listOf(
                byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x41) to U32(0),
                byteArrayOf(0x6B, 0x65, 0xFF.toByte()) to Strings(listOf("")),
            ),
        )
        assertEquals(VoicePostProcessModelGuard.Result.Valid, VoicePostProcessModelGuard.validate(file))
    }

    @Test
    fun theValuesTheEngineDoesNotReadArePassedOver() {
        // A key of the keyboard, an array of numbers, a boolean: nothing of it is judged.
        val reason = VoicePostProcessModelGuard.refusalReasonOf(
            GgufTestFiles.acceptedModel(
                fileOf("extra"),
                GgufTestFiles.LLAMA_KEYS + listOf(
                    "keyboardlm.languages" to Str("en,ru"),
                    "some.array.of.numbers" to U32s(listOf(1L, 2L, 3L)),
                    "some.array.of.strings" to Strings(listOf("", "x")),
                    "some.number" to U64(7),
                    "keyboardlm.finetuning_count" to U32(2),
                    "tokenizer.ggml.add_bos_token" to Bool(true),
                    "llama.rope.scaling.finetuned" to Bool(false),
                    "general.alignment" to U32(32),
                ),
            ),
        )
        assertNull(reason)
    }

    // ------------------------------------------------------------------ the header of the format

    @Test
    fun aFileWithoutTheMagicIsRefused() {
        val verdict = VoicePostProcessModelGuard.validate(GgufTestFiles.refusedFile(fileOf("magic")))
        val reason = (verdict as VoicePostProcessModelGuard.Result.Invalid).reason
        assertTrue(reason, reason.contains("GGUF"))
    }

    @Test
    fun aFileThatEndsBeforeItsTensorsIsRefused() {
        val whole = GgufTestFiles.acceptedModel(fileOf("whole"))
        val cut = fileOf("cut")
        cut.writeBytes(whole.readBytes().copyOf((whole.length() - 8).toInt()))
        val verdict = VoicePostProcessModelGuard.validate(cut)
        val reason = (verdict as VoicePostProcessModelGuard.Result.Invalid).reason
        assertTrue(reason, reason.contains("beyond") || reason.contains("truncated"))
    }

    @Test
    fun aFileThatEndsInsideItsMetadataIsRefused() {
        val whole = GgufTestFiles.acceptedModel(fileOf("long"))
        val cut = fileOf("short")
        cut.writeBytes(whole.readBytes().copyOf(60))
        val verdict = VoicePostProcessModelGuard.validate(cut)
        assertTrue(verdict.toString(), verdict is VoicePostProcessModelGuard.Result.Invalid)
    }

    @Test
    fun theGuardNeverThrows() {
        val empty = fileOf("empty").apply { writeBytes(ByteArray(0)) }
        val three = fileOf("three").apply { writeBytes(byteArrayOf(0x47, 0x47, 0x55)) }
        val folderAsFile = folder.newFolder("directory")
        for (file in listOf(empty, three, folderAsFile, File(folder.root, "nowhere.gguf"))) {
            assertTrue(file.name, VoicePostProcessModelGuard.validate(file) is VoicePostProcessModelGuard.Result.Invalid)
        }
    }

    // ------------------------------------------------------------------ what the engine would not survive

    @Test
    fun aRopeScalingTheEngineDoesNotKnowIsRefused() {
        val reason = refusalOf("llama.rope.scaling.type" to Str("llama3"))
        assertTrue(reason, reason.contains("llama3"))
        assertTrue(reason, reason.contains("stops the process"))
    }

    @Test
    fun everyRopeScalingTheEngineKnowsIsAccepted() {
        for (scaling in listOf("none", "linear", "yarn")) {
            assertNull(scaling, VoicePostProcessModelGuard.refusalReasonOf(
                GgufTestFiles.acceptedModel(fileOf("rope"), keysOf(GgufTestFiles.LLAMA_KEYS, "llama.rope.scaling.type" to Str(scaling))),
            ))
        }
    }

    @Test
    fun aFileTypeOfAnotherTypeIsRefused() {
        val reason = refusalOf("general.file_type" to Str("Q4_K_M"))
        assertTrue(reason, reason.contains("general.file_type"))
        assertTrue(reason, reason.contains("string"))
        assertTrue(reason, reason.contains("u32"))
    }

    @Test
    fun aSizeOfAnotherTypeIsRefused() {
        val reason = refusalOf("llama.context_length" to U64(2048))
        assertTrue(reason, reason.contains("llama.context_length"))
        assertTrue(reason, reason.contains("u64"))
        assertTrue(reason, reason.contains("u32"))
    }

    @Test
    fun anEpsilonOfAnotherTypeIsRefused() {
        val reason = refusalOf("llama.attention.layer_norm_rms_epsilon" to U32(0))
        assertTrue(reason, reason.contains("layer_norm_rms_epsilon"))
        assertTrue(reason, reason.contains("u32"))
        assertTrue(reason, reason.contains("f32"))
    }

    @Test
    fun anEmptyTokenIsRefused() {
        val reason = refusalOf("tokenizer.ggml.tokens" to Strings(listOf("<s>", "", "</s>", "<0x0A>")))
        assertTrue(reason, reason.contains("empty string"))
        assertTrue(reason, reason.contains("stops the process"))
    }

    @Test
    fun anEmptyMergeIsRefused() {
        val reason = gpt2RefusalOf("tokenizer.ggml.merges" to Strings(listOf("\u0120 t", "")))
        assertTrue(reason, reason.contains("tokenizer.ggml.merges"))
        assertTrue(reason, reason.contains("empty string"))
    }

    @Test
    fun aDoubledTokenIsRefused() {
        val reason = refusalOf("tokenizer.ggml.tokens" to Strings(listOf("<s>", "</s>", "<0x0A>", "<s>")))
        assertTrue(reason, reason.contains("twice"))
        assertTrue(reason, reason.contains("stops the process"))
    }

    @Test
    fun aDoubledMergeIsNotARefusal() {
        // The engine keeps the first rank of a merge: a merge that is there twice is harmless.
        assertNull(VoicePostProcessModelGuard.refusalReasonOf(
            GgufTestFiles.acceptedModel(
                fileOf("merged"),
                keysOf(GgufTestFiles.GPT2_KEYS, "tokenizer.ggml.merges" to Strings(listOf("\u0120 t", "\u0120 t"))),
                tensorRows = 4,
            ),
        ))
    }

    @Test
    fun aTokenThatIsNotTextIsRefused() {
        val reason = refusalOf("tokenizer.ggml.tokens" to RawStrings(listOf("<s>".toByteArray(), byteArrayOf(0xFF.toByte(), 0xFE.toByte()))))
        assertTrue(reason, reason.contains("UTF-8"))
    }

    @Test
    fun aVocabularyThatIsNotAnArrayOfStringsIsRefused() {
        val reason = refusalOf("tokenizer.ggml.tokens" to U32s(listOf(1L, 2L, 3L)))
        assertTrue(reason, reason.contains("tokenizer.ggml.tokens"))
        assertTrue(reason, reason.contains("strings"))
    }

    @Test
    fun scoresShorterThanTheVocabularyAreRefused() {
        val reason = refusalOf("tokenizer.ggml.score" to Floats(listOf(0f, 0f)))
        assertTrue(reason, reason.contains("tokenizer.ggml.score"))
    }

    @Test
    fun tokenTypesShorterThanTheVocabularyAreRefused() {
        val reason = refusalOf("tokenizer.ggml.token_type" to Ints(listOf(1)))
        assertTrue(reason, reason.contains("tokenizer.ggml.token_type"))
    }

    @Test
    fun scoresOfAnotherTypeAreRefused() {
        val reason = refusalOf("tokenizer.ggml.score" to Ints(GgufTestFiles.SENTENCE_PIECE_TOKENS.map { 0 }))
        assertTrue(reason, reason.contains("tokenizer.ggml.score"))
    }

    @Test
    fun aModelWithoutAttentionHeadsIsRefused() {
        val reason = refusalOf("llama.attention.head_count" to U32(0))
        assertTrue(reason, reason.contains("llama.attention.head_count"))
        assertTrue(reason, reason.contains("divides"))
    }

    // ------------------------------------------------------------------ what the engine cannot run well

    @Test
    fun anArchitectureTheEngineDoesNotRunIsRefused() {
        for (architecture in listOf("qwen2", "gemma", "phi2", "llama3", "falcon")) {
            val reason = refusalOf("general.architecture" to Str(architecture))
            assertTrue(reason, reason.contains("'$architecture'"))
            assertTrue(reason, reason.contains("Llama"))
        }
    }

    @Test
    fun aFileWithoutAnArchitectureIsRefused() {
        val reason = refusalOf("general.architecture" to null)
        assertTrue(reason, reason.contains("general.architecture"))
    }

    @Test
    fun aTokenizerTheEngineDoesNotKnowIsRefused() {
        val reason = refusalOf("tokenizer.ggml.model" to Str("mpnet"))
        assertTrue(reason, reason.contains("mpnet"))
    }

    @Test
    fun aPreTokenizerOfAnotherFamilyIsRefused() {
        val reason = refusalOf("tokenizer.ggml.pre" to Str("llama-bpe"))
        assertTrue(reason, reason.contains("llama-bpe"))
        // The one of the Llama models is accepted.
        assertNull(VoicePostProcessModelGuard.refusalReasonOf(
            GgufTestFiles.acceptedModel(fileOf("pre"), keysOf(GgufTestFiles.LLAMA_KEYS, "tokenizer.ggml.pre" to Str("default"))),
        ))
    }

    @Test
    fun aSentencePieceVocabularyWithoutTheLineFeedIsRefused() {
        val tokens = GgufTestFiles.SENTENCE_PIECE_TOKENS.filter { it != "<0x0A>" }
        val reason = refusalOf(
            "tokenizer.ggml.tokens" to Strings(tokens),
            "tokenizer.ggml.token_type" to Ints(tokens.map { 1 }),
            "tokenizer.ggml.score" to Floats(tokens.map { 0f }),
        )
        assertTrue(reason, reason.contains("line feed"))
    }

    @Test
    fun aBytePairVocabularyWithoutTheLineFeedIsRefused() {
        val reason = gpt2RefusalOf("tokenizer.ggml.tokens" to Strings(listOf("!", "\u0120a", "\u0120the")))
        assertTrue(reason, reason.contains("line feed"))
        assertTrue(reason, reason.contains("stops the process"))
    }

    @Test
    fun aBytePairTokenizerWithoutMergesIsRefused() {
        val reason = gpt2RefusalOf("tokenizer.ggml.merges" to null)
        assertTrue(reason, reason.contains("tokenizer.ggml.merges"))
    }

    @Test
    fun anEmptyVocabularyIsRefused() {
        val reason = refusalOf(
            "tokenizer.ggml.tokens" to Strings(emptyList()),
            "tokenizer.ggml.token_type" to Ints(emptyList()),
            "tokenizer.ggml.score" to Floats(emptyList()),
        )
        assertTrue(reason, reason.contains("empty"))
    }

    @Test
    fun aRotarySizeThatIsNotTheSizeOfAHeadIsRefused() {
        val reason = refusalOf("llama.rope.dimension_count" to U32(2))
        assertTrue(reason, reason.contains("llama.rope.dimension_count"))
        assertTrue(reason, reason.contains("expected 32"))
    }

    @Test
    fun headsOfTheKeysThatDoNotDivideTheHeadsAreRefused() {
        val reason = refusalOf("llama.attention.head_count_kv" to U32(3))
        assertTrue(reason, reason.contains("llama.attention.head_count_kv"))
    }

    @Test
    fun sizesOutOfReasonAreRefused() {
        assertTrue(refusalOf("llama.embedding_length" to U32(16)).contains("llama.embedding_length"))
        assertTrue(refusalOf("llama.embedding_length" to U32(65536)).contains("llama.embedding_length"))
        assertTrue(refusalOf("llama.attention.head_count" to U32(3)).contains("llama.attention.head_count"))
        assertTrue(refusalOf("llama.block_count" to U32(0)).contains("llama.block_count"))
        assertTrue(refusalOf("llama.block_count" to U32(1000)).contains("llama.block_count"))
        assertTrue(refusalOf("llama.feed_forward_length" to U32(0)).contains("llama.feed_forward_length"))
    }

    @Test
    fun aModelWithoutARequiredKeyIsRefused() {
        for (key in listOf(
            "llama.context_length",
            "llama.embedding_length",
            "llama.feed_forward_length",
            "llama.attention.head_count",
            "llama.block_count",
            "llama.attention.layer_norm_rms_epsilon",
            "tokenizer.ggml.model",
            "tokenizer.ggml.tokens",
        )) {
            val reason = refusalOf(key to null)
            assertTrue(key, reason.contains(key))
        }
    }
}
