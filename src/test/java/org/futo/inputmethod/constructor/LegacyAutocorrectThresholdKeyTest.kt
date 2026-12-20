/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.constructor

import org.futo.inputmethod.latin.xlm.AutocorrectThresholdSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.URLDecoder

/**
 * The legacy key of the threshold of the autocorrection is fenced.
 *
 * CONTRACT-FROZEN. See docs/parallel/contracts.md, the section "The threshold of the
 * autocorrection comes from the frozen key" and the wave 20.
 *
 * The declaration of the upstream stays in the upstream file
 * (`xlm/LanguageModelFacilitator.kt`), but NO path of the product reads it: the
 * threshold comes from the frozen key `policy_autocorrect_threshold`, with the
 * per-language override `policy_autocorrect_overrides`. The upstream key
 * `lm_autocorrect_threshold` is read ONLY inside the migration of the settings
 * (`AutocorrectThresholdMigration`), the exception the wave 20 froze.
 *
 * The claim of this test is a claim about the TREE, therefore the instrument is a
 * static one: the sources of the product are scanned and every occurrence of the
 * legacy key and of the legacy identifiers is counted. The test is NOT a runtime proof:
 * it proves the state of the sources of this commit.
 */
class LegacyAutocorrectThresholdKeyTest {

    @Test
    fun noProductPathNamesTheDeclarationOfTheUpstream() {
        val naming = productSources()
            .filter { names(it, UPSTREAM_IDENTIFIER) }
            .map { relativePath(it) }

        assertEquals(
            listOf(UPSTREAM_FILE).sorted(),
            naming.sorted(),
        )
    }

    @Test
    fun theDeclarationOfTheUpstreamIsReadOnlyByItsOwnDeclaration() {
        val source = File(repoRoot(), UPSTREAM_FILE).readText()
        val occurrences = Regex("\\b$UPSTREAM_IDENTIFIER\\b").findAll(source).count()

        assertEquals(
            "the declaration of the upstream is read somewhere in its own file",
            1,
            occurrences,
        )
        assertTrue(
            "the declaration of the upstream is not the declaration of the tree",
            source.contains("val $UPSTREAM_IDENTIFIER = SettingsKey("),
        )
    }

    @Test
    fun theLegacyKeyIsDeclaredOnlyForTheTrapAndForTheMigration() {
        val declaring = productSources()
            .filter { it.readText().contains("\"$UPSTREAM_KEY\"") }
            .map { relativePath(it) }

        assertEquals(
            listOf(FROZEN_FILE, UPSTREAM_FILE).sorted(),
            declaring.sorted(),
        )
    }

    @Test
    fun theLegacyKeyOfTheMigrationIsUsedOnlyByTheMigration() {
        val using = productSources()
            .filter { names(it, LEGACY_IDENTIFIER) }
            .map { relativePath(it) }

        assertEquals(
            listOf(FROZEN_FILE, MIGRATION_FILE).sorted(),
            using.sorted(),
        )
    }

    @Test
    fun theDeclarationOfTheUpstreamKeepsItsKeyItsDefaultAndItsType() {
        // The trap is left as it is: the proof is on the COMPILED declaration, not on the
        // source.
        val default: Float = AutocorrectThresholdSetting.default

        assertEquals(UPSTREAM_KEY, AutocorrectThresholdSetting.key.name)
        assertEquals(4.0f, default, 0.0f)
    }

    /**
     * The root of the repository, the one the sources of the product live in.
     *
     * The root is searched from the working directory of the test and from the place of
     * the classes of the test: the test must not depend on the directory it is started
     * from.
     */
    private fun repoRoot(): File {
        val starts = listOf(File("").absoluteFile, codeLocation())
        for (start in starts) {
            var dir: File? = start
            while (dir != null) {
                if (File(dir, UPSTREAM_FILE).isFile) {
                    return dir
                }
                dir = dir.parentFile
            }
        }
        throw AssertionError("the root of the repository was not found")
    }

    /**
     * The sources of the product: the roots the application is built from.
     */
    private fun productSources(): List<File> {
        val root = repoRoot()
        val files = mutableListOf<File>()
        for (dir in SOURCE_ROOTS) {
            val directory = File(root, dir)
            if (!directory.isDirectory) continue
            files.addAll(
                directory.walkTopDown()
                    .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
                    .toList()
            )
        }
        return files
    }

    /**
     * Whether the file names the identifier as a word: a name that only holds the identifier as
     * a part of it (the name of this test, for example) does not name it.
     */
    private fun names(file: File, identifier: String): Boolean =
        Regex("\\b${Regex.escape(identifier)}\\b").containsMatchIn(file.readText())

    /** The path of the file, from the root of the repository, with slashes. */
    private fun relativePath(file: File): String =
        file.relativeTo(repoRoot()).path.replace('\\', '/')

    /** The place of the classes of the test, the directory of the build of the tree. */
    private fun codeLocation(): File? = try {
        val location = LegacyAutocorrectThresholdKeyTest::class.java.protectionDomain?.codeSource?.location
        if (location == null) null else File(URLDecoder.decode(location.path, "UTF-8"))
    } catch (e: Exception) {
        null
    }

    private companion object {

        /** The file of the upstream that holds the declaration of the trap. */
        const val UPSTREAM_FILE =
            "java/src/org/futo/inputmethod/latin/xlm/LanguageModelFacilitator.kt"

        /** The file of the fork that holds the frozen keys of the policy. */
        const val FROZEN_FILE =
            "java/src/org/futo/inputmethod/latin/engine/ProviderSettings.kt"

        /** The file of the fork that holds the migration of the legacy key. */
        const val MIGRATION_FILE =
            "java/src/org/futo/inputmethod/latin/engine/AutocorrectThresholdMigration.kt"

        /** The roots of the sources of the product, the ones the application is built from. */
        val SOURCE_ROOTS = listOf(
            "java/src",
            "common/src",
            "java/stable/java",
            "java/playstore/java",
        )

        /** The name of the legacy key of the threshold. */
        const val UPSTREAM_KEY = "lm_autocorrect_threshold"

        /** The identifier of the declaration of the upstream. */
        const val UPSTREAM_IDENTIFIER = "AutocorrectThresholdSetting"

        /** The identifier of the legacy key of the migration. */
        const val LEGACY_IDENTIFIER = "LegacyAutocorrectThreshold"
    }
}
