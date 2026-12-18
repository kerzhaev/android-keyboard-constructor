/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.licenses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The NOTICE has to describe the tree as it is: the components that are vendored under
 * native/jni/src/third_party, the prebuilt libraries that are loaded from libs/ and the split of the
 * licenses. The lists of the NOTICE are checked here against the tree, so that they cannot rot.
 */
class NoticeComponentsTest {

    private companion object {
        const val PRODUCT_FILE =
            "java/src/org/futo/inputmethod/latin/uix/settings/pages/AdvancedParameters.kt"
        const val THIRD_PARTY = "native/jni/src/third_party"
        const val LIBS = "libs"
        const val THIRD_PARTY_HEADER = "Third-party components vendored in native/jni/src/third_party"
        const val LIBS_HEADER = "Prebuilt binary libraries in libs/"
    }

    /** The root of the repository, the one the sources of the product live in. */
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

    /** The NOTICE of the repository. */
    private fun notice(): String = File(repoRoot(), "NOTICE").readText()

    /** The README of the repository. */
    private fun readme(): String = File(repoRoot(), "README.md").readText()

    /** The indented list that follows the header of a section of the NOTICE. */
    private fun componentsUnder(header: String): List<String> {
        val lines = notice().lines()
        val start = lines.indexOfFirst { it.contains(header) }
        assertTrue("the NOTICE has no section '$header'", start >= 0)
        val block = mutableListOf<String>()
        for (index in start + 1 until lines.size) {
            val line = lines[index]
            if (line.isBlank()) {
                continue
            }
            if (!line.startsWith("    ")) {
                break
            }
            block.add(line.trim())
        }
        return block
    }

    /** The name of a component, the first word of a line of a list of the NOTICE. */
    private fun nameOf(line: String): String = line.split(Regex("\\s+")).first()

    /** The directories of the vendored third-party components of the tree. */
    private fun thirdPartyComponents(): List<String> {
        val thirdParty = File(repoRoot(), THIRD_PARTY)
        assertTrue("the directory $THIRD_PARTY is not in the tree", thirdParty.isDirectory)
        val files = thirdParty.listFiles()
        assertTrue("the directory $THIRD_PARTY cannot be read", files != null)
        return files!!.filter { it.isDirectory }.map { it.name }.sorted()
    }

    /** The prebuilt libraries of libs/ of the tree. */
    private fun libraries(): List<String> {
        val libs = File(repoRoot(), LIBS)
        assertTrue("the directory $LIBS is not in the tree", libs.isDirectory)
        val files = libs.listFiles()
        assertTrue("the directory $LIBS cannot be read", files != null)
        return files!!.filter { it.name.endsWith(".aar") }.map { it.name }.sorted()
    }

    @Test
    fun everyDirectoryOfThirdPartyIsNamedInTheNotice() {
        val components = thirdPartyComponents()
        assertTrue("the directory $THIRD_PARTY holds no component", components.isNotEmpty())

        val named = componentsUnder(THIRD_PARTY_HEADER).map { nameOf(it) }
        for (component in components) {
            assertTrue(
                "the NOTICE does not name the component $component of $THIRD_PARTY",
                named.contains(component),
            )
        }
    }

    @Test
    fun theNoticeNamesNoComponentThatIsNotInTheTree() {
        val components = thirdPartyComponents()
        val named = componentsUnder(THIRD_PARTY_HEADER).map { nameOf(it) }.sorted()

        assertEquals(
            "the NOTICE does not list the components of $THIRD_PARTY as the tree holds them",
            components,
            named,
        )
    }

    @Test
    fun theLicenseOfEveryComponentIsBundledNextToIt() {
        val root = repoRoot()
        for (line in componentsUnder(THIRD_PARTY_HEADER)) {
            val path = line.split(Regex("\\s+")).last()
            assertTrue(
                "the NOTICE names the license file $path of a component, but the file is not there",
                File(root, path).isFile,
            )
        }
    }

    @Test
    fun everyLibraryOfLibsIsNamedInTheNotice() {
        val libraries = libraries()
        assertTrue("the directory $LIBS holds no library", libraries.isNotEmpty())

        val named = componentsUnder(LIBS_HEADER).map { nameOf(it) }
        for (library in libraries) {
            assertTrue(
                "the NOTICE does not name the library $library of $LIBS",
                named.contains(library),
            )
        }
    }

    @Test
    fun theNoticeNamesNoLibraryThatIsNotInLibs() {
        val libraries = libraries()
        val named = componentsUnder(LIBS_HEADER).map { nameOf(it) }.sorted()

        assertEquals(
            "the NOTICE does not list the libraries of $LIBS as the tree holds them",
            libraries,
            named,
        )
    }

    @Test
    fun theNoticeNamesTheLicenseOfTheUpstreamProject() {
        val text = notice()

        assertTrue(
            "the NOTICE does not name the license of the upstream project",
            text.contains("FUTO Source First License 1.1"),
        )
        assertTrue(
            "the NOTICE does not point at the file of the license of the upstream project",
            text.contains("LICENSE.md"),
        )
    }

    @Test
    fun theNoticeGivesApacheToTheFilesOfTheConstructor() {
        val text = notice()

        assertTrue(
            "the NOTICE does not give the Apache License, Version 2.0 to the files of the constructor",
            text.contains("Apache License, Version 2.0"),
        )
        assertTrue(
            "the NOTICE does not tell that the files of the constructor carry the SPDX header",
            text.contains("SPDX-License-Identifier: Apache-2.0"),
        )
    }

    @Test
    fun theNoticeAnnouncesTheModificationOfTheUpstreamProject() {
        assertTrue(
            "the NOTICE does not announce that the tree is a modified version of FUTO Keyboard",
            notice().contains("modified version of FUTO Keyboard"),
        )
    }

    @Test
    fun theReadmeCarriesTheNoticeOfTheModification() {
        val text = readme()

        assertTrue(
            "the README does not carry the notice of the modification that the license requires",
            text.contains("modified version of FUTO Keyboard"),
        )
        assertTrue(
            "the README has no section of the notice of the modification",
            text.contains("This is a modified version"),
        )
    }
}
