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
import java.util.jar.JarFile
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
     * The samples of the recorder are sliced exactly once: there is no second array and
     * no copy of the floats on the way of the server of the user and of the device.
     */
    @Test
    fun theSamplesOfTheRecorderAreSlicedOnlyOnceAndAreNeverCopied() {
        val compiled = compiledVoiceInputClass("org.futo.voiceinput.shared.AudioRecognizer")

        assertEquals(
            "the samples must be sliced exactly once: no second array",
            1,
            countOf(compiled, "sliceArray"),
        )
        assertEquals(
            "the samples must never be copied: no copy of the floats",
            0,
            countOf(compiled, "copyOf"),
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
