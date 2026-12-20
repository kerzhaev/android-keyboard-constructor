/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.constructor

import org.futo.inputmethod.latin.uix.settings.pages.quality.QualityScreenModel
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.URLDecoder
import java.util.zip.ZipFile

/**
 * The texts of the screens of the fork are resources of the application.
 *
 * The test runs on a plain JVM: it reads the COMPILED classes of the product and
 * it looks at the constant pool of every one of them. A text that is still a
 * literal of a screen sits in that pool; a text that became a resource of the
 * application does not: the class holds the ID of the resource and nothing else.
 *
 * The rule of the wave 19 is checked as a RULE and not as a list:
 *
 *  - the files of the fork are the files that carry the SPDX header: they are
 *    found by reading the header of the files of the source tree, so that a wave
 *    that adds a file is covered without a change of the test;
 *  - the classes of these files are found in the compiled classes of the
 *    product, through the attribute "SourceFile" of the class file;
 *  - a constant of these classes must not be a TEXT of a screen: a constant is a
 *    text when it is a sentence;
 *  - the diagnostics of the transport layer are NOT texts: a sentence that the
 *    transport layer holds is a diagnostic wherever it is found, and the
 *    sentences that the interface holds alone are declared in [NOT_TEXTS].
 *
 * The rule holds no list of the texts and no list of the screens: a NEW sentence
 * in a compiled class of a file of the fork makes the test FAIL, because the
 * sentence is caught like any other.
 */
class ScreenTextsTest {

    /**
     * No text of a screen lives in the compiled class of a file of the fork.
     *
     * The sentence of a screen that was not made a resource is a literal of the
     * class that shows it: the user of another language reads English inside the
     * new screens.
     */
    @Test
    fun noTextOfAScreenLivesInTheCompiledClassOfTheFork() {
        val diagnostics = sentencesOfTheTransportLayer()
        for (compiled in compiledClassesOfTheFork()) {
            for (constant in compiled.constants) {
                if (constant.isEmpty() || constant in NOT_TEXTS) {
                    continue
                }
                if (!isASentence(constant)) {
                    continue
                }
                assertTrue(
                    "the text \"" + constant + "\" is a constant of " + compiled.name +
                        " of the file " + compiled.sourceFile +
                        ": it is a text of a screen and it must be a resource of the application",
                    diagnostics.contains(constant),
                )
            }
        }
    }

    /**
     * The scan found the compiled classes of the files of the fork.
     *
     * The test above must not pass because the scan found nothing: every file
     * of the fork must be found by the scan.
     */
    @Test
    fun theScanFoundTheCompiledClassesOfTheFilesOfTheFork() {
        val files = filesOfTheFork()
        assertTrue("no file of the fork was found", files.isNotEmpty())
        val found = compiledClassesOfTheFork().mapNotNull { it.sourcePath }.toSet()
        val missing = files.filter { file -> !found.contains(file) }
        assertTrue(
            "the scan did not find the compiled classes of " + missing.joinToString(", "),
            missing.isEmpty(),
        )
    }

    /**
     * The rule tells a text of a screen from a name.
     *
     * The instrument that reads the classes is checked here: the rule is only
     * worth something when it tells a sentence from an identifier, a token or a
     * format.
     */
    @Test
    fun theRuleTellsATextOfAScreenFromAName() {
        assertTrue(
            "the text of a warning of the provider is a sentence",
            isASentence("The provider is disabled: it does not work at all."),
        )
        assertTrue(
            "the reason of a check of the synthesis is a sentence",
            isASentence("the audio of the answer could not be played"),
        )
        assertFalse("an identifier is not a sentence", isASentence("system"))
        assertFalse(
            "a token of a diagnostic is not a sentence",
            isASentence("catalog_no_manifest_fetcher"),
        )
        assertFalse(
            "the name of a synthetic class is not a sentence",
            isASentence("org.futo.inputmethod.latin.R (R.kt:1)"),
        )
        assertFalse("a format is not a sentence", isASentence("%1\$s %2\$d"))
    }

    companion object {

        /**
         * The prefixes of the names of the string resources of the fork.
         */
        val FORK_PREFIX: List<String> = listOf(
            "constructor_",
            "provider_",
            "quality_",
            "transform_",
            "tts_",
            "asr_",
            "catalog_",
        )

        /**
         * The constants of the compiled classes that are NOT texts of a screen.
         *
         * They are the diagnostics that the interface holds alone: the text that
         * the engine of the synthesis speaks, the fragments of the printed state
         * and the tokens that name a failure of the manager of the models.
         *
         * The sentences of the transport layer are not written here: they are
         * found by the scan itself, so that the list does not have to be filled
         * by every wave.
         */
        val NOT_TEXTS: Set<String> = setOf(
            // The diagnostics of the transport of the catalog.
            "the keyboard works offline, the network is switched off",
            "the server answered with the status ",
            "the manifest is bigger than ",
            " bytes",
            "; ",
            // The diagnostic of the synthesis: the text that the engine speaks is
            // not a text of a screen.
            "The keyboard of the speech works.",
            // The diagnostics of the interface: the state of the screen of the
            // voice input is printed in the crash reports and in the logs.
            ", serverApiKey=***, serverModel=",
            // The diagnostic of the runtime: the clipboard of the system is read
            // by the screen of the quality of the suggestions.
            "null cannot be cast to non-null type android.content.ClipboardManager",
            // The diagnostics of the manager of the models: the tokens that name a
            // failure that cannot happen in the delivered build.
            "catalog_builtin_index_unreadable",
            "catalog_no_manifest_fetcher",
            "catalog_unknown_resource",
            // The diagnostic of the synthesis: the token of the reason of a check
            // whose audio could not be played.
            "tts_check_not_played",
        )
    }
}

/**
 * A constant of a class is a sentence when it holds words.
 *
 * A sentence is one line of printable characters with at least two words of
 * letters: the constants that are not sentences are the identifiers, the keys of
 * the settings, the formats, the addresses, the tokens of the diagnostics and
 * the names of the synthetic classes.
 */
internal fun isASentence(constant: String): Boolean {
    if (constant.any { character -> character.code < 0x20 || character.code > 0x7E }) {
        return false
    }
    // The name of a synthetic class holds the place of its source.
    if (constant.contains(".kt:") || constant.contains(".java:")) {
        return false
    }
    val words = constant.split(' ').filter { word -> word.isNotEmpty() }
    if (words.size < 2) {
        return false
    }
    return words.count { word -> word.count { character -> character.isLetter() } >= 2 } >= 2
}

/**
 * The compiled classes of the files of the fork.
 *
 * A class belongs to a file of the fork when the file it was compiled from is a
 * file of the fork: the name of the package of the class and the attribute
 * "SourceFile" of the class file give the path of the file.
 */
internal fun compiledClassesOfTheFork(): List<CompiledClass> {
    val files = filesOfTheFork()
    val classes = mutableListOf<CompiledClass>()
    for (compiled in compiledClassesOfTheProduct()) {
        val path = compiled.sourcePath ?: continue
        if (!files.contains(path)) {
            continue
        }
        classes.add(compiled)
    }
    return classes
}

/**
 * The sentences of the transport layer.
 *
 * The transport layer is the layer that talks to the network, to the storage and
 * to the system: its sentences are the DIAGNOSTICS of the transport, and not the
 * texts of a screen. A sentence that the transport layer holds is a diagnostic
 * wherever it is found: the list of the exceptions of the rule stays short, and
 * it does not have to be filled by every wave.
 */
internal fun sentencesOfTheTransportLayer(): Set<String> {
    val sentences = LinkedHashSet<String>()
    for (compiled in compiledClassesOfTheProduct()) {
        val path = compiled.sourcePath ?: continue
        if (!isTransportLayer(path)) {
            continue
        }
        for (constant in compiled.constants) {
            if (isASentence(constant)) {
                sentences.add(constant)
            }
        }
    }
    return sentences
}

/**
 * The file belongs to the transport layer.
 *
 * The transport layer is the set of the packages of the tree that talk to the
 * network, to the storage and to the system. The packages of the interface hold
 * the screens of the fork: their sentences are the texts of the screens.
 */
internal fun isTransportLayer(path: String): Boolean {
    for (directory in TRANSPORT_LAYER) {
        if (path.startsWith(directory)) {
            return true
        }
    }
    return false
}

/**
 * The packages of the transport layer.
 */
private val TRANSPORT_LAYER: List<String> = listOf(
    "org/futo/inputmethod/latin/engine/",
    "org/futo/inputmethod/latin/network/",
    "org/futo/inputmethod/latin/tts/",
    "org/futo/inputmethod/latin/xlm/",
)

/**
 * The files of the fork: the files of the sources that carry the header.
 *
 * The header is a DECLARATION of the file: the test reads it to know which
 * files are the files of the fork. The list is found by the tree itself, so
 * that a wave that adds a file needs no change of the test.
 */
internal fun filesOfTheFork(): Set<String> {
    val root = File(repoRootOfTheTree(), "java/src")
    val files = LinkedHashSet<String>()
    for (file in root.walkTopDown()) {
        if (!file.isFile) {
            continue
        }
        if (!file.name.endsWith(".kt") && !file.name.endsWith(".java")) {
            continue
        }
        if (!carriesTheHeaderOfTheFork(file)) {
            continue
        }
        files.add(file.relativeTo(root).path.replace('\\', '/'))
    }
    return files
}

/**
 * The file carries the header of the fork.
 */
internal fun carriesTheHeaderOfTheFork(file: File): Boolean {
    val head = file.useLines { lines -> lines.take(12).toList() }
    return head.any { line -> line.contains("SPDX-License-Identifier: Apache-2.0") }
}

/**
 * The compiled classes of the product.
 */
internal fun compiledClassesOfTheProduct(): List<CompiledClass> {
    val classes = mutableListOf<CompiledClass>()
    for ((name, bytes) in classFilesOfTheProduct()) {
        classes.add(CompiledClass(name, bytes))
    }
    return classes
}

/**
 * The class files of the product, with the bytes of every one of them.
 *
 * The place of the classes is the place of the classes of the product on the class
 * path of the test: the directory of the classes of the compiler, or the jar that
 * holds them. The classes of another variant of the build are not read: they may
 * be older than the sources.
 */
internal fun classFilesOfTheProduct(): List<Pair<String, ByteArray>> {
    val files = mutableListOf<Pair<String, ByteArray>>()
    val seen = HashSet<String>()

    val location = QualityScreenModel::class.java.protectionDomain?.codeSource?.location
    if (location != null) {
        val root = File(URLDecoder.decode(location.path, "UTF-8"))
        if (root.isDirectory) {
            collectClassFiles(root, root, files, seen)
        } else if (root.isFile) {
            collectClassFilesOfTheJar(root, files, seen)
        }
    }

    if (files.isEmpty()) {
        // The place of the classes is not known: the classes of the build are
        // read, and the classes of the variant under test are the newest ones.
        // The classes of the tests are NOT read: they are not the product.
        for (directory in File(repoRootOfTheTree(), "build").walkTopDown()) {
            if (!directory.isDirectory || directory.name != "kotlin-classes") {
                continue
            }
            if (directory.path.contains("UnitTest")) {
                continue
            }
            collectClassFiles(directory, directory, files, seen)
        }
    }

    if (files.isEmpty()) {
        throw AssertionError("no class file of the product was found")
    }
    return files
}

/**
 * The class files of a directory of classes.
 */
private fun collectClassFiles(
    root: File,
    directory: File,
    files: MutableList<Pair<String, ByteArray>>,
    seen: MutableSet<String>,
) {
    for (child in directory.listFiles() ?: emptyArray()) {
        if (child.isDirectory) {
            collectClassFiles(root, child, files, seen)
        } else if (child.name.endsWith(".class")) {
            val name = child.relativeTo(root).path.replace('\\', '/')
            if (seen.add(name)) {
                files.add(name to child.readBytes())
            }
        }
    }
}

/**
 * The class files of a jar of classes.
 */
private fun collectClassFilesOfTheJar(
    jar: File,
    files: MutableList<Pair<String, ByteArray>>,
    seen: MutableSet<String>,
) {
    ZipFile(jar).use { zip ->
        for (entry in zip.entries()) {
            if (entry.isDirectory || !entry.name.endsWith(".class")) {
                continue
            }
            if (seen.add(entry.name)) {
                files.add(entry.name to zip.getInputStream(entry).readBytes())
            }
        }
    }
}

/**
 * The root of the repository, the one the sources of the product live in.
 *
 * The root is searched from the working directory of the test and from the place of
 * the classes of the test: the test must not depend on the directory it is started
 * from.
 */
internal fun repoRootOfTheTree(): File {
    val starts = listOf(File("").absoluteFile, codeLocationOfTheTest())
    for (start in starts) {
        var dir: File? = start
        while (dir != null) {
            if (File(dir, "NOTICE").isFile &&
                File(dir, "java/src/org/futo/inputmethod/latin/engine").isDirectory
            ) {
                return dir
            }
            dir = dir.parentFile
        }
    }
    throw AssertionError("the root of the repository was not found")
}

/**
 * The place of the classes of the test, the directory of the build of the tree.
 */
private fun codeLocationOfTheTest(): File? = try {
    val location = ScreenTextsTest::class.java.protectionDomain?.codeSource?.location
    if (location == null) null else File(URLDecoder.decode(location.path, "UTF-8"))
} catch (e: Exception) {
    null
}

/**
 * One compiled class of the product.
 *
 * The class is read as the bytes of a class file: the strings of its constant pool
 * and the name of the source file it was compiled from are the two things the test
 * needs.
 */
internal class CompiledClass(val name: String, bytes: ByteArray) {

    /**
     * The strings of the constant pool of the class.
     *
     * A literal of the source of the class is one of them: that is where the text of
     * a screen sits when it is not a resource.
     */
    val constants: List<String>

    /**
     * The name of the source file the class was compiled from.
     */
    val sourceFile: String?

    /**
     * The path of the source file, relative to the root of the sources.
     *
     * The path is the package of the class and the name of the file: the class
     * knows the package, and the attribute "SourceFile" of the class file knows
     * the name of the file.
     */
    val sourcePath: String?

    init {
        val utf8 = HashMap<Int, String>()
        var offset = 8
        val count = readUnsignedShort(bytes, offset)
        offset += 2
        var index = 1
        while (index < count) {
            when (val tag = bytes[offset].toInt() and 0xFF) {
                1 -> {
                    val length = readUnsignedShort(bytes, offset + 1)
                    utf8[index] = String(bytes, offset + 3, length, Charsets.UTF_8)
                    offset += 3 + length
                }
                3, 4 -> offset += 5
                5, 6 -> {
                    offset += 9
                    index++
                }
                7, 8, 16, 19, 20 -> offset += 3
                9, 10, 11, 12, 17, 18 -> offset += 5
                15 -> offset += 4
                else -> throw AssertionError("unknown tag " + tag + " in the class " + name)
            }
            index++
        }
        constants = utf8.values.toList()
        sourceFile = readSourceFile(bytes, utf8)
        sourcePath = if (sourceFile == null) null else packagePathOf(name) + sourceFile
    }

    /**
     * The path of the package of the class, with the slash of the end.
     */
    private fun packagePathOf(className: String): String {
        val slash = className.lastIndexOf('/')
        return if (slash < 0) "" else className.substring(0, slash + 1)
    }

    /**
     * The name of the source file the class was compiled from.
     *
     * The attribute "SourceFile" of the class file holds it: it is the way the scan
     * knows that a class belongs to a screen, even when the name of the class is
     * something else.
     */
    private fun readSourceFile(bytes: ByteArray, utf8: Map<Int, String>): String? {
        var offset = 8
        val count = readUnsignedShort(bytes, offset)
        offset += 2
        var index = 1
        while (index < count) {
            when (val tag = bytes[offset].toInt() and 0xFF) {
                1 -> offset += 3 + readUnsignedShort(bytes, offset + 1)
                3, 4 -> offset += 5
                5, 6 -> {
                    offset += 9
                    index++
                }
                7, 8, 16, 19, 20 -> offset += 3
                9, 10, 11, 12, 17, 18 -> offset += 5
                15 -> offset += 4
                else -> return null
            }
            index++
        }

        // The access flags, the class and the super class.
        offset += 6
        val interfaces = readUnsignedShort(bytes, offset)
        offset += 2 + 2 * interfaces

        // The fields and the methods: their attributes are skipped.
        for (section in 0..1) {
            val members = readUnsignedShort(bytes, offset)
            offset += 2
            for (member in 0 until members) {
                offset += 6
                val attributes = readUnsignedShort(bytes, offset)
                offset += 2
                for (attribute in 0 until attributes) {
                    offset += 6 + readInt(bytes, offset + 2)
                }
            }
        }

        val attributes = readUnsignedShort(bytes, offset)
        offset += 2
        var sourceFile: String? = null
        for (attribute in 0 until attributes) {
            val nameIndex = readUnsignedShort(bytes, offset)
            val length = readInt(bytes, offset + 2)
            if (utf8[nameIndex] == "SourceFile") {
                sourceFile = utf8[readUnsignedShort(bytes, offset + 6)]
            }
            offset += 6 + length
        }
        return sourceFile
    }
}

/**
 * The unsigned short that is at the given place of a class file.
 */
private fun readUnsignedShort(bytes: ByteArray, offset: Int): Int =
    ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

/**
 * The integer that is at the given place of a class file.
 */
private fun readInt(bytes: ByteArray, offset: Int): Int =
    ((bytes[offset].toInt() and 0xFF) shl 24) or
        ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
        ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
        (bytes[offset + 3].toInt() and 0xFF)
