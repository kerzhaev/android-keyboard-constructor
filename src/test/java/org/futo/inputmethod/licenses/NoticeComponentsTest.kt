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

        /** The line of the NOTICE that opens the list of the modules of the fork. */
        const val MODULES_HEADER = "SPDX-License-Identifier: Apache-2.0 header:"

        /** The token of the SPDX header of the files of the fork. */
        const val SPDX_TOKEN = "SPDX-License-Identifier: Apache-2.0"

        /** The number of the bytes that the header of a file may use. */
        const val HEADER_BYTES = 4096

        /** The document that holds the inventory of the files of the fork. */
        const val INVENTORY_DOCUMENT = "docs/licensing.md"

        /** The section of the document that holds the inventory of the files of the fork. */
        const val INVENTORY_HEADING = "### The files that carry the header"

        /**
         * The directories of the tree that the scan never reads: the history of the
         * repository, the cache of the build and the submodule of the prebuilt libraries.
         */
        val SKIPPED_DIRECTORIES = setOf(".git", ".gradle", "libs")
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

    // ------------------------------------------------------ the files of the fork and the NOTICE

    /**
     * The files of the tree, the ones the scan reads: every file of the repository without the
     * outputs of the build (the directory `build` of every module), without the cache of the
     * build (`.gradle`), without the history (`.git`) and without the submodule of the prebuilt
     * libraries (`libs`).
     */
    private fun filesOfTheTree(): List<File> {
        val files = ArrayList<File>()
        collectFilesOf(repoRoot(), files)
        return files.sortedBy { file -> file.path }
    }

    /**
     * The files of a directory, the ones of the directories that the scan does not skip.
     */
    private fun collectFilesOf(directory: File, into: MutableList<File>) {
        val children = directory.listFiles() ?: return
        for (child in children) {
            if (!child.isDirectory) {
                into.add(child)
                continue
            }
            if (child.name in SKIPPED_DIRECTORIES) {
                continue
            }
            // The output of the build of a module is named `build` and it stands next to the
            // `build.gradle` of the module. The directory `docs/build` holds the documents of
            // the fork: it is not an output of the build and it is read.
            if (child.name == "build" && File(child.parentFile, "build.gradle").isFile) {
                continue
            }
            collectFilesOf(child, into)
        }
    }

    /**
     * Whether the file carries the SPDX header of the fork: one of its first lines holds the
     * token of the header, once the marks of the comment that carries it are stripped.
     *
     * The token alone is the proof: the files of the upstream that only mention the SPDX
     * identifier in a comment carry no header of the project.
     */
    private fun carriesSpdxHeader(file: File): Boolean {
        val head = ByteArray(HEADER_BYTES)
        var read = 0
        file.inputStream().use { stream ->
            while (read < head.size) {
                val count = stream.read(head, read, head.size - read)
                if (count <= 0) {
                    break
                }
                read += count
            }
        }
        val text = String(head, 0, read, Charsets.UTF_8)
        return text.lineSequence().any { line -> tokenOfHeaderLine(line) == SPDX_TOKEN }
    }

    /**
     * The text of a line of a header, without the marks of the comment that carries it.
     */
    private fun tokenOfHeaderLine(line: String): String {
        var text = line.trim()
        if (text.startsWith("<!--")) {
            text = text.removePrefix("<!--").trim()
        }
        if (text.startsWith("#>")) {
            text = text.removePrefix("#>").trim()
        }
        return text.trimStart('*', '/', '#').trim()
    }

    /**
     * The files of the fork: the files of the tree that carry the SPDX header.
     */
    private fun filesOfTheFork(): List<File> =
        filesOfTheTree().filter { file -> carriesSpdxHeader(file) }

    /**
     * The paths of the NOTICE that give the Apache-2.0 license to the modules of the fork.
     *
     * A path stands at the margin of the list: four spaces and the path itself. The line that
     * follows a long path holds its description and stands deeper in the list.
     */
    private fun noticeModulePaths(): List<String> {
        val lines = notice().lines()
        val start = lines.indexOfFirst { line -> line.contains(MODULES_HEADER) }
        assertTrue("the NOTICE has no list of the modules of the fork", start >= 0)
        val paths = ArrayList<String>()
        for (index in start + 1 until lines.size) {
            val line = lines[index]
            if (line.isBlank()) {
                continue
            }
            if (!line.startsWith("    ")) {
                break
            }
            if (line.startsWith("     ")) {
                continue
            }
            val path = line.trim().split(Regex("\\s+")).first()
            if (path.contains('/')) {
                paths.add(path)
            }
        }
        return paths
    }

    /**
     * Whether a path of the NOTICE covers the file of the tree. A path that ends with the
     * glob of a directory covers every file of the directory it names.
     */
    private fun covers(path: String, file: File): Boolean {
        val relative = relativeTo(repoRoot(), file)
        return if (path.endsWith("/**")) {
            relative.startsWith(path.removeSuffix("/**") + "/")
        } else {
            relative == path
        }
    }

    /**
     * The path of the file, relative to the root of the repository.
     */
    private fun relativeTo(root: File, file: File): String =
        file.absolutePath.removePrefix(root.absolutePath).trimStart('/', '\\').replace('\\', '/')

    /**
     * The names of the files of the fork that the inventory of `docs/licensing.md` holds: the
     * lines of the section of the inventory that hold nothing but the names.
     */
    private fun inventoryOfTheDocument(): List<String> {
        val document = File(repoRoot(), INVENTORY_DOCUMENT)
        assertTrue("the document of the licenses is missing", document.isFile)
        val lines = document.readLines()
        val start = lines.indexOfFirst { line -> line.trim() == INVENTORY_HEADING }
        assertTrue("the document has no section of the files that carry the header", start >= 0)
        val names = ArrayList<String>()
        for (index in start + 1 until lines.size) {
            val line = lines[index]
            if (line.startsWith("#")) {
                break
            }
            val spans = Regex("`([^`]+)`").findAll(line).map { match -> match.groupValues[1] }.toList()
            if (spans.isEmpty()) {
                continue
            }
            val rest = line.replace(Regex("`[^`]+`"), "").replace(",", "").trim()
            if (rest.isNotEmpty()) {
                continue
            }
            names.addAll(spans)
        }
        return names
    }

    /**
     * The number of the files of the fork that the document states.
     */
    private fun statedNumberOfTheDocument(): Int {
        val text = File(repoRoot(), INVENTORY_DOCUMENT).readText()
        val match = Regex("added (\\d+) files to the tree").find(text)
        assertTrue("the document states no number of the files of the fork", match != null)
        return match!!.groupValues[1].toInt()
    }

    /**
     * The rule of the wave, first direction: EVERY file of the fork that carries the header is
     * covered by a path of the NOTICE. A file of the fork that no path of the NOTICE covers
     * would have no license of its own.
     */
    @Test
    fun everyFileOfTheForkIsCoveredByAPathOfTheNotice() {
        val files = filesOfTheFork()
        assertTrue("the files of the fork were not found", files.isNotEmpty())
        val paths = noticeModulePaths()
        assertTrue("the NOTICE names no path of the modules of the fork", paths.isNotEmpty())

        val uncovered = files.filter { file -> paths.none { path -> covers(path, file) } }
        assertTrue(
            "these files of the fork are covered by no path of the NOTICE: "
                + uncovered.joinToString(", ") { file -> relativeTo(repoRoot(), file) },
            uncovered.isEmpty(),
        )
    }

    /**
     * The rule of the wave, second direction: EVERY file that a path of the NOTICE covers is in
     * the tree and carries the header. A path that covers a file of the upstream gives that
     * file a license that it does not have.
     */
    @Test
    fun everyFileOfTheNoticeIsInTheTreeAndCarriesTheHeader() {
        val root = repoRoot()
        val tree = filesOfTheTree()
        for (path in noticeModulePaths()) {
            if (!path.endsWith("/**")) {
                val file = File(root, path)
                assertTrue("the file of the NOTICE is not in the tree: " + path, file.isFile)
                assertTrue(
                    "the file of the NOTICE carries no SPDX header: " + path,
                    carriesSpdxHeader(file),
                )
                continue
            }
            val directory = File(root, path.removeSuffix("/**"))
            assertTrue(
                "the directory of the NOTICE is not in the tree: " + path,
                directory.isDirectory,
            )
            val covered = tree.filter { file -> covers(path, file) }
            val withoutHeader = covered.filter { file -> !carriesSpdxHeader(file) }
            assertTrue(
                "these files are covered by the path of the NOTICE " + path
                    + " but carry no SPDX header: "
                    + withoutHeader.joinToString(", ") { file -> relativeTo(root, file) },
                withoutHeader.isEmpty(),
            )
        }
    }

    /**
     * The inventory of the document is measured on the tree: it names EVERY file of the fork.
     */
    @Test
    fun theInventoryOfTheDocumentNamesEveryFileOfTheFork() {
        val named = inventoryOfTheDocument()
        val files = filesOfTheFork().map { file -> relativeTo(repoRoot(), file) }
        val missing = files.filter { path -> path !in named }
        assertTrue(
            "these files of the fork are not named in $INVENTORY_DOCUMENT: "
                + missing.joinToString(", "),
            missing.isEmpty(),
        )
    }

    /**
     * The inventory of the document names no file that the tree does not hold.
     */
    @Test
    fun theInventoryOfTheDocumentNamesNoFileThatIsNotInTheTree() {
        val named = inventoryOfTheDocument()
        val files = filesOfTheFork().map { file -> relativeTo(repoRoot(), file) }
        val extra = named.filter { path -> path !in files }
        assertTrue(
            "$INVENTORY_DOCUMENT names these files that the tree does not hold: "
                + extra.joinToString(", "),
            extra.isEmpty(),
        )
    }

    /**
     * The number that the document states is the number of the files of the tree, and it is
     * the number of the names of the inventory.
     */
    @Test
    fun theNumberOfTheInventoryIsTheNumberOfTheTree() {
        val measured = filesOfTheFork().size
        assertEquals(
            "the number of the files of the fork that $INVENTORY_DOCUMENT names is not the "
                + "measured one",
            measured,
            inventoryOfTheDocument().size,
        )
        assertEquals(
            "the number that $INVENTORY_DOCUMENT states is not the measured one",
            measured,
            statedNumberOfTheDocument(),
        )
    }
}
