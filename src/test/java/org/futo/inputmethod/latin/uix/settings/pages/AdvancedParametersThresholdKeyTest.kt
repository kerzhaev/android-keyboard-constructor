/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages

import org.futo.inputmethod.latin.engine.ProviderSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The slider of the advanced parameters drives the threshold the keyboard really uses.
 *
 * The page is an upstream file of FUTO, so the check is made on its source: the page has to
 * name the frozen key of the constructor and not the upstream one, which no product path reads
 * any more. The value the user sees stays the default of the keyboard, 4.0.
 */
class AdvancedParametersThresholdKeyTest {

    private companion object {
        const val PAGE =
            "java/src/org/futo/inputmethod/latin/uix/settings/pages/AdvancedParameters.kt"
        const val FROZEN_KEY = "policy_autocorrect_threshold"
        const val UPSTREAM_KEY = "lm_autocorrect_threshold"
    }

    /** The root of the repository, the one the sources of the product live in. */
    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, PAGE).isFile) {
                return dir
            }
            dir = dir.parentFile
        }
        throw AssertionError("the root of the repository was not found")
    }

    /** The source of the page of the advanced parameters. */
    private fun pageSource(): String = File(repoRoot(), PAGE).readText()

    @Test
    fun thePageWritesTheFrozenKey() {
        val source = pageSource()

        assertTrue(
            "the page does not write the frozen key of the threshold",
            source.contains("ProviderSettings.AutocorrectThreshold"),
        )
    }

    @Test
    fun thePageDoesNotWriteTheUpstreamKey() {
        val source = pageSource()

        assertFalse(
            "the page still names the upstream setting of the threshold",
            source.contains("AutocorrectThresholdSetting"),
        )
        assertFalse(
            "the page still names the upstream key of the threshold",
            source.contains(UPSTREAM_KEY),
        )
    }

    @Test
    fun theValueTheUserSeesIsTheDefaultOfTheKeyboard() {
        // The slider shows the default of the frozen key, 4.0.
        assertEquals(FROZEN_KEY, ProviderSettings.AutocorrectThreshold.key.name)
        assertEquals(4.0, ProviderSettings.AutocorrectThreshold.default.toDouble(), 0.0)
    }
}
