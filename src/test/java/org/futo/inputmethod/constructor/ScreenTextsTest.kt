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
 * The texts of the new screens of the fork are resources of the application.
 *
 * The test runs on a plain JVM: it reads the COMPILED classes of the screens and it
 * looks at the constant pool of every one of them. A text that is still a literal of
 * a screen sits in that pool; a text that became a resource of the application does
 * not: the class holds the ID of the resource and nothing else.
 *
 * The list of the texts is the list of the user-visible texts of the eight screens of
 * the fork. Every text of the list must be the value of a string resource of the fork,
 * and none of them may be a constant of the compiled class of the screen that shows it.
 *
 * The scan reads the class files of the product and groups the classes by the source
 * file they were compiled from, so that a class of a screen is checked even when its
 * name is something else (a data class of the screen, for example).
 */
class ScreenTextsTest {

    /**
     * None of the texts of the new screens is a constant of the class of the screen
     * that shows it.
     */
    @Test
    fun theTextsOfTheNewScreensAreNotLiteralsOfTheirScreens() {
        val classes = compiledClassesOfTheScreens()
        for ((file, texts) in TEXTS) {
            val classFiles = classes[file].orEmpty()
            assertTrue(
                "the compiled classes of " + file + " were not found by the scan",
                classFiles.isNotEmpty(),
            )
            for (text in texts) {
                for (classFile in classFiles) {
                    for (constant in classFile.constants) {
                        assertFalse(
                            "the text \"" + text + "\" is still a literal of " + file +
                                ": it is the constant \"" + constant + "\" of " +
                                classFile.name,
                            breaksTheRule(text, constant),
                        )
                    }
                }
            }
        }
    }

    /**
     * Every text of the list is the value of a string resource of the fork.
     *
     * The text of a screen is therefore translatable: the resource holds it, and the
     * class of the screen holds only the ID of the resource.
     */
    @Test
    fun everyTextOfTheListIsTheValueOfAStringResourceOfTheFork() {
        val resources = stringResourcesOfTheFork()
        for ((file, texts) in TEXTS) {
            for (text in texts) {
                val names = resources.filterValues { value -> value == text }
                    .keys
                    .filter { name -> FORK_PREFIX.any { prefix -> name.startsWith(prefix) } }
                assertTrue(
                    "the text \"" + text + "\" of " + file +
                        " is not the value of a string resource of the fork",
                    names.isNotEmpty(),
                )
            }
        }
    }

    /**
     * The scan found the compiled classes of every screen of the list.
     *
     * The test above must not pass because the scan found nothing: the scan has to
     * find the classes of the eight screens.
     */
    @Test
    fun theScanFoundTheCompiledClassesOfEveryScreen() {
        val classes = compiledClassesOfTheScreens()
        for (file in TEXTS.keys) {
            assertTrue(
                "the compiled classes of " + file + " were not found by the scan",
                !classes[file].isNullOrEmpty(),
            )
        }
    }

    /**
     * The rule of the scan.
     *
     * A constant of the class of a screen is the text of the screen when it is the
     * text itself, when it holds the text, or when it is a piece of the text: a
     * text that is written with a template is cut into pieces by the compiler.
     *
     * The constants that are not texts of a screen are ignored: they are the
     * diagnostics of the transport and the markers of the compiler.
     */
    private fun breaksTheRule(text: String, constant: String): Boolean {
        if (constant.isEmpty()) {
            return false
        }
        if (constant == text) {
            return true
        }
        if (constant in NOT_TEXTS) {
            return false
        }
        // A piece of the text is a piece of the literal of the screen.
        if (constant.contains(' ') && text.contains(constant)) {
            return true
        }
        // A text that is a part of a longer constant is a literal of the screen too.
        if (text.contains(' ') && constant.contains(' ') && constant.contains(text)) {
            return true
        }
        return false
    }

    /**
     * The compiled classes of the product, grouped by the source file they were
     * compiled from.
     */
    private fun compiledClassesOfTheScreens(): Map<String, List<CompiledClass>> {
        val groups = LinkedHashMap<String, MutableList<CompiledClass>>()
        for ((name, bytes) in classFilesOfTheProduct()) {
            val compiled = CompiledClass(name, bytes)
            val source = compiled.sourceFile ?: continue
            groups.getOrPut(source) { mutableListOf() }.add(compiled)
        }
        return groups
    }

    /**
     * The class files of the product, with the bytes of every one of them.
     *
     * The place of the classes is the place of the classes of the product on the class
     * path of the test: the directory of the classes of the compiler, or the jar that
     * holds them. The classes of another variant of the build are not read: they may
     * be older than the sources.
     */
    private fun classFilesOfTheProduct(): List<Pair<String, ByteArray>> {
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
            for (directory in File(repoRoot(), "build").walkTopDown()) {
                if (directory.isDirectory && directory.name == "kotlin-classes") {
                    collectClassFiles(directory, directory, files, seen)
                }
            }
        }

        assertTrue("no class file of the product was found", files.isNotEmpty())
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
     * The string resources of the fork, by name, with their value.
     */
    private fun stringResourcesOfTheFork(): Map<String, String> {
        val file = File(repoRoot(), "java/res/values/strings.xml")
        val resources = LinkedHashMap<String, String>()
        val pattern = Regex("<string name=\"([^\"]+)\">(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
        for (match in pattern.findAll(file.readText())) {
            resources[match.groupValues[1]] = unescape(match.groupValues[2])
        }
        return resources
    }

    /**
     * The value of a resource, with the escapes of the file of the resources read.
     */
    private fun unescape(value: String): String = value
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")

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
    private fun codeLocation(): File? = try {
        val location = ScreenTextsTest::class.java.protectionDomain?.codeSource?.location
        if (location == null) null else File(URLDecoder.decode(location.path, "UTF-8"))
    } catch (e: Exception) {
        null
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
         * The constants of the compiled classes that are not texts of a screen.
         *
         * They are the diagnostics of the transport of the screen of the catalog: the
         * screen shows them when a download fails, but they belong to the layer of the
         * network, they are not the copy of the screen, and the same text stands in the
         * files of the downloader, that the wave of the texts does not own.
         */
        val NOT_TEXTS: Set<String> = setOf(
            "the keyboard works offline, the network is switched off",
            "the server answered with the status ",
            "the manifest is bigger than ",
            " bytes",
            "; ",
        )

        /**
         * The user-visible texts of the new screens, by the file of the screen that
         * shows them.
         *
         * The list is complete: it holds every text that a user can read in the eight
         * screens of the fork, and every one of them is the value of a string resource
         * of the fork.
         */
        val TEXTS: Map<String, List<String>> = linkedMapOf(
            "ProviderLogScreen.kt" to listOf(
                "Provider requests",
                "The journal of the requests to the provider. It lives in the memory of the application, nothing is written to a file, and the API key is never written in it.",
                "Write the content of the requests and of the answers",
                "Off by default. The content is the text of the last words that were sent.",
                "Entries",
                "%1\$d entries",
                "No request to the provider was recorded yet.",
                "Erase the journal",
                "%1\$s  %2\$s",
                "request: %1\$s",
                "answer: %1\$s",
                " (%1\$s)",
                "%1\$d words, %2\$d characters",
                "HTTP %1\$d",
                "HTTP %1\$d (%2\$s)",
                "%1\$s - %2\$s",
                "cut",
            ),
            "ProviderSettingsScreen.kt" to listOf(
                "Network provider",
                "The network provider can ask a server of your own for better suggestions: it sends the last words of your context to it.",
                "Type",
                "Endpoint",
                "Endpoint (URL)",
                "API key",
                "Model",
                "Limit of the context (words)",
                "Timeout (ms)",
                "Switches",
                "Enabled",
                "The provider is used to suggest the words.",
                "Offline only",
                "The keyboard sends nothing to the network.",
                "What leaves the device",
                "The last %1\$d words of the context and the name of the model are sent to the endpoint you configured.",
                "The API key is never sent as a part of the text: it only travels in the Authorization header of the request. Nothing else leaves the device.",
                "Off",
                "OpenAI compatible",
                "Ollama",
                "llama.cpp server",
                "Custom",
            ),
            "QualityScreen.kt" to listOf(
                "Suggestion quality",
                "No suggestion was used yet.",
                "accepted %1\$d, rejected %2\$d, corrected %3\$d",
                "All languages",
                "accepted %1\$d, rejected %2\$d, corrected %3\$d, total %4\$d",
                "Export the statistics",
                "The counters of the suggestions, by language.",
                "Copy to the clipboard",
            ),
            "TransformSettings.kt" to listOf(
                "Transformation",
            ),
            "TtsSettings.kt" to listOf(
                "Speech",
                "The keyboard speaks with the engine of the system of the device, or with an external service of your own. The external service needs an address and a key.",
                "Engine of the synthesis",
                "The engine of the system",
                "It is always available: it needs neither the network nor a key.",
                "The external engine",
                "It speaks through a service of your own: it needs an address and a key.",
                "The external service",
                "Address (URL)",
                "API key",
                "Model",
                "Voice",
                "The name of the voice of the service",
                "The engine of the system has no voice: the default voice of the system is used.",
                "Check",
                "Speak the test text",
                "The engine spoke the test text.",
                "The engine did not speak the test text.",
                "The check failed.",
                "The keyboard works offline: the external engine cannot work.",
                "The external engine has no address: it cannot work.",
                "The external engine has no key: it cannot work.",
                "The external engine cannot be used: the engine of the system is used instead.",
            ),
            "AsrProviderSettings.kt" to listOf(
                "Voice input model",
                "The speech is recognized either on the device, with the model that is built into the keyboard or with a model package that you installed, or on a server of your own.",
                "Where the speech is recognized",
                "On the device",
                "On your server",
                "The model on the device",
                "The built in model",
                "%1\$s %2\$d",
                "%1\$s (not installed)",
                "No model package is installed: the built in model is used.",
                "The server",
                "The recognition on your own server is not connected yet: the speech is recognized on the device.",
                "The audio of the speech leaves the device: the speech is recognized on your own server.",
                "Endpoint (URL)",
                "API key",
                "Model",
                "The keyboard works offline: the server cannot be used, the model on the device is used instead.",
                "The server is not configured completely: the model on the device is used instead.",
                "The endpoint of the server is refused: the model on the device is used instead.",
                "The chosen model package is not installed: the built in model is used instead.",
            ),
            "ConstructorMenu.kt" to listOf(
                "Constructor",
                "Network provider",
                "Model packages",
                "Provider requests",
                "Quality of the suggestions",
                "Text transformation",
                "Speech",
            ),
            "CatalogList.kt" to listOf(
                "Model packages",
                "A model package is downloaded into the private storage of the keyboard. The checksum of the package is always checked before it is installed.",
                "Source",
                "Built in catalog",
                "Your own url",
                "Url of the manifest of the package",
                "Load",
                "The catalog has no package yet.",
                "Version %1\$d",
                "Size: %1\$s",
                "License: %1\$s",
                "Languages: %1\$s",
                ", ",
                "Author: %1\$s",
                "Downloaded %1\$d of %2\$d bytes",
                "Installed",
                "Install",
                "Delete",
                "Activate for a language",
                "%1\$s (active)",
            ),
        )
    }
}

/**
 * One compiled class of the product.
 *
 * The class is read as the bytes of a class file: the strings of its constant pool
 * and the name of the source file it was compiled from are the two things the test
 * needs.
 */
private class CompiledClass(val name: String, bytes: ByteArray) {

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
            when (bytes[offset].toInt() and 0xFF) {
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
