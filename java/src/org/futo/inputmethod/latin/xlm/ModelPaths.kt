package org.futo.inputmethod.latin.xlm

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.annotation.Keep
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.MutableSharedFlow
import org.futo.inputmethod.annotations.ExternallyReferenced
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.engine.models.GgufMetadataGuard
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.ModelPackageLogger
import org.futo.inputmethod.latin.uix.SettingsKey
import org.futo.inputmethod.latin.uix.getSetting
import org.futo.inputmethod.latin.uix.setSetting
import org.futo.inputmethod.latin.utils.JniUtils
import java.io.File
import java.io.FileOutputStream


val BASE_MODEL_RESOURCE = R.raw.ml4_q6_k
val BASE_MODEL_NAME = "ml4_q6_k"
val DEPRECATED_MODEL_NAME = "ml4_1_f16_meta_fixed"

/** The directory inside the private storage of the application where the model packages are kept. */
const val MODEL_PACKAGE_DIRECTORY = "model-packages"

val MODEL_OPTION_KEY = SettingsKey(
    stringSetPreferencesKey("lmModelsByLanguage"),
    setOf("en:$BASE_MODEL_NAME")
)

@Keep
@ExternallyReferenced
data class ModelInfo(
    val name: String,
    val description: String,
    val author: String,
    val license: String,
    val features: List<String>,
    val languages: List<String>,
    val tokenizer_type: String,
    val finetune_count: Int,
    val path: String
) {
    fun toLoader(): ModelInfoLoader {
        return ModelInfoLoader(File(path), name)
    }

    fun isUnsupported(): Boolean {
        return features.isEmpty() || tokenizer_type == "None" || languages.isEmpty()
    }
}

class ModelInfoLoader(
    val path: File,
    val name: String,
) {
    /**
     * Why the native reader must not open the file, or null when it may.
     *
     * The header of the file is checked on the JVM before any native code sees it. The native
     * reader used to abort the whole process (SIGABRT) on a metadata key of a type it did not
     * expect, which is what a model converted by a third-party tool often carries. The text
     * is the reason of `GgufMetadataGuard`: it names the key and the type that are wrong.
     */
    fun metadataRefusalReason(): String? = GgufMetadataGuard.refusalReasonOf(path)

    fun loadDetails(): ModelInfo? {
        metadataRefusalReason()?.let { reason ->
            Log.e("ModelInfoLoader", "The metadata of ${path.name} is not read: $reason")
            return null
        }

        JniUtils.loadNativeLibrary()
        return loadNative(path.absolutePath)
    }

    external fun loadNative(path: String): ModelInfo?
}

object ModelPaths {
    val modelOptionsUpdated = MutableSharedFlow<Unit>(replay = 0)

    fun exportModel(context: Context, uri: Uri, file: File) {
        context.contentResolver.openOutputStream(uri)!!.use { outputStream ->
            file.inputStream().use { inputStream ->
                var read = 0
                val bytes = ByteArray(1024)
                while (inputStream.read(bytes).also { read = it } != -1) {
                    outputStream.write(bytes, 0, read)
                }
            }
        }
    }


    private val supportedFeatures = setOf(
        "base_v1",
        "inverted_space",
        "xbu_char_autocorrect_v1",
        "lora_finetunable_v1",
        "xc0_swipe_typing_v1",
        "char_embed_mixing_v1",
        "experiment_linear_208_209_210",
    )

    fun importModel(context: Context, uri: Uri): File {
        val modelDirectory = getModelDirectory(context)

        val fileName = context.contentResolver.query(uri, null, null, null, null, null).use {
            if(it != null && it.moveToFirst()) {
                val colIdx = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (colIdx != -1) {
                    it.getString(colIdx)
                } else {
                    null
                }
            } else {
                null
            }
        } ?: throw IllegalArgumentException("Model file data could not be obtained")


        val file = File(modelDirectory, fileName)
        if(file.exists()) {
            throw IllegalArgumentException("Model with the name \"${file.name}\" already exists, refusing to replace!")
        }

        if(file.extension != "gguf") {
            throw IllegalArgumentException("File's extension must equal 'gguf'")
        }

        context.contentResolver.openInputStream(uri)?.use { inputStream ->
            var read = 0
            val bytes = ByteArray(1024)

            read = inputStream.read(bytes)

            // Sanity check to make sure it's valid
            if(read < 4
                || bytes[0] != 'G'.code.toByte()
                || bytes[1] != 'G'.code.toByte()
                || bytes[2] != 'U'.code.toByte()
                || bytes[3] != 'F'.code.toByte()
            ) {
                throw IllegalArgumentException("File \"${file.name}\" does not appear to be a GGUF file")
            }

            file.outputStream().use { outputStream ->
                while (read != -1) {
                    outputStream.write(bytes, 0, read)
                    read = inputStream.read(bytes)
                }
            }
        }

        // Attempt to load metadata here and check if it can even load. The header is checked
        // before the native reader sees the file, and the refusal says what is wrong with it.
        val loader = ModelInfoLoader(
            name = file.nameWithoutExtension,
            path = file
        )
        loader.metadataRefusalReason()?.let { reason ->
            file.delete()
            throw IllegalArgumentException("File \"${file.name}\" was not imported: $reason")
        }

        val details = loader.loadDetails()

        if(details == null) {
            file.delete()
            throw IllegalArgumentException("Failed to load metadata, file \"${file.name}\" may not be a valid GGUF file")
        }

        // Check that the model has any features at all
        if(details.features.isEmpty()) {
            file.delete()
            throw IllegalArgumentException("Model is a valid GGUF file, but does not support use as a keyboard language model (it lacks KeyboardLM metadata).\n\nIf you are a model creator: models must support specific features and prompt formats; arbitrary gguf models are unsupported at this time. Refer to the model creation documentation for more details.")
        }

        // Check that we support all features from this model
        val unsupportedFeatures = details.features.filter {
            !(supportedFeatures.contains(it) || it.startsWith("opt_") || it.startsWith("_"))
        }
        if(unsupportedFeatures.isNotEmpty()) {
            file.delete()
            throw IllegalArgumentException("Model has the following unknown features: [${unsupportedFeatures.joinToString(separator=", ")}]\nYou probably need to update FUTO Keyboard.")
        }

        return file
    }

    suspend fun signalReloadModels() {
        modelOptionsUpdated.emit(Unit)
    }

    suspend fun updateModelOption(context: Context, key: String, value: File) {
        if(!value.absolutePath.startsWith(context.filesDir.absolutePath)) {
            throw IllegalArgumentException("Model path ${value.absolutePath} does not start with filesDir path ${context.filesDir.absolutePath}")
        }

        val options = context.getSetting(MODEL_OPTION_KEY).filter {
            it.split(":", limit = 2)[0] != key
        }.toMutableSet()

        options.add("$key:${value.nameWithoutExtension}")

        context.setSetting(MODEL_OPTION_KEY, options)

        signalReloadModels()
    }

    suspend fun getModelOptions(context: Context): Map<String, ModelInfoLoader> {
        ensureDefaultModelExists(context)
        val modelDirectory = getModelDirectory(context)
        val options = context.getSetting(MODEL_OPTION_KEY)
        val storageRoot = File(context.filesDir, MODEL_PACKAGE_DIRECTORY)
        val downloader = ModelPackageDownloader(
            storageRoot,
            logger = ModelPackageLogger.NONE,
        )

        // The rename of the deprecated model writes into the setting, so it is applied
        // after the resolution.
        val renames = mutableMapOf<String, String>()
        val resolved = ModelOptionsResolver.resolve(
            values = options,
            modelDirectory = modelDirectory,
            storageRoot = storageRoot,
            installedPackages = { downloader.installedPackages() },
            deprecatedModelName = DEPRECATED_MODEL_NAME,
            baseModelName = BASE_MODEL_NAME,
            onRename = { language, modelName -> renames[language] = modelName },
            onWarning = { message -> Log.e("ModelPaths", message) },
        )

        for ((language, modelName) in renames) {
            updateModelOption(context, language, File(modelDirectory, modelName))
        }

        // A file whose header the guard refuses never reaches the native reader: the reader
        // used to abort the whole process (SIGABRT) on a metadata of a wrong type, and the
        // keyboard disappeared on every keystroke of that language. The language goes on
        // without its model, on the dictionary alone, and the reason goes to the log.
        val accepted = GgufMetadataGuard.keepingTheFilesTheReaderAccepts(
            models = resolved,
            fileOf = { model -> model.file },
            nameOf = { model -> model.name },
            onRefused = { modelName, reason ->
                Log.e("ModelPaths", "The model $modelName is not used, the keyboard stays on the dictionary: $reason")
            },
        )

        return accepted.mapValues { (_, model) -> ModelInfoLoader(model.file, model.name) }
    }

    fun getModelDirectory(context: Context): File {
        val modelDirectory = File(context.filesDir, "transformer-models")

        if(!modelDirectory.isDirectory){
            modelDirectory.mkdir()
        }

        return modelDirectory
    }

    fun ensureDefaultModelExists(context: Context) {
        val directory = getModelDirectory(context)


        val oldFile = File(directory, "$DEPRECATED_MODEL_NAME.gguf")
        if(oldFile.isFile) oldFile.delete()

        val tgtFile = File(directory, "$BASE_MODEL_NAME.gguf")
        if(!tgtFile.isFile) {
            context.resources.openRawResource(BASE_MODEL_RESOURCE).use { inputStream ->
                FileOutputStream(tgtFile).use { outputStream ->
                    var read = 0
                    val bytes = ByteArray(1024)
                    while (inputStream.read(bytes).also { read = it } != -1) {
                        outputStream.write(bytes, 0, read)
                    }
                }
            }
        }
    }

    fun shouldFileBeIncludedInExport(file: File): Boolean {
        if(file.name == "$BASE_MODEL_NAME.gguf") {
            val loader = ModelInfoLoader(file, file.nameWithoutExtension)
            val info = loader.loadDetails()
            if(info == null) return false
            return info.finetune_count > 0
        } else {
            return true
        }
    }

    fun getModels(context: Context): List<ModelInfoLoader> {
        ensureDefaultModelExists(context)

        return getModelDirectory(context).listFiles()?.map {
            ModelInfoLoader(
                path = it,
                name = it.nameWithoutExtension
            )
        } ?: listOf()
    }
}