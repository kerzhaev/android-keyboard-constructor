/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.models

import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * Checks the header of a GGUF file before the native reader of the keyboard opens it.
 *
 * The native reader is the ggml the keyboard carries, and it does not validate a file. A
 * metadata key whose type is not the one a getter expects made it abort the whole process
 * (`GGML_ASSERT`, the signal SIGABRT): the keyboard disappeared on every keystroke of the
 * language whose model came from a third-party converter, and it came back only to disappear
 * again. The reader refuses such a file on its own side now; this guard is the second line,
 * on the JVM, where a refusal costs nothing.
 *
 * The guard reads the HEADER of the file only: the magic, the version, the counts, every
 * metadata key and the table of the tensors. The values are skipped and never loaded, so a
 * model of fifty megabytes costs a few thousand small reads. Nothing of the Android framework
 * is needed: the guard runs on a plain JVM.
 *
 * WHAT IS REFUSED. What the native reader cannot survive, and what is not a model of the
 * keyboard:
 *
 *  - a file that does not start with the magic `GGUF`, or whose version is not 2 or 3;
 *  - a file that ends inside its own header, and a length or a count that no file could hold
 *    (the native reader allocates from these numbers before it reads them);
 *  - a file that declares no tensor: it holds no weights and is no model, whatever its keys
 *    say;
 *  - a value of a type the format does not define, and an array of arrays;
 *  - `general.alignment` of another type than `u32`, or equal to zero (the reader divides
 *    by it);
 *  - the keys of the metadata of the keyboard of a wrong type: the five keys `general.name`,
 *    `general.author`, `general.description`, `general.license` and `general.url`, and
 *    `keyboardlm.languages`, `keyboardlm.features`, `keyboardlm.ext_tokenizer_type` and
 *    `keyboardlm.history` must be strings. The OTHER keys `general.*` keep the type their
 *    writer gave them: `general.file_type` and `general.quantization_version` are numbers in
 *    the files llama.cpp writes, and a rule of "every `general.*` is a string" would refuse
 *    every one of them;
 *  - `keyboardlm.finetuning_count` of a type that is not an integer: the converters do not
 *    agree on `u32`, `i32`, `u64` or `i64`, and all four are accepted;
 *  - `keyboardlm.ext_tokenizer_data` that is not an array of bytes (`u8` or `i8`), or that is
 *    empty: an array of `i32` was found in a model in the field, and read as bytes it is not
 *    a SentencePiece model but garbage;
 *  - a tensor of more than four dimensions (the reader writes past its own table), a tensor
 *    of a dimension of zero, and a tensor of a type the reader does not have, the removed
 *    `q4_2` and `q4_3` included (their block is of size zero, and the reader divides by it);
 *  - a file whose tensors reach beyond its end: the reader maps the file and the pages that
 *    are not there kill the process on the first prediction.
 *
 * The verdict is never an exception. A file that cannot be opened, a file that ends too early
 * and a file that declares more than the guard reads are all a [Result.Invalid] with the
 * reason. The reason names the key, the type or the place of the file that is wrong: it is
 * written to the log, and the user who imports a model reads it.
 */
object GgufMetadataGuard {

    sealed class Result {

        /** The native reader may open the file. */
        data object Valid : Result()

        /**
         * The native reader must not open the file.
         *
         * @param reason the diagnostic: what is wrong with the file, in the terms of the
         *        format (the name of the key, the name of the type, the place of the file).
         */
        data class Invalid(val reason: String) : Result()
    }

    /**
     * Checks the header of the file.
     *
     * @return [Result.Valid] when the native reader may open the file, and [Result.Invalid]
     *         with the reason when it may not. The call throws nothing.
     */
    fun validate(file: File): Result {
        if (!file.isFile) {
            return Result.Invalid("the file ${file.name} is not a file")
        }
        return try {
            Header(file).use { header -> check(header) }
        } catch (refusal: Refusal) {
            Result.Invalid(refusal.reason)
        } catch (eof: EOFException) {
            Result.Invalid("the file is truncated: it ends inside its header")
        } catch (io: IOException) {
            Result.Invalid("the header of the file could not be read: ${io.javaClass.simpleName}")
        }
    }

    /**
     * The reason the native reader must not open the file, or null when it may.
     */
    fun refusalReasonOf(file: File): String? = when (val check = validate(file)) {
        Result.Valid -> null
        is Result.Invalid -> check.reason
    }

    /**
     * The models of [models] whose file the native reader may open.
     *
     * Every model whose file is refused is left out of the result and is reported to
     * [onRefused] with its name and the reason of the guard. The language of that model goes
     * on without it, on the dictionary alone, instead of handing the file to the native
     * reader. The order of the models is kept.
     *
     * @param fileOf the file of the model.
     * @param nameOf the name of the model, for the report.
     * @param onRefused called once for every model that is left out.
     */
    fun <K, T> keepingTheFilesTheReaderAccepts(
        models: Map<K, T>,
        fileOf: (T) -> File,
        nameOf: (T) -> String,
        onRefused: (name: String, reason: String) -> Unit,
    ): Map<K, T> {
        val accepted = LinkedHashMap<K, T>()
        for ((key, model) in models) {
            when (val check = validate(fileOf(model))) {
                Result.Valid -> accepted[key] = model
                is Result.Invalid -> onRefused(nameOf(model), check.reason)
            }
        }
        return accepted
    }

    // ----------------------------------------------------------------------------------------
    // The names of the format
    // ----------------------------------------------------------------------------------------

    /**
     * The keys of the metadata of the keyboard that the native reader reads as a string.
     */
    private val STRING_KEYS = listOf(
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

    /** The count of the fine tunings: every integer type is accepted, the reader converts. */
    private const val KEY_FINETUNING_COUNT = "keyboardlm.finetuning_count"

    /** The serialized tokenizer: an array of bytes. */
    private const val KEY_TOKENIZER_DATA = "keyboardlm.ext_tokenizer_data"

    /** The alignment of the data section: the native reader divides by it. */
    private const val KEY_ALIGNMENT = "general.alignment"

    // The types of the values, in the order of the enum `gguf_type` of ggml.
    private const val TYPE_UINT8 = 0L
    private const val TYPE_INT8 = 1L
    private const val TYPE_UINT16 = 2L
    private const val TYPE_INT16 = 3L
    private const val TYPE_UINT32 = 4L
    private const val TYPE_INT32 = 5L
    private const val TYPE_FLOAT32 = 6L
    private const val TYPE_BOOL = 7L
    private const val TYPE_STRING = 8L
    private const val TYPE_ARRAY = 9L
    private const val TYPE_UINT64 = 10L
    private const val TYPE_INT64 = 11L
    private const val TYPE_FLOAT64 = 12L

    /** The first number that is not a type of the format. */
    private const val TYPE_COUNT = 13L

    /** The name of every type: the one ggml prints in its own logs. */
    private val TYPE_NAMES = arrayOf(
        "u8", "i8", "u16", "i16", "u32", "i32", "f32", "bool", "str", "arr", "u64", "i64", "f64",
    )

    /** The size in bytes of the types of a fixed size; the string and the array have none. */
    private val TYPE_SIZES = longArrayOf(1, 1, 2, 2, 4, 4, 4, 1, 0, 0, 8, 8, 8)

    /** The types the count of the fine tunings may have. */
    private val INTEGER_TYPES = listOf(TYPE_UINT32, TYPE_INT32, TYPE_UINT64, TYPE_INT64)

    /** The types the elements of the serialized tokenizer may have. */
    private val BYTE_TYPES = listOf(TYPE_UINT8, TYPE_INT8)

    /**
     * The layout of one block of a type of tensor: its size in bytes and the number of the
     * elements it holds. The numbers are the ones of ggml (`type_traits`). The types ggml has
     * removed (`q4_2`, `q4_3`: a block of size zero), `i16` (a size of zero as well) and every
     * number above the table are NOT here on purpose: the native reader aborts on them.
     */
    private data class BlockLayout(val bytes: Long, val elements: Long)

    /** The types of tensor, in the order of the enum `ggml_type` of ggml. */
    private val TENSOR_TYPES = mapOf(
        0 to BlockLayout(4, 1),       // f32
        1 to BlockLayout(2, 1),       // f16
        2 to BlockLayout(18, 32),     // q4_0
        3 to BlockLayout(20, 32),     // q4_1
        6 to BlockLayout(22, 32),     // q5_0
        7 to BlockLayout(24, 32),     // q5_1
        8 to BlockLayout(34, 32),     // q8_0
        9 to BlockLayout(40, 32),     // q8_1
        10 to BlockLayout(84, 256),   // q2_k
        11 to BlockLayout(110, 256),  // q3_k
        12 to BlockLayout(144, 256),  // q4_k
        13 to BlockLayout(176, 256),  // q5_k
        14 to BlockLayout(210, 256),  // q6_k
        15 to BlockLayout(292, 256),  // q8_k
        16 to BlockLayout(1, 1),      // i8
        18 to BlockLayout(4, 1),      // i32
    )

    // ----------------------------------------------------------------------------------------
    // The limits
    // ----------------------------------------------------------------------------------------

    /** The most metadata keys the guard reads. A model of the keyboard holds a few dozens. */
    private const val MAX_METADATA_KEYS = 65_536L

    /** The most tensors the guard reads the table of. A model of the keyboard holds hundreds. */
    private const val MAX_TENSORS = 1_000_000L

    /** The longest string the guard passes over, in bytes. No metadata is this long. */
    private const val MAX_STRING_BYTES = 16L * 1024 * 1024

    /** The longest array of values of a fixed size, in bytes. A tokenizer is far below. */
    private const val MAX_ARRAY_BYTES = 64L * 1024 * 1024

    /** The most strings an array of strings holds. The vocabulary of a model is far below. */
    private const val MAX_STRINGS_IN_AN_ARRAY = 1_048_576L

    /**
     * The longest name of a key that is compared with the keys of the keyboard, in bytes. A
     * longer name is a key the keyboard does not read: its value is passed over.
     */
    private const val MAX_KEY_NAME_BYTES = 4096

    /** The dimensions a tensor may have: ggml holds four per tensor. */
    private const val MAX_DIMENSIONS = 4L

    /** The alignment the native reader uses when the file does not give one. */
    private const val DEFAULT_ALIGNMENT = 32L

    /** The least bytes a key takes in the file: the length of its name, its type, a value. */
    private const val MIN_KEY_BYTES = 13L

    /**
     * The least bytes the info of a tensor takes: the length of its name, its count of
     * dimensions, one dimension, its type and its offset.
     */
    private const val MIN_TENSOR_INFO_BYTES = 32L

    /** The bytes of the file the reader holds in memory at a time. */
    private const val WINDOW_BYTES = 64 * 1024

    // ----------------------------------------------------------------------------------------
    // The check
    // ----------------------------------------------------------------------------------------

    /**
     * The refusal of the guard. It carries the reason from the place of the file that is
     * wrong to [validate], where it becomes a verdict. The caller never sees it.
     */
    private class Refusal(val reason: String) : Exception(reason)

    private fun check(header: Header): Result {
        val magic = String(header.bytes(4), Charsets.ISO_8859_1)
        if (magic != "GGUF") {
            throw Refusal("the file does not start with the magic GGUF: its first four bytes are ${hexOf(magic)}")
        }
        val version = header.u32()
        if (version != 2L && version != 3L) {
            throw Refusal("the version of the format is $version, expected 2 or 3")
        }
        val tensorCount = header.u64()
        val keyCount = header.u64()

        // The counts are checked before a single one of their entries is read.
        if (keyCount < 0 || keyCount > MAX_METADATA_KEYS) {
            throw Refusal("the header declares ${unsigned(keyCount)} metadata keys, more than the $MAX_METADATA_KEYS the guard reads")
        }
        if (tensorCount < 0 || tensorCount > MAX_TENSORS) {
            throw Refusal("the header declares ${unsigned(tensorCount)} tensors, more than the $MAX_TENSORS the guard reads")
        }
        // A file without a tensor holds no weights: it is not a model, whatever its keys say.
        if (tensorCount == 0L) {
            throw Refusal("the file declares no tensor: it is not a model")
        }
        if (keyCount * MIN_KEY_BYTES > header.remaining) {
            throw Refusal("the file is truncated: it declares $keyCount metadata keys and holds ${header.remaining} bytes")
        }

        // The keys the keyboard reads, with the type the file gives them, in the order of the
        // file. Only the FIRST occurrence of a key counts: it is the one the native reader
        // finds (`gguf_find_key`).
        val declaredTypes = LinkedHashMap<String, Long>()
        var tokenizerElementType = TYPE_UINT8
        var tokenizerBytes = 0L
        var alignment = DEFAULT_ALIGNMENT

        repeat(keyCount.toInt()) { index ->
            val key = keyName(header, index)
            val what = if (key == null) "the key #$index" else "the key $key"
            val type = valueType(header, what)
            // Only the FIRST occurrence of a key counts: it is the one the native reader
            // finds (`gguf_find_key`). A later occurrence of the same key is passed over.
            val isFirst = key != null && !declaredTypes.containsKey(key)
            if (isFirst) {
                declaredTypes[key] = type
            }

            when (type) {
                TYPE_STRING -> skipString(header, "the value of $what")
                TYPE_ARRAY -> {
                    val whatOfArray = "the array " + keyOf(what)
                    val elementType = valueType(header, whatOfArray)
                    if (elementType == TYPE_ARRAY) {
                        throw Refusal("$whatOfArray holds arrays, and the format has no array of arrays")
                    }
                    if (elementType == TYPE_STRING) {
                        // Every string of the array starts with its own length, eight bytes.
                        val count = length(header, whatOfArray, MAX_STRINGS_IN_AN_ARRAY, 8, "strings")
                        repeat(count.toInt()) { skipString(header, whatOfArray) }
                    } else {
                        val size = TYPE_SIZES[elementType.toInt()]
                        val count = length(header, whatOfArray, MAX_ARRAY_BYTES / size, size, "elements")
                        val bytes = count * size
                        header.skip(bytes)
                        if (isFirst && key == KEY_TOKENIZER_DATA) {
                            tokenizerElementType = elementType
                            tokenizerBytes = bytes
                        }
                    }
                }
                else -> {
                    if (isFirst && key == KEY_ALIGNMENT && type == TYPE_UINT32) {
                        alignment = header.u32()
                    } else {
                        header.skip(TYPE_SIZES[type.toInt()])
                    }
                }
            }
        }

        // The keys the keyboard reads, in the order of the file: the first one that is wrong
        // gives the reason.
        for ((key, type) in declaredTypes) {
            val name = TYPE_NAMES[type.toInt()]
            when {
                key == KEY_TOKENIZER_DATA -> when {
                    type != TYPE_ARRAY ->
                        throw Refusal("key $key has the type $name, expected an array of u8 or i8")
                    tokenizerElementType !in BYTE_TYPES ->
                        throw Refusal(
                            "key $key is an array of ${TYPE_NAMES[tokenizerElementType.toInt()]}, " +
                                "expected an array of u8 or i8"
                        )
                    tokenizerBytes == 0L ->
                        throw Refusal("key $key is an empty array, expected a serialized tokenizer")
                }
                key == KEY_FINETUNING_COUNT && type !in INTEGER_TYPES ->
                    throw Refusal("key $key has the type $name, expected one of u32, i32, u64, i64")
                key == KEY_ALIGNMENT && type != TYPE_UINT32 ->
                    throw Refusal("key $key has the type $name, expected u32")
                key == KEY_ALIGNMENT && alignment == 0L ->
                    throw Refusal("key $key is 0, and the native reader divides by it")
                key in STRING_KEYS && type != TYPE_STRING ->
                    throw Refusal("key $key has the type $name, expected str")
            }
        }

        if (tensorCount * MIN_TENSOR_INFO_BYTES > header.remaining) {
            throw Refusal("the file is truncated: it declares $tensorCount tensors and holds ${header.remaining} bytes")
        }

        // The end of the data of the tensor that reaches farthest, counted from the start of
        // the data section.
        var farthestEnd = 0L
        var farthestTensor = ""
        repeat(tensorCount.toInt()) { index ->
            val tensor = tensorName(header, index)
            val dimensions = header.u32()
            if (dimensions < 1 || dimensions > MAX_DIMENSIONS) {
                throw Refusal("the tensor $tensor has $dimensions dimensions, expected between 1 and $MAX_DIMENSIONS")
            }
            var elements = 1L
            repeat(dimensions.toInt()) {
                val extent = header.u64()
                if (extent < 1) {
                    throw Refusal("the tensor $tensor has a dimension of ${unsigned(extent)}")
                }
                elements = product(elements, extent) ?: throw Refusal("the tensor $tensor has more elements than a file can hold")
            }
            val typeId = header.u32()
            val layout = TENSOR_TYPES[typeId.toInt()]
                ?: throw Refusal("the tensor $tensor has the type #$typeId, which the native reader does not have")
            if (elements % layout.elements != 0L) {
                throw Refusal(
                    "the tensor $tensor holds $elements elements, not a multiple of the ${layout.elements} of one block"
                )
            }
            val bytes = product(elements / layout.elements, layout.bytes)
                ?: throw Refusal("the tensor $tensor is bigger than every file")
            val offset = header.u64()
            if (offset < 0) {
                throw Refusal("the tensor $tensor lies at the offset ${unsigned(offset)}")
            }
            val end = offset + bytes
            if (end < 0) {
                throw Refusal("the tensor $tensor lies beyond the end of every file")
            }
            if (end > farthestEnd) {
                farthestEnd = end
                farthestTensor = tensor
            }
        }

        // The data section starts at the first multiple of the alignment after the table.
        val dataStart = (header.position + alignment - 1) / alignment * alignment
        if (farthestEnd > header.fileSize - dataStart) {
            throw Refusal("the file is truncated: the data of the tensor $farthestTensor lies beyond the end of the file")
        }
        return Result.Valid
    }

    /** The name of the key, or null when the name is too long to be a key the keyboard reads. */
    private fun keyName(header: Header, index: Int): String? {
        val what = "the name of the key #$index"
        val length = length(header, what, MAX_STRING_BYTES, 1, "bytes")
        if (length > MAX_KEY_NAME_BYTES) {
            header.skip(length)
            return null
        }
        return String(header.bytes(length.toInt()), Charsets.UTF_8)
    }

    /** The name of a tensor, for the reason; a name that is too long is not read. */
    private fun tensorName(header: Header, index: Int): String {
        val what = "the name of the tensor #$index"
        val length = length(header, what, MAX_STRING_BYTES, 1, "bytes")
        if (length > MAX_KEY_NAME_BYTES) {
            header.skip(length)
            return "#$index"
        }
        return String(header.bytes(length.toInt()), Charsets.UTF_8)
    }

    /** Passes over a string without reading it. */
    private fun skipString(header: Header, what: String) {
        val length = length(header, what, MAX_STRING_BYTES, 1, "bytes")
        header.skip(length)
    }

    /**
     * The type of a value, read and checked: a number the format does not define is refused.
     */
    private fun valueType(header: Header, what: String): Long {
        val type = header.u32()
        if (type >= TYPE_COUNT) {
            throw Refusal("$what has the type #$type, which the GGUF format does not define")
        }
        return type
    }

    /**
     * The length of a string, the count of an array or of a table, read and checked.
     *
     * The count is refused when it is above [limit] or when the file holds fewer bytes than
     * [bytesPerUnit] times the count: the native reader allocates from the count BEFORE it
     * reads, so a count the file cannot hold is where it dies.
     *
     * @param unit the word the reason uses for one entry: bytes, elements or strings.
     */
    private fun length(header: Header, what: String, limit: Long, bytesPerUnit: Long, unit: String): Long {
        val count = header.u64()
        if (count < 0 || count > limit) {
            throw Refusal("$what declares ${unsigned(count)} $unit, more than the $limit the guard reads")
        }
        // The product cannot overflow: the count is at most the limit, and the limit is far
        // below one half of the range of a long even when it is multiplied by eight.
        val bytes = count * bytesPerUnit
        if (bytes > header.remaining) {
            throw Refusal("the file is truncated: $what needs $bytes bytes and the file holds ${header.remaining}")
        }
        return count
    }

    /** The product of two counts, or null when it does not fit in a long. */
    private fun product(a: Long, b: Long): Long? {
        val result = a * b
        return if (a != 0L && result / b != a) null else result
    }

    /** The number as the file holds it: an unsigned sixty four bit value. */
    private fun unsigned(value: Long): String = java.lang.Long.toUnsignedString(value)

    /** The name of a key in a reason; an unnamed key is named by its place. */
    private fun keyOf(what: String): String = what.removePrefix("the key ")

    /** The bytes of a short text as the user of the reason can compare them with a hex editor. */
    private fun hexOf(text: String): String =
        text.toByteArray(Charsets.ISO_8859_1).joinToString(" ") { "%02x".format(it.toInt() and 0xFF) }

    /**
     * Reads the header of the file in the order of the format.
     *
     * The format is little endian. The reader keeps the place in the file and the length of
     * the file, so that a length is checked against the bytes that are left and never against
     * the memory of the device: the only arrays it allocates are the few bytes of a number,
     * of a name and one window of [WINDOW_BYTES].
     *
     * The file is read through the window: a header holds thousands of short strings, and one
     * read per number costs a system call each (measured 24.12.2026: a real model of 48 MB
     * took 137 ms without the window). A value that is passed over is never read at all.
     */
    private class Header(file: File) : AutoCloseable {
        private val input = RandomAccessFile(file, "r")
        private val four = ByteArray(4)
        private val eight = ByteArray(8)
        private val window = ByteArray(WINDOW_BYTES)

        /** The place in the file of the first byte of the window. */
        private var windowStart = 0L

        /** How many bytes of the window were read from the file. */
        private var windowEnd = 0

        /** The place of the reader inside the window. */
        private var windowAt = 0

        /** The length of the file. */
        val fileSize: Long = input.length()

        /** The place of the reader in the file. */
        val position: Long get() = windowStart + windowAt

        /** The bytes the file holds after the place of the reader. */
        val remaining: Long get() = fileSize - position

        /** An unsigned integer of thirty two bits, in a long. */
        fun u32(): Long {
            readInto(four, 4)
            return (four[0].toLong() and 0xFF) or
                ((four[1].toLong() and 0xFF) shl 8) or
                ((four[2].toLong() and 0xFF) shl 16) or
                ((four[3].toLong() and 0xFF) shl 24)
        }

        /** The sixty four bits of the format, as a long. */
        fun u64(): Long {
            readInto(eight, 8)
            var value = 0L
            for (index in eight.indices.reversed()) {
                value = (value shl 8) or (eight[index].toLong() and 0xFF)
            }
            return value
        }

        /** The next [count] bytes. The count is small: it was checked before the call. */
        fun bytes(count: Int): ByteArray {
            val buffer = ByteArray(count)
            readInto(buffer, count)
            return buffer
        }

        /**
         * Moves over the next [count] bytes without reading them. A move beyond the end of
         * the file is a truncated file, and not a silent success.
         */
        fun skip(count: Long) {
            if (count > remaining) {
                throw Refusal("the file is truncated: it ends ${count - remaining} bytes too early")
            }
            val inWindow = windowEnd - windowAt
            if (count <= inWindow) {
                windowAt += count.toInt()
            } else {
                // The window is left behind: the next read starts at the new place.
                windowStart = position + count
                windowAt = 0
                windowEnd = 0
            }
        }

        /** Reads [count] bytes into [target]; the end of the file is an EOFException. */
        private fun readInto(target: ByteArray, count: Int) {
            var done = 0
            while (done < count) {
                if (windowAt == windowEnd) {
                    refill()
                }
                val available = windowEnd - windowAt
                if (available == 0) {
                    throw EOFException()
                }
                val take = minOf(available, count - done)
                System.arraycopy(window, windowAt, target, done, take)
                windowAt += take
                done += take
            }
        }

        /** Reads the next part of the file into the window, from the place of the reader. */
        private fun refill() {
            windowStart += windowEnd
            windowAt = 0
            windowEnd = 0
            input.seek(windowStart)
            val read = input.read(window)
            if (read > 0) {
                windowEnd = read
            }
        }

        override fun close() = input.close()
    }
}
