/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.asr

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Extraction and layout helper for sherpa-onnx NeMo Transducer ASR archives
 * (such as GigaAM v4 ru-en with punctuation).
 *
 * The catalog downloader verifies the SHA-256 of the `.tar.bz2` archive and
 * stores it inside the package directory. On first use, the four required
 * runtime files (`encoder.int8.onnx`, `decoder.onnx`, `joiner.onnx`,
 * `tokens.txt`) are atomically unpacked into a sibling `extracted/` directory.
 */
object SherpaOnnxAsrPackage {

    const val ENCODER_FILE: String = "encoder.int8.onnx"
    const val DECODER_FILE: String = "decoder.onnx"
    const val JOINER_FILE: String = "joiner.onnx"
    const val TOKENS_FILE: String = "tokens.txt"

    private const val EXTRACTED_DIR_NAME: String = "extracted"
    private const val TEMP_DIR_NAME: String = "extracted.tmp"

    private val REQUIRED_FILES: Set<String> = setOf(
        ENCODER_FILE,
        DECODER_FILE,
        JOINER_FILE,
        TOKENS_FILE,
    )

    private val extractLock = Any()

    /** True when the installed ASR payload is a sherpa-onnx bzip2 tar archive. */
    fun isOnnxArchive(payloadPath: String): Boolean =
        payloadPath.endsWith(".bz2", ignoreCase = true) ||
            payloadPath.endsWith(".tar.bz2", ignoreCase = true)

    /** Returns true when every required ONNX/tokens file is already present in [dir]. */
    fun isExtractedDirReady(dir: File): Boolean =
        dir.isDirectory && REQUIRED_FILES.all { File(dir, it).isFile && File(dir, it).length() > 0L }

    /**
     * Ensures that [archiveFile] is unpacked into its sibling `extracted/`
     * directory and returns that directory.
     */
    fun ensureExtracted(archiveFile: File): File {
        val parent = archiveFile.parentFile
            ?: throw IllegalStateException("ASR archive has no parent directory: ${archiveFile.path}")
        val targetDir = File(parent, EXTRACTED_DIR_NAME)
        if (isExtractedDirReady(targetDir)) {
            return targetDir
        }

        synchronized(extractLock) {
            if (isExtractedDirReady(targetDir)) {
                return targetDir
            }

            val tempDir = File(parent, TEMP_DIR_NAME)
            if (tempDir.exists()) {
                tempDir.deleteRecursively()
            }
            if (!tempDir.mkdirs()) {
                throw IllegalStateException("Failed to create temp extraction directory: ${tempDir.path}")
            }

            try {
                FileInputStream(archiveFile).use { fis ->
                    BufferedInputStream(fis).use { bis ->
                        BZip2CompressorInputStream(bis).use { bzis ->
                            TarArchiveInputStream(bzis).use { tis ->
                                while (true) {
                                    val entry = tis.nextEntry ?: break
                                    if (entry.isDirectory) continue
                                    // Strip any archive path prefix to prevent path traversal.
                                    val baseName = File(entry.name).name
                                    if (baseName !in REQUIRED_FILES) continue
                                    val outFile = File(tempDir, baseName)
                                    FileOutputStream(outFile).use { fos ->
                                        tis.copyTo(fos)
                                    }
                                }
                            }
                        }
                    }
                }

                if (!isExtractedDirReady(tempDir)) {
                    val missing = REQUIRED_FILES.filter { !File(tempDir, it).isFile }
                    throw IllegalStateException(
                        "Incomplete sherpa-onnx ASR archive ${archiveFile.name}; missing: $missing",
                    )
                }

                if (targetDir.exists()) {
                    targetDir.deleteRecursively()
                }
                if (!tempDir.renameTo(targetDir)) {
                    throw IllegalStateException(
                        "Failed to move extracted ASR files into ${targetDir.path}",
                    )
                }
                return targetDir
            } catch (e: Exception) {
                tempDir.deleteRecursively()
                throw e
            }
        }
    }
}
