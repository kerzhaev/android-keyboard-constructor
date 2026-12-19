/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.constructor

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.futo.inputmethod.latin.engine.BuiltInCatalogIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The checker of the built-in index of the model packages.
 *
 * The built-in index is a DECLARATION of the product: the check reads the file of the product
 * itself and proves that EVERY element of it is valid. A broken element must FAIL the check, it
 * must not be dropped silently.
 */
class BuiltInCatalogIndexTest {

    private companion object {
        const val SHA256 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        const val URL = "https://example.org/models/ml4_q6_k-en.gguf"

        /** The built-in index of the product: the file that the application reads. */
        const val INDEX_FILE = "java/assets/model-catalog.json"

        /** The file that marks the root of the repository. */
        const val PRODUCT_FILE = "java/src/org/futo/inputmethod/latin/engine/ModelPackageManifest.kt"
    }

    // ===================================================================================
    // The index of the product: the file itself is the proof.
    // ===================================================================================

    @Test
    fun everyElementOfTheBuiltInIndexOfTheProductPassesTheCheck() {
        val file = File(repoRoot(), INDEX_FILE)
        assertTrue("the built-in index of the product is missing: " + INDEX_FILE, file.isFile)
        val json = file.readText()

        val errors = BuiltInCatalogIndex.check(json)

        assertTrue("the built-in index of the product is broken: " + errors.joinToString("; "), errors.isEmpty())
    }

    @Test
    fun theNumberOfTheElementsOfTheFileIsTheNumberOfTheAcceptedElements() {
        val file = File(repoRoot(), INDEX_FILE)
        assertTrue("the built-in index of the product is missing: " + INDEX_FILE, file.isFile)
        val json = file.readText()

        val elements = (Json.parseToJsonElement(json) as JsonObject)["packages"] as JsonArray
        val accepted = BuiltInCatalogIndex.manifests(json)

        assertEquals(elements.size, accepted.size)
    }

    // ===================================================================================
    // The checker: every rule of the contract has its own test.
    // ===================================================================================

    @Test
    fun aValidIndexIsAcceptedAndEveryElementIsKept() {
        val json = index(listOf(validElement(), element("name" to JsonPrimitive("other"))))

        val errors = BuiltInCatalogIndex.check(json)

        assertTrue(errors.joinToString("; "), errors.isEmpty())
        assertEquals(2, BuiltInCatalogIndex.manifests(json).size)
    }

    @Test
    fun anEmptyIndexIsAValidState() {
        val json = "{\"packages\": []}"

        val errors = BuiltInCatalogIndex.check(json)

        assertTrue(errors.joinToString("; "), errors.isEmpty())
        assertTrue(BuiltInCatalogIndex.manifests(json).isEmpty())
    }

    @Test
    fun aBrokenElementIsReportedAndNeverDropped() {
        val broken = element("sha256" to JsonPrimitive("abc123"))
        val json = index(listOf(validElement(), broken))

        val errors = BuiltInCatalogIndex.check(json)

        assertFalse("the broken element was not reported", errors.isEmpty())
        assertTrue(
            "the error does not name the element: " + errors.joinToString("; "),
            errors.any { it.contains("element[1]") && it.contains("sha256") },
        )
        // The index is refused as a whole: the broken element is not skipped.
        val failure = failureOf(json)
        assertTrue(failure.message.orEmpty().contains("element[1]"))
    }

    @Test
    fun aDuplicateNameAtVersionIsReported() {
        val json = index(listOf(validElement(), validElement()))

        val errors = BuiltInCatalogIndex.check(json)

        assertFalse("the duplicate was not reported", errors.isEmpty())
        assertTrue(
            "the duplicate was not reported: " + errors.joinToString("; "),
            errors.any { it.contains("element[1]") && it.contains("not unique") },
        )
    }

    @Test
    fun aFloatingVersionIsReported() {
        val json = index(listOf(element("version" to JsonPrimitive("latest"))))

        val errors = BuiltInCatalogIndex.check(json)

        assertFalse("the floating version was not reported", errors.isEmpty())
        assertTrue(
            "the floating version was not reported: " + errors.joinToString("; "),
            errors.any { it.contains("element[0]") && it.contains("latest") },
        )
    }

    @Test
    fun aSourceThatIsNotHttpsIsReported() {
        val json = index(listOf(element("url" to JsonPrimitive("http://example.org/model.gguf"))))

        val errors = BuiltInCatalogIndex.check(json)

        assertFalse("the plain http source was not reported", errors.isEmpty())
        assertTrue(
            "the plain http source was not reported: " + errors.joinToString("; "),
            errors.any { it.contains("element[0]") && it.contains("HTTPS") },
        )
    }

    @Test
    fun aShortSha256IsReported() {
        val json = index(listOf(element("sha256" to JsonPrimitive("abc123"))))

        val errors = BuiltInCatalogIndex.check(json)

        assertFalse("the short checksum was not reported", errors.isEmpty())
        assertTrue(
            "the short checksum was not reported: " + errors.joinToString("; "),
            errors.any { it.contains("element[0]") && it.contains("sha256") },
        )
    }

    @Test
    fun aMissingAuthorIsReported() {
        val json = index(listOf(element(remove = setOf("author"))))

        val errors = BuiltInCatalogIndex.check(json)

        assertFalse("the missing author was not reported", errors.isEmpty())
        assertTrue(
            "the missing author was not reported: " + errors.joinToString("; "),
            errors.any { it.contains("element[0]") && it.contains("author") },
        )
    }

    @Test
    fun aMissingLicenseIsReported() {
        val json = index(listOf(element(remove = setOf("license"))))

        val errors = BuiltInCatalogIndex.check(json)

        assertFalse("the missing license was not reported", errors.isEmpty())
        assertTrue(
            "the missing license was not reported: " + errors.joinToString("; "),
            errors.any { it.contains("element[0]") && it.contains("license") },
        )
    }

    @Test
    fun aContradictoryPurposeIsReported() {
        val features = JsonArray(listOf(JsonPrimitive("base_v1"), JsonPrimitive("asr_v1")))
        val json = index(listOf(element("features" to features)))

        val errors = BuiltInCatalogIndex.check(json)

        assertFalse("the contradictory purpose was not reported", errors.isEmpty())
        assertTrue(
            "the contradictory purpose was not reported: " + errors.joinToString("; "),
            errors.any { it.contains("element[0]") && it.contains("purpose") && it.contains("contradictory") },
        )
    }

    @Test
    fun anUndefinedPurposeIsReported() {
        val features = JsonArray(listOf(JsonPrimitive("inverted_space")))
        val json = index(listOf(element("features" to features)))

        val errors = BuiltInCatalogIndex.check(json)

        assertFalse("the undefined purpose was not reported", errors.isEmpty())
        assertTrue(
            "the undefined purpose was not reported: " + errors.joinToString("; "),
            errors.any { it.contains("element[0]") && it.contains("purpose") },
        )
    }

    @Test
    fun aNonPositiveSizeIsReported() {
        val json = index(listOf(element("size" to JsonPrimitive(0))))

        val errors = BuiltInCatalogIndex.check(json)

        assertFalse("the empty payload was not reported", errors.isEmpty())
        assertTrue(
            "the empty payload was not reported: " + errors.joinToString("; "),
            errors.any { it.contains("element[0]") && it.contains("size") },
        )
    }

    @Test
    fun anErrorNamesTheIndexAndTheNameOfTheElement() {
        val json = index(listOf(validElement(), element("sha256" to JsonPrimitive("abc123"))))

        val errors = BuiltInCatalogIndex.check(json)

        assertTrue(
            "the error does not name the element: " + errors.joinToString("; "),
            errors.any { it.contains("element[1]") && it.contains("ml4_q6_k-en") },
        )
    }

    @Test
    fun theManifestsOfABrokenIndexAreRefusedAsAWhole() {
        val json = index(listOf(validElement(), element("sha256" to JsonPrimitive("abc123"))))

        val failure = failureOf(json)

        assertTrue(failure.message.orEmpty().isNotEmpty())
    }

    // ===================================================================================
    // The helpers of the test.
    // ===================================================================================

    /**
     * The root of the repository, the one the sources of the product live in.
     */
    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, PRODUCT_FILE).isFile) {
                return dir
            }
            dir = dir.parentFile
        }
        throw AssertionError("the root of the repository was not found")
    }

    /**
     * The failure of the refusal of a broken index.
     */
    private fun failureOf(json: String): IllegalArgumentException {
        try {
            BuiltInCatalogIndex.manifests(json)
        } catch (e: IllegalArgumentException) {
            return e
        }
        throw AssertionError("the broken index was not refused")
    }

    /**
     * The index of the test: the document that the product reads.
     */
    private fun index(elements: List<Map<String, JsonElement>>): String =
        JsonObject(
            mapOf("packages" to JsonArray(elements.map { element -> JsonObject(element) }))
        ).toString()

    /**
     * A valid element of the index.
     */
    private fun validElement(): Map<String, JsonElement> = linkedMapOf(
        "name" to JsonPrimitive("ml4_q6_k-en"),
        "version" to JsonPrimitive(3),
        "url" to JsonPrimitive(URL),
        "sha256" to JsonPrimitive(SHA256),
        "size" to JsonPrimitive(123456789L),
        "license" to JsonPrimitive("MIT"),
        "author" to JsonPrimitive("someone"),
        "languages" to JsonArray(listOf(JsonPrimitive("en"))),
        "features" to JsonArray(listOf(JsonPrimitive("base_v1"))),
        "tokenizer" to JsonPrimitive("SentencePiece"),
        "base_model" to JsonPrimitive("ml4_q6_k"),
        "adapter" to JsonNull,
        "min_app_version" to JsonPrimitive(1),
    )

    /**
     * An element of the index, with the fields that the test changes.
     */
    private fun element(
        vararg changes: Pair<String, JsonElement>,
        remove: Set<String> = emptySet(),
    ): Map<String, JsonElement> {
        val element = validElement().toMutableMap()
        remove.forEach { key -> element.remove(key) }
        element.putAll(changes)
        return element
    }
}
