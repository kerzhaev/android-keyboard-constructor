/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.voiceinput

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.ProviderType
import org.futo.inputmethod.latin.engine.VoicePostProcessMode
import org.futo.inputmethod.latin.engine.voicepostprocess.GgufTestFiles
import org.futo.inputmethod.latin.engine.voicepostprocess.GgufValue
import org.futo.inputmethod.latin.engine.provider.ProviderConfig
import org.futo.inputmethod.latin.engine.voicepostprocess.LocalInstructModel
import org.futo.inputmethod.latin.engine.voicepostprocess.VoicePostProcessPolicy
import org.futo.inputmethod.latin.uix.SettingsKey
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.VoicePostProcessImportProblem.EXISTS
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.VoicePostProcessImportProblem.NAME_INVALID
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.VoicePostProcessImportProblem.NOT_GGUF
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.VoicePostProcessImportProblem.READ_FAILED
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.VoicePostProcessImportProblem.REFUSED
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The rules of the screen of the post-processing, on a plain JVM: the settings
 * are a map and the models are the files of a temporary directory.
 */
class VoicePostProcessViewModelTest {

    @get:Rule
    val folder = TemporaryFolder()

    /** The settings of the test: a map. */
    private class MapBackend : VoicePostProcessSettingsBackend {
        val values = HashMap<String, Any?>()
        val written = ArrayList<String>()

        override fun <T> get(key: SettingsKey<T>): T {
            val value = values[key.key.name]
            @Suppress("UNCHECKED_CAST")
            return (if (values.containsKey(key.key.name)) value else key.default) as T
        }

        override suspend fun <T> set(key: SettingsKey<T>, value: T) {
            values[key.key.name] = value
            written.add(key.key.name)
        }
    }

    /** The models of the test: a fixed list of packages and the GGUF files of a directory. */
    private class DirectoryModels(
        private val directory: File,
        private val packages: List<VoicePostProcessModelItem> = emptyList(),
    ) : VoicePostProcessModels {
        override fun models(): List<VoicePostProcessModelItem> {
            val files = directory.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".gguf", ignoreCase = true) }
                ?.sortedBy { it.name }
                ?.map { VoicePostProcessModelItem(it.absolutePath, it.nameWithoutExtension, null, it.length(), imported = true) }
                .orEmpty()
            return packages + files
        }

        override fun lookup(selection: String): LocalInstructModel {
            val file = File(selection)
            return if (selection.startsWith(directory.absolutePath) && file.isFile) {
                LocalInstructModel.Installed(file.absolutePath, file.length())
            } else {
                LocalInstructModel.Missing("local_package_not_installed")
            }
        }
    }

    private fun config(enabled: Boolean = true, offlineOnly: Boolean = false) = ProviderConfig(
        enabled = enabled,
        offlineOnly = offlineOnly,
        baseUrl = "https://example.invalid/v1",
        apiKey = "",
        model = "test-model",
        maxContextTokens = 32,
        timeoutMs = 1500,
        type = ProviderType.OPENAI_COMPATIBLE.id,
    )

    private fun model(
        backend: MapBackend,
        models: VoicePostProcessModels,
        imported: File,
        status: () -> VoicePostProcessRemoteStatus = { VoicePostProcessRemoteStatus.ALLOWED },
    ) = VoicePostProcessViewModel(
        reader = VoicePostProcessSettingsStore(backend),
        writer = VoicePostProcessSettingsStore(backend),
        modelSource = models,
        providerStatus = status,
        importedDirectory = imported,
        dispatcher = Dispatchers.Unconfined,
    )

    private fun ggufBytes(): ByteArray {
        val file = GgufTestFiles.acceptedModel(File(folder.root, "bytes-${System.nanoTime()}.gguf"))
        return file.readBytes()
    }

    // ------------------------------------------------------------------ the settings

    @Test
    fun theScreenOpensWithTheStoredValuesAndTheModels() = runBlocking {
        val backend = MapBackend().apply {
            values["voice_postprocess_mode"] = "rules"
            values["voice_postprocess_prompt"] = "Сделай короче"
            values["voice_postprocess_timeout_ms"] = 5000
        }
        val imported = folder.newFolder("imported")
        val models = DirectoryModels(imported, packages = listOf(VoicePostProcessModelItem("tiny@1", "tiny", 1, 10, imported = false)))
        val viewModel = model(backend, models, imported)

        viewModel.load()
        val state = viewModel.state.value

        assertEquals(VoicePostProcessMode.RULES, state.mode)
        assertEquals("Сделай короче", state.prompt)
        assertEquals(5000, state.timeoutMs)
        assertTrue(state.timeoutHeld)
        assertEquals(listOf("tiny@1"), state.models.map { it.selection })
        assertEquals(VoicePostProcessRemoteStatus.ALLOWED, state.remoteStatus)
        assertTrue(backend.written.isEmpty())
    }

    @Test
    fun theDefaultStateIsTheModeOff() = runBlocking {
        val viewModel = model(MapBackend(), DirectoryModels(folder.newFolder("imported")), folder.newFolder("other"))
        viewModel.load()
        assertEquals(VoicePostProcessMode.OFF, viewModel.state.value.mode)
        assertEquals(ProviderSettings.VoicePostProcessTimeoutMs.default, viewModel.state.value.timeoutMs)
        assertFalse(viewModel.state.value.usesLocalModel)
        assertFalse(viewModel.state.value.usesRemote)
        assertFalse(viewModel.state.value.usesInstruction)
    }

    @Test
    fun theChoiceOfAModeIsWrittenUnderTheFrozenKey() = runBlocking {
        val backend = MapBackend()
        val imported = folder.newFolder("imported")
        val viewModel = model(backend, DirectoryModels(imported), imported)

        viewModel.onModeSelected(VoicePostProcessMode.LOCAL_LLM)

        assertEquals("local_llm", backend.values["voice_postprocess_mode"])
        assertEquals(listOf("voice_postprocess_mode"), backend.written)
        assertTrue(viewModel.state.value.usesLocalModel)
        assertTrue(viewModel.state.value.usesInstruction)
    }

    @Test
    fun onlyTheValuesThatChangedAreWritten() = runBlocking {
        val backend = MapBackend()
        val imported = folder.newFolder("imported")
        val viewModel = model(backend, DirectoryModels(imported), imported)
        viewModel.load()

        viewModel.onPromptChanged("инструкция")
        viewModel.onPromptChanged("инструкция")
        viewModel.onPromptReset()

        assertEquals(listOf("voice_postprocess_prompt", "voice_postprocess_prompt"), backend.written)
        assertEquals("", backend.values["voice_postprocess_prompt"])
    }

    @Test
    fun theDeadlineIsWrittenAndItsBoundsAreShown() = runBlocking {
        val backend = MapBackend()
        val imported = folder.newFolder("imported")
        val viewModel = model(backend, DirectoryModels(imported), imported)
        viewModel.load()

        viewModel.onTimeoutChanged("не число")
        assertEquals(ProviderSettings.VoicePostProcessTimeoutMs.default, viewModel.state.value.timeoutMs)
        assertTrue(backend.written.isEmpty())

        viewModel.onTimeoutChanged("20000")
        assertEquals(20000, backend.values["voice_postprocess_timeout_ms"])
        assertTrue(viewModel.state.value.timeoutHeld)

        viewModel.onTimeoutChanged("10")
        assertFalse(viewModel.state.value.timeoutHeld)
        assertEquals(VoicePostProcessPolicy.MIN_TIMEOUT_MS, viewModel.state.value.minTimeoutMs)
        assertEquals(VoicePostProcessPolicy.MAX_TIMEOUT_MS, viewModel.state.value.maxTimeoutMs)
    }

    // ------------------------------------------------------------------ the provider

    @Test
    fun theStateOfTheProviderIsTheFirstRefusalOfTheRule() {
        assertEquals(VoicePostProcessRemoteStatus.ALLOWED, remoteStatusOf(config(), networkAllowed = true))
        assertEquals(VoicePostProcessRemoteStatus.PROVIDER_DISABLED, remoteStatusOf(config(enabled = false), networkAllowed = true))
        assertEquals(VoicePostProcessRemoteStatus.OFFLINE_ONLY, remoteStatusOf(config(offlineOnly = true), networkAllowed = true))
        assertEquals(VoicePostProcessRemoteStatus.OFFLINE_ONLY, remoteStatusOf(config(), networkAllowed = false))
        assertEquals(
            VoicePostProcessRemoteStatus.CONFIGURATION_INCOMPLETE,
            remoteStatusOf(config().copy(baseUrl = ""), networkAllowed = true),
        )
        assertEquals(
            VoicePostProcessRemoteStatus.ENDPOINT_REFUSED,
            remoteStatusOf(config().copy(baseUrl = "http://example.invalid"), networkAllowed = true),
        )
    }

    @Test
    fun theStateOfTheProviderIsReadAgainWhenAModeThatUsesItIsChosen() = runBlocking {
        val backend = MapBackend()
        val imported = folder.newFolder("imported")
        var offline = false
        val viewModel = model(backend, DirectoryModels(imported), imported, status = {
            remoteStatusOf(config(), networkAllowed = !offline)
        })
        viewModel.load()
        assertEquals(VoicePostProcessRemoteStatus.ALLOWED, viewModel.state.value.remoteStatus)

        offline = true
        viewModel.onModeSelected(VoicePostProcessMode.REMOTE)

        assertEquals(VoicePostProcessRemoteStatus.OFFLINE_ONLY, viewModel.state.value.remoteStatus)
        assertTrue(viewModel.state.value.usesRemote)
    }

    // ------------------------------------------------------------------ the import of a file

    private fun request(name: String?, bytes: ByteArray?) = VoicePostProcessImportRequest(
        name = name,
        open = { bytes?.let { ByteArrayInputStream(it) } },
    )

    @Test
    fun anAcceptedFileBecomesAModelAndIsChosen() = runBlocking {
        val backend = MapBackend()
        val imported = folder.newFolder("imported")
        val models = DirectoryModels(imported)
        val viewModel = model(backend, models, imported)
        viewModel.load()

        viewModel.import(request("My Model", ggufBytes()))
        val state = viewModel.state.value

        assertEquals(null, state.importProblem)
        assertFalse(state.importing)
        // A space is not a name a file of the storage takes: it becomes an underscore.
        val file = File(imported, "My_Model.gguf")
        assertTrue(file.isFile)
        assertEquals(file.absolutePath, state.localPackageKey)
        assertTrue(state.chosenModelAvailable)
        assertEquals("My_Model", state.models.single().name)
        assertTrue(state.models.single().imported)
        assertEquals(file.absolutePath, backend.values["voice_postprocess_local_package_key"])
    }

    @Test
    fun aFileThatIsNotAGGUFIsNotImported() = runBlocking {
        val backend = MapBackend()
        val imported = folder.newFolder("imported")
        val viewModel = model(backend, DirectoryModels(imported), imported)
        viewModel.load()

        viewModel.import(request("bad", "not a model at all".toByteArray()))

        assertEquals(NOT_GGUF, viewModel.state.value.importProblem)
        assertEquals(0, imported.listFiles()!!.size)
        assertEquals("", viewModel.state.value.localPackageKey)
    }

    @Test
    fun aFileWhoseHeaderTheGuardRefusesIsNotImportedAndTheReasonIsKept() = runBlocking {
        val backend = MapBackend()
        val imported = folder.newFolder("imported")
        val viewModel = model(backend, DirectoryModels(imported), imported)
        viewModel.load()
        val bytes = "GGUF".toByteArray(Charsets.ISO_8859_1) + ByteArray(200)

        viewModel.import(request("broken", bytes))

        assertEquals(REFUSED, viewModel.state.value.importProblem)
        // The reason of the guard is kept for the screen.
        assertTrue(viewModel.state.value.importRefusal.orEmpty().isNotEmpty())
        assertEquals(0, imported.listFiles()!!.size)
    }

    @Test
    fun aModelTheEngineCannotRunIsNotImportedAndTheReasonIsKept() = runBlocking {
        val backend = MapBackend()
        val imported = folder.newFolder("imported")
        val viewModel = model(backend, DirectoryModels(imported), imported)
        viewModel.load()
        // A file of another architecture: well formed, and useless for the engine.
        val bytes = GgufTestFiles.acceptedModel(
            File(folder.root, "qwen.gguf"),
            GgufTestFiles.keysOf(GgufTestFiles.LLAMA_KEYS, "general.architecture" to GgufValue.Str("qwen2")),
        ).readBytes()

        viewModel.import(request("qwen", bytes))

        assertEquals(REFUSED, viewModel.state.value.importProblem)
        val reason = viewModel.state.value.importRefusal.orEmpty()
        assertTrue(reason, reason.contains("'qwen2'"))
        assertEquals(0, imported.listFiles()!!.size)
        assertEquals("", viewModel.state.value.localPackageKey)
    }

    @Test
    fun aFileThatCannotBeReadOrNamedIsNotImported() = runBlocking {
        val backend = MapBackend()
        val imported = folder.newFolder("imported")
        val viewModel = model(backend, DirectoryModels(imported), imported)
        viewModel.load()

        viewModel.import(request("x", null))
        assertEquals(READ_FAILED, viewModel.state.value.importProblem)
        viewModel.import(request("  ", ggufBytes()))
        assertEquals(NAME_INVALID, viewModel.state.value.importProblem)
        assertEquals(0, imported.listFiles()!!.size)
    }

    @Test
    fun aModelWithTheSameNameIsNotImportedTwice() = runBlocking {
        val backend = MapBackend()
        val imported = folder.newFolder("imported")
        val viewModel = model(backend, DirectoryModels(imported), imported)
        viewModel.load()

        viewModel.import(request("same", ggufBytes()))
        viewModel.import(request("same", ggufBytes()))

        assertEquals(EXISTS, viewModel.state.value.importProblem)
        assertEquals(1, imported.listFiles()!!.size)
    }

    @Test
    fun anImportedModelCanBeRemoved() = runBlocking {
        val backend = MapBackend()
        val imported = folder.newFolder("imported")
        val viewModel = model(backend, DirectoryModels(imported), imported)
        viewModel.load()
        viewModel.import(request("gone", ggufBytes()))
        val item = viewModel.state.value.models.single()

        viewModel.onImportedDeleted(item)

        assertEquals(0, imported.listFiles()!!.size)
        assertEquals("", viewModel.state.value.localPackageKey)
        assertTrue(viewModel.state.value.models.isEmpty())
        assertEquals("", backend.values["voice_postprocess_local_package_key"])
    }

    @Test
    fun theSizeIsShownInMegabytes() {
        // The number alone: the resource of the screen adds the unit.
        assertEquals("1", sizeInMegabytes(1))
        assertEquals("1", sizeInMegabytes(1024L * 1024L))
        assertEquals("401", sizeInMegabytes(420_000_000L))
        assertEquals("2", sizeInMegabytes(1024L * 1024L + 1))
    }

    @Test
    fun theRouteOfTheScreenIsTheOneOfTheVoiceInput() {
        assertEquals("voicePostProcess", VoicePostProcessScreenRoute.route)
        assertEquals("VoicePostProcessSettingsScreen", VoicePostProcessScreenRoute.screenName)
    }

    @Test
    fun aNameOfAFileBecomesANameOfTheStorage() = runBlocking {
        val backend = MapBackend()
        val imported = folder.newFolder("imported")
        val viewModel = model(backend, DirectoryModels(imported), imported)
        viewModel.load()

        // The extension of the source is replaced by the one of a model file, and a
        // name that would climb out of the directory cannot: the separator goes,
        // and so do the leading dots.
        viewModel.import(request("../up.Q4_K_M.GGUF", ggufBytes()))
        assertEquals(null, viewModel.state.value.importProblem)
        assertEquals(listOf("up.Q4_K_M.gguf"), imported.listFiles()!!.map { it.name })
    }
}
