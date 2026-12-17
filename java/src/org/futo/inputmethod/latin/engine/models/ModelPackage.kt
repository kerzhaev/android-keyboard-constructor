/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.models

import org.futo.inputmethod.latin.engine.ModelPackageManifest

/**
 * A model package that lives in the storage of the application.
 *
 * Fields:
 *  - [manifest]: the parsed and validated manifest of the package. It carries
 *    the name, version, download url, checksum, size, license, author, the
 *    supported languages, the supported features and the tokenizer.
 *  - [payloadPath]: absolute path of the payload file (the .gguf model file)
 *    inside the private storage of the application.
 *  - [installed]: true once the payload file is completely present on disk.
 *    A package may be described before its payload has been written, in that
 *    case [installed] is false and the package must not be used yet.
 */
data class ModelPackage(
    val manifest: ModelPackageManifest,
    val payloadPath: String,
    val installed: Boolean,
)
