/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine

import java.net.URI
import java.net.URISyntaxException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.futo.inputmethod.latin.engine.asr.AsrModelPackage
import org.futo.inputmethod.latin.engine.models.ModelPackageValidation
import org.futo.inputmethod.latin.engine.models.ModelPackageValidator

/**
 * The checker of the built-in index of the model packages.
 *
 * The file `java/assets/model-catalog.json` is the built-in index of the model packages: it is
 * the ONLY built-in source of manifests, and it holds the packages of the language model of the
 * keyboard AND the packages of the recognition of the speech.
 *
 * The index is a DECLARATION of the product, therefore it is checked strictly:
 *
 *  - every element is a valid manifest (the rule of [ModelPackageValidator]);
 *  - the pair `name@version` is unique in the index;
 *  - the source of an element is an HTTPS address;
 *  - the version of an element is fixed and NOT a floating reference (`latest`);
 *  - the size of an element is positive;
 *  - the sha256 of an element is the sha256 of a file (64 hexadecimal characters);
 *  - the author and the license of the artifact are named;
 *  - the purpose of the element is defined and not contradictory.
 *
 * The absence of a silent loss is part of the rule: the number of the elements of the file is the
 * number of the elements that the checker accepted. An element that the checker cannot accept is
 * REPORTED, it is never skipped.
 */
object BuiltInCatalogIndex {

    /**
     * The errors of the index. The list is EMPTY when the index is valid.
     *
     * Every error names the element it belongs to: its index, and its name when the name is known.
     */
    fun check(json: String): List<String> = inspect(json).errors

    /**
     * The manifests of the index.
     *
     * Either every element of the file is returned, or the index is refused as a whole: no element
     * is ever dropped silently.
     *
     * @throws IllegalArgumentException when the index is broken. The message carries the errors of
     * the index.
     */
    fun manifests(json: String): List<ModelPackageManifest> {
        val inspection = inspect(json)
        if (inspection.errors.isNotEmpty()) {
            throw IllegalArgumentException(
                "the built-in index of the model packages is broken: "
                    + inspection.errors.joinToString("; ")
            )
        }
        return inspection.manifests
    }

    /**
     * The result of the inspection of the index: the errors that were found and the manifests that
     * were accepted.
     */
    private class Inspection(
        val errors: List<String>,
        val manifests: List<ModelPackageManifest>,
    )

    /**
     * The inspection of the index: the errors of every element, and the manifests that the checker
     * accepted.
     */
    private fun inspect(json: String): Inspection {
        val root = try {
            Json.parseToJsonElement(json)
        } catch (e: IllegalArgumentException) {
            return Inspection(
                listOf("the index is not a valid JSON document: " + e.message),
                emptyList(),
            )
        }
        val elements = when (root) {
            is JsonArray -> root
            is JsonObject -> {
                val packages = root["packages"]
                if (packages is JsonArray) {
                    packages
                } else {
                    return Inspection(
                        listOf("the index holds no 'packages' array"),
                        emptyList(),
                    )
                }
            }
            else -> return Inspection(
                listOf("the index must be a JSON object that holds a 'packages' array"),
                emptyList(),
            )
        }

        val errors = mutableListOf<String>()
        val manifests = mutableListOf<ModelPackageManifest>()
        val seen = mutableMapOf<String, Int>()

        for ((index, element) in elements.withIndex()) {
            val label = label(index, nameOf(element))

            // The purpose is read BEFORE the element is parsed into a manifest: an element that the
            // parser refuses still has to say what its purpose is.
            val features = featuresOf(element)
            if (features != null) {
                when (purposeOfFeatures(features)) {
                    ModelPackagePurpose.UNDEFINED -> errors += label +
                        ": the purpose of the package is not defined: it declares neither '" +
                        KEYBOARD_LM_FEATURE + "' nor '" + AsrModelPackage.FEATURE + "'"
                    ModelPackagePurpose.CONTRADICTORY -> errors += label +
                        ": the purpose of the package is contradictory: it declares both '" +
                        KEYBOARD_LM_FEATURE + "' and '" + AsrModelPackage.FEATURE + "'"
                    else -> Unit
                }
            }

            // The version of an element is fixed: a floating reference is refused.
            val floating = floatingVersionOf(element)
            if (floating != null) {
                errors += label + ": the version is not fixed: the floating reference '" +
                    floating + "' is refused"
            }

            // The source of an element is an HTTPS address.
            val url = urlOf(element)
            if (url != null && !isHttps(url)) {
                errors += label + ": the source is not an HTTPS address: '" + url + "'"
            }

            // The pair name@version is unique in the index.
            val key = keyOf(element)
            if (key != null) {
                val first = seen[key]
                if (first == null) {
                    seen[key] = index
                } else {
                    errors += label + ": the pair 'name@version' is not unique: '" + key +
                        "' is already in the index at element[" + first + "]"
                }
            }

            // The element itself is a valid manifest.
            when (val validation = ModelPackageValidator.parseAndValidate(element.toString())) {
                is ModelPackageValidation.Invalid -> {
                    for (error in validation.errors) {
                        errors += label + ": " + error
                    }
                }
                is ModelPackageValidation.Valid -> manifests += validation.manifest
            }
        }

        return Inspection(errors, manifests)
    }

    /**
     * The name of an element, when it is known.
     */
    private fun nameOf(element: JsonElement): String? =
        stringField(element, "name")

    /**
     * The source of an element, when it is known.
     */
    private fun urlOf(element: JsonElement): String? =
        stringField(element, "url")

    /**
     * The features of an element, when they are known.
     *
     * The features are read BEFORE the element is parsed into a manifest: the checker has to report
     * the purpose of an element that the parser refuses.
     */
    private fun featuresOf(element: JsonElement): List<String>? {
        val array = field(element, "features") as? JsonArray ?: return null
        val features = mutableListOf<String>()
        for (item in array) {
            val primitive = item as? JsonPrimitive ?: return null
            if (!primitive.isString) {
                return null
            }
            features += primitive.content
        }
        return features
    }

    /**
     * The version of an element, when it is a floating reference instead of a fixed number.
     */
    private fun floatingVersionOf(element: JsonElement): String? {
        val primitive = field(element, "version") as? JsonPrimitive ?: return null
        if (!primitive.isString) {
            return null
        }
        return primitive.content
    }

    /**
     * The pair `name@version` of an element, when both of them are known and the version is fixed.
     */
    private fun keyOf(element: JsonElement): String? {
        val name = nameOf(element) ?: return null
        val primitive = field(element, "version") as? JsonPrimitive ?: return null
        if (primitive.isString) {
            return null
        }
        return name + "@" + primitive.content
    }

    /**
     * A field of an element that is a JSON object.
     */
    private fun field(element: JsonElement, key: String): JsonElement? =
        (element as? JsonObject)?.get(key)

    /**
     * A field of an element that is a JSON object and that holds a string.
     */
    private fun stringField(element: JsonElement, key: String): String? {
        val primitive = field(element, key) as? JsonPrimitive ?: return null
        if (!primitive.isString) {
            return null
        }
        return primitive.content
    }

    /**
     * The name of an element in an error: its index, and its name when the name is known.
     */
    private fun label(index: Int, name: String?): String =
        if (name == null) "element[" + index + "]" else "element[" + index + "] '" + name + "'"

    /**
     * Whether the address is an HTTPS address.
     */
    private fun isHttps(url: String): Boolean {
        val scheme = try {
            URI(url).scheme
        } catch (e: URISyntaxException) {
            null
        }
        return scheme != null && scheme.equals("https", ignoreCase = true)
    }
}
