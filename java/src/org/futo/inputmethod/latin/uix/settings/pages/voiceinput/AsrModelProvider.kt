/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.voiceinput

import android.content.Context
import org.futo.inputmethod.latin.engine.asr.AsrMode
import org.futo.inputmethod.latin.engine.asr.AsrRegistry
import org.futo.inputmethod.latin.engine.asr.AsrSelection
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.ModelPackageLogger
import org.futo.inputmethod.latin.xlm.MODEL_PACKAGE_DIRECTORY
import org.futo.voiceinput.shared.types.ModelLoader
import java.io.File

/**
 * The model of the voice input that the choice of the user asks for.
 *
 * The object is the bridge between the screen of the choice of the ASR model and the
 * voice input: it reads the key of the model package with the store of the screen
 * (the only reader of the settings of the choice) and it asks the layer of the ASR
 * for the loader of that package.
 *
 * The recognition on a server of the user is not connected yet: the selection is
 * always local and the server of the user is never asked.
 *
 * RESERVED: the path of the server is prepared in the layer of the ASR
 * (`AsrRegistry`), but NO production code reaches it: this bridge resolves the local
 * path and nothing else. The path waits for the task "the recognition on the server
 * of the user" (see `ReservedAsrServerPath`).
 *
 * The promise of this bridge is pinned by a test of the product path:
 * `AsrServerModeProductPathTest`.
 */
object AsrModelProvider {

    /**
     * The model of the voice input.
     *
     * The package that the user chose is the model of the voice input. When nothing
     * was chosen, or when the chosen package is not installed any more, the model of
     * the device is used, exactly as before the choice of the model existed.
     *
     * The mode of the snapshot is ignored on purpose: the recognition on the server of
     * the user is not connected yet, therefore the speech is always recognized on the
     * device and the server of the user is never asked.
     */
    fun modelFor(
        snapshot: AsrSettingsSnapshot,
        registry: AsrRegistry,
        deviceModel: ModelLoader?,
    ): ModelLoader? {
        val selection = AsrSelection(
            // The mode of the snapshot is ignored on purpose: the path of the server is
            // reserved, the speech is always recognized on the device.
            mode = AsrMode.LOCAL,
            localPackageKey = snapshot.localPackageKey.takeIf { it.isNotBlank() },
        )
        val resolution = registry.resolveLocal(selection)
        return registry.modelLoader(resolution) ?: deviceModel
    }

    /**
     * The choice of the user, as it is in the settings right now.
     */
    fun readSnapshot(context: Context): AsrSettingsSnapshot =
        AsrSettingsStore(ContextAsrSettingsBackend(context)).read()

    /**
     * The layer of the ASR, over the storage of the packages of the application.
     *
     * The storage root is the one of the catalog of the models: there is no second
     * place where the packages of the constructor live.
     */
    fun registry(context: Context): AsrRegistry = AsrRegistry(
        packages = ModelPackageDownloader(
            storageRoot = File(context.filesDir, MODEL_PACKAGE_DIRECTORY),
            logger = ModelPackageLogger.NONE,
        ),
    )
}
