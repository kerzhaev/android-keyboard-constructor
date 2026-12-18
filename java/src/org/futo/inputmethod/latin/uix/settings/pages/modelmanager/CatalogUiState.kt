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
 * @property installed true when the package is completely installed in the private
 *   storage of the application.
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
}

/**
 * The whole state of the screen of the catalog of the model packages.
 *
 * The state is immutable: every change is a new value, so that the screen always
 * shows a consistent picture of the catalog.
 *
 * @property packages the packages of the catalog, with the state of their installation.
 * @property source where the packages come from.
 * @property customUrl the url that the user gave.
 * @property progress the progress of the downloads that are running, by the key of
 *   the package. The entry of a package is removed when its download is over.
 * @property activeModels the model that is active for a language, by the language.
 * @property busy true while a download, a deletion or an activation is running.
 * @property errorMessage the message of the last failure, null when there is none.
 */
data class CatalogUiState(
    val packages: List<CatalogPackage> = emptyList(),
    val source: CatalogSource = CatalogSource.BUILT_IN,
    val customUrl: String = "",
    val progress: Map<String, CatalogProgress> = emptyMap(),
    val activeModels: Map<String, String> = emptyMap(),
    val busy: Boolean = false,
    val errorMessage: String? = null,
)
