/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.xlm

import org.futo.inputmethod.latin.engine.models.ModelPackage
import java.io.File

/** Raised when a value of the model option setting cannot be parsed. */
class ModelOptionFormatException(message: String) : IllegalArgumentException(message)

/** Raised when a model referenced by a setting value cannot be resolved to a file. */
class ModelResolutionException(message: String) : IllegalArgumentException(message)

/**
 * A parsed value of the model option setting: `<language>:<modelName>`.
 *
 * The format is the one the upstream keyboard already uses, it is not changed here.
 */
data class ModelOption(val language: String, val modelName: String) {

    fun toSettingValue(): String = "$language$SEPARATOR$modelName"

    companion object {
        const val SEPARATOR = ':'
    }
}

/**
 * Connects installed model packages with the existing `lmModelsByLanguage` mechanism.
 *
 * The setting keeps its upstream format `<language>:<modelName>`. The model name is the
 * `name` of the package manifest; the storage key `name@version` belongs to the package
 * storage and never appears in the setting.
 *
 * The class does not depend on the Android framework: it works on a plain list of
 * packages, so it can be tested on the JVM.
 */
class InstalledModelResolver(private val packages: List<ModelPackage> = emptyList()) {

    companion object {

        const val SEPARATOR = ':'

        /** Builds the value stored in the setting for the given language and model name. */
        fun format(language: String, modelName: String): String {
            val lang = language.trim()
            val name = modelName.trim()
            if (lang.isEmpty()) {
                throw ModelOptionFormatException("The language of a model option must not be empty")
            }
            if (name.isEmpty()) {
                throw ModelOptionFormatException("The model name of a model option must not be empty")
            }
            return "$lang$SEPARATOR$name"
        }

        /** Parses a value of the setting into its language and model name. */
        fun parse(value: String): ModelOption {
            val trimmed = value.trim()
            val index = trimmed.indexOf(SEPARATOR)
            if (index < 0) {
                throw ModelOptionFormatException(
                    "Model option \"$value\" is not in the <language>:<modelName> format")
            }
            val language = trimmed.substring(0, index).trim()
            val modelName = trimmed.substring(index + 1).trim()
            if (language.isEmpty()) {
                throw ModelOptionFormatException(
                    "Model option \"$value\" has an empty language")
            }
            if (modelName.isEmpty()) {
                throw ModelOptionFormatException(
                    "Model option \"$value\" has an empty model name")
            }
            return ModelOption(language, modelName)
        }
    }

    /** The installed packages that can serve the given language, newest version first. */
    fun candidates(language: String): List<ModelPackage> =
        packages.filter { it.installed && supportsLanguage(it, language) }
            .sortedByDescending { it.manifest.version }

    /** The value to store in the setting for the given language and model name. */
    fun optionValue(language: String, modelName: String): String = format(language, modelName)

    /** The value to store in the setting to activate an installed package for a language. */
    fun activationValue(pkg: ModelPackage, language: String): String =
        format(language, pkg.manifest.name)

    /**
     * The model file of the installed package that serves the given language.
     *
     * When several versions of the same model are installed, the newest one wins.
     */
    fun resolve(language: String, modelName: String): File {
        val named = packages.filter { it.manifest.name == modelName }
        if (named.isEmpty()) {
            throw ModelResolutionException("Model \"$modelName\" is not installed")
        }
        val usable = named.filter { it.installed }
        if (usable.isEmpty()) {
            throw ModelResolutionException(
                "Model \"$modelName\" is not installed, its payload is not available")
        }
        val forLanguage = usable.filter { supportsLanguage(it, language) }
        if (forLanguage.isEmpty()) {
            throw ModelResolutionException(
                "Model \"$modelName\" does not support the language \"$language\"")
        }
        val chosen = forLanguage.maxByOrNull { it.manifest.version }!!
        val file = File(chosen.payloadPath)
        if (!file.isFile) {
            throw ModelResolutionException(
                "The payload of the model \"$modelName\" is missing at ${file.absolutePath}")
        }
        return file
    }

    /** The model file for a value of the setting. */
    fun resolve(value: String): File {
        val option = parse(value)
        return resolve(option.language, option.modelName)
    }

    /**
     * A package serves a language when it declares it, region included: `en` matches
     * `en-US` and the other way round.
     */
    private fun supportsLanguage(pkg: ModelPackage, language: String): Boolean {
        val wanted = primaryLanguage(language)
        return pkg.manifest.languages.any { primaryLanguage(it) == wanted }
    }

    private fun primaryLanguage(language: String): String =
        language.trim().lowercase().substringBefore('-').substringBefore('_')
}
