/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.models

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelPackageValidatorTest {

    private companion object {
        const val SHA256 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        const val URL = "https://example.org/models/ml4_q6_k-en.gguf"
    }

    private fun validManifest(): JsonObject = buildJsonObject {
        put("name", JsonPrimitive("ml4_q6_k-en"))
        put("version", JsonPrimitive(3))
        put("url", JsonPrimitive(URL))
        put("sha256", JsonPrimitive(SHA256))
        put("size", JsonPrimitive(123456789L))
        put("license", JsonPrimitive("MIT"))
        put("author", JsonPrimitive("someone"))
        put("languages", JsonArray(listOf(JsonPrimitive("en"))))
        put("features", JsonArray(listOf(JsonPrimitive("base_v1"))))
        put("tokenizer", JsonPrimitive("SentencePiece"))
        put("base_model", JsonPrimitive("ml4_q6_k"))
        put("adapter", JsonNull)
        put("min_app_version", JsonPrimitive(1))
    }

    private fun manifestJson(
        remove: Set<String> = emptySet(),
        put: Map<String, JsonElement> = emptyMap(),
    ): JsonObject {
        val map = validManifest().toMutableMap()
        remove.forEach { map.remove(it) }
        map.putAll(put)
        return JsonObject(map)
    }

    private fun parse(json: JsonObject): ModelPackageValidation =
        ModelPackageValidator.parseAndValidate(json.toString())

    @Test
    fun validManifestIsAccepted() {
        val result = parse(validManifest())

        assertTrue(result.isValid)
        assertTrue(result.errors.isEmpty())
        assertTrue(result.warnings.isEmpty())
        val manifest = (result as ModelPackageValidation.Valid).manifest
        assertEquals("ml4_q6_k-en", manifest.name)
        assertEquals(3, manifest.version)
        assertEquals(URL, manifest.url)
        assertEquals(SHA256, manifest.sha256)
        assertEquals(123456789L, manifest.size)
        assertEquals("MIT", manifest.license)
        assertEquals("someone", manifest.author)
        assertEquals(listOf("en"), manifest.languages)
        assertEquals(listOf("base_v1"), manifest.features)
        assertEquals("SentencePiece", manifest.tokenizer)
    }

    @Test
    fun optionalFieldsAreMappedFromSnakeCase() {
        val json = manifestJson(put = mapOf(
            "base_model" to JsonPrimitive("ml4_q6_k"),
            "adapter" to JsonPrimitive("lora_v2"),
            "min_app_version" to JsonPrimitive(7),
        ))

        val result = parse(json)

        assertTrue(result.isValid)
        val manifest = (result as ModelPackageValidation.Valid).manifest
        assertEquals("ml4_q6_k", manifest.baseModel)
        assertEquals("lora_v2", manifest.adapter)
        assertEquals(7, manifest.minAppVersion)
    }

    @Test
    fun missingOptionalFieldsFallBackToDefaults() {
        val json = manifestJson(remove = setOf("base_model", "adapter", "min_app_version"))

        val result = parse(json)

        assertTrue(result.isValid)
        val manifest = (result as ModelPackageValidation.Valid).manifest
        assertEquals(null, manifest.baseModel)
        assertEquals(null, manifest.adapter)
        assertEquals(1, manifest.minAppVersion)
    }

    @Test
    fun brokenJsonIsRejected() {
        val result = ModelPackageValidator.parseAndValidate("{ this is not json")

        assertFalse(result.isValid)
        assertTrue(result.errors.isNotEmpty())
    }

    @Test
    fun nonObjectJsonIsRejected() {
        val result = ModelPackageValidator.parseAndValidate("[1, 2, 3]")

        assertFalse(result.isValid)
        assertTrue(result.errors.isNotEmpty())
    }

    @Test
    fun missingRequiredFieldsAreRejected() {
        val json = manifestJson(remove = setOf("name", "version"))

        val result = parse(json)

        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("name") })
        assertTrue(result.errors.any { it.contains("version") })
    }

    @Test
    fun emptyLicenseIsRejected() {
        val json = manifestJson(put = mapOf("license" to JsonPrimitive("")))

        val result = parse(json)

        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("license") })
    }

    @Test
    fun unknownFieldsAreWarningsAndNotErrors() {
        val json = manifestJson(put = mapOf(
            "experimental_flag" to JsonPrimitive(true),
            "another_unknown_field" to JsonPrimitive("value"),
        ))

        val result = parse(json)

        assertTrue(result.isValid)
        assertTrue(result.errors.isEmpty())
        assertEquals(2, result.warnings.size)
        assertTrue(result.warnings.any { it.contains("experimental_flag") })
        assertTrue(result.warnings.any { it.contains("another_unknown_field") })
    }

    @Test
    fun unknownFeatureIsRejected() {
        val json = manifestJson(put = mapOf(
            "features" to JsonArray(listOf(JsonPrimitive("base_v1"), JsonPrimitive("time_travel"))),
        ))

        val result = parse(json)

        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("time_travel") })
    }

    @Test
    fun allSupportedFeaturesAreAccepted() {
        val features = ModelPackageValidator.SUPPORTED_FEATURES
        val json = manifestJson(put = mapOf(
            "features" to JsonArray(features.map { JsonPrimitive(it) }),
        ))

        val result = parse(json)

        assertTrue(result.isValid)
        assertEquals(features.toList(), (result as ModelPackageValidation.Valid).manifest.features)
    }

    @Test
    fun emptyNameIsRejected() {
        val json = manifestJson(put = mapOf("name" to JsonPrimitive("")))

        val result = parse(json)

        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("name") })
    }

    @Test
    fun emptyAuthorIsRejected() {
        val json = manifestJson(put = mapOf("author" to JsonPrimitive("")))

        val result = parse(json)

        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("author") })
    }

    @Test
    fun versionBelowOneIsRejected() {
        val json = manifestJson(put = mapOf("version" to JsonPrimitive(0)))

        val result = parse(json)

        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("version") })
    }

    @Test
    fun nonHttpUrlIsRejected() {
        val json = manifestJson(put = mapOf("url" to JsonPrimitive("ftp://example.org/model.gguf")))

        val result = parse(json)

        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("url") })
    }

    @Test
    fun malformedUrlIsRejected() {
        val json = manifestJson(put = mapOf("url" to JsonPrimitive("not a url")))

        val result = parse(json)

        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("url") })
    }

    @Test
    fun invalidSha256IsRejected() {
        val tooShort = manifestJson(put = mapOf("sha256" to JsonPrimitive("abc123")))
        val notHex = manifestJson(put = mapOf(
            "sha256" to JsonPrimitive("z123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"),
        ))

        assertFalse(parse(tooShort).isValid)
        assertTrue(parse(tooShort).errors.any { it.contains("sha256") })
        assertFalse(parse(notHex).isValid)
        assertTrue(parse(notHex).errors.any { it.contains("sha256") })
    }

    @Test
    fun nonPositiveSizeIsRejected() {
        val json = manifestJson(put = mapOf("size" to JsonPrimitive(0)))

        val result = parse(json)

        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("size") })
    }

    @Test
    fun emptyLanguagesIsRejected() {
        val json = manifestJson(put = mapOf("languages" to JsonArray(emptyList())))

        val result = parse(json)

        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("languages") })
    }
}
