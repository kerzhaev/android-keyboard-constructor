/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.models

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import java.net.URI
import java.net.URISyntaxException

/**
 * Outcome of parsing and validating the manifest of a model package.
 *
 * Errors always mean that the manifest must not be used. Warnings are advisory
 * and never invalidate an otherwise correct manifest.
 */
sealed class ModelPackageValidation {

    /** Reasons why the manifest was rejected. Always empty for a valid manifest. */
    abstract val errors: List<String>

    /** Non fatal remarks, for example unknown fields found in the JSON document. */
    abstract val warnings: List<String>

    /** True when the manifest was accepted. */
    val isValid: Boolean get() = errors.isEmpty()

    /** The manifest was accepted. */
    data class Valid(
        val manifest: ModelPackageManifest,
        override val warnings: List<String> = emptyList(),
    ) : ModelPackageValidation() {
        override val errors: List<String> = emptyList()
    }

    /** The manifest was rejected. */
    data class Invalid(
        override val errors: List<String>,
        override val warnings: List<String> = emptyList(),
    ) : ModelPackageValidation()
}

/**
 * Parses and validates the JSON manifest of a downloadable model package.
 *
 * The manifest format is frozen in docs/parallel/contracts.md: the JSON keys
 * are snake_case, the Kotlin model uses camelCase. This class only parses and
 * validates, it performs no network and no file access.
 */
object ModelPackageValidator {

    /** The features a package may declare. Any other feature is rejected. */
    val SUPPORTED_FEATURES: Set<String> = setOf(
        "base_v1",
        "inverted_space",
        "xbu_char_autocorrect_v1",
        "lora_finetunable_v1",
        "xc0_swipe_typing_v1",
        "char_embed_mixing_v1",
        "experiment_linear_208_209_210",
        "asr_v1",
        "voice_postprocess_v1",
    )

    /** Every key the manifest format knows about. */
    private val KNOWN_FIELDS: Set<String> = setOf(
        "name",
        "version",
        "url",
        "sha256",
        "size",
        "license",
        "author",
        "languages",
        "features",
        "tokenizer",
        "base_model",
        "adapter",
        "min_app_version",
    )

    private val SHA256_PATTERN = Regex("[0-9a-fA-F]{64}")

    /**
     * Parses a manifest document and validates the parsed result.
     *
     * Unknown fields are reported as warnings and do not invalidate the
     * manifest. Everything else that is wrong is reported as an error.
     */
    fun parseAndValidate(json: String): ModelPackageValidation {
        val root = try {
            Json.parseToJsonElement(json)
        } catch (e: IllegalArgumentException) {
            // kotlinx.serialization signals a malformed document with a
            // SerializationException, which is an IllegalArgumentException.
            return ModelPackageValidation.Invalid(
                errors = listOf("manifest is not valid JSON: ${e.message}")
            )
        }
        if (root !is JsonObject) {
            return ModelPackageValidation.Invalid(errors = listOf("manifest must be a JSON object"))
        }

        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        for (key in root.keys) {
            if (key !in KNOWN_FIELDS) {
                warnings += "unknown field '$key' is ignored"
            }
        }

        val name = root.requiredString("name", errors)
        val version = root.requiredInt("version", errors)
        val url = root.requiredString("url", errors)
        val sha256 = root.requiredString("sha256", errors)
        val size = root.requiredLong("size", errors)
        val license = root.requiredString("license", errors)
        val author = root.requiredString("author", errors)
        val languages = root.requiredStringList("languages", errors)
        val features = root.requiredStringList("features", errors)
        val tokenizer = root.requiredString("tokenizer", errors)
        val baseModel = root.optionalString("base_model", errors)
        val adapter = root.optionalString("adapter", errors)
        val minAppVersion = root.optionalInt("min_app_version", 1, errors)

        if (errors.isNotEmpty()) {
            return ModelPackageValidation.Invalid(errors, warnings)
        }

        val manifest = ModelPackageManifest(
            name = name,
            version = version,
            url = url,
            sha256 = sha256,
            size = size,
            license = license,
            author = author,
            languages = languages,
            features = features,
            tokenizer = tokenizer,
            baseModel = baseModel,
            adapter = adapter,
            minAppVersion = minAppVersion,
        )

        val valueErrors = validateManifest(manifest)
        if (valueErrors.isNotEmpty()) {
            return ModelPackageValidation.Invalid(valueErrors, warnings)
        }
        return ModelPackageValidation.Valid(manifest, warnings)
    }

    /**
     * Validates a manifest that was already parsed.
     */
    fun validate(manifest: ModelPackageManifest): ModelPackageValidation {
        val errors = validateManifest(manifest)
        return if (errors.isEmpty()) {
            ModelPackageValidation.Valid(manifest)
        } else {
            ModelPackageValidation.Invalid(errors)
        }
    }

    private fun validateManifest(manifest: ModelPackageManifest): List<String> {
        val errors = mutableListOf<String>()
        if (manifest.name.isBlank()) {
            errors += "field 'name' must not be empty"
        }
        if (manifest.version < 1) {
            errors += "field 'version' must be at least 1 (got ${manifest.version})"
        }
        validateUrl(manifest.url)?.let { errors += it }
        if (!SHA256_PATTERN.matches(manifest.sha256)) {
            errors += "field 'sha256' must be exactly 64 hexadecimal characters"
        }
        if (manifest.size <= 0L) {
            errors += "field 'size' must be positive (got ${manifest.size})"
        }
        if (manifest.license.isBlank()) {
            errors += "field 'license' must not be empty"
        }
        if (manifest.author.isBlank()) {
            errors += "field 'author' must not be empty"
        }
        if (manifest.languages.isEmpty()) {
            errors += "field 'languages' must not be empty"
        }
        for (feature in manifest.features) {
            if (feature !in SUPPORTED_FEATURES) {
                errors += "unsupported feature '$feature'"
            }
        }
        return errors
    }

    private fun validateUrl(url: String): String? {
        if (url.isBlank()) {
            return "field 'url' must not be empty"
        }
        val uri = try {
            URI(url)
        } catch (e: URISyntaxException) {
            return "field 'url' is not a valid URL: ${e.reason}"
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return "field 'url' must use the http or https scheme (got '${uri.scheme}')"
        }
        val host = uri.host ?: uri.authority
        if (host.isNullOrBlank()) {
            return "field 'url' must contain a host"
        }
        return null
    }
}

/**
 * Whether the package is compatible with the version of the installed application.
 *
 * The field `min_app_version` of the manifest is compared with the version code of the installed
 * application BEFORE the package is installed and BEFORE the package is used: a package whose
 * `min_app_version` is above the version code of the application is neither installed nor used.
 *
 * This function is the ONLY comparison of the version in the tree. The version code of the
 * application is `org.futo.inputmethod.latin.BuildConfig.VERSION_CODE`: it is given as an
 * argument, and it is never read out of the manifest of the package.
 *
 * The package is compatible if and only if `manifest.minAppVersion <= appVersionCode`.
 */
fun isCompatibleWithAppVersion(manifest: ModelPackageManifest, appVersionCode: Int): Boolean =
    manifest.minAppVersion <= appVersionCode

private fun JsonObject.requiredString(key: String, errors: MutableList<String>): String {
    val element = this[key]
    if (element == null) {
        errors += "required field '$key' is missing"
        return ""
    }
    val primitive = element as? JsonPrimitive
    if (primitive == null || !primitive.isString) {
        errors += "field '$key' must be a string"
        return ""
    }
    return primitive.content
}

private fun JsonObject.requiredInt(key: String, errors: MutableList<String>): Int {
    val element = this[key]
    if (element == null) {
        errors += "required field '$key' is missing"
        return 0
    }
    val primitive = element as? JsonPrimitive
    if (primitive == null || primitive.isString) {
        errors += "field '$key' must be an integer"
        return 0
    }
    val value = primitive.intOrNull
    if (value == null) {
        errors += "field '$key' must be an integer"
        return 0
    }
    return value
}

private fun JsonObject.requiredLong(key: String, errors: MutableList<String>): Long {
    val element = this[key]
    if (element == null) {
        errors += "required field '$key' is missing"
        return 0L
    }
    val primitive = element as? JsonPrimitive
    if (primitive == null || primitive.isString) {
        errors += "field '$key' must be an integer"
        return 0L
    }
    val value = primitive.longOrNull
    if (value == null) {
        errors += "field '$key' must be an integer"
        return 0L
    }
    return value
}

private fun JsonObject.requiredStringList(key: String, errors: MutableList<String>): List<String> {
    val element = this[key]
    if (element == null) {
        errors += "required field '$key' is missing"
        return emptyList()
    }
    val array = element as? JsonArray
    if (array == null) {
        errors += "field '$key' must be an array of strings"
        return emptyList()
    }
    val values = mutableListOf<String>()
    for ((index, item) in array.withIndex()) {
        val primitive = item as? JsonPrimitive
        if (primitive == null || !primitive.isString) {
            errors += "field '$key'[$index] must be a string"
            continue
        }
        values += primitive.content
    }
    return values
}

private fun JsonObject.optionalString(key: String, errors: MutableList<String>): String? {
    val element = this[key] ?: return null
    if (element is JsonNull) {
        return null
    }
    val primitive = element as? JsonPrimitive
    if (primitive == null || !primitive.isString) {
        errors += "field '$key' must be a string or null"
        return null
    }
    return primitive.content
}

private fun JsonObject.optionalInt(key: String, default: Int, errors: MutableList<String>): Int {
    val element = this[key] ?: return default
    val primitive = element as? JsonPrimitive
    if (primitive == null || primitive.isString) {
        errors += "field '$key' must be an integer"
        return default
    }
    val value = primitive.intOrNull
    if (value == null) {
        errors += "field '$key' must be an integer"
        return default
    }
    return value
}
