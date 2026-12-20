/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.xlm

import org.futo.inputmethod.latin.BuildConfig
import org.futo.inputmethod.latin.engine.ModelPackagePurpose
import org.futo.inputmethod.latin.engine.models.ModelPackage
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.isCompatibleWithAppVersion
import org.futo.inputmethod.latin.engine.purpose
import java.io.File
import java.io.IOException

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
    /**
     * The version code of the installed application.
     *
     * It is the version of `org.futo.inputmethod.latin.BuildConfig.VERSION_CODE`. A
     * package whose `min_app_version` is above it is never used: the comparison lives
     * in one function only, [isCompatibleWithAppVersion].
     */
    private val appVersionCode: Int = BuildConfig.VERSION_CODE,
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
         * The characters that must not appear in the name of a directory of the storage.
         */
        private val UNSAFE_NAME_CHARACTERS = Regex("[^A-Za-z0-9._-]")

        /**
         * True when the name can be used as the name of a directory inside the storage root.
         *
         * The rule is the one of the loader (`ModelPackageDownloader`): the name must not
         * be empty, must not be `.` or `..` and must not carry a path separator or a colon.
         */
        private fun isSafeDirectoryName(name: String): Boolean {
            if (name.isEmpty() || name == "." || name == "..") {
                return false
            }
            return !name.contains('/') && !name.contains('\\') && !name.contains(':')
        }

        /**
         * The name of the file of a model, for a name that comes from the setting.
         *
         * The rule is the rule of the loader for the name of a package
         * (`ModelPackageDownloader`): the name must not be empty, must not be `.` or `..`
         * and must not carry a path separator or a colon, and every character that must
         * not appear in the name of a file is replaced by `_` (the rule of `sanitizeName`).
         *
         * @return the name of the file, or null when the name cannot be used at all.
         */
        fun safeModelFileName(name: String): String? {
            if (!isSafeDirectoryName(name)) {
                return null
            }
            val sanitized = name.replace(UNSAFE_NAME_CHARACTERS, "_")
            return sanitized.ifEmpty { "package" }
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

    /**
     * The installed packages that can serve the given language, the newest version first.
     *
     * Only a package of the language model of the keyboard is a candidate: a package of
     * the speech, a package of an undefined purpose and a package of a contradictory
     * purpose never serve a language of the keyboard. A package that needs a newer
     * version of the application is not a candidate either.
     */
    fun candidates(language: String): List<ModelPackage> =
        installedPackages()
            .filter { it.installed && supportsLanguage(it, language) }
            .filter { servesTheLanguageModel(it) }
            .sortedByDescending { it.manifest.version }

    /** The value that activates the model [modelName] for the language [language]. */
    fun optionValue(language: String, modelName: String): String = format(language, modelName)

    /** The value that activates the package [pkg] for the language [language]. */
    fun activationValue(pkg: ModelPackage, language: String): String =
        format(language, pkg.manifest.name)

    /**
     * The directory of the package inside the storage root.
     *
     * The name of the manifest is not trusted: the validator only rejects an empty
     * name, so a name like `../x` is possible. The key is built the way the downloader
     * builds it (`name@version`) and a key that is not safe as the name of a directory
     * is sanitized, so that the path can never leave the storage root.
     */
    fun packageDirectory(pkg: ModelPackage): File {
        val candidate = File(storageRoot, safePackageKey(pkg.manifest.name, pkg.manifest.version))
        return if (isInsideStorageRoot(candidate)) candidate else storageRoot
    }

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
     * the caller can keep its own fallback. It still fails when the package was installed
     * when the registry was read but its payload file is gone now: a package whose
     * payload is missing does not count as installed, so the caller must fall back to
     * the built-in file instead of dropping the language.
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
        .filter { servesTheLanguageModel(it) }
        .maxByOrNull { it.manifest.version }

    /**
     * True when the package may serve a language of the keyboard.
     *
     * The purpose of the package decides: only a package of the language model of the
     * keyboard may serve a language. The version of the application decides too: a
     * package that needs a newer version of the application is never used.
     */
    private fun servesTheLanguageModel(pkg: ModelPackage): Boolean =
        hasThePurposeOfTheLanguageModel(pkg) && isUsableWithThisVersion(pkg)

    /** True when the purpose of the package is the language model of the keyboard. */
    private fun hasThePurposeOfTheLanguageModel(pkg: ModelPackage): Boolean =
        pkg.manifest.purpose() == ModelPackagePurpose.KEYBOARD_LM

    /** True when the version of the application allows the use of the package. */
    private fun isUsableWithThisVersion(pkg: ModelPackage): Boolean =
        isCompatibleWithAppVersion(pkg.manifest, appVersionCode)

    /**
     * Why the model cannot be used.
     *
     * Every situation has its own text: two different situations must never share one
     * sentence, otherwise the real reason of the refusal is lost. The texts are the
     * diagnostics of the resolver: they travel in the message of the exception of the
     * resolution, they are not the texts of a screen of the fork.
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
        // Only the packages whose payload is on the device may tell why the model
        // cannot serve the language: the purpose and the version of a package that is
        // not installed say nothing about the state of the device.
        val serving = named
            .filter { it.installed }
            .filter { supportsLanguage(it, language) }
        if (serving.isEmpty()) {
            return "The model $modelName does not support the language $language"
        }
        if (serving.none { hasThePurposeOfTheLanguageModel(it) }) {
            return "The model $modelName is not a package of the language model of the keyboard"
        }
        if (serving.none { isUsableWithThisVersion(it) }) {
            return "The model $modelName needs a newer version of the application"
        }
        // The purpose and the version belong to two different packages: the package of
        // the language model of the keyboard needs a newer version of the application,
        // and the package that fits this version of the application is not a package
        // of the language model of the keyboard. This is a situation of its own, it
        // gets a text of its own.
        return "The model $modelName cannot serve the language $language: the package of the " +
            "language model of the keyboard needs a newer version of the application, and the " +
            "package that fits this version of the application is not a package of the " +
            "language model of the keyboard"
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
        if (!isInsideStorageRoot(file)) {
            // The path of the payload is not shown: it is outside of the storage root.
            throw ModelPayloadMissingException(
                "The model ${pkg.manifest.name} is installed, but its payload file is not inside the package storage")
        }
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

    /**
     * The key of the package, safe to use as the name of a directory.
     *
     * The key is built the way the downloader builds it (`name@version`). A key that
     * is not safe as the name of a directory is sanitized with the same rules the
     * downloader uses for the name of the payload file.
     */
    private fun safePackageKey(name: String, version: Int): String {
        val key = name + "@" + version
        if (isSafeDirectoryName(key)) {
            return key
        }
        val safeKey = name.replace(UNSAFE_NAME_CHARACTERS, "_") + "@" + version
        return if (isSafeDirectoryName(safeKey)) safeKey else "package@$version"
    }

    /**
     * True when the file is inside the storage root.
     */
    private fun isInsideStorageRoot(candidate: File): Boolean {
        if (canonicalPath(candidate) == canonicalPath(storageRoot)) {
            return true
        }
        return isInsideDirectory(storageRoot, candidate)
    }
}

/**
 * The pure part of the resolution of the model options.
 *
 * The resolution needs no Context and uses no Android framework: the values of the
 * setting, the directory of the built-in models and the registry of the installed
 * packages are enough. That is why the whole resolution can be tested on a plain JVM.
 */
object ModelOptionsResolver {

    /**
     * The model that was chosen for a language.
     */
    data class ResolvedModel(
        /** The name of the model: the `manifest.name` of a package or the name of the file. */
        val name: String,
        /** The file that holds the model. */
        val file: File,
    )

    /**
     * Resolves the values of the model option setting into the model of every language.
     *
     * The result does not depend on the order of the values: they are sorted, and when
     * several values name the same language the winner is the last one in the
     * lexicographic order of the values.
     *
     * A malformed value is skipped with a warning, the other values are not affected.
     * A package takes precedence over the file of the built-in model directory with the
     * same name. When the payload of a package disappears between the scan of the
     * registry and the check of the file, the built-in file is used instead of dropping
     * the language.
     *
     * @param values the values of the setting, in any order.
     * @param modelDirectory the directory of the built-in models.
     * @param storageRoot the root of the storage of the packages.
     * @param installedPackages the provider of the registry of the packages; it is
     *   called once per resolution.
     * @param deprecatedModelName the name of the model that must be replaced.
     * @param baseModelName the name of the model that replaces it.
     * @param onRename called when a value names the deprecated model.
     * @param onWarning called with the message of every problem that was found.
     */
    fun resolve(
        values: Collection<String>,
        modelDirectory: File,
        storageRoot: File,
        installedPackages: () -> List<ModelPackage>,
        deprecatedModelName: String? = null,
        baseModelName: String? = null,
        onRename: (language: String, modelName: String) -> Unit = { _, _ -> },
        onWarning: (message: String) -> Unit = { },
    ): Map<String, ResolvedModel> {
        // One snapshot of the registry for the whole resolution.
        val registry = installedPackages()
        val resolver = InstalledModelResolver(storageRoot, registry)

        val resolved = LinkedHashMap<String, ResolvedModel>()
        for (value in values.sorted()) {
            val option = try {
                InstalledModelResolver.parse(value)
            } catch (e: ModelOptionFormatException) {
                onWarning("Ignoring the malformed model option $value: ${e.message}")
                continue
            }
            val language = option.language
            var modelName = option.modelName
            if (baseModelName != null && modelName == deprecatedModelName) {
                modelName = baseModelName
                onRename(language, baseModelName)
            }

            // The name comes from the setting: it is put through the rule of the loader
            // before it is used as the name of a file.
            val fileName = InstalledModelResolver.safeModelFileName(modelName)
            if (fileName == null) {
                // The name is not shown: it is not the name of a file.
                onWarning("Option for language $language set to a model name that is not allowed, the value was ignored: the name of a model must not contain a path")
                continue
            }

            val installedFile = try {
                resolver.findInstalledModel(language, modelName)
            } catch (e: ModelPayloadMissingException) {
                // The package was installed when the registry was read, but its payload
                // is gone: the built-in file is used instead of dropping the language.
                onWarning("The model $modelName of the language $language is installed but unusable: ${e.message}")
                null
            }
            if (installedFile != null) {
                resolved[language] = ResolvedModel(modelName, installedFile)
                continue
            }

            // TODO: This assumes the extension is .gguf
            val modelFile = File(modelDirectory, "$fileName.gguf")

            if (!isInsideDirectory(modelDirectory, modelFile)) {
                // The path is not shown: it is outside of the model directory.
                onWarning("Option for language $language set to a model name that points outside of the model directory, the value was ignored")
                continue
            }
            if (modelFile.exists()) {
                resolved[language] = ResolvedModel(modelName, modelFile)
            } else {
                onWarning("Option for language $language set to $modelName, but could not find ${modelFile.absolutePath}")
            }
        }
        return resolved
    }
}

/**
 * True when the file [candidate] is inside the directory [root].
 *
 * The canonical paths are compared, so that a name that walks up the tree or a
 * symbolic link cannot leave the directory.
 */
private fun isInsideDirectory(root: File, candidate: File): Boolean {
    val rootPath = canonicalPath(root)
    val candidatePath = canonicalPath(candidate)
    if (candidatePath == rootPath) {
        return false
    }
    val prefix = if (rootPath.endsWith(File.separator)) rootPath else rootPath + File.separator
    return candidatePath.startsWith(prefix)
}

/**
 * The canonical path of the file, or its absolute path when it cannot be read.
 */
private fun canonicalPath(file: File): String = try {
    file.canonicalFile.path
} catch (e: IOException) {
    file.absoluteFile.path
}
