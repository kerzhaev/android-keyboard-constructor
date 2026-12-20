/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.modelmanager

import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.ModelPackagePurpose
import org.futo.inputmethod.latin.engine.purpose

/**
 * Where the packages that the screen shows come from.
 */
enum class CatalogSource {

    /** The catalog that is built into the application. */
    BUILT_IN,

    /** The url that the user gave. */
    CUSTOM_URL,
}

/**
 * The progress of the download of one package.
 *
 * @property downloadedBytes the number of bytes that are already on disk.
 * @property totalBytes the expected size of the payload, zero when it is unknown.
 */
data class CatalogProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
) {

    /** The part of the payload that is already on disk, null when the total is unknown. */
    val fraction: Float?
        get() = if (totalBytes > 0L) {
            (downloadedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            null
        }

    /** The progress as it is written on the screen. */
    fun describe(): String = "$downloadedBytes / $totalBytes bytes"
}

/**
 * One package of the catalog.
 *
 * @property manifest the frozen manifest of the package.
 * @property installed true when the package is on the device. The entries of the
 *   CATALOG are never installed: the LIBRARY holds the packages of the device, and
 *   the catalog does not offer the installation of a model that is already there.
 */
data class CatalogPackage(
    val manifest: ModelPackageManifest,
    val installed: Boolean,
) {

    /** The key of the package in the storage: the name and the version. */
    val key: String get() = manifest.name + "@" + manifest.version

    val name: String get() = manifest.name

    val version: Int get() = manifest.version

    /** The size of the payload, in bytes. */
    val sizeBytes: Long get() = manifest.size

    val license: String get() = manifest.license

    val author: String get() = manifest.author

    val languages: List<String> get() = manifest.languages

    /**
     * The purpose of the package: it decides in which list the package may appear.
     */
    val purpose: ModelPackagePurpose get() = manifest.purpose()
}

/**
 * Where a model of the device comes from.
 */
enum class DeviceModelKind {

    /** The model is built into the base keyboard. */
    BUILT_IN,

    /** The model is a package that the user installed. */
    PACKAGE,

    /** The model is a file that the user imported. */
    IMPORTED,

    /** The model is a model of the recognition of the speech. */
    VOICE,
}

/**
 * The state of a model of the device.
 *
 * The three states are the ones of the contract: the keyboard uses the model, the
 * model is on the device, or the model is on the device and cannot be used.
 */
enum class DeviceModelState {

    /** The keyboard uses the model right now. */
    USED,

    /** The model is on the device, but the keyboard does not use it yet. */
    INSTALLED,

    /**
     * The model is on the device, but it cannot be used: it needs a newer version of
     * the application, for example.
     */
    NOT_USED,
}

/**
 * A model that the device holds right now.
 *
 * @property name the name of the model.
 * @property purpose the purpose of the model: the suggestions or the speech. The
 *   purpose decides in which list of the library the model may appear.
 * @property kind where the model comes from.
 * @property state the state of the model: used, installed or not used.
 * @property languages the languages that the model serves.
 * @property sizeBytes the size of the model, null when it is unknown.
 * @property license the license of the model, null when it is unknown.
 * @property author the author of the model, null when it is unknown.
 * @property key the key of the package in the storage, null when the model is not a
 *   package of the constructor.
 * @property manifest the manifest of the package, null when the model is not a
 *   package of the constructor.
 */
data class DeviceModel(
    val name: String,
    val purpose: ModelPackagePurpose,
    val kind: DeviceModelKind,
    val state: DeviceModelState,
    val languages: List<String> = emptyList(),
    val sizeBytes: Long? = null,
    val license: String? = null,
    val author: String? = null,
    val key: String? = null,
    val manifest: ModelPackageManifest? = null,
) {

    /** True when the model is a package of the constructor. */
    val isPackage: Boolean get() = manifest != null

    /** The package of the model, null when the model is not a package. */
    fun asPackage(): CatalogPackage? {
        val manifest = manifest ?: return null
        return CatalogPackage(manifest, installed = true)
    }
}

/**
 * A message of the screen of the manager of the models.
 *
 * The text of a message is a RESOURCE of the application: the screen shows it with
 * [androidx.compose.ui.res.stringResource], therefore the user reads it in the
 * language of the device. The class holds the ID of the resource and the values that
 * fill it, and never the text itself.
 *
 * @property resource the ID of the string resource that holds the text.
 * @property args the values that fill the text of the resource.
 */
data class CatalogMessage(
    val resource: Int,
    val args: List<Any> = emptyList(),
)

/**
 * The whole state of the screen of the manager of the models.
 *
 * The state is immutable: every change is a new value, so that the screen always
 * shows a consistent picture of the device.
 *
 * The screen shows THREE views that answer three different questions:
 *
 *  - the LIBRARY: the models that the device holds right now. The models of the
 *    suggestions and the models of the speech are listed apart.
 *  - the CATALOG: the models that the user can install. The models of the
 *    suggestions and the models of the speech are listed apart.
 *  - the OWN SOURCES: the url of a manifest of the user.
 *
 * The two lists are never one list: the catalog does not offer the installation of a
 * model that is already installed, and the library does not show a model of the
 * catalog that is not on the device.
 *
 * @property catalogSuggestions the entries of the catalog that the user can install:
 *   the models of the suggestions.
 * @property catalogSpeech the entries of the catalog that the user can install: the
 *   models of the recognition of the speech.
 * @property librarySuggestions the models of the suggestions that the device holds.
 * @property librarySpeech the models of the speech that the device holds.
 * @property source where the packages of the catalog come from.
 * @property customUrl the url that the user gave.
 * @property progress the progress of the downloads that are running, by the key of
 *   the package. The entry of a package is removed when its download is over.
 * @property activeModels the model that is active for a language, by the language.
 * @property busy true while a download, a deletion or an activation is running.
 * @property message the message of the last failure: the resource of the application
 *   and the values that fill it. Null when there is no failure.
 * @property errorMessage the identity of the last failure: the name of the resource
 *   of the message and its values, or the message of the transport when the failure
 *   comes from the network. It is a diagnostic, not the text of the screen.
 * @property emptyCatalogMessage the message that the screen shows when the catalog
 *   of the current source holds no package. Null when the catalog is not empty.
 */
data class CatalogUiState(
    val catalogSuggestions: List<CatalogPackage> = emptyList(),
    val catalogSpeech: List<CatalogPackage> = emptyList(),
    val librarySuggestions: List<DeviceModel> = emptyList(),
    val librarySpeech: List<DeviceModel> = emptyList(),
    val source: CatalogSource = CatalogSource.BUILT_IN,
    val customUrl: String = "",
    val progress: Map<String, CatalogProgress> = emptyMap(),
    val activeModels: Map<String, String> = emptyMap(),
    val busy: Boolean = false,
    val message: CatalogMessage? = null,
    val errorMessage: String? = null,
    val emptyCatalogMessage: CatalogMessage? = null,
) {

    /**
     * The entries of the catalog, the two purposes together.
     */
    val catalogPackages: List<CatalogPackage>
        get() = catalogSuggestions + catalogSpeech

    /**
     * The packages of the device, the two purposes together.
     */
    val libraryPackages: List<CatalogPackage>
        get() = (librarySuggestions + librarySpeech).mapNotNull { model -> model.asPackage() }

    /**
     * Every package that the screen knows about: the packages of the device and the
     * entries of the catalog.
     *
     * The screen NEVER shows this list: it shows the library and the catalog apart,
     * because the two views answer two different questions. The property is the
     * whole picture of the packages, for the callers that need it.
     */
    val packages: List<CatalogPackage>
        get() = libraryPackages + catalogPackages

    /**
     * The models of the device, the two purposes together.
     */
    val libraryModels: List<DeviceModel>
        get() = librarySuggestions + librarySpeech
}
