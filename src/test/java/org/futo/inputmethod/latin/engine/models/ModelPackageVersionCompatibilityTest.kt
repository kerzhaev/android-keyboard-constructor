/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.models

import org.futo.inputmethod.latin.BuildConfig
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The comparison of the version of the application with the version of the manifest.
 *
 * The rule of the wave 20: a package whose `min_app_version` is equal to the version code of the
 * application is compatible, a package whose `min_app_version` is one greater is not.
 */
class ModelPackageVersionCompatibilityTest {

    @Test
    fun theVersionEqualToTheVersionOfTheApplicationIsCompatible() {
        assertTrue(isCompatibleWithAppVersion(manifest(minAppVersion = 7), 7))
    }

    @Test
    fun theVersionAboveTheVersionOfTheApplicationIsNotCompatible() {
        assertFalse(isCompatibleWithAppVersion(manifest(minAppVersion = 8), 7))
    }

    @Test
    fun theVersionBelowTheVersionOfTheApplicationIsCompatible() {
        assertTrue(isCompatibleWithAppVersion(manifest(minAppVersion = 6), 7))
    }

    @Test
    fun theVersionOfTheApplicationIsTheOneOfTheBuildConfig() {
        val appVersionCode = BuildConfig.VERSION_CODE

        assertTrue(isCompatibleWithAppVersion(manifest(minAppVersion = appVersionCode), appVersionCode))
        assertFalse(
            isCompatibleWithAppVersion(manifest(minAppVersion = appVersionCode + 1), appVersionCode)
        )
    }

    @Test
    fun theVersionOfTheManifestIsNeverReadOutOfThePackageItself() {
        // The version of the package (the field `version`) says nothing about the compatibility:
        // only `min_app_version` does.
        val manifest = manifest(minAppVersion = 8, version = 99)

        assertFalse(isCompatibleWithAppVersion(manifest, 7))
    }

    /**
     * A manifest of the test, with the versions that the test needs.
     */
    private fun manifest(minAppVersion: Int, version: Int = 3): ModelPackageManifest =
        ModelPackageManifest(
            name = "ml4_q6_k-en",
            version = version,
            url = "https://example.org/models/ml4_q6_k-en.gguf",
            sha256 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
            size = 123456789L,
            license = "MIT",
            author = "someone",
            languages = listOf("en"),
            features = listOf("base_v1"),
            tokenizer = "SentencePiece",
            minAppVersion = minAppVersion,
        )
}
