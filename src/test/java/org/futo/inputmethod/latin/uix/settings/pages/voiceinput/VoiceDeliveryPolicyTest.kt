/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.voiceinput

import java.io.File
import java.net.URLDecoder
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream
import org.futo.voiceinput.shared.types.RemoteTranscriber
import org.futo.voiceinput.shared.types.RemoteTranscription
import org.futo.voiceinput.shared.types.VoiceDeliveryPlan
import org.futo.voiceinput.shared.types.VoiceDeliveryPolicy
import org.futo.voiceinput.shared.types.VoiceDeliveryStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The delivery of the voice input: the decision is a PURE function, without Android,
 * therefore it is tested on a plain JVM.
 *
 * The promise is frozen by the contract of the feature ("The wave 12: the promises that
 * the review RV11 found unproven", docs/parallel/contracts.md): the voice input NEVER
 * stays silent. Every path ends with one of the two events of the listener: the text of
 * the speech (finished) or the failure (modelLoadingFailed). There is no third path that
 * returns without an event.
 *
 * The tests read no file of the repository: they exercise the decision itself, and
 * they read the COMPILED class of the recognizer to prove that it uses the decision and
 * keeps no second copy of the condition.
 *
 * The counter of the samples counts the CALL SITES of the bytecode of the recognizer,
 * and not the tokens of the class file: the constant pool of a class file holds every
 * name only ONCE, therefore a counter of the tokens cannot see a second call of the
 * same method. The counter counts the ALLOCATIONS of a float array as well, because
 * a copy of the samples of the recorder always writes a float array.
 */
class VoiceDeliveryPolicyTest {

    // -------------------------------------------- the paths of the promise of the delivery

    /**
     * The server answered with the text of the speech: the text is delivered.
     */
    @Test
    fun theTextOfTheServerIsDelivered() {
        val plan = VoiceDeliveryPolicy.decide(
            stage = VoiceDeliveryStage.Server(FakeTranscriber(), RemoteTranscription.Text("hello world")),
            localModelExists = true,
            samples = SAMPLES,
        )

        assertTrue("the text of the server must be delivered", plan is VoiceDeliveryPlan.Text)
        assertEquals(
            "the text of the speech must reach the listener",
            "hello world",
            (plan as VoiceDeliveryPlan.Text).text,
        )
    }

    /**
     * The text of the server is trimmed: the rule of upstream.
     */
    @Test
    fun theTextOfTheServerIsTrimmed() {
        val plan = VoiceDeliveryPolicy.decide(
            stage = VoiceDeliveryStage.Server(FakeTranscriber(), RemoteTranscription.Text("  hello world  ")),
            localModelExists = true,
            samples = SAMPLES,
        )

        assertTrue("the text of the server must be delivered", plan is VoiceDeliveryPlan.Text)
        assertEquals(
            "the text of the speech must be trimmed",
            "hello world",
            (plan as VoiceDeliveryPlan.Text).text,
        )
    }

    /**
     * The server failed and a local model exists: the device takes the VERY SAME
     * samples that the recorder collected. There is no second recording, no second
     * array and no copy of the floats.
     */
    @Test
    fun theFailureOfTheServerFallsBackToTheDeviceWithTheVerySameSamples() {
        val samples = floatArrayOf(0.1f, -0.2f, 0.3f)

        val plan = VoiceDeliveryPolicy.decide(
            stage = VoiceDeliveryStage.Server(
                FakeTranscriber(),
                RemoteTranscription.Failed("the server is down"),
            ),
            localModelExists = true,
            samples = samples,
        )

        assertTrue("the device must take the speech of the user", plan is VoiceDeliveryPlan.Device)
        assertSame(
            "the device must take the VERY SAME samples of the recorder",
            samples,
            (plan as VoiceDeliveryPlan.Device).samples,
        )
    }

    /**
     * The server failed and there is no local model at all: the failure is delivered
     * to the listener. The voice input NEVER stays silent.
     */
    @Test
    fun theFailureOfTheServerWithoutALocalModelIsReported() {
        val plan = VoiceDeliveryPolicy.decide(
            stage = VoiceDeliveryStage.Server(
                FakeTranscriber(),
                RemoteTranscription.Failed("the server is down"),
            ),
            localModelExists = false,
            samples = SAMPLES,
        )

        assertTrue(
            "the failure must be delivered when neither the server nor the device can work",
            plan is VoiceDeliveryPlan.Failure,
        )
    }

    /**
     * The local model answered with an empty result: the event finished("") is still
     * delivered. An empty text is not a silence.
     */
    @Test
    fun theEmptyResultOfTheDeviceIsStillDelivered() {
        val plan = VoiceDeliveryPolicy.decide(
            stage = VoiceDeliveryStage.Device(""),
            localModelExists = true,
            samples = SAMPLES,
        )

        assertTrue("the empty text must be delivered", plan is VoiceDeliveryPlan.Text)
        assertEquals(
            "the empty text of the speech must reach the listener",
            "",
            (plan as VoiceDeliveryPlan.Text).text,
        )
    }

    /**
     * A blank result of the local model is an empty text: the rule of upstream. The
     * event is delivered all the same.
     */
    @Test
    fun theBlankResultOfTheDeviceIsDeliveredAsAnEmptyText() {
        val plan = VoiceDeliveryPolicy.decide(
            stage = VoiceDeliveryStage.Device("(bell dings)"),
            localModelExists = true,
            samples = SAMPLES,
        )

        assertTrue("the blank result must be delivered", plan is VoiceDeliveryPlan.Text)
        assertEquals(
            "a blank result of the device is an empty text",
            "",
            (plan as VoiceDeliveryPlan.Text).text,
        )
    }

    /**
     * The text of the local model is delivered.
     */
    @Test
    fun theTextOfTheDeviceIsDelivered() {
        val plan = VoiceDeliveryPolicy.decide(
            stage = VoiceDeliveryStage.Device("hello world"),
            localModelExists = true,
            samples = SAMPLES,
        )

        assertTrue("the text of the device must be delivered", plan is VoiceDeliveryPlan.Text)
        assertEquals(
            "the text of the speech must reach the listener",
            "hello world",
            (plan as VoiceDeliveryPlan.Text).text,
        )
    }

    /**
     * There is no server of the user: the device does the work, with the VERY SAME
     * samples of the recorder.
     */
    @Test
    fun theLocalModeTakesTheSpeechOnTheDeviceWithTheVerySameSamples() {
        val samples = floatArrayOf(0.4f, -0.5f)

        val plan = VoiceDeliveryPolicy.decide(
            stage = VoiceDeliveryStage.NoServer,
            localModelExists = true,
            samples = samples,
        )

        assertTrue("the device must recognize the speech", plan is VoiceDeliveryPlan.Device)
        assertSame(
            "the device must take the VERY SAME samples of the recorder",
            samples,
            (plan as VoiceDeliveryPlan.Device).samples,
        )
    }

    /**
     * There is no server of the user and no model on the device: the failure is
     * delivered. The voice input NEVER stays silent.
     */
    @Test
    fun theLocalModeWithoutAModelIsReported() {
        val plan = VoiceDeliveryPolicy.decide(
            stage = VoiceDeliveryStage.NoServer,
            localModelExists = false,
            samples = SAMPLES,
        )

        assertTrue(
            "the failure must be delivered when the device holds no model",
            plan is VoiceDeliveryPlan.Failure,
        )
    }

    /**
     * Every path of the promise ends with an event of the listener: there is no third
     * path that returns without an event.
     */
    @Test
    fun everyPathEndsWithAnEventOfTheListener() {
        val transcriber = FakeTranscriber()
        val stages = listOf(
            VoiceDeliveryStage.NoServer,
            VoiceDeliveryStage.Server(transcriber, RemoteTranscription.Text("hello world")),
            VoiceDeliveryStage.Server(transcriber, RemoteTranscription.Failed("the server is down")),
            VoiceDeliveryStage.Device(""),
            VoiceDeliveryStage.Device("hello world"),
        )

        for (stage in stages) {
            for (hasLocalModel in listOf(true, false)) {
                val plan = VoiceDeliveryPolicy.decide(stage, hasLocalModel, SAMPLES)

                // The plan is never nothing: it is the text, the failure, or the device.
                assertTrue(
                    "the path " + stage + " must end with a plan of the delivery",
                    plan is VoiceDeliveryPlan.Text ||
                        plan is VoiceDeliveryPlan.Failure ||
                        plan is VoiceDeliveryPlan.Device,
                )

                if (plan is VoiceDeliveryPlan.Device) {
                    // The device always answers: the path ends with an event.
                    val afterTheDevice = VoiceDeliveryPolicy.decide(
                        stage = VoiceDeliveryStage.Device(""),
                        localModelExists = hasLocalModel,
                        samples = SAMPLES,
                    )
                    assertTrue(
                        "the voice input must never stay silent",
                        afterTheDevice is VoiceDeliveryPlan.Text ||
                            afterTheDevice is VoiceDeliveryPlan.Failure,
                    )
                }
            }
        }
    }

    // -------------------------- the recognizer uses the decision, and keeps no copy of it

    /**
     * The recognizer asks the decision: the name of the decision is in the COMPILED
     * class of the recognizer.
     */
    @Test
    fun theRecognizerUsesTheDecisionOfTheDelivery() {
        val compiled = compiledVoiceInputClass("org.futo.voiceinput.shared.AudioRecognizer")

        assertTrue(
            "the recognizer must use the decision of the delivery",
            compiled.contains("VoiceDeliveryPolicy"),
        )
        assertTrue(
            "the recognizer must use the plan of the delivery",
            compiled.contains("VoiceDeliveryPlan"),
        )
    }

    /**
     * The recognizer keeps no second copy of the condition: it does not look at the
     * answer of the server of the user itself, and it does not decide by itself.
     */
    @Test
    fun theRecognizerKeepsNoSecondCopyOfTheCondition() {
        val compiled = compiledVoiceInputClass("org.futo.voiceinput.shared.AudioRecognizer")

        assertFalse(
            "the recognizer must not look at the text of the server itself",
            compiled.contains("RemoteTranscription" + "$" + "Text"),
        )
        assertFalse(
            "the recognizer must not read the reason of the failure itself",
            compiled.contains("getReason"),
        )
        assertFalse(
            "the recognizer must not decide by itself",
            compiled.contains("TranscriptionDecision"),
        )
    }

    /**
     * The samples of the recorder are sliced exactly once, and they are never copied.
     *
     * The counter counts the CALL SITES of the COMPILED bytecode of the recognizer,
     * and not the tokens of the class file: the constant pool of a class file holds
     * every name only ONCE, therefore a counter of the tokens cannot see a second call
     * of the same method, and the counter of the wave 12 stayed green when the
     * recognizer sliced the samples of the recorder twice.
     *
     * What the counter measures, exactly: the BYTECODE of the COMPILED class of the
     * recognizer and of its inner classes, and nothing else. Three counts:
     * - the calls that slice a FLOAT array (a call named "sliceArray" whose
     *   descriptor starts with "([F"): there must be exactly ONE, the slice of the
     *   samples of the recorder;
     * - the calls of the methods that copy an array (copyOf, copyOfRange,
     *   copyOfInto, copyInto, arraycopy, clone): there must be NONE;
     * - the allocations of a float array (the instruction "newarray" of the type
     *   float): there must be NONE. The recognizer writes no float array of its own,
     *   therefore EVERY copy of the samples that the recognizer writes ITSELF is seen
     *   here: a manual copy (`FloatArray(size) { i -> src[i] }`) writes a float array
     *   and calls none of the methods above, therefore the counter of the wave 14
     *   alone did not see that copy and the assertion stayed green.
     *
     * The limit of the measurement: a copy that the recognizer asks a LIBRARY to
     * write (a copy that allocates nothing in the recognizer itself) is seen only
     * when the call of the library is one of the methods of the list above.
     */
    @Test
    fun theSamplesOfTheRecorderAreSlicedOnlyOnceAndAreNeverCopied() {
        val classes = compiledVoiceInputClassFiles("org.futo.voiceinput.shared.AudioRecognizer")

        assertEquals(
            "the samples of the recorder must be sliced exactly once: no second slice of the floats",
            1,
            countOfCalls(classes) { _, name, descriptor ->
                name == "sliceArray" && descriptor.startsWith("([F")
            },
        )
        assertEquals(
            "the samples of the recorder must never be copied: no copy of the floats",
            0,
            countOfCalls(classes) { _, name, _ ->
                name in ARRAY_COPY_METHODS
            },
        )
        assertEquals(
            "the samples of the recorder must never be copied: the recognizer must not write " +
                "a float array of its own (a manual copy of the floats writes one)",
            0,
            countOfFloatArrayAllocations(classes),
        )
    }

    /**
     * The reader of a directory of classes works: the classes of a package live in the
     * directory of their package, and the reader finds the class of the recognizer and
     * its inner classes there. The reader of a directory is not dead code.
     */
    @Test
    fun theClassesOfTheRecognizerAreReadFromTheDirectoryOfTheirPackage() {
        val entry = "org/futo/voiceinput/shared/AudioRecognizer.class"
        val directory = moduleClassesDirectory(entry)

        val classes = classFilesIn(directory, entry)

        assertTrue(
            "the reader of the directory must find the class of the recognizer in " + directory,
            classes.containsKey("AudioRecognizer.class"),
        )
        assertTrue(
            "the reader of the directory must find the inner classes of the recognizer",
            classes.keys.any { it.startsWith("AudioRecognizer" + "$") },
        )
    }

    /**
     * The reader of a jar of classes works: the classes of the jar are read like the
     * classes of a directory. The reader of a jar is not dead code.
     */
    @Test
    fun theClassesOfTheRecognizerAreReadFromAJar() {
        val entry = "org/futo/voiceinput/shared/AudioRecognizer.class"
        val files = classFilesIn(moduleClassesDirectory(entry), entry)
        assertTrue(
            "the classes of the recognizer must be in the tree of the build",
            files.isNotEmpty(),
        )

        val jar = File.createTempFile("voiceinput-shared", ".jar")
        jar.deleteOnExit()
        JarOutputStream(jar.outputStream()).use { out ->
            for ((name, bytes) in files) {
                out.putNextEntry(JarEntry(entry.substringBeforeLast('/') + "/" + name))
                out.write(bytes)
            }
        }

        val classes = JarFile(jar).use { jarFile -> classFilesIn(jarFile, entry) }

        assertTrue(
            "the reader of the jar must find the class of the recognizer",
            classes.containsKey(entry),
        )
        assertEquals(
            "the jar must hold the same classes as the directory",
            files.keys.toSet(),
            classes.keys.map { it.substringAfterLast('/') }.toSet(),
        )
    }

    // ----------------------------------------------------- the decision needs no Android

    /**
     * The decision is a plain Kotlin type: it needs no runtime of Android.
     */
    @Test
    fun theDecisionNeedsNoAndroid() {
        val types = listOf(
            VoiceDeliveryStage::class.java,
            VoiceDeliveryStage.NoServer::class.java,
            VoiceDeliveryStage.Server::class.java,
            VoiceDeliveryStage.Device::class.java,
            VoiceDeliveryPlan::class.java,
            VoiceDeliveryPlan.Text::class.java,
            VoiceDeliveryPlan.Failure::class.java,
            VoiceDeliveryPlan.Device::class.java,
            VoiceDeliveryPolicy::class.java,
        )
        for (type in types) {
            assertFalse(
                "the type " + type.name + " must not be a type of Android",
                type.name.startsWith("android."),
            )
        }

        val decide = VoiceDeliveryPolicy::class.java.getDeclaredMethod(
            "decide",
            VoiceDeliveryStage::class.java,
            Boolean::class.javaPrimitiveType,
            FloatArray::class.java,
        )
        assertFalse(
            "the decision must not return a type of Android",
            decide.returnType.name.startsWith("android."),
        )
        for (parameter in decide.parameterTypes) {
            assertFalse(
                "the decision must not take a type of Android",
                parameter.name.startsWith("android."),
            )
        }

        // The COMPILED decision mentions no class of Android.
        val compiled = compiledVoiceInputClass("org.futo.voiceinput.shared.types.VoiceDeliveryPolicy")
        assertFalse(
            "the decision must not use Android",
            compiled.contains("android/"),
        )
    }

    /**
     * The plan of the delivery has the frozen shape.
     */
    @Test
    fun thePlanOfTheDeliveryHasTheFrozenShape() {
        assertSame(
            "the text of the speech is a plan of the delivery",
            VoiceDeliveryPlan::class.java,
            VoiceDeliveryPlan.Text::class.java.superclass,
        )
        assertSame(
            "the failure of the voice input is a plan of the delivery",
            VoiceDeliveryPlan::class.java,
            VoiceDeliveryPlan.Failure::class.java.superclass,
        )
        assertSame(
            "the device is a plan of the delivery",
            VoiceDeliveryPlan::class.java,
            VoiceDeliveryPlan.Device::class.java.superclass,
        )
        assertSame(
            "the text of the speech is a String",
            String::class.java,
            VoiceDeliveryPlan.Text::class.java.getDeclaredMethod("getText").returnType,
        )
        assertSame(
            "the samples of the recorder are floats",
            FloatArray::class.java,
            VoiceDeliveryPlan.Device::class.java.getDeclaredMethod("getSamples").returnType,
        )
    }

    // ----------------------------------------------------------------- helpers

    /**
     * The transcriber of the tests: it never runs, the decision only asks what the
     * server of the user answered.
     */
    private class FakeTranscriber(
        private val outcome: RemoteTranscription = RemoteTranscription.Text("hello world"),
    ) : RemoteTranscriber {
        override suspend fun transcribe(samples: FloatArray, sampleRate: Int): RemoteTranscription =
            outcome
    }

    private companion object {
        /** The samples of the recorder: 16 kHz, mono, in the range -1..1. */
        val SAMPLES = floatArrayOf(0.1f, -0.2f, 0.3f)
    }
}

/**
 * The COMPILED class of the shared voice input, read as text.
 *
 * The proof of the shape of the product is the class that the JVM loads, never the
 * source of a file of the repository: a test that reads the source of a file is not a
 * proof.
 */
internal fun compiledVoiceInputClass(binaryName: String): String {
    val entry = binaryName.replace('.', '/') + ".class"

    // The place the JVM loaded the class from: a directory of classes or a jar.
    try {
        val clazz = Class.forName(
            binaryName,
            false,
            VoiceDeliveryPolicyTest::class.java.classLoader,
        )
        val location = clazz.protectionDomain?.codeSource?.location
        if (location != null) {
            val file = File(URLDecoder.decode(location.path, "UTF-8"))
            if (file.isDirectory) {
                val classFile = File(file, entry)
                if (classFile.isFile) return textOfClass(classFile.readBytes())
            } else if (file.isFile) {
                JarFile(file).use { jar ->
                    val jarEntry = jar.getEntry(entry)
                    if (jarEntry != null) {
                        return jar.getInputStream(jarEntry).use { stream ->
                            textOfClass(stream.readBytes())
                        }
                    }
                }
            }
        }
    } catch (e: Exception) {
        // The class cannot be loaded on this JVM: the classes of the build are used.
    }

    // The classes of the build of the module.
    var dir: File? = File("").absoluteFile
    while (dir != null) {
        val classes = File(dir, "voiceinput-shared/build/tmp/kotlin-classes")
        for (variant in classes.listFiles() ?: emptyArray<File>()) {
            val classFile = File(variant, entry)
            if (classFile.isFile) return textOfClass(classFile.readBytes())
        }
        dir = dir.parentFile
    }

    throw AssertionError("the compiled class " + entry + " was not found")
}

/**
 * The text of a class file: every byte is a character, the names of the classes are
 * read as they are.
 */
private fun textOfClass(bytes: ByteArray): String = String(bytes, Charsets.ISO_8859_1)

/**
 * How many times a piece of text is in the text of a class file.
 */
internal fun countOf(text: String, needle: String): Int {
    var count = 0
    var index = text.indexOf(needle)
    while (index >= 0) {
        count++
        index = text.indexOf(needle, index + 1)
    }
    return count
}

/**
 * The COMPILED classes of the shared voice input, read as bytes: the class itself and
 * its inner classes (the coroutines of the recognizer live in the inner classes).
 *
 * The proof of the shape of the product is the class that the JVM loads, never the
 * source of a file of the repository: a test that reads the source of a file is not a
 * proof.
 */
internal fun compiledVoiceInputClassFiles(binaryName: String): Map<String, ByteArray> {
    val entry = binaryName.replace('.', '/') + ".class"

    // The place the JVM loaded the class from: a directory of classes or a jar.
    try {
        val clazz = Class.forName(
            binaryName,
            false,
            VoiceDeliveryPolicyTest::class.java.classLoader,
        )
        val location = clazz.protectionDomain?.codeSource?.location
        if (location != null) {
            val file = File(URLDecoder.decode(location.path, "UTF-8"))
            if (file.isDirectory) {
                val files = classFilesIn(file, entry)
                if (files.isNotEmpty()) return files
            } else if (file.isFile) {
                JarFile(file).use { jar ->
                    val files = classFilesIn(jar, entry)
                    if (files.isNotEmpty()) return files
                }
            }
        }
    } catch (e: Exception) {
        // The class cannot be loaded on this JVM: the classes of the build are used.
    }

    // The classes of the build of the module.
    val files = classFilesIn(moduleClassesDirectory(entry), entry)
    if (files.isNotEmpty()) return files

    throw AssertionError("the compiled class " + entry + " was not found")
}

/**
 * The class files of a class and of its inner classes, read from a directory of
 * classes.
 *
 * The classes of a package live in the directory of their package: the root of the
 * classes holds the PACKAGES, and not the classes, therefore the directory of the
 * package of the class is the one that is read.
 */
private fun classFilesIn(directory: File, entry: String): Map<String, ByteArray> {
    // The name of the file of the class: the directory holds the names, not the paths.
    val name = entry.substringAfterLast('/')
    val prefix = name.removeSuffix(".class")
    // The directory of the package of the class: the root holds the packages.
    val packageDirectory = File(directory, entry.substringBeforeLast('/', ""))
    val files = packageDirectory.listFiles() ?: return emptyMap()
    val classes = LinkedHashMap<String, ByteArray>()
    for (file in files) {
        if (file.isFile && (file.name == name || file.name.startsWith(prefix + "$"))) {
            classes[file.name] = file.readBytes()
        }
    }
    return classes
}

/**
 * The directory of the classes of the module in the tree of the build: the variant
 * of the build that holds the directory of the package of the class.
 */
private fun moduleClassesDirectory(entry: String): File {
    var dir: File? = File("").absoluteFile
    while (dir != null) {
        val classes = File(dir, "voiceinput-shared/build/tmp/kotlin-classes")
        for (variant in classes.listFiles() ?: emptyArray<File>()) {
            // The variant that holds the class of the package is the one of the build.
            if (File(variant, entry).isFile) return variant
        }
        dir = dir.parentFile
    }

    throw AssertionError("the classes of the module were not found in the tree of the build")
}

/**
 * The class files of a class and of its inner classes, read from a jar.
 */
private fun classFilesIn(jar: JarFile, entry: String): Map<String, ByteArray> {
    val prefix = entry.removeSuffix(".class")
    val classes = LinkedHashMap<String, ByteArray>()
    val entries = jar.entries()
    while (entries.hasMoreElements()) {
        val jarEntry = entries.nextElement()
        if (jarEntry.name == entry || jarEntry.name.startsWith(prefix + "$")) {
            classes[jarEntry.name] = jar.getInputStream(jarEntry).use { stream ->
                stream.readBytes()
            }
        }
    }
    return classes
}

/**
 * How many times the COMPILED classes really CALL a method: the CALL SITES of the
 * bytecode, and not the tokens of the constant pool.
 *
 * The constant pool of a class file holds every name only ONCE, therefore a counter
 * of the tokens of the file cannot see a second call of the same method. This
 * counter walks the bytecode of every method of every class and counts the calls.
 */
internal fun countOfCalls(
    classes: Map<String, ByteArray>,
    matches: (owner: String, name: String, descriptor: String) -> Boolean,
): Int {
    var count = 0
    for (bytes in classes.values) {
        count += countOfCallsInClass(bytes, matches).calls
    }
    return count
}

/**
 * How many times the COMPILED classes ALLOCATE a float array: the instruction
 * "newarray" of the type float.
 *
 * A copy of the samples of the recorder always writes a float array, therefore this
 * counter sees a manual copy (a copy that calls none of the methods that copy an
 * array).
 */
internal fun countOfFloatArrayAllocations(classes: Map<String, ByteArray>): Int {
    var count = 0
    for (bytes in classes.values) {
        count += countOfCallsInClass(bytes) { _, _, _ -> false }.floatArrayAllocations
    }
    return count
}

/**
 * The counts of the COMPILED classes: the CALL SITES of the methods that match, and
 * the ALLOCATIONS of a float array.
 */
private class Counts(val calls: Int, val floatArrayAllocations: Int)

/**
 * A call of the bytecode: the class that holds the method, the name of the method and
 * its descriptor.
 */
private class CompiledCall(val owner: String, val name: String, val descriptor: String)

/**
 * An entry of the constant pool of a class file.
 */
private class PoolEntry(
    val tag: Int,
    val text: String? = null,
    val a: Int = 0,
    val b: Int = 0,
)

/**
 * The constant pool of a class file.
 */
private class ConstantPool(private val entries: List<PoolEntry?>) {

    fun utf8(index: Int): String = entries.getOrNull(index)?.text ?: ""

    /**
     * The method that an index of the pool names.
     */
    fun method(index: Int): CompiledCall? {
        val entry = entries.getOrNull(index) ?: return null
        if (entry.tag != 10 && entry.tag != 11) return null
        val owner = entries.getOrNull(entry.a) ?: return null
        if (owner.tag != 7) return null
        val nameAndType = entries.getOrNull(entry.b) ?: return null
        if (nameAndType.tag != 12) return null
        return CompiledCall(utf8(owner.a), utf8(nameAndType.a), utf8(nameAndType.b))
    }
}

/**
 * The reader of a class file: the bytes of the file, one by one.
 */
private class ClassFileReader(private val bytes: ByteArray) {
    private var position = 0

    fun u1(): Int = bytes[position++].toInt() and 0xFF

    fun u2(): Int = (u1() shl 8) or u1()

    fun u4(): Int = (u2() shl 16) or u2()

    fun bytesOf(length: Int): ByteArray {
        val read = bytes.copyOfRange(position, position + length)
        position += length
        return read
    }

    fun skip(length: Int) {
        position += length
    }
}

/**
 * The constant pool of a class file, read from its bytes.
 */
private fun readConstantPool(reader: ClassFileReader): ConstantPool {
    val count = reader.u2()
    val entries = arrayOfNulls<PoolEntry>(count)
    var index = 1
    while (index < count) {
        when (val tag = reader.u1()) {
            1 -> { // Utf8
                val length = reader.u2()
                entries[index] = PoolEntry(tag, text = String(reader.bytesOf(length), Charsets.ISO_8859_1))
            }
            3, 4 -> reader.skip(4) // Integer, Float
            5, 6 -> { // Long, Double: two entries of the pool
                reader.skip(8)
                index++
            }
            7, 8, 16, 19, 20 -> entries[index] = PoolEntry(tag, a = reader.u2()) // Class, String, MethodType, Module, Package
            9, 10, 11, 12, 17, 18 -> entries[index] = PoolEntry(tag, a = reader.u2(), b = reader.u2()) // Fieldref, Methodref, InterfaceMethodref, NameAndType, Dynamic, InvokeDynamic
            15 -> reader.skip(3) // MethodHandle
            else -> throw AssertionError("the constant pool holds an unknown tag " + tag)
        }
        index++
    }
    return ConstantPool(entries.toList())
}

/**
 * The calls of a COMPILED class: the bytecode of every method of the class is
 * walked, and the calls that match are counted.
 */
private fun countOfCallsInClass(
    bytes: ByteArray,
    matches: (owner: String, name: String, descriptor: String) -> Boolean,
): Counts {
    val reader = ClassFileReader(bytes)
    if (reader.u4() != 0xCAFEBABE.toInt()) {
        throw AssertionError("the file is not a class file")
    }
    reader.u2() // the minor version
    reader.u2() // the major version
    val pool = readConstantPool(reader)
    reader.u2() // the access flags
    reader.u2() // this class
    reader.u2() // the super class
    reader.skip(2 * reader.u2()) // the interfaces
    repeat(reader.u2()) { skipMember(reader) } // the fields

    var calls = 0
    var floatArrayAllocations = 0
    repeat(reader.u2()) { // the methods
        reader.u2() // the access flags
        reader.u2() // the name of the method
        reader.u2() // the descriptor of the method
        repeat(reader.u2()) { // the attributes of the method
            val name = pool.utf8(reader.u2())
            val length = reader.u4()
            if (name == "Code") {
                val counts = countOfCallsInCode(reader, pool, matches)
                calls += counts.calls
                floatArrayAllocations += counts.floatArrayAllocations
            } else {
                reader.skip(length)
            }
        }
    }
    return Counts(calls, floatArrayAllocations)
}

/**
 * A member of a class file: its attributes are skipped.
 */
private fun skipMember(reader: ClassFileReader) {
    reader.u2() // the access flags
    reader.u2() // the name
    reader.u2() // the descriptor
    repeat(reader.u2()) { // the attributes
        reader.u2() // the name
        reader.skip(reader.u4()) // the length
    }
}

/**
 * The calls of the code of a method: the attribute of the code is read, and its
 * bytecode is walked.
 */
private fun countOfCallsInCode(
    reader: ClassFileReader,
    pool: ConstantPool,
    matches: (owner: String, name: String, descriptor: String) -> Boolean,
): Counts {
    reader.u2() // the maximum of the stack
    reader.u2() // the maximum of the locals
    val length = reader.u4()
    val code = reader.bytesOf(length)
    reader.skip(8 * reader.u2()) // the table of the exceptions
    repeat(reader.u2()) { // the attributes of the code
        reader.u2() // the name
        reader.skip(reader.u4()) // the length
    }
    return countOfCallsInCode(code, pool, matches)
}

/**
 * The calls of the bytecode: the instructions are walked one by one, and the calls
 * that match are counted.
 */
private fun countOfCallsInCode(
    code: ByteArray,
    pool: ConstantPool,
    matches: (owner: String, name: String, descriptor: String) -> Boolean,
): Counts {
    var calls = 0
    var floatArrayAllocations = 0
    var pc = 0
    while (pc < code.size) {
        when (val opcode = code[pc].toInt() and 0xFF) {
            0xB6, 0xB7, 0xB8 -> { // invokevirtual, invokespecial, invokestatic
                val call = pool.method(u2At(code, pc + 1))
                if (call != null && matches(call.owner, call.name, call.descriptor)) calls++
                pc += 3
            }
            0xB9 -> { // invokeinterface
                val call = pool.method(u2At(code, pc + 1))
                if (call != null && matches(call.owner, call.name, call.descriptor)) calls++
                pc += 5
            }
            0xBA -> pc += 5 // invokedynamic
            0xBC -> { // newarray: the allocation of an array of a primitive type
                if (code[pc + 1].toInt() and 0xFF == TYPE_OF_FLOAT) floatArrayAllocations++
                pc += 2
            }
            0xAA -> { // tableswitch
                var next = pc + 1
                next += (4 - (next % 4)) % 4
                val low = i4At(code, next + 4)
                val high = i4At(code, next + 8)
                pc = next + 12 + 4 * (high - low + 1)
            }
            0xAB -> { // lookupswitch
                var next = pc + 1
                next += (4 - (next % 4)) % 4
                val pairs = i4At(code, next + 4)
                pc = next + 8 + 8 * pairs
            }
            0xC4 -> { // wide
                val next = code[pc + 1].toInt() and 0xFF
                pc += if (next == 0x84) 6 else 4
            }
            else -> {
                val length = OPCODE_LENGTHS[opcode]
                if (length <= 0) {
                    throw AssertionError("the bytecode holds an unknown opcode " + opcode)
                }
                pc += length
            }
        }
    }
    return Counts(calls, floatArrayAllocations)
}

/**
 * A two-byte operand of the bytecode.
 */
private fun u2At(code: ByteArray, index: Int): Int =
    ((code[index].toInt() and 0xFF) shl 8) or (code[index + 1].toInt() and 0xFF)

/**
 * A four-byte operand of the bytecode.
 */
private fun i4At(code: ByteArray, index: Int): Int =
    ((code[index].toInt() and 0xFF) shl 24) or
        ((code[index + 1].toInt() and 0xFF) shl 16) or
        ((code[index + 2].toInt() and 0xFF) shl 8) or
        (code[index + 3].toInt() and 0xFF)

/**
 * The methods that copy an array: a call of the recognizer to one of them is a copy
 * of the floats.
 */
private val ARRAY_COPY_METHODS = setOf(
    "copyOf",
    "copyOfRange",
    "copyOfInto",
    "copyInto",
    "arraycopy",
    "clone",
)

/**
 * The type of the array that the instruction "newarray" allocates: the float.
 */
private const val TYPE_OF_FLOAT = 6

/**
 * The length of every instruction of the bytecode: the instructions that carry an
 * operand are longer than one byte.
 */
private val OPCODE_LENGTHS: IntArray = run {
    val lengths = IntArray(256) { 1 }
    lengths[0x10] = 2 // bipush
    lengths[0x11] = 3 // sipush
    lengths[0x12] = 2 // ldc
    lengths[0x13] = 3 // ldc_w
    lengths[0x14] = 3 // ldc2_w
    for (opcode in 0x15..0x19) lengths[opcode] = 2 // iload, lload, fload, dload, aload
    for (opcode in 0x36..0x3A) lengths[opcode] = 2 // istore, lstore, fstore, dstore, astore
    lengths[0x84] = 3 // iinc
    for (opcode in 0x99..0xA8) lengths[opcode] = 3 // the jumps
    lengths[0xA9] = 2 // ret
    for (opcode in 0xB2..0xB8) lengths[opcode] = 3 // the fields and the calls
    lengths[0xB9] = 5 // invokeinterface
    lengths[0xBA] = 5 // invokedynamic
    lengths[0xBB] = 3 // new
    lengths[0xBC] = 2 // newarray
    lengths[0xBD] = 3 // anewarray
    lengths[0xC0] = 3 // checkcast
    lengths[0xC1] = 3 // instanceof
    lengths[0xC5] = 4 // multianewarray
    lengths[0xC6] = 3 // ifnull
    lengths[0xC7] = 3 // ifnonnull
    lengths[0xC8] = 5 // goto_w
    lengths[0xC9] = 5 // jsr_w
    lengths[0xAA] = 0 // tableswitch: the length depends on the table
    lengths[0xAB] = 0 // lookupswitch: the length depends on the table
    lengths[0xC4] = 0 // wide: the length depends on the instruction that follows
    lengths
}
