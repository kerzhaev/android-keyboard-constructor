/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.asr

import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.futo.voiceinput.shared.types.RemoteTranscriber
import org.futo.voiceinput.shared.types.RemoteTranscription
import java.io.File

/**
 * Local offline speech recognizer backed by `sherpa-onnx` for NeMo Transducer
 * models (GigaAM v4 ru-en with punctuation).
 *
 * Implements [RemoteTranscriber] as the existing audio-samples seam of
 * `AudioRecognizer` so that local ONNX recognition runs completely offline on
 * the device without touching the upstream Whisper pipeline or network layer.
 */
class SherpaOnnxAsrTranscriber(
    private val archiveFile: File,
) : RemoteTranscriber {

    override suspend fun transcribe(samples: FloatArray, sampleRate: Int): RemoteTranscription =
        withContext(Dispatchers.Default) {
            if (samples.isEmpty()) {
                return@withContext RemoteTranscription.Text("")
            }
            if (!archiveFile.isFile) {
                return@withContext RemoteTranscription.Failed(
                    "Local ONNX ASR package is missing: ${archiveFile.name}",
                )
            }
            try {
                val modelDir = SherpaOnnxAsrPackage.ensureExtracted(archiveFile)
                val recognizer = obtainRecognizer(modelDir)
                val text = synchronized(decodeLock) {
                    val stream = recognizer.createStream()
                    try {
                        stream.acceptWaveform(samples, sampleRate)
                        recognizer.decode(stream)
                        recognizer.getResult(stream).text.trim()
                    } finally {
                        stream.release()
                    }
                }
                Log.i(TAG, "GigaAM recognized ${samples.size} samples -> ${text.length} chars")
                RemoteTranscription.Text(text)
            } catch (e: Throwable) {
                Log.e(TAG, "Local ONNX ASR failed: ${e.message}", e)
                RemoteTranscription.Failed(e.message ?: "Local ONNX ASR failed")
            }
        }

    companion object {
        private const val TAG = "SherpaOnnxAsr"
        private const val GIGAAM_FEATURE_DIM = 64
        private const val GIGAAM_SAMPLE_RATE = 16000
        private const val GIGAAM_MODEL_TYPE = "nemo_transducer"
        private const val NUM_THREADS = 4

        private val cacheLock = Any()
        private val decodeLock = Any()

        private var cachedDirPath: String? = null
        private var cachedRecognizer: OfflineRecognizer? = null

        private fun obtainRecognizer(modelDir: File): OfflineRecognizer {
            val canonical = modelDir.canonicalPath
            synchronized(cacheLock) {
                val existing = cachedRecognizer
                if (existing != null && cachedDirPath == canonical) {
                    return existing
                }
                existing?.release()
                cachedRecognizer = null
                cachedDirPath = null

                val config = OfflineRecognizerConfig(
                    featConfig = FeatureConfig(
                        sampleRate = GIGAAM_SAMPLE_RATE,
                        featureDim = GIGAAM_FEATURE_DIM,
                    ),
                    modelConfig = OfflineModelConfig(
                        transducer = OfflineTransducerModelConfig(
                            encoder = File(modelDir, SherpaOnnxAsrPackage.ENCODER_FILE).absolutePath,
                            decoder = File(modelDir, SherpaOnnxAsrPackage.DECODER_FILE).absolutePath,
                            joiner = File(modelDir, SherpaOnnxAsrPackage.JOINER_FILE).absolutePath,
                        ),
                        tokens = File(modelDir, SherpaOnnxAsrPackage.TOKENS_FILE).absolutePath,
                        modelType = GIGAAM_MODEL_TYPE,
                        numThreads = NUM_THREADS,
                        provider = "cpu",
                    ),
                    decodingMethod = "greedy_search",
                )
                Log.i(TAG, "Loading sherpa-onnx GigaAM recognizer from $canonical")
                val created = OfflineRecognizer(assetManager = null, config = config)
                cachedRecognizer = created
                cachedDirPath = canonical
                return created
            }
        }
    }
}
