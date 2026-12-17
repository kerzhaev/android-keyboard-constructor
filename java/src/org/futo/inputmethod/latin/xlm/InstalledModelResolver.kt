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
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import java.io.File

/**
 * Raised when a value of the model option setting cannot be parsed.
 */
class ModelOptionFormatException(message: String) : IllegalArgumentException(message)

/**
 * Base of the errors that the resolver reports when a model cannot be used.
 */
sealed class ModelResolutionException(message: String) : IllegalArgumentException(message)

/**
 * The model is not installed: no installed package carries that name for that language.
 */
class ModelNotInstalledException(message: String) : ModelResolutionException(message)

/**
 * The model is installed, but its payload file is not on disk.
 */
class ModelPayloadMissingException(message: String) : ModelResolutionException(message)

/**
 * A parsed value of the model option setting: `<language>:<modelName>`.
 *
 * The format is the one the keyboard already uses, it is not changed here.
 */
data class ModelOption(val language: String, val modelName: String) {

    /** The value as it is stored in the setting. */
    fun toSettingValue(): String = "$language$SEPARATOR$modelName"

    companion object {
        /** The separator between the language and the model name. */
        const val SEPARATOR = ':'
    }
}

/**
 * Connects the installed model packages with the existing `lmModelsByLanguage` mechanism.
 *
 * The setting keeps its upstream format `<language>:<modelName>`. The model name is the
 * `name` of the package manifest; the storage key `name@version` belongs to the package
 * storage and never appears in the setting.
 *
 * The class does not depend on the Android framework: the storage root is a plain [File]
 * and the packages are injected, so the whole resolver can be tested on a plain JVM.
 */
class InstalledModelResolver(
    /** The root of the private package storage: `<filesDir>/model-packages`. */
    val storageRoot: File,
    /** The installed packages; the provider is called on every lookup. */
    private val installedPackages: () -> List<ModelPackage>,
) {

    /**
     * A resolver that reads the registry of the downloader, so that a package that was
     * installed after the resolver was created is found as well.
     */
    constructor(downloader: ModelPackageDownloader) :
        this(downloader.root, { downloader.installedPackages() })

    /** A resolver that works on a fixed list of packages. */
    constructor(storageRoot: File, packages: List<ModelPackage>) :
        this(storageRoot, { packages })

    companion object {

        /**
         * Builds the value that is stored in the setting for a language and a model name.
         */
        fun format(language: String, modelName: String): String {
            val lang = language.trim()
            val name = modelName.trim()
            if (lang.isEmpty()) {
                throw ModelOptionFormatException("The language of a model option must not be empty")
            }
            if (name.isEmpty()) {
                throw ModelOptionFormatException("The model name of a model option must not be empty")
            }
            return "$lang${ModelOption.SEPARATOR}$name"
        }

        /**
         * Parses a value of the setting into its language and its model name.
         */
        fun parse(value: String): ModelOption {
            val trimmed = value.trim()
            val index = trimmed.indexOf(ModelOption.SEPARATOR)
            if (index < 0) {
                throw ModelOptionFormatException(
                    "The model option $value is not in the <language>:<modelName> format")
            }
            val language = trimmed.substring(0, index).trim()
            val modelName = trimmed.substring(index + 1).trim()
            if (language.isEmpty()) {
                throw ModelOptionFormatException("The model option $value has an empty language")
            }
            if (modelName.isEmpty()) {
                throw ModelOptionFormatException("The model option $value has an empty model name")
            }
            return ModelOption(language, modelName)
        }
    }

    /** The installed packages that can serve the given language, the newest version first. */
    fun candidates(language: String): List<ModelPackage> =
        installedPackages()
            .filter { it.installed && supportsLanguage(it, language) }
            .sortedByDescending { it.manifest.version }

    /** The value that activates the model [modelName] for the language [language]. */
    fun optionValue(language: String, modelName: String): String = format(language, modelName)

    /** The value that activates the package [pkg] for the language [language]. */
    fun activationValue(pkg: ModelPackage, language: String): String =
        format(language, pkg.manifest.name)

    /** The directory of the package inside the storage root. */
    fun packageDirectory(pkg: ModelPackage): File =
        File(storageRoot, pkg.manifest.name + "@" + pkg.manifest.version)

    /**
     * The payload file of the installed model.
     *
     * @throws ModelNotInstalledException when no installed package carries that name
     *   for that language.
     * @throws ModelPayloadMissingException when the package is installed, but its
     *   payload file is not on disk.
     */
    fun resolve(language: String, modelName: String): File {
        val registry = installedPackages()
        val pkg = select(registry, language, modelName)
            ?: throw ModelNotInstalledException(missingReason(registry, language, modelName))
        return payloadFileOf(pkg)
    }

    /** The payload file of the installed model for a value of the setting. */
    fun resolve(value: String): File {
        val option = parse(value)
        return resolve(option.language, option.modelName)
    }

    /**
     * The payload file of the installed model, or null when the model is not installed
     * as a package.
     *
     * Unlike [resolve] the call does not fail for a model that is not installed, so that
     * the caller can keep its own fallback. It still fails when the package is installed
     * but its payload file is gone, because that state must not be hidden.
     */
    fun findInstalledModel(language: String, modelName: String): File? {
        val registry = installedPackages()
        val pkg = select(registry, language, modelName) ?: return null
        return payloadFileOf(pkg)
    }

    /**
     * The package that serves the language, the newest version first.
     */
    private fun select(
        registry: List<ModelPackage>,
        language: String,
        modelName: String,
    ): ModelPackage? = registry
        .filter { it.manifest.name == modelName }
        .filter { it.installed }
        .filter { supportsLanguage(it, language) }
        .maxByOrNull { it.manifest.version }

    /**
     * Why the model cannot be used.
     */
    private fun missingReason(
        registry: List<ModelPackage>,
        language: String,
        modelName: String,
    ): String {
        val named = registry.filter { it.manifest.name == modelName }
        if (named.isEmpty()) {
            return "The model $modelName is not installed"
        }
        if (named.none { it.installed }) {
            return "The model $modelName is not installed, its payload is not available"
        }
        return "The model $modelName does not support the language $language"
    }

    /**
     * The file that holds the payload of the package.
     *
     * @throws ModelPayloadMissingException when the package does not hold its payload.
     */
    private fun payloadFileOf(pkg: ModelPackage): File {
        val path = pkg.payloadPath
        if (path.isBlank()) {
            throw ModelPayloadMissingException(
                "The model ${pkg.manifest.name} is installed, but the package does not know where its payload file is")
        }
        val file = File(path)
        if (!file.isFile) {
            throw ModelPayloadMissingException(
                "The model ${pkg.manifest.name} is installed, but the package directory ${packageDirectory(pkg).absolutePath} does not hold the payload file ${file.absolutePath}")
        }
        return file
    }

    /**
     * A package serves a language when it declares it, the region included: `en` matches
     * `en-US` and the other way round.
     */
    private fun supportsLanguage(pkg: ModelPackage, language: String): Boolean {
        val wanted = primaryLanguage(language)
        return pkg.manifest.languages.any { primaryLanguage(it) == wanted }
    }

    private fun primaryLanguage(language: String): String =
        language.trim().lowercase().substringBefore('-').substringBefore('_')
}
