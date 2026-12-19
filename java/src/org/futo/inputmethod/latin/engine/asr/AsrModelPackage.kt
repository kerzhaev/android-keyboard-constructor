/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.asr

import java.io.File
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.engine.models.ModelPackage
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.ModelPackageValidation
import org.futo.inputmethod.latin.engine.models.ModelPackageValidator
import org.futo.voiceinput.shared.types.ModelFileFile

/**
 * The ASR model packages.
 *
 * An ASR package is a model package like the others: the same manifest format, the same
 * checksum rule, the same storage and the same downloader. It only declares the feature
 * [FEATURE], which tells that its payload is a Whisper model for the voice input.
 *
 * The installed package and its loader are on the path of the product: the voice input
 * opens the payload of the package that the user chose. The parsing of the manifest
 * belongs to the reserved path of the catalog of the packages of the voice input, it
 * is marked as such.
 */
object AsrModelPackage {

    /** The feature that an ASR package declares. */
    const val FEATURE: String = "asr_v1"

    /**
     * Parses and validates the manifest of an ASR package.
     *
     * The manifest is validated by the validator of the model packages: the format, the
     * checksum rule and the known features are the same for every package. On top of that
     * the manifest of an ASR package must declare the feature [FEATURE].
     *
     * RESERVED: no production code calls this function, only the tests of the layer do.
     * It belongs to the catalog of the packages of the voice input: the source of that
     * catalog is not decided yet, therefore it waits for the task
     * [RESERVED_ASR_PACKAGE_CATALOG_TASK]. It must NOT be deleted.
     */
    @ReservedAsrPackageCatalogPath
    fun parseManifest(json: String): ModelPackageValidation {
        val validation = ModelPackageValidator.parseAndValidate(json)
        if (validation !is ModelPackageValidation.Valid) {
            return validation
        }
        if (FEATURE !in validation.manifest.features) {
            return ModelPackageValidation.Invalid(
                errors = listOf("the package does not declare the feature '" + FEATURE + "'"),
                warnings = validation.warnings,
            )
        }
        return validation
    }

    /**
     * The installed ASR package with the given key, or null when there is none.
     *
     * A package whose payload is not completely on disk is not installed and is never
     * used: the caller falls back to the built in Whisper model.
     */
    fun installedPackage(packages: ModelPackageDownloader, key: String): ModelPackage? {
        val pkg = packages.installedPackage(key) ?: return null
        if (!pkg.installed) {
            return null
        }
        if (!File(pkg.payloadPath).isFile) {
            return null
        }
        if (FEATURE !in pkg.manifest.features) {
            return null
        }
        return pkg
    }

    /**
     * The Whisper loader of an installed ASR package.
     *
     * The payload of the package is a Whisper model: the loader of the voice input opens
     * it through the existing machinery, therefore no second loader of ggml models is
     * needed anywhere.
     */
    fun modelFileFile(
        pkg: ModelPackage,
        nameRes: Int = R.string.settings_external_model_name,
    ): ModelFileFile = ModelFileFile(nameRes, File(pkg.payloadPath))
}

/**
 * The local backend: the built in Whisper model or an installed ASR package.
 *
 * The backend never needs the network and never fails: a package that is not installed
 * is simply not used, the built in Whisper model is used instead.
 */
class LocalAsrProvider(
    private val packages: ModelPackageDownloader?,
) : AsrProvider {

    override val id: String = ID

    override val requiresNetwork: Boolean = false

    override suspend fun resolve(selection: AsrSelection): AsrResolution =
        resolveLocal(selection.localPackageKey)

    /**
     * The resolution of the local path, without any network.
     *
     * The local path never leaves the device: the resolution can be made at once,
     * therefore the voice input can ask for the model of the device without a
     * coroutine and without ever reaching the server of the user.
     */
    fun resolveLocal(localPackageKey: String?): AsrResolution {
        val key = localPackageKey?.takeIf { it.isNotBlank() }
        if (key == null) {
            // No package was chosen: the built in Whisper model, exactly as before this
            // layer existed.
            return AsrResolution(
                mode = AsrMode.LOCAL,
                localPackageKey = null,
                server = null,
                usedFallback = false,
                reason = null,
            )
        }
        val pkg = packages?.let { AsrModelPackage.installedPackage(it, key) }
        if (pkg == null) {
            // The package is not installed: the built in model is used instead and the
            // caller is told why.
            return AsrResolution(
                mode = AsrMode.LOCAL,
                localPackageKey = null,
                server = null,
                usedFallback = true,
                reason = "the ASR package '" + key + "' is not installed",
            )
        }
        return AsrResolution(
            mode = AsrMode.LOCAL,
            localPackageKey = key,
            server = null,
            usedFallback = false,
            reason = null,
        )
    }

    companion object {
        /** Stable identifier of the backend. */
        const val ID: String = "asr_local"
    }
}
