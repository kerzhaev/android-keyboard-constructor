/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine

/**
 * CONTRACT-FROZEN. Manifest of a downloadable model package.
 * See docs/parallel/contracts.md.
 */
data class ModelPackageManifest(
    val name: String,
    val version: Int,
    val url: String,
    val sha256: String,
    val size: Long,
    val license: String,
    val author: String,
    val languages: List<String>,
    val features: List<String>,
    val tokenizer: String,
    val baseModel: String? = null,
    val adapter: String? = null,
    val minAppVersion: Int = 1,
)