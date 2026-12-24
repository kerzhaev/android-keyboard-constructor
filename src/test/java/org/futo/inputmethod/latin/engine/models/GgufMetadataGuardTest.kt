/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.models

import org.futo.inputmethod.latin.xlm.ModelInfoLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File

/**
 * The guard of the header of a GGUF file.
 *
 * The tests run on a plain JVM and need no Android framework: the guard reads the bytes of a
 * file and nothing else. Every file of the tests is written BY THE TESTS: a small writer of
 * the format puts the numbers of the format on the disk byte by byte, with the identifiers of
 * the types and the names of the keys written out in full. The tests therefore do not depend
 * on the guard for the meaning of a type or of a key, and they read no source of the
 * implementation: the proof is a behaviour, not a structure.
 *
 * The numbers of the types are the ones of the enum `gguf_type` of the GGUF format:
 * 0 u8, 1 i8, 2 u16, 3 i16, 4 u32, 5 i32, 6 f32, 7 bool, 8 str, 9 arr, 10 u64, 11 i64, 12 f64.
 */
class GgufMetadataGuardTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    // ----------------------------------------------------------------------------------------
    // A model of the keyboard
    // ----------------------------------------------------------------------------------------

    /**
     * The file of a model of the keyboard, with every kind of value a real file holds: a
     * string, the numbers of llama.cpp under `general.*`, an array of bytes, an array of
     * strings, an array of floats, and three tensors of two types.
     */
    @Test
    fun aModelOfTheKeyboardIsAccepted() {
        val reason = GgufMetadataGuard.refusalReasonOf(fileOf("model.gguf", keyboardModel().build()))

        assertNull("the model of the keyboard was refused: $reason", reason)
    }

    /** The version 2 of the format has the layout of the version 3. */
    @Test
    fun aModelOfTheVersionTwoIsAccepted() {
        val reason = GgufMetadataGuard.refusalReasonOf(
            fileOf("model.gguf", keyboardModel().apply { version = 2L }.build())
        )

        assertNull("the model of the version 2 was refused: $reason", reason)
    }

    /**
     * The count of the fine tunings written as an int32: the type a converter gives it. The
     * reader converts every integer type, so the file is accepted.
     */
    @Test
    fun aCountOfTheFineTuningsWrittenAsAnInt32IsAccepted() {
        val model = keyboardModel().replace("keyboardlm.finetuning_count", TYPE_I32, le32(3))

        assertNull("a count written as an int32 was refused", GgufMetadataGuard.refusalReasonOf(fileOf("model.gguf", model.build())))
    }

    /** The count written as a u64 and as an i64 is accepted as well. */
    @Test
    fun aCountOfTheFineTuningsWrittenAsASixtyFourBitIntegerIsAccepted() {
        val asU64 = keyboardModel().replace("keyboardlm.finetuning_count", TYPE_U64, le64(7))
        val asI64 = keyboardModel().replace("keyboardlm.finetuning_count", TYPE_I64, le64(7))

        assertNull("a count written as a u64 was refused", GgufMetadataGuard.refusalReasonOf(fileOf("u64.gguf", asU64.build())))
        assertNull("a count written as an i64 was refused", GgufMetadataGuard.refusalReasonOf(fileOf("i64.gguf", asI64.build())))
    }

    /** The tokenizer as an array of i8 is an array of bytes too. */
    @Test
    fun aTokenizerWrittenAsAnArrayOfInt8IsAccepted() {
        val model = keyboardModel().replace(
            "keyboardlm.ext_tokenizer_data",
            TYPE_ARRAY,
            le32(TYPE_I8) + le64(5) + byteArrayOf(0x0a, 0x12, 0x0a, 0x0a, 0x00),
        )

        assertNull("a tokenizer written as an array of i8 was refused", GgufMetadataGuard.refusalReasonOf(fileOf("model.gguf", model.build())))
    }

    /**
     * The keys `general.*` that the keyboard does not read keep the type their writer gave
     * them: `general.file_type` and `general.quantization_version` are numbers in every file
     * llama.cpp writes. A rule of "every `general.*` is a string" would refuse them all.
     */
    @Test
    fun theGeneralKeysTheKeyboardDoesNotReadKeepTheTypeOfTheirWriter() {
        val model = keyboardModel()
            .replace("general.file_type", TYPE_U64, le64(15))
            .replace("general.quantization_version", TYPE_I32, le32(2))
            .put("general.organization", TYPE_STRING, textOf("someone"))

        assertNull(
            "a number under general.* was refused",
            GgufMetadataGuard.refusalReasonOf(fileOf("model.gguf", model.build())),
        )
    }

    /**
     * The native reader finds the FIRST occurrence of a key (`gguf_find_key`). A second
     * occurrence of another type is never read, so it is not a reason to refuse the file.
     */
    @Test
    fun theFirstOccurrenceOfAKeyIsTheOneThatCounts() {
        val model = keyboardModel().put("keyboardlm.finetuning_count", TYPE_STRING, textOf("0"))

        assertNull(
            "the second occurrence of a key was read",
            GgufMetadataGuard.refusalReasonOf(fileOf("model.gguf", model.build())),
        )
    }

    // ----------------------------------------------------------------------------------------
    // The model of the field: the tokenizer as an array of int32
    // ----------------------------------------------------------------------------------------

    /**
     * The model that crashed the keyboard: a third-party converter stored the tokenizer as an
     * array of int32 and the count of the fine tunings as an int32. The native reader read the
     * array as bytes and aborted. The count is accepted; the tokenizer refuses the file, and
     * the reason names the key and the type of the array.
     */
    @Test
    fun theTokenizerStoredAsAnArrayOfInt32RefusesTheFileAndNamesTheTypeOfTheArray() {
        val model = keyboardModel()
            .replace("keyboardlm.finetuning_count", TYPE_I32, le32(3))
            .replace(
                "keyboardlm.ext_tokenizer_data",
                TYPE_ARRAY,
                le32(TYPE_I32) + le64(5) + ByteArray(20) { (it * 7).toByte() },
            )

        val reason = refusalOf(fileOf("ru_keyboard_Q6_K.gguf", model.build()))

        assertTrue(
            "the reason must name the key of the tokenizer: $reason",
            reason.contains("keyboardlm.ext_tokenizer_data"),
        )
        assertTrue("the reason must name the type of the array: $reason", reason.contains("i32"))
        assertTrue(
            "the reason must say what was expected: $reason",
            reason.contains("u8") && reason.contains("i8"),
        )
    }

    /** A tokenizer of any other wide type is refused the same way. */
    @Test
    fun aTokenizerStoredAsAnArrayOfFloatsIsRefused() {
        val model = keyboardModel().replace(
            "keyboardlm.ext_tokenizer_data",
            TYPE_ARRAY,
            le32(TYPE_F32) + le64(5) + ByteArray(20),
        )

        val reason = refusalOf(fileOf("model.gguf", model.build()))

        assertTrue("the reason must name the key and the type: $reason",
            reason.contains("keyboardlm.ext_tokenizer_data") && reason.contains("f32"))
    }

    /** A tokenizer that is not an array at all is refused before any getter sees it. */
    @Test
    fun aTokenizerThatIsAStringIsRefused() {
        val model = keyboardModel().replace("keyboardlm.ext_tokenizer_data", TYPE_STRING, textOf("not a tokenizer"))

        val reason = refusalOf(fileOf("model.gguf", model.build()))

        assertTrue(
            "the reason must name the key, the type and an array: $reason",
            reason.contains("keyboardlm.ext_tokenizer_data") && reason.contains("str") && reason.contains("array"),
        )
    }

    /** An empty tokenizer is no tokenizer: the native reader would load nothing. */
    @Test
    fun anEmptyTokenizerIsRefused() {
        val model = keyboardModel().replace("keyboardlm.ext_tokenizer_data", TYPE_ARRAY, le32(TYPE_U8) + le64(0))

        val reason = refusalOf(fileOf("model.gguf", model.build()))

        assertTrue("the reason must name the key and say it is empty: $reason",
            reason.contains("keyboardlm.ext_tokenizer_data") && reason.contains("empty"))
    }

    // ----------------------------------------------------------------------------------------
    // The keys the keyboard reads as a string
    // ----------------------------------------------------------------------------------------

    /** The languages of the model as a number: the reader would abort on the getter. */
    @Test
    fun theLanguagesWrittenAsAUint32RefuseTheFile() {
        val model = keyboardModel().replace("keyboardlm.languages", TYPE_U32, le32(1))

        val reason = refusalOf(fileOf("model.gguf", model.build()))

        assertTrue("the reason must name the key: $reason", reason.contains("keyboardlm.languages"))
        assertTrue("the reason must name the type: $reason", reason.contains("u32"))
        assertTrue("the reason must name the expected type: $reason", reason.contains("str"))
    }

    /** Every key of the keyboard that is a string is checked, the `general.*` included. */
    @Test
    fun everyStringKeyOfTheKeyboardIsChecked() {
        val keys = listOf(
            "general.name",
            "general.author",
            "general.description",
            "general.license",
            "general.url",
            "keyboardlm.languages",
            "keyboardlm.features",
            "keyboardlm.ext_tokenizer_type",
            "keyboardlm.history",
        )
        for (key in keys) {
            val model = keyboardModel().replace(key, TYPE_U32, le32(1))

            val reason = refusalOf(fileOf("model.gguf", model.build()))

            assertTrue("the key $key must be named in the reason: $reason", reason.contains(key))
        }
    }

    /** The count of the fine tunings as a string is not a number: the file is refused. */
    @Test
    fun aCountOfTheFineTuningsWrittenAsAStringRefusesTheFile() {
        val model = keyboardModel().replace("keyboardlm.finetuning_count", TYPE_STRING, textOf("3"))

        val reason = refusalOf(fileOf("model.gguf", model.build()))

        assertTrue(
            "the reason must name the key, the type and the integer types: $reason",
            reason.contains("keyboardlm.finetuning_count") && reason.contains("str") &&
                reason.contains("u32") && reason.contains("i64"),
        )
    }

    // ----------------------------------------------------------------------------------------
    // What kills the native reader in the file itself
    // ----------------------------------------------------------------------------------------

    /** The alignment of the data section is read as a u32 by the native reader, no matter what. */
    @Test
    fun anAlignmentThatIsNotAUint32RefusesTheFile() {
        val model = keyboardModel().replace("general.alignment", TYPE_STRING, textOf("32"))

        val reason = refusalOf(fileOf("model.gguf", model.build()))

        assertTrue("the reason must name the key and the type: $reason",
            reason.contains("general.alignment") && reason.contains("str") && reason.contains("u32"))
    }

    /** The native reader divides by the alignment. */
    @Test
    fun anAlignmentOfZeroRefusesTheFile() {
        val model = keyboardModel().replace("general.alignment", TYPE_U32, le32(0))

        val reason = refusalOf(fileOf("model.gguf", model.build()))

        assertTrue("the reason must name the key and the zero: $reason",
            reason.contains("general.alignment") && reason.contains("0"))
    }

    /** A value of a type the format does not define: the native reader asserts on it. */
    @Test
    fun aValueOfATypeTheFormatDoesNotDefineRefusesTheFile() {
        val model = keyboardModel().put("some.key", TYPE_COUNT, le32(1))

        val reason = refusalOf(fileOf("model.gguf", model.build()))

        assertTrue("the reason must name the key and the type: $reason",
            reason.contains("some.key") && reason.contains("#$TYPE_COUNT"))
    }

    /** An array of arrays: the native reader asserts on it. */
    @Test
    fun anArrayOfArraysRefusesTheFile() {
        val model = keyboardModel().put("some.key", TYPE_ARRAY, le32(TYPE_ARRAY) + le64(1) + le64(0))

        val reason = refusalOf(fileOf("model.gguf", model.build()))

        assertTrue("the reason must name the key and the arrays: $reason",
            reason.contains("some.key") && reason.contains("array"))
    }

    /** A tensor of five dimensions: the native reader writes past its own table. */
    @Test
    fun aTensorOfFiveDimensionsRefusesTheFile() {
        val model = keyboardModel().tensor("t", TENSOR_F32, 2, 2, 2, 2, 2)

        val reason = refusalOf(fileOf("model.gguf", model.build()))

        assertTrue("the reason must name the tensor and the dimensions: $reason",
            reason.contains("t") && reason.contains("5 dimensions"))
    }

    /** A tensor of a dimension of zero is no tensor. */
    @Test
    fun aTensorOfADimensionOfZeroRefusesTheFile() {
        val model = keyboardModel().tensor("t", TENSOR_F32, 8, 0)

        val reason = refusalOf(fileOf("model.gguf", model.build()))

        assertTrue("the reason must name the tensor and the zero: $reason",
            reason.contains("t") && reason.contains("dimension of 0"))
    }

    /**
     * A tensor of a type ggml has removed: its block is of size zero and the native reader
     * divides by it.
     */
    @Test
    fun aTensorOfARemovedTypeRefusesTheFile() {
        val model = keyboardModel().tensor("t", 4, 32)

        val reason = refusalOf(fileOf("model.gguf", model.build()))

        assertTrue("the reason must name the tensor and the type: $reason",
            reason.contains("t") && reason.contains("#4"))
    }

    /** A tensor of a type above the table of ggml: the reader reads outside of it. */
    @Test
    fun aTensorOfATypeAboveTheTableRefusesTheFile() {
        val model = keyboardModel().tensor("t", 99, 32)

        val reason = refusalOf(fileOf("model.gguf", model.build()))

        assertTrue("the reason must name the tensor and the type: $reason",
            reason.contains("t") && reason.contains("#99"))
    }

    /** A tensor whose elements are not a multiple of a block: the reader refuses it too. */
    @Test
    fun aTensorThatIsNotAMultipleOfItsBlockRefusesTheFile() {
        val model = keyboardModel().tensor("t", TENSOR_Q8_0, 33)

        val reason = refusalOf(fileOf("model.gguf", model.build()))

        assertTrue("the reason must name the tensor: $reason", reason.contains("t"))
    }

    // ----------------------------------------------------------------------------------------
    // The files that are not a model at all
    // ----------------------------------------------------------------------------------------

    /** The formats of the version 1 and of a version after the 3 are refused. */
    @Test
    fun aVersionThatIsNeitherTwoNorThreeRefusesTheFile() {
        val first = refusalOf(fileOf("v1.gguf", keyboardModel().apply { version = 1L }.build()))
        val fourth = refusalOf(fileOf("v4.gguf", keyboardModel().apply { version = 4L }.build()))

        assertTrue("the reason must name the version: $first", first.contains("version") && first.contains("1"))
        assertTrue("the reason must name the version: $fourth", fourth.contains("version") && fourth.contains("4"))
    }

    /** A file that does not start with the magic: an archive, a text, an empty file. */
    @Test
    fun aFileWithoutTheMagicRefusesTheFile() {
        val archive = refusalOf(fileOf("model.gguf", byteArrayOf(0x50, 0x4b, 0x03, 0x04, 0, 0, 0, 0)))
        val text = refusalOf(fileOf("model.gguf", "not a model at all, just some text".toByteArray()))
        val empty = refusalOf(fileOf("model.gguf", ByteArray(0)))

        assertTrue("the reason must name the magic and the bytes it read: $archive",
            archive.contains("GGUF") && archive.contains("50 4b 03 04"))
        assertTrue("the reason must name the magic: $text", text.contains("GGUF"))
        assertTrue("the reason must say the file is truncated: $empty", empty.contains("truncated"))
    }

    /** A file that ends inside its header. */
    @Test
    fun aFileThatEndsInsideItsHeaderRefusesTheFile() {
        val whole = keyboardModel().build()

        for (length in listOf(4, 12, 40, whole.size / 2, whole.size - 1)) {
            val reason = refusalOf(fileOf("cut.gguf", whole.copyOf(length)))

            assertTrue("a file cut to $length bytes must be refused as truncated: $reason", reason.contains("truncated"))
        }
    }

    /** A file whose header is whole but whose tensors reach beyond its end. */
    @Test
    fun aFileWhoseTensorsReachBeyondItsEndRefusesTheFile() {
        val model = keyboardModel()

        val reason = refusalOf(fileOf("cut.gguf", model.build(dataBytes = 200)))

        assertTrue("the reason must say the file is truncated and name a tensor: $reason",
            reason.contains("truncated") && reason.contains("tensor"))
    }

    /** A string whose length is the whole range of a u64: nothing is allocated from it. */
    @Test
    fun aGiantStringLengthRefusesTheFile() {
        val model = keyboardModel().put("evil", TYPE_STRING, le64(-1L))

        val reason = refusalOf(fileOf("model.gguf", model.build()))

        assertTrue("the reason must name the key and the length: $reason",
            reason.contains("evil") && reason.contains("18446744073709551615") && reason.contains("more than"))
    }

    /** An array whose count no file could hold. */
    @Test
    fun aGiantArrayRefusesTheFile() {
        val model = keyboardModel().put("evil", TYPE_ARRAY, le32(TYPE_U8) + le64(Long.MAX_VALUE))

        val reason = refusalOf(fileOf("model.gguf", model.build()))

        assertTrue("the reason must name the array: $reason",
            reason.contains("evil") && reason.contains("more than"))
    }

    /** An array of strings whose count no file could hold. */
    @Test
    fun aGiantArrayOfStringsRefusesTheFile() {
        val model = keyboardModel().put("evil", TYPE_ARRAY, le32(TYPE_STRING) + le64(1L shl 40))

        val reason = refusalOf(fileOf("model.gguf", model.build()))

        assertTrue("the reason must name the array: $reason",
            reason.contains("evil") && reason.contains("more than"))
    }

    /** A header that declares more keys than the guard reads. */
    @Test
    fun aCountOfKeysAboveTheLimitRefusesTheFile() {
        val model = keyboardModel().apply { declaredKeyCount = 1_000_000_000_000L }

        val reason = refusalOf(fileOf("model.gguf", model.build()))

        assertTrue("the reason must name the count of the keys: $reason",
            reason.contains("metadata keys") && reason.contains("1000000000000"))
    }

    /** A header that declares more tensors than the guard reads. */
    @Test
    fun aCountOfTensorsAboveTheLimitRefusesTheFile() {
        val model = keyboardModel().apply { declaredTensorCount = 1_000_000_000_000L }

        val reason = refusalOf(fileOf("model.gguf", model.build()))

        assertTrue("the reason must name the count of the tensors: $reason",
            reason.contains("tensors") && reason.contains("1000000000000"))
    }

    /** A file without a tensor holds no weights, whatever its keys say. */
    @Test
    fun aFileWithoutTensorsIsNoModel() {
        val reason = refusalOf(fileOf("model.gguf", keyboardModel().withoutTensors().build()))

        assertTrue("the reason must say the file declares no tensor: $reason", reason.contains("no tensor"))
    }

    // The limits are proved by files that HOLD what they declare: a file too short for its
    // own numbers is refused as truncated, and no limit would be needed for it.

    /** One byte more of one string than the guard reads, and the file holds every byte of it. */
    @Test
    fun aStringTheFileHoldsWholeAboveTheLimitRefusesTheFile() {
        val length = 16L * 1024 * 1024 + 1
        val file = bigFile("long.gguf", tensors = 1L, keys = 1L) {
            it.text("evil")
            it.u32(TYPE_STRING)
            it.u64(length)
            it.fill(length)
            it.endWithASmallTensor()
        }

        val reason = refusalOf(file)

        assertTrue("the reason must be the limit and name the key, not the truncation: $reason",
            reason.contains("evil") && reason.contains("more than") && !reason.contains("truncated"))
    }

    /** One byte more of one array than the guard reads, and the file holds every byte of it. */
    @Test
    fun anArrayTheFileHoldsWholeAboveTheLimitRefusesTheFile() {
        val length = 64L * 1024 * 1024 + 1
        val file = bigFile("long.gguf", tensors = 1L, keys = 1L) {
            it.text("evil")
            it.u32(TYPE_ARRAY)
            it.u32(TYPE_U8)
            it.u64(length)
            it.fill(length)
            it.endWithASmallTensor()
        }

        val reason = refusalOf(file)

        assertTrue("the reason must be the limit and name the array, not the truncation: $reason",
            reason.contains("evil") && reason.contains("more than") && reason.contains("elements") &&
                !reason.contains("truncated"))
    }

    /** One string more in an array of strings than the guard reads, every one of them in the file. */
    @Test
    fun anArrayOfStringsTheFileHoldsWholeAboveTheLimitRefusesTheFile() {
        val count = 1_048_577L
        val file = bigFile("many.gguf", tensors = 1L, keys = 1L) {
            it.text("evil")
            it.u32(TYPE_ARRAY)
            it.u32(TYPE_STRING)
            it.u64(count)
            // Every string of the array is empty: a length of zero and nothing else.
            it.fill(count * 8)
            it.endWithASmallTensor()
        }

        val reason = refusalOf(file)

        assertTrue("the reason must be the limit and name the array, not the truncation: $reason",
            reason.contains("evil") && reason.contains("more than") && reason.contains("strings") &&
                !reason.contains("truncated"))
    }

    /** One key more than the guard reads, every one of them in the file and whole. */
    @Test
    fun aHeaderThatHoldsMoreKeysThanTheGuardReadsIsRefused() {
        val count = 65_537
        val file = bigFile("many.gguf", tensors = 1L, keys = count.toLong()) {
            // A key named `k` with a u32 for its value: seventeen bytes, written by hand.
            val key = textOf("k") + le32(TYPE_U32) + le32(0L)
            it.times(count, key)
            it.endWithASmallTensor()
        }

        val reason = refusalOf(file)

        assertTrue("the reason must be the count of the keys, not the truncation: $reason",
            reason.contains("metadata keys") && reason.contains("65537") && reason.contains("more than") &&
                !reason.contains("truncated"))
    }

    /** One tensor more than the guard reads, every one of them in the file and whole. */
    @Test
    fun aHeaderThatHoldsMoreTensorsThanTheGuardReadsIsRefused() {
        val count = 1_000_001
        val file = bigFile("many.gguf", tensors = count.toLong(), keys = 0L) {
            // A tensor without a name, of one dimension of one element and of the type f32 at
            // the offset 0: thirty two bytes, written by hand.
            val tensor = le64(0L) + le32(1L) + le64(1L) + le32(TENSOR_F32.toLong()) + le64(0L)
            it.times(count, tensor)
            it.pad(32L)
            // The one float every one of them lies on.
            it.fill(4L)
        }

        val reason = refusalOf(file)

        assertTrue("the reason must be the count of the tensors, not the truncation: $reason",
            reason.contains("tensors") && reason.contains("1000001") && reason.contains("more than") &&
                !reason.contains("truncated"))
    }

    /** A file that is not there and a path that is a directory. */
    @Test
    fun aFileThatCannotBeOpenedIsARefusalAndNotAnException() {
        val missing = refusalOf(File(temporaryFolder.root, "missing.gguf"))
        val directory = refusalOf(temporaryFolder.newFolder("a-directory.gguf"))

        assertTrue("the reason must say the file is not a file: $missing", missing.contains("not a file"))
        assertTrue("the reason must say the path is not a file: $directory", directory.contains("not a file"))
    }

    // ----------------------------------------------------------------------------------------
    // The adoption of the guard
    // ----------------------------------------------------------------------------------------

    /**
     * The models whose file the guard refuses are left out of the options, and each one is
     * reported with its name and the reason. The models whose file is accepted stay, in their
     * order: the keyboard goes on without the refused model, on the dictionary alone.
     */
    @Test
    fun theOptionsKeepTheAcceptedModelsAndReportTheRefusedOnes() {
        val good = fileOf("ml4_q6_k.gguf", keyboardModel().build())
        val bad = fileOf("ru_keyboard_Q6_K.gguf", keyboardModel().replace(
            "keyboardlm.ext_tokenizer_data",
            TYPE_ARRAY,
            le32(TYPE_I32) + le64(5) + ByteArray(20),
        ).build())
        val models = linkedMapOf(
            "en" to Model("ml4_q6_k", good),
            "ru" to Model("ru_keyboard_Q6_K", bad),
            "da" to Model("daen-xbu-q6_k", good),
        )
        val refused = mutableListOf<String>()

        val accepted = GgufMetadataGuard.keepingTheFilesTheReaderAccepts(
            models = models,
            fileOf = { it.file },
            nameOf = { it.name },
            onRefused = { name, reason -> refused.add("$name: $reason") },
        )

        assertEquals("the languages whose model is accepted", listOf("en", "da"), accepted.keys.toList())
        assertEquals("every refused model is reported once", 1, refused.size)
        assertTrue(
            "the report must name the model and the reason: $refused",
            refused.single().startsWith("ru_keyboard_Q6_K: ") && refused.single().contains("keyboardlm.ext_tokenizer_data"),
        )
    }

    /** Nothing is refused, nothing is reported: the options are the models themselves. */
    @Test
    fun theOptionsAreNotTouchedWhenNoFileIsRefused() {
        val good = fileOf("ml4_q6_k.gguf", keyboardModel().build())
        val models = linkedMapOf("en" to Model("ml4_q6_k", good))
        var reports = 0

        val accepted = GgufMetadataGuard.keepingTheFilesTheReaderAccepts(
            models = models,
            fileOf = { it.file },
            nameOf = { it.name },
            onRefused = { _, _ -> reports += 1 },
        )

        assertEquals(models.keys.toList(), accepted.keys.toList())
        assertEquals("nothing is reported when nothing is refused", 0, reports)
    }

    /**
     * The loader of the metadata is the door every caller of the native reader goes through:
     * the importer of a model, the list of the models, the language model, the trainer. It
     * names the refusal of the file of the field and clears the model of the keyboard.
     */
    @Test
    fun theLoaderOfTheMetadataNamesTheRefusalOfTheBrokenFileAndClearsTheGoodOne() {
        val good = fileOf("ml4_q6_k.gguf", keyboardModel().build())
        val bad = fileOf("ru_keyboard_Q6_K.gguf", keyboardModel().replace(
            "keyboardlm.ext_tokenizer_data",
            TYPE_ARRAY,
            le32(TYPE_I32) + le64(5) + ByteArray(20),
        ).build())

        assertNull("the model of the keyboard is cleared", ModelInfoLoader(good, "ml4_q6_k").metadataRefusalReason())
        val reason = ModelInfoLoader(bad, "ru_keyboard_Q6_K").metadataRefusalReason()
        assertTrue(
            "the refusal must name the key and the type: $reason",
            reason != null && reason.contains("keyboardlm.ext_tokenizer_data") && reason.contains("i32"),
        )
    }

    // ----------------------------------------------------------------------------------------
    // The instruments of the tests
    // ----------------------------------------------------------------------------------------

    /** A model of the options: its name and its file. */
    private data class Model(val name: String, val file: File)

    /** A file of the tests, written into the temporary directory. */
    private fun fileOf(name: String, bytes: ByteArray): File =
        File(temporaryFolder.root, name).apply { writeBytes(bytes) }

    /** A big file, written by [write] and closed before the guard sees it. */
    private fun bigFile(name: String, tensors: Long, keys: Long, write: (BigFile) -> Unit): File {
        val big = BigFile(name, tensors, keys)
        write(big)
        big.close()
        return big.file
    }

    /**
     * A file of the tests that is too big to be built in memory: every number goes to the disk
     * as it is written. The file starts with the magic, the version 3 and the two counts of the
     * header; what follows is written by the test, number by number.
     */
    private inner class BigFile(name: String, tensors: Long, keys: Long) : Closeable {
        val file = File(temporaryFolder.root, name)

        private val out = file.outputStream().buffered(64 * 1024)

        /** The place in the file: what has been written so far. */
        private var position = 0L

        init {
            raw("GGUF".toByteArray(Charsets.ISO_8859_1))
            u32(3L)
            u64(tensors)
            u64(keys)
        }

        fun raw(bytes: ByteArray) {
            out.write(bytes)
            position += bytes.size
        }

        fun u32(value: Long) = raw(le32(value))

        fun u64(value: Long) = raw(le64(value))

        /** A string as the format stores it. */
        fun text(value: String) = raw(textOf(value))

        /** The block, written [count] times in a row. */
        fun times(count: Int, block: ByteArray) {
            for (index in 0 until count) out.write(block)
            position += count.toLong() * block.size
        }

        /** Zero bytes, written in blocks. */
        fun fill(bytes: Long) {
            var left = bytes
            while (left > 0) {
                val size = minOf(left, ZEROES.size.toLong()).toInt()
                out.write(ZEROES, 0, size)
                left -= size
            }
            position += bytes
        }

        /** Zero bytes up to the next multiple of [alignment], as a writer pads the header. */
        fun pad(alignment: Long) = fill((alignment - position % alignment) % alignment)

        /**
         * Ends the file with one small tensor and its data: the file then holds everything it
         * declares, and only what the test wrote before the tensor can be refused.
         */
        fun endWithASmallTensor() {
            // token_embd.weight, eight floats: thirty two bytes at the offset 0.
            text("token_embd.weight")
            u32(1L)
            u64(8L)
            u32(TENSOR_F32.toLong())
            u64(0L)
            pad(32L)
            fill(32L)
        }

        override fun close() = out.close()
    }

    /**
     * The verdict of the guard, or a failure when the guard throws: the verdict must never be
     * an exception, not even for a file that is garbage.
     */
    private fun verdictOf(file: File): GgufMetadataGuard.Result = try {
        GgufMetadataGuard.validate(file)
    } catch (thrown: Throwable) {
        fail("the guard threw ${thrown.javaClass.name} on ${file.name}: $thrown")
        throw thrown
    }

    /** The reason of the refusal; the test fails when the file is accepted. */
    private fun refusalOf(file: File): String {
        val verdict = verdictOf(file)
        assertTrue("the file ${file.name} was accepted", verdict is GgufMetadataGuard.Result.Invalid)
        return (verdict as GgufMetadataGuard.Result.Invalid).reason
    }

    /**
     * A model of the keyboard with the keys and the tensors a real file holds.
     *
     * The tensors are `token_embd.weight` (f32, 8 by 3: 96 bytes), `output.weight` (q8_0, 32
     * by 3: three blocks of 34 bytes) and `layer_norm.weight` (f32, 8: 32 bytes). Each one
     * starts at a multiple of 32, so the data section holds 96 + 128 + 32 = 256 bytes.
     */
    private fun keyboardModel(): Gguf = Gguf().apply {
        putString("general.architecture", "llama")
        putString("general.name", "ru_keyboard_Q6_K")
        putString("general.author", "someone")
        putString("general.description", "A model of the keyboard for the tests.")
        putString("general.license", "MIT")
        putString("general.url", "https://example.org/models/ru_keyboard_Q6_K.gguf")
        putString("general.version", "v1.0")
        putU32("general.file_type", 15)
        putU32("general.quantization_version", 2)
        putU32("general.alignment", 32)
        putString("keyboardlm.languages", "ru en")
        putString("keyboardlm.features", "base_v1 inverted_space xbu_char_autocorrect_v1")
        putU32("keyboardlm.finetuning_count", 0)
        putString("keyboardlm.history", "")
        putString("keyboardlm.ext_tokenizer_type", "sentencepiece")
        putArray("keyboardlm.ext_tokenizer_data", TYPE_U8, byteArrayOf(0x0a, 0x12, 0x0a, 0x0a, 0x00))
        putString("tokenizer.ggml.model", "llama")
        putStringArray("tokenizer.ggml.tokens", listOf("<unk>", "<s>", "</s>"))
        putArray("tokenizer.ggml.scores", TYPE_F32, le32(0) + le32(0) + le32(0))
        putArray("tokenizer.ggml.token_type", TYPE_I32, le32(2) + le32(3) + le32(3))
        putStringArray("tokenizer.ggml.merges", listOf("▁ t", "e r"))
        putU32("tokenizer.ggml.bos_token_id", 1)
        tensor("token_embd.weight", TENSOR_F32, 8, 3)
        tensor("output.weight", TENSOR_Q8_0, 32, 3)
        tensor("layer_norm.weight", TENSOR_F32, 8)
    }
}

// The identifiers of the types of a VALUE, the ones of the enum gguf_type.
private const val TYPE_U8 = 0L
private const val TYPE_I8 = 1L
private const val TYPE_U32 = 4L
private const val TYPE_I32 = 5L
private const val TYPE_F32 = 6L
private const val TYPE_STRING = 8L
private const val TYPE_ARRAY = 9L
private const val TYPE_U64 = 10L
private const val TYPE_I64 = 11L
private const val TYPE_COUNT = 13L

// The identifiers of two types of a TENSOR, the ones of the enum ggml_type.
private const val TENSOR_F32 = 0
private const val TENSOR_Q8_0 = 8

/** The layout of the types of tensor of the tests: the bytes of one block and its elements. */
private val BLOCKS = mapOf(TENSOR_F32 to (4L to 1L), TENSOR_Q8_0 to (34L to 32L))

/** The block the big files of the tests are filled with. */
private val ZEROES = ByteArray(64 * 1024)

/**
 * The layout the writer gives a type of tensor. A type the tests name to see it refused has
 * no layout of its own: the writer gives it four bytes per element, so that the file is whole
 * and the guard meets the type where it looks for it.
 */
private fun layoutOf(type: Int): Pair<Long, Long> = BLOCKS[type] ?: (4L to 1L)

/** A u32 in the little endian order of the format. */
private fun le32(value: Long): ByteArray = ByteArray(4) { ((value shr (8 * it)) and 0xFF).toByte() }

/** A u64 in the little endian order of the format. */
private fun le64(value: Long): ByteArray = ByteArray(8) { ((value shr (8 * it)) and 0xFF).toByte() }

/** A string as the format stores it: its length in bytes, then its bytes in UTF 8. */
private fun textOf(text: String): ByteArray {
    val bytes = text.toByteArray(Charsets.UTF_8)
    return le64(bytes.size.toLong()) + bytes
}

/**
 * The writer of a small GGUF file for the tests.
 *
 * It writes the numbers of the format by hand and knows nothing of the guard. A key that is
 * put twice with [replace] changes its value in the place it holds in the file; a key that is
 * put twice with [put] is in the file twice, as a broken writer would leave it.
 */
private class Gguf {
    private class Entry(val key: String, val type: Long, val value: ByteArray)

    private class Tensor(val name: String, val type: Int, val shape: LongArray)

    private val entries = mutableListOf<Entry>()
    private val tensors = mutableListOf<Tensor>()

    /** The version of the format the file declares. */
    var version = 3L

    /** What the header says about the keys, when it lies; null when it tells the truth. */
    var declaredKeyCount: Long? = null

    /** What the header says about the tensors, when it lies; null when it tells the truth. */
    var declaredTensorCount: Long? = null

    fun put(key: String, type: Long, value: ByteArray): Gguf = apply { entries.add(Entry(key, type, value)) }

    fun putString(key: String, text: String): Gguf = put(key, TYPE_STRING, textOf(text))

    fun putU32(key: String, value: Long): Gguf = put(key, TYPE_U32, le32(value))

    /** The size in bytes of the types of a value of a fixed size; the string and the array have none. */
    private val sizes = longArrayOf(1, 1, 2, 2, 4, 4, 4, 1, 0, 0, 8, 8, 8)

    /** An array whose elements are the given bytes: the count the file declares is the count of the ELEMENTS. */
    fun putArray(key: String, elementType: Long, bytes: ByteArray): Gguf {
        val count = bytes.size / sizes[elementType.toInt()]
        return put(key, TYPE_ARRAY, le32(elementType) + le64(count) + bytes)
    }

    fun putStringArray(key: String, texts: List<String>): Gguf =
        put(key, TYPE_ARRAY, le32(TYPE_STRING.toLong()) + le64(texts.size.toLong()) + texts.flatMap { textOf(it).toList() }.toByteArray())

    /** Changes the value of a key that is already in the file, in its place. */
    fun replace(key: String, type: Long, value: ByteArray): Gguf = apply {
        val index = entries.indexOfFirst { it.key == key }
        check(index >= 0) { "the key $key is not in the file" }
        entries[index] = Entry(key, type, value)
    }

    fun tensor(name: String, type: Int, vararg shape: Long): Gguf = apply { tensors.add(Tensor(name, type, shape)) }

    /** The same keys and no tensor at all. */
    fun withoutTensors(): Gguf = apply { tensors.clear() }

    /**
     * The bytes of the file.
     *
     * @param dataBytes the bytes of the data section the file really holds; by default every
     *        byte the tensors need.
     */
    fun build(dataBytes: Int = dataBytesOfTheTensors()): ByteArray {
        val header = ByteArrayOutputStream()
        header.write("GGUF".toByteArray(Charsets.ISO_8859_1))
        header.write(le32(version))
        header.write(le64(declaredTensorCount ?: tensors.size.toLong()))
        header.write(le64(declaredKeyCount ?: entries.size.toLong()))
        for (entry in entries) {
            header.write(textOf(entry.key))
            header.write(le32(entry.type.toLong()))
            header.write(entry.value)
        }

        // Every tensor starts at a multiple of 32, the alignment of the model of the tests.
        var offset = 0L
        for (tensor in tensors) {
            val (bytes, elements) = layoutOf(tensor.type)
            var count = 1L
            for (extent in tensor.shape) count *= extent
            header.write(textOf(tensor.name))
            header.write(le32(tensor.shape.size.toLong()))
            for (extent in tensor.shape) header.write(le64(extent))
            header.write(le32(tensor.type.toLong()))
            header.write(le64(offset))
            offset += (count / elements * bytes + 31) / 32 * 32
        }

        val padding = (32 - header.size() % 32) % 32
        return header.toByteArray() + ByteArray(padding) + ByteArray(dataBytes)
    }

    /** The bytes the tensors of the file need, every one padded to a multiple of 32. */
    private fun dataBytesOfTheTensors(): Int {
        var total = 0L
        for (tensor in tensors) {
            val (bytes, elements) = layoutOf(tensor.type)
            var count = 1L
            for (extent in tensor.shape) count *= extent
            total += (count / elements * bytes + 31) / 32 * 32
        }
        return total.toInt()
    }
}
