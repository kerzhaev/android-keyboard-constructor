/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.constructor

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The guide of the user stays in step with the tree.
 *
 * The guide is a DECLARATION of the product: it tells the user what the screens show
 * and what the product does. The test reads the guide itself, the resources of the
 * application and the files of the tree; it does NOT read the source of the product.
 *
 * The three claims of the test:
 *
 *  - the guide does not tell the user that a model is missing FOR A LANGUAGE: the
 *    built in index holds no element at all, therefore no language was ever looked at;
 *  - the guide quotes the message of the empty catalog exactly as the application
 *    shows it;
 *  - every file that the guide names exists in the tree.
 */
class UserGuideTest {

    private companion object {
        /** The guide of the user: the declaration that this test checks. */
        const val GUIDE_FILE = "docs/user-guide.md"

        /** The resources of the application: the declaration of the texts of the screens. */
        const val RESOURCES_FILE = "java/res/values/strings.xml"

        /** The file that marks the root of the repository. */
        const val PRODUCT_FILE = "java/src/org/futo/inputmethod/latin/engine/ModelPackageManifest.kt"

        /** The name of the resource of the message of the empty built in catalog. */
        const val EMPTY_MESSAGE_RESOURCE = "catalog_empty_verified"

        /** The roots under which the guide may name a file. */
        val ROOTS = listOf("", "java/src/org/futo/inputmethod/latin/")
    }

    /**
     * The guide does not speak about a language for the empty catalog.
     *
     * The built in index holds no element at all: no language was ever looked at,
     * therefore the guide may not tell the user that a model is missing for a language.
     */
    @Test
    fun theGuideNamesNoLanguageForTheEmptyCatalog() {
        val guide = normalizedGuide()

        assertTrue(
            "the guide names a language for the empty catalog, but the built in index holds no element at all",
            !guide.contains("for this language"),
        )
    }

    /**
     * The guide quotes the message of the empty catalog exactly as the application shows it.
     *
     * The message lives in the resources of the application: the guide and the product
     * must say the same thing, therefore the test compares the two declarations.
     */
    @Test
    fun theGuideQuotesTheMessageOfTheEmptyCatalog() {
        val message = messageOfTheEmptyCatalog()
        val guide = normalizedGuide()

        assertTrue(
            "the message of the empty catalog does not say that no model is verified yet: " + message,
            message.contains("verified"),
        )
        assertTrue(
            "the message of the empty catalog names a language: " + message,
            !message.lowercase().contains("language"),
        )
        assertTrue(
            "the guide does not quote the message of the empty catalog: " + message,
            guide.contains(message),
        )
    }

    /**
     * Every file that the guide names exists in the tree.
     *
     * The guide names the classes and the files of the product: a file that is moved
     * or renamed must be reflected in the guide, otherwise the guide is a lie.
     */
    @Test
    fun everyFileThatTheGuideNamesExistsInTheTree() {
        val missing = mutableListOf<String>()

        for (path in pathsNamedByTheGuide()) {
            val exists = ROOTS.any { root -> File(repoRoot(), root + path).isFile }
            if (!exists) {
                missing.add(path)
            }
        }

        assertTrue(
            "the guide names files that do not exist: " + missing.joinToString(", "),
            missing.isEmpty(),
        )
    }

    // ===================================================================================
    // The helpers of the test.
    // ===================================================================================

    /**
     * The root of the repository, the one the sources of the product live in.
     */
    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, PRODUCT_FILE).isFile) {
                return dir
            }
            dir = dir.parentFile
        }
        throw AssertionError("the root of the repository was not found")
    }

    /**
     * The guide of the user.
     */
    private fun guide(): String = File(repoRoot(), GUIDE_FILE).readText()

    /**
     * The guide with the whitespace normalized: a sentence may be wrapped over several
     * lines, and the test looks for a phrase, not for a line.
     */
    private fun normalizedGuide(): String =
        guide().replace(Regex("\\s+"), " ").trim()

    /**
     * The text of the resource of the message of the empty built in catalog.
     */
    private fun messageOfTheEmptyCatalog(): String {
        val resources = File(repoRoot(), RESOURCES_FILE).readText()
        val pattern = Regex("<string name=\"" + EMPTY_MESSAGE_RESOURCE + "\">(.*?)</string>")
        val match = pattern.find(resources)

        assertTrue("the resource " + EMPTY_MESSAGE_RESOURCE + " is missing", match != null)
        return match!!.groupValues[1].trim()
    }

    /**
     * The paths that the guide names, with the backticks of the document removed.
     *
     * A path is a token that holds a slash and the name of a file of the tree. The
     * tokens that hold a placeholder (the angle brackets) are not paths.
     */
    private fun pathsNamedByTheGuide(): List<String> {
        val paths = mutableListOf<String>()

        for (match in Regex("`([^`\\r\\n]+)`").findAll(guide())) {
            val value = match.groupValues[1]
            if (!value.contains("/")) {
                continue
            }
            if (!Regex("\\.(kt|java|json|xml|md|bin|cpp|h|gradle)$").containsMatchIn(value)) {
                continue
            }
            if (value.contains("<") || value.contains(">")) {
                continue
            }
            if (!paths.contains(value)) {
                paths.add(value)
            }
        }

        return paths
    }
}
