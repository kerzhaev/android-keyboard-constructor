/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.voicepostprocess

import java.io.BufferedInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import org.futo.inputmethod.latin.engine.models.GgufMetadataGuard

/**
 * Checks that an instruct model is one the engine of the keyboard runs, BEFORE
 * the native code opens it.
 *
 * The engine is the llama.cpp the keyboard carries. It does not validate a
 * file: on a value it does not expect it stops the WHOLE PROCESS, and with it
 * the keyboard. The [GgufMetadataGuard] reads the header of the format (the
 * magic, the counts, the tensors, the end of the file) and refuses what no
 * reader survives; it passes over the VALUES of the metadata, because the
 * reader of the keyboard does not read them. The engine of the instruct model
 * does: this guard reads the values the engine reads and refuses the file when
 * the engine would stop the process, or would run a model it cannot run well.
 *
 * WHAT IS REFUSED, and why the engine would not survive it:
 *
 *  - a file the [GgufMetadataGuard] refuses (the magic, the version, the
 *    tensors, a file that ends before its tensors do);
 *  - `general.file_type` of another type than `u32`: the engine reads it with
 *    a getter that stops the process on another type;
 *  - `llama.rope.scaling.type` that is not `none`, `linear` or `yarn` (the
 *    Llama 3 models say `llama3`): an assertion of the engine;
 *  - a token or a merge of the vocabulary that is an EMPTY string: an assertion
 *    of the engine while it reads the vocabulary;
 *  - a token that is there twice: an assertion of the engine;
 *  - a vocabulary of the GPT-2 tokenizer that holds no token for the line feed:
 *    an assertion of the engine;
 *  - `tokenizer.ggml.tokens` that is not an array of strings, and the scores
 *    and the types of the tokens that are shorter than the vocabulary: the
 *    engine reads the array as strings and the scores by index, unchecked;
 *  - a model without attention heads (the engine divides by the count), and a
 *    count of heads of the keys that does not divide the count of heads.
 *
 * WHAT IS REFUSED, because the engine cannot run it well:
 *
 *  - an architecture other than `llama`: the compact instruct models the
 *    post-processing is made for (Llama 2, TinyLlama, Mistral, Zephyr) are of
 *    that architecture; the other architectures of the engine have no format of
 *    a chat this module writes, and the architectures it does not know are
 *    refused by the engine itself;
 *  - a tokenizer other than `llama` and `gpt2`, and a pre-tokenizer other than
 *    `default`: the engine cuts the text with the rules of the Llama models
 *    only, and a model trained with other rules reads its prompt wrongly;
 *  - a model whose sizes are out of reason (an embedding of 8 or of 65536, no
 *    layer), whose rotary size is not the size of a head, and without the keys
 *    the engine requires.
 *
 * The guard reads the METADATA of the file only: a few megabytes at the start
 * of the file. The weights are never read. Nothing of the Android framework is
 * needed: the guard runs on a plain JVM.
 *
 * The verdict is never an exception: a file that cannot be read is an
 * [Result.Invalid] with the reason. The reason names the key, the type or the
 * place of the file that is wrong: it is written to the log, and the user who
 * imports a model reads it.
 */
object VoicePostProcessModelGuard {

    sealed class Result {

        /** The engine may open the file. */
        data object Valid : Result()

        /**
         * The engine must not open the file.
         *
         * @param reason the diagnostic: what is wrong with the file, in the terms of
         *        the format (the name of the key, the name of the type, the place of the file).
         */
        data class Invalid(val reason: String) : Result()
    }

    /**
     * Checks the model of the file.
     *
     * @return [Result.Valid] when the engine may open the file, and [Result.Invalid]
     *         with the reason when it may not. The call throws nothing.
     */
    fun validate(file: File): Result {
        // The header of the format first: the magic, the version, the tensors,
        // the end of the file.
        when (val header = GgufMetadataGuard.validate(file)) {
            is GgufMetadataGuard.Result.Invalid -> return Result.Invalid(header.reason)
            GgufMetadataGuard.Result.Valid -> Unit
        }
        return try {
            FileInputStream(file).use { stream -> check(Metadata(BufferedInputStream(stream, WINDOW_BYTES))) }
        } catch (refusal: Refusal) {
            Result.Invalid(refusal.reason)
        } catch (eof: EOFException) {
            Result.Invalid("the file is truncated: it ends inside its metadata")
        } catch (io: IOException) {
            Result.Invalid("the metadata of the file could not be read: ${io.javaClass.simpleName}")
        } catch (t: Throwable) {
            // A file that changed between the two reads, or a number the reader
            // cannot hold: the file is not trusted any more.
            Result.Invalid("the metadata of the file could not be read: ${t.javaClass.simpleName}")
        }
    }

    /**
     * The reason the engine must not open the file, or null when it may.
     */
    fun refusalReasonOf(file: File): String? = when (val check = validate(file)) {
        Result.Valid -> null
        is Result.Invalid -> check.reason
    }

    // ----------------------------------------------------------------------------------------
    // The names of the format
    // ----------------------------------------------------------------------------------------

    /** The architecture the engine runs with a format of a chat: the Llama family. */
    private const val SUPPORTED_ARCHITECTURE = "llama"

    /** The tokenizers the engine knows: the sentence piece of Llama and the byte pair of GPT-2. */
    private val SUPPORTED_TOKENIZERS = setOf("llama", "gpt2")

    /** The tokenizer that is a sentence piece model. */
    private const val TOKENIZER_SENTENCE_PIECE = "llama"

    /** The pre-tokenizer of the Llama models; any other one cuts the text with other rules. */
    private const val DEFAULT_PRE_TOKENIZER = "default"

    /** The rope scalings the engine knows: anything else is an assertion of the engine. */
    private val KNOWN_ROPE_SCALINGS = setOf("none", "linear", "yarn")

    /** The token of a sentence piece vocabulary that is the line feed. */
    private const val SENTENCE_PIECE_LINE_FEED = "<0x0A>"

    /** The token of a GPT-2 vocabulary that is the line feed (U+010A). */
    private const val GPT2_LINE_FEED = "\u010A"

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
    private fun typeName(type: Long): String = when (type) {
        TYPE_UINT8 -> "u8"
        TYPE_INT8 -> "i8"
        TYPE_UINT16 -> "u16"
        TYPE_INT16 -> "i16"
        TYPE_UINT32 -> "u32"
        TYPE_INT32 -> "i32"
        TYPE_FLOAT32 -> "f32"
        TYPE_BOOL -> "bool"
        TYPE_STRING -> "string"
        TYPE_ARRAY -> "array"
        TYPE_UINT64 -> "u64"
        TYPE_INT64 -> "i64"
        TYPE_FLOAT64 -> "f64"
        else -> "the type #$type"
    }

    /** The size in bytes of the types of a fixed size; the string and the array have none. */
    private val TYPE_SIZES = longArrayOf(1, 1, 2, 2, 4, 4, 4, 1, 0, 0, 8, 8, 8)

    /** The keys the engine reads as a string. */
    private val STRING_KEYS = setOf(
        "general.architecture",
        "llama.rope.scaling.type",
        "tokenizer.ggml.model",
        "tokenizer.ggml.pre",
    )

    /** The keys the engine reads as a whole number of 32 bits. */
    private val U32_KEYS = setOf(
        "general.file_type",
        "llama.context_length",
        "llama.embedding_length",
        "llama.feed_forward_length",
        "llama.attention.head_count",
        "llama.attention.head_count_kv",
        "llama.block_count",
        "llama.rope.dimension_count",
        "tokenizer.ggml.bos_token_id",
        "tokenizer.ggml.eos_token_id",
        "tokenizer.ggml.unknown_token_id",
        "tokenizer.ggml.sep_token_id",
        "tokenizer.ggml.padding_token_id",
        "tokenizer.ggml.add_bos_token_id",
        "tokenizer.ggml.add_eos_token_id",
    )

    /** The keys the engine reads as a floating point number of 32 bits. */
    private val F32_KEYS = setOf(
        "llama.attention.layer_norm_rms_epsilon",
        "llama.rope.freq_base",
        "llama.rope.scaling.factor",
        "llama.rope.scale_linear",
    )

    /** The keys the engine reads as a boolean. */
    private val BOOL_KEYS = setOf(
        "llama.rope.scaling.finetuned",
        "tokenizer.ggml.add_bos_token",
        "tokenizer.ggml.add_eos_token",
    )

    /** The arrays of strings the engine reads. */
    private val STRING_ARRAY_KEYS = setOf("tokenizer.ggml.tokens", "tokenizer.ggml.merges")

    private const val KEY_ARCHITECTURE = "general.architecture"
    private const val KEY_ROPE_SCALING = "llama.rope.scaling.type"
    private const val KEY_CONTEXT = "llama.context_length"
    private const val KEY_EMBEDDING = "llama.embedding_length"
    private const val KEY_FEED_FORWARD = "llama.feed_forward_length"
    private const val KEY_HEADS = "llama.attention.head_count"
    private const val KEY_HEADS_KV = "llama.attention.head_count_kv"
    private const val KEY_LAYERS = "llama.block_count"
    private const val KEY_ROTARY = "llama.rope.dimension_count"
    private const val KEY_TOKENIZER = "tokenizer.ggml.model"
    private const val KEY_PRE_TOKENIZER = "tokenizer.ggml.pre"
    private const val KEY_TOKENS = "tokenizer.ggml.tokens"
    private const val KEY_MERGES = "tokenizer.ggml.merges"
    private const val KEY_SCORES = "tokenizer.ggml.score"
    private const val KEY_TOKEN_TYPES = "tokenizer.ggml.token_type"
    private const val KEY_NORM = "llama.attention.layer_norm_rms_epsilon"

    // ----------------------------------------------------------------------------------------
    // The limits
    // ----------------------------------------------------------------------------------------

    /** The most metadata keys the guard reads. A model holds a few dozens. */
    private const val MAX_METADATA_KEYS = 65_536L

    /** The longest string the guard passes over, in bytes. No metadata is this long. */
    private const val MAX_STRING_BYTES = 64L * 1024 * 1024

    /** The most strings an array of strings holds. A vocabulary is far below. */
    private const val MAX_STRINGS_IN_AN_ARRAY = 1_048_576L

    /** The longest array of values of a fixed size, in bytes. The scores of a vocabulary are far below. */
    private const val MAX_ARRAY_BYTES = 256L * 1024 * 1024

    /** The bytes of the file the guard holds in memory at a time. */
    private const val WINDOW_BYTES = 256 * 1024

    /** The embedding of a model the engine runs: below the smallest head, above the biggest model of the phone. */
    private const val MIN_EMBEDDING = 64L
    private const val MAX_EMBEDDING = 8192L

    /** The layers of a model the engine runs. */
    private const val MAX_LAYERS = 256L

    /** The heads of a model the engine runs. */
    private const val MAX_HEADS = 256L

    /** The context and the feed forward of a model the engine runs: the numbers are stored on 32 bits. */
    private const val MAX_U32 = 0xFFFF_FFFFL

    // ----------------------------------------------------------------------------------------
    // The check
    // ----------------------------------------------------------------------------------------

    /**
     * The refusal of the guard. It carries the reason from the place of the file that
     * is wrong to [validate], where it becomes a verdict. The caller never sees it.
     */
    private class Refusal(val reason: String) : Exception(reason)

    private fun refuse(reason: String): Nothing = throw Refusal(reason)

    /** The values the guard keeps from the metadata of one file. */
    private class Model {
        var architecture: String? = null
        var ropeScaling: String? = null
        var tokenizer: String? = null
        var preTokenizer: String? = null
        val numbers = HashMap<String, Long>()
        var hasNorm = false
        var tokenCount = -1L
        var tokensHaveSentencePieceLineFeed = false
        var tokensHaveGpt2LineFeed = false
        var mergeCount = -1L
        var scoreType = -1L
        var scoreCount = -1L
        var tokenTypeType = -1L
        var tokenTypeCount = -1L

        fun number(key: String): Long? = numbers[key]
    }

    private fun check(metadata: Metadata): Result {
        val magic = String(metadata.bytes(4), Charsets.ISO_8859_1)
        if (magic != "GGUF") {
            // The header guard said so already: the file changed between the two reads.
            refuse("the file does not start with the magic GGUF: its first four bytes are ${hexOf(magic)}")
        }
        val version = metadata.u32()
        if (version != 2L && version != 3L) {
            refuse("the version of the format is $version, expected 2 or 3")
        }
        val tensorCount = metadata.u64()
        val keyCount = metadata.u64()
        if (keyCount < 0 || keyCount > MAX_METADATA_KEYS) {
            refuse("the header declares ${unsigned(keyCount)} metadata keys, more than the $MAX_METADATA_KEYS the guard reads")
        }
        if (tensorCount < 0L) {
            refuse("the header declares ${unsigned(tensorCount)} tensors")
        }

        val model = Model()
        val seen = HashSet<String>()
        repeat(keyCount.toInt()) { index ->
            val name = keyName(metadata, index)
            val type = metadata.u32()
            if (type < 0 || type >= TYPE_COUNT) {
                refuse("the key ${keyOf(name, index)} has the type #$type, which the format does not define")
            }
            // Only the FIRST occurrence of a key counts: it is the one the engine
            // finds. A later occurrence of the same key is passed over.
            val key = if (name != null && seen.add(name)) name else null
            if (key == null) {
                skipValue(metadata, type, "the value of ${keyOf(name, index)}")
                return@repeat
            }
            when {
                key in STRING_KEYS -> {
                    expect(type, TYPE_STRING, key)
                    readModelString(metadata, model, key)
                }
                key in U32_KEYS -> {
                    expect(type, TYPE_UINT32, key)
                    model.numbers[key] = metadata.u32()
                }
                key in F32_KEYS -> {
                    expect(type, TYPE_FLOAT32, key)
                    metadata.f32()
                    if (key == KEY_NORM) model.hasNorm = true
                }
                key in BOOL_KEYS -> {
                    expect(type, TYPE_BOOL, key)
                    metadata.skip(1)
                }
                key == KEY_TOKENS || key == KEY_MERGES -> readStrings(metadata, model, key, type)
                key == KEY_SCORES -> {
                    val (elementType, count) = readArrayShape(metadata, key, type)
                    model.scoreType = elementType
                    model.scoreCount = count
                }
                key == KEY_TOKEN_TYPES -> {
                    val (elementType, count) = readArrayShape(metadata, key, type)
                    model.tokenTypeType = elementType
                    model.tokenTypeCount = count
                }
                else -> skipValue(metadata, type, "the value of the key $key")
            }
        }
        return judge(model)
    }

    /** The key of the metadata at [index], or null when its name is not text: the engine does not find it. */
    private fun keyName(metadata: Metadata, index: Int): String? {
        val name = metadata.stringBytes()
        return try {
            decodeUtf8(name)
        } catch (notText: CharacterCodingException) {
            null
        }
    }

    private fun keyOf(key: String?, index: Int): String = if (key == null) "the key #$index" else "the key $key"

    /** Refuses a key whose type is not the one the engine reads it with. */
    private fun expect(type: Long, expected: Long, key: String) {
        if (type != expected) {
            refuse("the key $key has the type ${typeName(type)}, expected ${typeName(expected)}: the engine does not read it")
        }
    }

    private fun readModelString(metadata: Metadata, model: Model, key: String) {
        val value = decodeUtf8(metadata.stringBytes())
        when (key) {
            KEY_ARCHITECTURE -> model.architecture = value
            KEY_ROPE_SCALING -> model.ropeScaling = value
            KEY_TOKENIZER -> model.tokenizer = value
            KEY_PRE_TOKENIZER -> model.preTokenizer = value
        }
    }

    /**
     * Reads an array of strings (the vocabulary, or the merges of a byte pair tokenizer).
     *
     * Every string is read: an empty one and a doubled one are what the engine
     * stops the process on.
     */
    private fun readStrings(metadata: Metadata, model: Model, key: String, type: Long) {
        if (type != TYPE_ARRAY) {
            refuse("the key $key has the type ${typeName(type)}, expected an array of strings: the engine does not read it")
        }
        val elementType = metadata.u32()
        if (elementType != TYPE_STRING) {
            refuse("the array $key holds values of the type ${typeName(elementType)}, expected strings: the engine reads them as strings")
        }
        val count = metadata.arrayCount()
        val isVocabulary = key == KEY_TOKENS
        val vocabulary = if (isVocabulary) HashSet<String>(capacityOf(count)) else null
        for (i in 0 until count.toInt()) {
            val raw = metadata.stringBytes()
            if (raw.isEmpty()) {
                refuse("the array $key holds an empty string at the position $i: the engine stops the process on it")
            }
            val text = try {
                decodeUtf8(raw)
            } catch (notText: CharacterCodingException) {
                refuse("the array $key holds a string that is not text in UTF-8 at the position $i")
            }
            if (isVocabulary) {
                if (!vocabulary!!.add(text)) {
                    refuse("the array $key holds the token '$text' twice (the position $i): the engine stops the process on it")
                }
                if (text == SENTENCE_PIECE_LINE_FEED) model.tokensHaveSentencePieceLineFeed = true
                if (text == GPT2_LINE_FEED) model.tokensHaveGpt2LineFeed = true
            }
        }
        if (isVocabulary) {
            model.tokenCount = count
        } else {
            model.mergeCount = count
        }
    }

    /** Reads the shape of an array of values of a fixed size and passes over its values. */
    private fun readArrayShape(metadata: Metadata, key: String, type: Long): Pair<Long, Long> {
        if (type != TYPE_ARRAY) {
            refuse("the key $key has the type ${typeName(type)}, expected an array: the engine does not read it")
        }
        val elementType = metadata.u32()
        if (elementType < 0 || elementType >= TYPE_COUNT || TYPE_SIZES[elementType.toInt()] == 0L) {
            refuse("the array $key holds values of the type ${typeName(elementType)}, expected numbers")
        }
        val count = metadata.arrayCount()
        metadata.skip(count * TYPE_SIZES[elementType.toInt()])
        return elementType to count
    }

    /** The first table of the hash set of the strings of an array. */
    private fun capacityOf(count: Long): Int = (count / 0.75f).toInt() + 1

    private fun skipValue(metadata: Metadata, type: Long, what: String) {
        when (type) {
            TYPE_STRING -> metadata.stringBytes()
            TYPE_ARRAY -> {
                val elementType = metadata.u32()
                if (elementType < 0 || elementType >= TYPE_COUNT) {
                    refuse("$what is an array of the type #$elementType, which the format does not define")
                }
                if (elementType == TYPE_STRING) {
                    val count = metadata.arrayCount()
                    repeat(count.toInt()) { metadata.stringBytes() }
                } else {
                    val count = metadata.arrayCount()
                    val bytes = count * TYPE_SIZES[elementType.toInt()]
                    if (bytes > MAX_ARRAY_BYTES) {
                        refuse("$what is an array of ${unsigned(bytes)} bytes, more than the $MAX_ARRAY_BYTES the guard passes over")
                    }
                    metadata.skip(bytes)
                }
            }
            else -> {
                val size = TYPE_SIZES[type.toInt()]
                if (size == 0L) refuse("$what has the type ${typeName(type)}, which has no size")
                metadata.skip(size)
            }
        }
    }

    /** The count of the elements of an array, checked before a single one is read. */
    private fun Metadata.arrayCount(): Long {
        val count = u64()
        if (count < 0 || count > MAX_STRINGS_IN_AN_ARRAY) {
            refuse("an array declares ${unsigned(count)} elements, more than the $MAX_STRINGS_IN_AN_ARRAY the guard reads")
        }
        return count
    }

    /** The values of the metadata, judged against what the engine runs. */
    private fun judge(model: Model): Result {
        // ---- what the engine would not survive
        val scaling = model.ropeScaling
        if (scaling != null && scaling !in KNOWN_ROPE_SCALINGS) {
            refuse("the key $KEY_ROPE_SCALING says '$scaling': the engine stops the process on a scaling it does not know")
        }
        // ---- what the engine cannot run well
        val architecture = model.architecture ?: refuse("the file does not say its architecture (the key $KEY_ARCHITECTURE)")
        if (architecture != SUPPORTED_ARCHITECTURE) {
            refuse(
                "the architecture '$architecture' is not run by the engine of the keyboard: it runs the Llama architecture " +
                    "(Llama 2, TinyLlama, Mistral, Zephyr)",
            )
        }
        val tokenizer = model.tokenizer ?: refuse("the file does not say its tokenizer (the key $KEY_TOKENIZER)")
        if (tokenizer !in SUPPORTED_TOKENIZERS) {
            refuse("the tokenizer '$tokenizer' is not run by the engine of the keyboard: it runs 'llama' and 'gpt2'")
        }
        val preTokenizer = model.preTokenizer
        if (preTokenizer != null && preTokenizer != DEFAULT_PRE_TOKENIZER) {
            refuse("the pre-tokenizer '$preTokenizer' is not run by the engine of the keyboard: the text would be cut into tokens wrongly")
        }
        if (model.tokenCount < 1L) {
            refuse("the vocabulary of the model is empty (the key $KEY_TOKENS)")
        }
        if (model.scoreCount >= 0 && (model.scoreType != TYPE_FLOAT32 || model.scoreCount < model.tokenCount)) {
            refuse("the array $KEY_SCORES does not match the vocabulary: the engine reads its values by the index of a token")
        }
        if (model.tokenTypeCount >= 0 && (model.tokenTypeType != TYPE_INT32 || model.tokenTypeCount < model.tokenCount)) {
            refuse("the array $KEY_TOKEN_TYPES does not match the vocabulary: the engine reads its values by the index of a token")
        }
        if (tokenizer == TOKENIZER_SENTENCE_PIECE) {
            if (!model.tokensHaveSentencePieceLineFeed) {
                refuse("the vocabulary holds no token for the line feed ($SENTENCE_PIECE_LINE_FEED): the engine needs it")
            }
        } else {
            if (model.mergeCount <= 0L) {
                refuse("the file does not say the merges of the tokenizer (the key $KEY_MERGES)")
            }
            if (!model.tokensHaveGpt2LineFeed) {
                refuse("the vocabulary holds no token for the line feed: the engine stops the process on it")
            }
        }

        // ---- the sizes of the model
        val embedding = required(model, KEY_EMBEDDING)
        val heads = required(model, KEY_HEADS)
        val layers = required(model, KEY_LAYERS)
        val feedForward = required(model, KEY_FEED_FORWARD)
        val context = required(model, KEY_CONTEXT)
        if (embedding < MIN_EMBEDDING || embedding > MAX_EMBEDDING) {
            refuse("the key $KEY_EMBEDDING says $embedding: the engine runs a model whose embedding is between $MIN_EMBEDDING and $MAX_EMBEDDING")
        }
        if (heads < 1L || heads > MAX_HEADS || embedding % heads != 0L) {
            refuse("the key $KEY_HEADS says $heads for an embedding of $embedding: the engine divides the embedding by the count of heads")
        }
        val headSize = embedding / heads
        val headsKv = model.number(KEY_HEADS_KV) ?: heads
        if (headsKv < 1L || headsKv > heads || heads % headsKv != 0L) {
            refuse("the key $KEY_HEADS_KV says $headsKv for $heads heads: the count must divide the count of heads")
        }
        val rotary = model.number(KEY_ROTARY) ?: headSize
        if (rotary != headSize) {
            refuse("the key $KEY_ROTARY says $rotary, expected $headSize (the embedding divided by the heads): the engine refuses the model")
        }
        if (layers < 1L || layers > MAX_LAYERS) {
            refuse("the key $KEY_LAYERS says $layers: the engine runs a model of 1 to $MAX_LAYERS layers")
        }
        if (feedForward < 1L || context < 1L || context > MAX_U32) {
            refuse("the keys $KEY_FEED_FORWARD and $KEY_CONTEXT must say numbers above zero: ${feedForward} and $context")
        }
        if (!model.hasNorm) {
            refuse("the file does not say the epsilon of the normalization (the key llama.attention.layer_norm_rms_epsilon)")
        }
        return Result.Valid
    }

    private fun required(model: Model, key: String): Long = model.number(key)
        ?: refuse("the file does not say $key: the engine requires it")

    // ----------------------------------------------------------------------------------------
    // The reading
    // ----------------------------------------------------------------------------------------

    /**
     * The reader of the metadata of one file: little endian, as the format writes.
     *
     * The stream of the platform reads big endian numbers; the numbers are
     * therefore assembled here from their bytes.
     */
    private class Metadata(private val input: InputStream) {

        private val four = ByteArray(4)
        private val eight = ByteArray(8)

        fun u32(): Long {
            read(four)
            return (four[0].toLong() and 0xFF) or
                ((four[1].toLong() and 0xFF) shl 8) or
                ((four[2].toLong() and 0xFF) shl 16) or
                ((four[3].toLong() and 0xFF) shl 24)
        }

        fun u64(): Long {
            read(eight)
            var value = 0L
            for (i in eight.indices.reversed()) {
                value = (value shl 8) or (eight[i].toLong() and 0xFF)
            }
            return value
        }

        fun f32(): Float = Float.fromBits(u32().toInt())

        fun bytes(count: Int): ByteArray = read(ByteArray(count))

        /** A string of the format: its length on 64 bits and its bytes. */
        fun stringBytes(): ByteArray {
            val length = u64()
            if (length < 0 || length > MAX_STRING_BYTES) {
                refuse("a string of the metadata declares ${unsigned(length)} bytes, more than the $MAX_STRING_BYTES the guard reads")
            }
            return bytes(length.toInt())
        }

        /** Reads exactly the bytes of [target]; a file that ends before them is truncated. */
        private fun read(target: ByteArray): ByteArray {
            var done = 0
            while (done < target.size) {
                val count = input.read(target, done, target.size - done)
                if (count < 0) throw EOFException()
                done += count
            }
            return target
        }

        /** Passes over [count] bytes; a file that ends before them is truncated. */
        fun skip(count: Long) {
            var left = count
            while (left > 0L) {
                val passed = input.skip(left)
                if (passed > 0L) {
                    left -= passed
                } else if (input.read() < 0) {
                    throw EOFException()
                } else {
                    left -= 1
                }
            }
        }
    }

    private fun decodeUtf8(bytes: ByteArray): String =
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()

    private fun unsigned(value: Long): String = java.lang.Long.toUnsignedString(value)

    private fun hexOf(text: String): String = buildString {
        for (c in text) {
            val code = c.code and 0xFF
            append(java.lang.Integer.toHexString(code).padStart(2, '0'))
        }
    }
}
