/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.voicepostprocess

import java.io.ByteArrayOutputStream
import java.io.File

/** A value of a key of the metadata, as the tests write it. */
sealed class GgufValue {
    data class Str(val text: String) : GgufValue()
    data class U32(val value: Long) : GgufValue()
    data class U64(val value: Long) : GgufValue()
    data class F32(val value: Float) : GgufValue()
    data class Bool(val value: Boolean) : GgufValue()
    data class Strings(val items: List<String>) : GgufValue()

    /** An array of strings written as raw bytes: a string that is not text in UTF-8. */
    data class RawStrings(val items: List<ByteArray>) : GgufValue()
    data class Floats(val items: List<Float>) : GgufValue()
    data class Ints(val items: List<Int>) : GgufValue()
    data class U32s(val items: List<Long>) : GgufValue()
}

/**
 * The GGUF files the tests of the post-processing write for themselves.
 *
 * A test never reads a model of the product and never reads the source of an
 * implementation: the files are written here, byte by byte, in the layout of
 * the format. The standard file is a small model of the Llama architecture
 * with a sentence piece tokenizer and one tensor: what the guards accept, and
 * what no engine could ever run.
 */
object GgufTestFiles {

    /** The tokens of the standard model: a sentence piece vocabulary with its byte token for the line feed. */
    val SENTENCE_PIECE_TOKENS: List<String> = listOf("<unk>", "<s>", "</s>", "<0x0A>", "<0x20>", "\u2581a", "\u2581b")

    /** The tokens of the model of the byte pair tokenizer: the line feed is the letter U+010A. */
    val GPT2_TOKENS: List<String> = listOf("!", "\u010A", "\u0120a", "\u0120the")

    /** The type of the values, in the order of the enum of the format. */
    private const val TYPE_UINT32 = 4L
    private const val TYPE_INT32 = 5L
    private const val TYPE_FLOAT32 = 6L
    private const val TYPE_BOOL = 7L
    private const val TYPE_STRING = 8L
    private const val TYPE_ARRAY = 9L
    private const val TYPE_UINT64 = 10L

    /** The embedding of the standard model: the product of the count of heads by the size of a head. */
    const val EMBEDDING: Long = 64L

    /**
     * The keys of the standard model, in the order a converter writes them.
     */
    val LLAMA_KEYS: List<Pair<String, GgufValue>> = listOf(
        "general.architecture" to GgufValue.Str("llama"),
        "general.name" to GgufValue.Str("tiny-chat"),
        "general.file_type" to GgufValue.U32(15),
        "llama.context_length" to GgufValue.U32(2048),
        "llama.embedding_length" to GgufValue.U32(EMBEDDING),
        "llama.feed_forward_length" to GgufValue.U32(32),
        "llama.attention.head_count" to GgufValue.U32(2),
        "llama.attention.head_count_kv" to GgufValue.U32(2),
        "llama.block_count" to GgufValue.U32(1),
        "llama.attention.layer_norm_rms_epsilon" to GgufValue.F32(1e-5f),
        "llama.rope.dimension_count" to GgufValue.U32(EMBEDDING / 2),
        "tokenizer.ggml.model" to GgufValue.Str("llama"),
        "tokenizer.ggml.tokens" to GgufValue.Strings(SENTENCE_PIECE_TOKENS),
        "tokenizer.ggml.token_type" to GgufValue.Ints(SENTENCE_PIECE_TOKENS.map { 1 }),
        "tokenizer.ggml.score" to GgufValue.Floats(SENTENCE_PIECE_TOKENS.map { 0f }),
        "tokenizer.ggml.bos_token_id" to GgufValue.U32(1),
        "tokenizer.ggml.eos_token_id" to GgufValue.U32(2),
    )

    /**
     * The keys of a model of the byte pair tokenizer: the same sizes, the merges of the tokenizer.
     */
    val GPT2_KEYS: List<Pair<String, GgufValue>> = keysOf(
        LLAMA_KEYS,
        "tokenizer.ggml.model" to GgufValue.Str("gpt2"),
        "tokenizer.ggml.tokens" to GgufValue.Strings(GPT2_TOKENS),
        "tokenizer.ggml.token_type" to GgufValue.Ints(GPT2_TOKENS.map { 1 }),
        "tokenizer.ggml.score" to GgufValue.Floats(GPT2_TOKENS.map { 0f }),
        "tokenizer.ggml.merges" to GgufValue.Strings(listOf("\u0120 t", "h e")),
    )

    private fun le32(value: Long): ByteArray = ByteArray(4) { ((value shr (8 * it)) and 0xFF).toByte() }

    private fun le64(value: Long): ByteArray = ByteArray(8) { ((value shr (8 * it)) and 0xFF).toByte() }

    private fun string(out: ByteArrayOutputStream, bytes: ByteArray) {
        out.write(le64(bytes.size.toLong()))
        out.write(bytes)
    }

    private fun string(out: ByteArrayOutputStream, text: String) = string(out, text.toByteArray(Charsets.UTF_8))

    private fun arrayHeader(out: ByteArrayOutputStream, elementType: Long, count: Int) {
        out.write(le32(TYPE_ARRAY))
        out.write(le32(elementType))
        out.write(le64(count.toLong()))
    }

    private fun write(out: ByteArrayOutputStream, value: GgufValue) {
        when (value) {
            is GgufValue.Str -> {
                out.write(le32(TYPE_STRING))
                string(out, value.text)
            }
            is GgufValue.U32 -> {
                out.write(le32(TYPE_UINT32))
                out.write(le32(value.value))
            }
            is GgufValue.U64 -> {
                out.write(le32(TYPE_UINT64))
                out.write(le64(value.value))
            }
            is GgufValue.F32 -> {
                out.write(le32(TYPE_FLOAT32))
                out.write(le32(value.value.toRawBits().toLong() and 0xFFFF_FFFFL))
            }
            is GgufValue.Bool -> {
                out.write(le32(TYPE_BOOL))
                out.write(byteArrayOf(if (value.value) 1 else 0))
            }
            is GgufValue.Strings -> {
                arrayHeader(out, TYPE_STRING, value.items.size)
                for (item in value.items) string(out, item)
            }
            is GgufValue.RawStrings -> {
                arrayHeader(out, TYPE_STRING, value.items.size)
                for (item in value.items) string(out, item)
            }
            is GgufValue.Floats -> {
                arrayHeader(out, TYPE_FLOAT32, value.items.size)
                for (item in value.items) out.write(le32(item.toRawBits().toLong() and 0xFFFF_FFFFL))
            }
            is GgufValue.Ints -> {
                arrayHeader(out, TYPE_INT32, value.items.size)
                for (item in value.items) out.write(le32(item.toLong()))
            }
            is GgufValue.U32s -> {
                arrayHeader(out, TYPE_UINT32, value.items.size)
                for (item in value.items) out.write(le32(item))
            }
        }
    }

    /**
     * The keys of [base] with [changes] applied, in their order: a key that is
     * already there takes the new value, a new key is appended, and the value
     * null removes the key.
     */
    fun keysOf(base: List<Pair<String, GgufValue>>, vararg changes: Pair<String, GgufValue?>): List<Pair<String, GgufValue>> {
        val keys = LinkedHashMap<String, GgufValue>()
        for ((name, value) in base) keys[name] = value
        for ((name, value) in changes) {
            if (value == null) keys.remove(name) else keys[name] = value
        }
        return keys.map { (name, value) -> name to value }
    }

    /**
     * Writes a GGUF file: the magic, the version 3, the keys, and one tensor
     * of floats with [rows] rows of [EMBEDDING] values.
     *
     * @param rawKeys keys whose name is written as raw bytes: a name that is
     *        not text in UTF-8
     */
    fun model(
        file: File,
        keys: List<Pair<String, GgufValue>>,
        tensorRows: Int = SENTENCE_PIECE_TOKENS.size,
        rawKeys: List<Pair<ByteArray, GgufValue>> = emptyList(),
    ): File {
        val out = ByteArrayOutputStream()
        out.write("GGUF".toByteArray(Charsets.ISO_8859_1))
        out.write(le32(3))
        out.write(le64(1)) // the tensors
        out.write(le64((keys.size + rawKeys.size).toLong())) // the keys
        for ((name, value) in keys) {
            string(out, name)
            write(out, value)
        }
        for ((name, value) in rawKeys) {
            string(out, name)
            write(out, value)
        }
        // The tensor: its name, two dimensions (the rows, the embedding), the type f32, its offset.
        string(out, "token_embd.weight")
        out.write(le32(2))
        out.write(le64(tensorRows.toLong()))
        out.write(le64(EMBEDDING))
        out.write(le32(0))
        out.write(le64(0))
        while (out.size() % 32 != 0) out.write(0)
        val values = tensorRows * EMBEDDING.toInt()
        for (i in 0 until values) out.write(le32(Float.fromBits(i).toRawBits().toLong() and 0xFFFF_FFFFL))
        file.writeBytes(out.toByteArray())
        return file
    }

    /** A model the guards accept: the standard keys and one tensor. */
    fun acceptedModel(
        file: File,
        keys: List<Pair<String, GgufValue>> = LLAMA_KEYS,
        tensorRows: Int = SENTENCE_PIECE_TOKENS.size,
        rawKeys: List<Pair<ByteArray, GgufValue>> = emptyList(),
    ): File = model(file, keys, tensorRows, rawKeys)

    /** A model of the byte pair tokenizer that the guards accept. */
    fun gpt2Model(file: File): File = acceptedModel(file, GPT2_KEYS, tensorRows = GPT2_TOKENS.size)

    /** A file that does not start with the magic: every guard refuses it. */
    fun refusedFile(file: File): File {
        file.writeBytes(ByteArray(64) { 0x55 })
        return file
    }
}
