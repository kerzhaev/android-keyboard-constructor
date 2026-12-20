/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.modelmanager

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.futo.inputmethod.latin.BuildConfig
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.engine.BuiltInCatalogIndex
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.ModelPackagePurpose
import org.futo.inputmethod.latin.engine.models.ModelDownloadRequest
import org.futo.inputmethod.latin.engine.models.ModelDownloadProgressListener
import org.futo.inputmethod.latin.engine.models.ModelPackage
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloadResult
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.ModelPackageTransport
import org.futo.inputmethod.latin.engine.models.ModelPackageValidation
import org.futo.inputmethod.latin.engine.models.ModelPackageValidator
import org.futo.inputmethod.latin.engine.models.UrlConnectionModelPackageTransport
import org.futo.inputmethod.latin.engine.models.isCompatibleWithAppVersion
import org.futo.inputmethod.latin.engine.purpose
import org.futo.inputmethod.latin.network.NetworkPolicy
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.network.OfflineGuard
import org.futo.inputmethod.latin.uix.getSetting
import org.futo.inputmethod.latin.uix.setSetting
import org.futo.inputmethod.latin.uix.settings.ScreenTitle
import org.futo.inputmethod.latin.uix.settings.ScrollableList
import org.futo.inputmethod.latin.uix.settings.Tip
import org.futo.inputmethod.latin.uix.theme.Typography
import org.futo.inputmethod.latin.xlm.BASE_MODEL_NAME
import org.futo.inputmethod.latin.xlm.MODEL_OPTION_KEY
import org.futo.inputmethod.latin.xlm.MODEL_PACKAGE_DIRECTORY
import org.futo.inputmethod.latin.xlm.ModelPaths
import org.futo.voiceinput.shared.BUILTIN_ENGLISH_MODEL
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * The screen of the manager of the models.
 *
 * The screen shows THREE views that answer three different questions:
 *
 *  - the LIBRARY: the models that the device holds right now. Every model shows its
 *    state: used, installed or not used. The models of the suggestions and the models
 *    of the speech are listed apart.
 *  - the CATALOG: the models that the user can install. The models of the
 *    suggestions and the models of the speech are listed apart.
 *  - the OWN SOURCES: the url of a manifest of the user.
 *
 * The two lists of the models are never one list: the catalog does not offer the
 * installation of a model that is already installed, and the library does not show a
 * model of the catalog that is not on the device.
 *
 * The composable only renders the state and forwards the actions, so that the model
 * of the screen can be built anywhere: the product builds it with the downloader of
 * the application and the tests build it with fakes.
 *
 * The screen is not registered in the navigation here: the navigation is another task.
 *
 * @param state the state of the screen.
 * @param onInstall asks for the installation of a package.
 * @param onDelete asks for the deletion of the package with the given key.
 * @param onActivate asks for the activation of a package for a language.
 * @param onSourceChange asks for another source of the packages.
 * @param onCustomUrlChange asks for another url of the user.
 * @param onLoadCustomUrl asks for the manifest of the url of the user.
 */
@Composable
fun CatalogList(
    state: CatalogUiState,
    onInstall: (ModelPackageManifest) -> Unit,
    onDelete: (String) -> Unit,
    onActivate: (String, ModelPackageManifest) -> Unit,
    onSourceChange: (CatalogSource) -> Unit,
    onCustomUrlChange: (String) -> Unit,
    onLoadCustomUrl: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ScrollableList(modifier = modifier) {
        ScreenTitle(stringResource(R.string.constructor_catalog_title), showBack = true)

        Tip(stringResource(R.string.catalog_tip))

        val message = state.message
        if (message != null) {
            // The text of the failure is the resource of the application: the user
            // reads it in the language of the device.
            Tip(stringResource(message.resource, *message.args.toTypedArray()))
        } else {
            // The failure of the transport has no resource of its own: the message of
            // the downloader is shown as it is, so that the refusal of the offline
            // mode reaches the screen.
            val detail = state.errorMessage
            if (detail != null) {
                Tip(detail)
            }
        }

        // ------------------------------------------------------------------
        // The library: the models that the device holds right now.
        // ------------------------------------------------------------------
        ScreenTitle(stringResource(R.string.catalog_library_title))

        if (state.librarySuggestions.isEmpty() && state.librarySpeech.isEmpty()) {
            Tip(stringResource(R.string.catalog_library_empty))
        }

        if (state.librarySuggestions.isNotEmpty()) {
            ScreenTitle(stringResource(R.string.catalog_library_suggestions_title))
            state.librarySuggestions.forEach { model ->
                DeviceModelCard(
                    model = model,
                    progress = state.progress[model.key],
                    activeModels = state.activeModels,
                    busy = state.busy,
                    onDelete = { model.key?.let { key -> onDelete(key) } },
                    onActivate = { language ->
                        model.manifest?.let { manifest -> onActivate(language, manifest) }
                    },
                )
            }
        }

        if (state.librarySpeech.isNotEmpty()) {
            ScreenTitle(stringResource(R.string.catalog_library_speech_title))
            state.librarySpeech.forEach { model ->
                DeviceModelCard(
                    model = model,
                    progress = state.progress[model.key],
                    activeModels = state.activeModels,
                    busy = state.busy,
                    onDelete = { model.key?.let { key -> onDelete(key) } },
                    onActivate = { language ->
                        model.manifest?.let { manifest -> onActivate(language, manifest) }
                    },
                )
            }
        }

        // ------------------------------------------------------------------
        // The catalog: the models that the user can install.
        // ------------------------------------------------------------------
        ScreenTitle(stringResource(R.string.catalog_catalog_title))

        val empty = state.emptyCatalogMessage
        if (empty != null) {
            Tip(stringResource(empty.resource, *empty.args.toTypedArray()))
        }

        if (state.catalogSuggestions.isNotEmpty()) {
            ScreenTitle(stringResource(R.string.catalog_catalog_suggestions_title))
            state.catalogSuggestions.forEach { pkg ->
                CatalogPackageCard(
                    pkg = pkg,
                    busy = state.busy,
                    onInstall = { onInstall(pkg.manifest) },
                )
            }
        }

        if (state.catalogSpeech.isNotEmpty()) {
            ScreenTitle(stringResource(R.string.catalog_catalog_speech_title))
            state.catalogSpeech.forEach { pkg ->
                CatalogPackageCard(
                    pkg = pkg,
                    busy = state.busy,
                    onInstall = { onInstall(pkg.manifest) },
                )
            }
        }

        // ------------------------------------------------------------------
        // The own sources: the url of a manifest of the user.
        // ------------------------------------------------------------------
        ScreenTitle(stringResource(R.string.catalog_source_title))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.source == CatalogSource.BUILT_IN) {
                Button(onClick = { onSourceChange(CatalogSource.BUILT_IN) }) {
                    Text(stringResource(R.string.catalog_source_builtin))
                }
                OutlinedButton(onClick = { onSourceChange(CatalogSource.CUSTOM_URL) }) {
                    Text(stringResource(R.string.catalog_source_custom_url))
                }
            } else {
                OutlinedButton(onClick = { onSourceChange(CatalogSource.BUILT_IN) }) {
                    Text(stringResource(R.string.catalog_source_builtin))
                }
                Button(onClick = { onSourceChange(CatalogSource.CUSTOM_URL) }) {
                    Text(stringResource(R.string.catalog_source_custom_url))
                }
            }
        }

        if (state.source == CatalogSource.CUSTOM_URL) {
            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                TextField(
                    value = state.customUrl,
                    onValueChange = onCustomUrlChange,
                    label = { Text(stringResource(R.string.catalog_custom_url_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                Button(onClick = onLoadCustomUrl, enabled = !state.busy) {
                    Text(stringResource(R.string.catalog_load_button))
                }
            }
        }
    }
}

/**
 * The screen of the manager of the models, with the model of the product.
 *
 * The model is built with the downloader of the application, the setting of the
 * model options, the catalog that is built into the application and the models of the
 * device.
 *
 * The scope of the composition is given to the model for the reading of the catalog
 * and for the downloads: a download is cancelled when the screen leaves the
 * composition and the partial file is kept. The activation of a package does not
 * run in that scope: the model carries it out in a scope that outlives the
 * composition, so that it is never lost.
 */
@Composable
fun CatalogScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val model = remember(context, scope) { createCatalogViewModel(context, scope) }
    val state by model.state.collectAsState()

    CatalogList(
        state = state,
        onInstall = { manifest -> model.install(manifest) },
        onDelete = { key -> model.delete(key) },
        onActivate = { language, manifest -> model.activate(language, manifest) },
        onSourceChange = { source -> model.setSource(source) },
        onCustomUrlChange = { url -> model.setCustomUrl(url) },
        onLoadCustomUrl = { model.loadCustomUrl() },
        modifier = modifier,
    )
}

/**
 * One entry of the catalog: a model that the user can install.
 *
 * The card shows the domain of the source, the size of the download and the license
 * of the artifact: the user sees them before the download, which happens only when
 * the user asks for it.
 */
@Composable
private fun CatalogPackageCard(
    pkg: CatalogPackage,
    busy: Boolean,
    onInstall: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(pkg.name, style = Typography.Heading.Medium)
        Text(stringResource(R.string.catalog_package_version, pkg.version), style = Typography.Body.RegularMl)
        Text(
            stringResource(R.string.catalog_package_domain, domainOf(pkg.manifest.url)),
            style = Typography.Body.RegularMl,
        )
        Text(
            stringResource(R.string.catalog_package_size, humanReadableByteCountSI(pkg.sizeBytes)),
            style = Typography.Body.RegularMl,
        )
        Text(stringResource(R.string.catalog_package_license, pkg.license), style = Typography.Body.RegularMl)
        Text(
            stringResource(
                R.string.catalog_package_languages,
                pkg.languages.joinToString(stringResource(R.string.catalog_languages_separator)),
            ),
            style = Typography.Body.RegularMl,
        )
        Text(stringResource(R.string.catalog_package_author, pkg.author), style = Typography.Body.RegularMl)

        Spacer(modifier = Modifier.height(8.dp))
        Button(onClick = onInstall, enabled = !busy) {
            Text(stringResource(R.string.catalog_install_button))
        }
    }
}

/**
 * One model of the device: the built in models of the base keyboard, the installed
 * packages, the imported files and the voice models.
 *
 * The card shows the state of the model: used, installed or not used.
 */
@Composable
private fun DeviceModelCard(
    model: DeviceModel,
    progress: CatalogProgress?,
    activeModels: Map<String, String>,
    busy: Boolean,
    onDelete: () -> Unit,
    onActivate: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(model.name, style = Typography.Heading.Medium)
        Text(
            stringResource(R.string.catalog_model_kind, stringResource(kindTextOf(model.kind))),
            style = Typography.Body.RegularMl,
        )
        Text(
            stringResource(R.string.catalog_model_state, stringResource(stateTextOf(model.state))),
            style = Typography.Body.MediumMl,
        )
        if (model.languages.isNotEmpty()) {
            Text(
                stringResource(
                    R.string.catalog_package_languages,
                    model.languages.joinToString(stringResource(R.string.catalog_languages_separator)),
                ),
                style = Typography.Body.RegularMl,
            )
        }
        val size = model.sizeBytes
        if (size != null) {
            Text(
                stringResource(R.string.catalog_package_size, humanReadableByteCountSI(size)),
                style = Typography.Body.RegularMl,
            )
        }
        val license = model.license
        if (license != null) {
            Text(stringResource(R.string.catalog_package_license, license), style = Typography.Body.RegularMl)
        }
        if (progress != null) {
            Text(
                stringResource(
                    R.string.catalog_package_downloaded,
                    progress.downloadedBytes,
                    progress.totalBytes,
                ),
                style = Typography.Body.MediumMl,
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val key = model.key
            if (key != null) {
                OutlinedButton(onClick = onDelete, enabled = !busy) {
                    Text(stringResource(R.string.catalog_delete_button))
                }
            }
            val manifest = model.manifest
            if (manifest != null) {
                val activationLanguages = activationLanguagesOf(manifest)
                if (activationLanguages.isNotEmpty()) {
                    // The interface does not offer the action: a package that may
                    // not serve a language has no button that assigns it to one.
                    CatalogLanguageButton(
                        languages = activationLanguages,
                        activeModels = activeModels,
                        activeName = model.name,
                        enabled = !busy,
                        onActivate = onActivate,
                    )
                }
            }
        }
    }
}

/**
 * The text of the kind of a model of the device: the resource of the application.
 */
private fun kindTextOf(kind: DeviceModelKind): Int = when (kind) {
    DeviceModelKind.BUILT_IN -> R.string.catalog_model_kind_builtin
    DeviceModelKind.PACKAGE -> R.string.catalog_model_kind_package
    DeviceModelKind.IMPORTED -> R.string.catalog_model_kind_imported
    DeviceModelKind.VOICE -> R.string.catalog_model_kind_voice
}

/**
 * The text of the state of a model of the device: the resource of the application.
 */
private fun stateTextOf(state: DeviceModelState): Int = when (state) {
    DeviceModelState.USED -> R.string.catalog_model_state_used
    DeviceModelState.INSTALLED -> R.string.catalog_model_state_installed
    DeviceModelState.NOT_USED -> R.string.catalog_model_state_not_used
}

/**
 * The domain of the source of a package: the host of the address of the manifest.
 *
 * The user sees the domain of the source before the download: the domain, the size
 * of the download and the license of the artifact are the three things that the
 * screen shows about a package that is not on the device yet.
 */
internal fun domainOf(url: String): String =
    url.substringAfter("://", url).substringBefore('/').substringBefore('?')

/**
 * The languages for which the package may be activated, or an empty list when the
 * package may not be activated at all.
 *
 * The purpose of the package decides: only a package of the language model of the
 * keyboard may be assigned to a language. A package of the speech, a package of an
 * undefined purpose and a package of a contradictory purpose are refused.
 *
 * The version of the application decides too: a package that needs a newer version
 * of the application is never assigned to a language.
 *
 * The name of the package decides nothing: two packages of different purposes may
 * carry the same name, therefore only the purpose tells them apart.
 */
internal fun activationLanguagesOf(manifest: ModelPackageManifest): List<String> =
    if (manifest.purpose() == ModelPackagePurpose.KEYBOARD_LM &&
        isCompatibleWithAppVersion(manifest, BuildConfig.VERSION_CODE)
    ) {
        manifest.languages
    } else {
        emptyList()
    }

/**
 * The button that activates a package for one of its languages.
 */
@Composable
private fun CatalogLanguageButton(
    languages: List<String>,
    activeModels: Map<String, String>,
    activeName: String,
    enabled: Boolean,
    onActivate: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, enabled = enabled) {
            Text(stringResource(R.string.catalog_activate_button))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            languages.forEach { language ->
                val isActive = activeModels[language] == activeName
                DropdownMenuItem(
                    text = {
                        Text(
                            if (isActive) {
                                stringResource(R.string.catalog_language_active, language)
                            } else {
                                language
                            },
                        )
                    },
                    onClick = {
                        expanded = false
                        onActivate(language)
                    },
                )
            }
        }
    }
}

/**
 * The model of the screen, built with the storage, the setting and the catalog of
 * the application.
 */
private fun createCatalogViewModel(context: Context, scope: CoroutineScope): CatalogViewModel {
    // The state of the offline switch is published for the whole process, so that the
    // downloader refuses the download when the keyboard works offline.
    OfflineGuard.policyOf(context)
    val downloader = ModelPackageDownloader(
        storageRoot = File(context.filesDir, MODEL_PACKAGE_DIRECTORY),
    )
    return CatalogViewModel(
        gateway = DownloaderModelPackageGateway(downloader),
        optionStore = DataStoreModelOptionStore(
            read = { withContext(Dispatchers.IO) { context.getSetting(MODEL_OPTION_KEY) } },
            write = { options ->
                withContext(Dispatchers.IO) { context.setSetting(MODEL_OPTION_KEY, options) }
            },
        ),
        scope = scope,
        catalogProvider = AssetsModelCatalogProvider(context),
        manifestFetcher = UrlModelManifestFetcher(),
        deviceModels = ProductDeviceModelProvider(context),
    )
}

/**
 * The gateway of the screen: the downloader of the application does the download,
 * the checksum, the resume and the atomic installation.
 *
 * The class is visible for the tests of the package: the tests build the real
 * gateway with the real downloader and a fake transport, so that the download is
 * proven to go through the downloader of the product.
 */
internal class DownloaderModelPackageGateway(
    private val downloader: ModelPackageDownloader,
) : ModelPackageGateway {

    override fun packageKey(manifest: ModelPackageManifest): String =
        downloader.packageKey(manifest)

    override suspend fun install(
        manifest: ModelPackageManifest,
        url: String,
        progress: (Long, Long) -> Unit,
    ): ModelInstallResult {
        val listener = ModelDownloadProgressListener { downloaded, total ->
            progress(downloaded, total)
        }
        val result = downloader.download(manifest, url, listener)
        return when (result) {
            is ModelPackageDownloadResult.Installed -> ModelInstallResult(installed = true)
            is ModelPackageDownloadResult.Failed -> ModelInstallResult(
                installed = false,
                message = result.message,
            )
        }
    }

    override fun installed(): List<ModelPackage> = downloader.installedPackages()

    override fun delete(key: String): Boolean = downloader.deletePackage(key)
}

/**
 * The model option setting of the product: `lmModelsByLanguage`.
 *
 * The setting keeps its format `<language>:<modelName>`.
 *
 * The access to the setting of the application is injected, so that the class can be
 * built and tested without the Android framework. The reload of the models is
 * signalled after every write: the keyboard has to pick the new model up.
 */
internal class DataStoreModelOptionStore(
    private val read: suspend () -> Set<String>,
    private val write: suspend (Set<String>) -> Unit,
    private val signalReload: suspend () -> Unit = { ModelPaths.signalReloadModels() },
) : ModelOptionStore {

    override suspend fun options(): Set<String> = read()

    override suspend fun setOptions(options: Set<String>) {
        write(options)
        signalReload()
    }
}

/**
 * The models of the device that are not packages of the constructor: the built in
 * models of the base keyboard, the files that the user imported and the voice model
 * of the upstream.
 *
 * The provider reads the local storage only: it never touches the network, and the
 * opening of the manager of the models therefore asks nothing of the server.
 */
private class ProductDeviceModelProvider(
    private val context: Context,
) : DeviceModelProvider {

    override suspend fun models(): List<DeviceModel> {
        val models = mutableListOf<DeviceModel>()
        // The models of the base keyboard and the files that the user imported.
        val directory = ModelPaths.getModelDirectory(context)
        for (file in directory.listFiles() ?: emptyArray()) {
            if (!file.isFile) {
                continue
            }
            val name = file.nameWithoutExtension
            models += DeviceModel(
                name = name,
                purpose = ModelPackagePurpose.KEYBOARD_LM,
                kind = if (name == BASE_MODEL_NAME) {
                    DeviceModelKind.BUILT_IN
                } else {
                    DeviceModelKind.IMPORTED
                },
                state = DeviceModelState.INSTALLED,
                sizeBytes = file.length(),
            )
        }
        // The voice model of the upstream: the model that the speech recognition uses
        // when the user chose no package.
        models += DeviceModel(
            name = context.getString(BUILTIN_ENGLISH_MODEL.name),
            purpose = ModelPackagePurpose.ASR,
            kind = DeviceModelKind.VOICE,
            state = DeviceModelState.INSTALLED,
        )
        return models
    }
}

/**
 * The diagnostic of the built-in index of the model packages that could not be read.
 *
 * It is a TOKEN and not a sentence: the user reads the resource of the
 * application, and the token names the failure for the trace.
 */
private const val DIAGNOSTIC_BUILTIN_INDEX_UNREADABLE = "catalog_builtin_index_unreadable"

/**
 * The catalog that is built into the application.
 *
 * The catalog is a JSON document of the assets: either an array of manifests or an
 * object with a `packages` array. Every manifest is the frozen format of
 * docs/parallel/contracts.md.
 */
private class AssetsModelCatalogProvider(
    private val context: Context,
    private val assetName: String = CATALOG_ASSET_NAME,
) : ModelCatalogProvider {

    override suspend fun catalog(): List<ModelPackageManifest> {
        val text = try {
            context.assets.open(assetName).use { stream ->
                stream.readBytes().toString(Charsets.UTF_8)
            }
        } catch (e: IOException) {
            // The file of the built-in index is missing: the catalog of the product
            // is broken, and the user is told that it is broken.
            //
            // The message of the exception is a DIAGNOSTIC TOKEN and not a
            // sentence: the user reads the resource of the application, and the
            // token names the failure for the trace.
            throw IOException(DIAGNOSTIC_BUILTIN_INDEX_UNREADABLE, e)
        }
        return parseCatalog(text)
    }
}

/**
 * Reads the manifest of a package from a url that the user gave.
 *
 * The manifest is a small JSON document: it is read with a bounded read, so that a
 * wrong url cannot fill the memory of the device. The transport of the downloader
 * is used, so that the refusal of the offline mode is the same as for a payload.
 *
 * The policy is asked before the manifest is read: when the keyboard works offline
 * the manifest of the user is not read at all.
 */
internal class UrlModelManifestFetcher(
    private val transport: ModelPackageTransport = UrlConnectionModelPackageTransport(),
    private val policy: NetworkPolicy = NetworkSwitch.policy(),
) : ModelManifestFetcher {

    override suspend fun fetch(url: String): ModelPackageManifest {
        if (!OfflineGuard.isAllowed(policy)) {
            // The keyboard works offline: the manifest is not read at all, the
            // transport is never called.
            throw IOException("the keyboard works offline, the network is switched off")
        }
        val response = transport.open(ModelDownloadRequest(url))
        try {
            if (response.statusCode != HTTP_OK) {
                throw IOException("the server answered with the status " + response.statusCode)
            }
            val text = response.bodyStream().use { stream ->
                readBounded(stream, MAX_MANIFEST_BYTES)
            }
            return when (val validation = ModelPackageValidator.parseAndValidate(text)) {
                is ModelPackageValidation.Valid -> validation.manifest
                is ModelPackageValidation.Invalid -> throw IOException(
                    validation.errors.joinToString("; "))
            }
        } finally {
            response.close()
        }
    }
}

/**
 * The manifests of the built-in index of the packages.
 *
 * The index is checked strictly: an element that cannot be parsed is never dropped
 * silently, the index as a whole is refused and the errors of the index are named.
 * The caller shows them to the user, because an empty list that looks like an empty
 * catalog would hide a broken index of the product.
 *
 * @throws IllegalArgumentException when the index is broken. The message carries the
 *   errors of the index.
 */
internal fun parseCatalog(text: String): List<ModelPackageManifest> =
    BuiltInCatalogIndex.manifests(text)

/**
 * Reads a stream of at most [limit] bytes.
 *
 * @throws IOException when the stream holds more than [limit] bytes.
 */
private fun readBounded(stream: InputStream, limit: Int): String {
    val buffer = ByteArray(limit + 1)
    var read = 0
    while (read < buffer.size) {
        val count = stream.read(buffer, read, buffer.size - read)
        if (count < 0) {
            break
        }
        read += count
    }
    if (read > limit) {
        throw IOException("the manifest is bigger than " + limit + " bytes")
    }
    return String(buffer, 0, read, Charsets.UTF_8)
}

/** The name of the asset that holds the catalog that is built into the application. */
private const val CATALOG_ASSET_NAME = "model-catalog.json"

/** The biggest manifest that is read from a url, in bytes. */
private const val MAX_MANIFEST_BYTES = 1024 * 1024

/** The status code of a successful answer. */
private const val HTTP_OK = 200

@Preview(showBackground = true)
@Composable
private fun CatalogListPreview() {
    CatalogList(
        state = CatalogUiState(
            catalogSuggestions = listOf(
                CatalogPackage(
                    manifest = ModelPackageManifest(
                        name = "ml4_q6_k-en",
                        version = 1,
                        url = "https://example.org/models/ml4_q6_k-en.gguf",
                        sha256 = "0".repeat(64),
                        size = 1024L * 1024L,
                        license = "MIT",
                        author = "someone",
                        languages = listOf("en"),
                        features = listOf("base_v1"),
                        tokenizer = "SentencePiece",
                    ),
                    installed = false,
                ),
            ),
            librarySuggestions = listOf(
                DeviceModel(
                    name = "ml4_q6_k",
                    purpose = ModelPackagePurpose.KEYBOARD_LM,
                    kind = DeviceModelKind.BUILT_IN,
                    state = DeviceModelState.USED,
                ),
            ),
            progress = mapOf("ml4_q6_k-en@1" to CatalogProgress(512L, 1024L)),
        ),
        onInstall = { },
        onDelete = { },
        onActivate = { _, _ -> },
        onSourceChange = { },
        onCustomUrlChange = { },
        onLoadCustomUrl = { },
    )
}
