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
import kotlin.coroutines.Continuation
import org.futo.voiceinput.shared.types.RemoteTranscriber
import org.futo.voiceinput.shared.types.RemoteTranscription
import org.futo.voiceinput.shared.types.TranscriptionDecision
import org.futo.voiceinput.shared.types.TranscriptionPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The policy of the recognition: who recognizes the speech of the user.
 *
 * The policy is the decision between the server of the user and the device, and
 * it is the only place where that decision is made. The decision is a PURE
 * function: it needs no Android, therefore it is tested on a plain JVM, with
 * no runtime of Android at all.
 *
 * The rules are frozen by the contract of the feature ("The recognition on the
 * server of the user", docs/parallel/contracts.md):
 *
 * - no server: the local mode keeps the behaviour of upstream, nothing changes;
 * - a server and no failure: the server does the work;
 * - a server and a failure and a local model: the device takes the speech;
 * - a server and a failure and no local model: the failure is reported, the
 *   voice input NEVER stays silent.
 */
class TranscriptionPolicyTest {

    // ------------------------------------------------- the rules of the policy

    @Test
    fun withoutAServerTheSpeechIsRecognizedOnTheDevice() {
        val decision = TranscriptionPolicy.decide(
            remote = null,
            localModelExists = true,
        )

        assertSame(
            "without a server the local mode must not change",
            TranscriptionDecision.Local,
            decision,
        )
    }

    @Test
    fun withoutAServerAndWithoutALocalModelTheDecisionIsStillTheDevice() {
        // The local mode is the behaviour of upstream: the decision of the
        // policy does not change when the device has no model either.
        val decision = TranscriptionPolicy.decide(
            remote = null,
            localModelExists = false,
        )

        assertSame(
            "without a server the decision must be the device",
            TranscriptionDecision.Local,
            decision,
        )
    }

    @Test
    fun withAServerAndNoFailureTheServerDoesTheWork() {
        val decision = TranscriptionPolicy.decide(
            remote = FakeTranscriber(RemoteTranscription.Text("the speech")),
            localModelExists = true,
        )

        assertSame(
            "the server of the user must do the work",
            TranscriptionDecision.Remote,
            decision,
        )
    }

    @Test
    fun withAServerAndNoFailureTheDecisionIsTheServerEvenWithoutALocalModel() {
        // The device may have no model at all: the server does the work.
        val decision = TranscriptionPolicy.decide(
            remote = FakeTranscriber(RemoteTranscription.Text("the speech")),
            localModelExists = false,
        )

        assertSame(
            "the server of the user must do the work",
            TranscriptionDecision.Remote,
            decision,
        )
    }

    @Test
    fun theFailureOfTheServerFallsBackToTheDeviceWhenALocalModelExists() {
        val decision = TranscriptionPolicy.decide(
            remote = FakeTranscriber(RemoteTranscription.Failed("the server is down")),
            localModelExists = true,
            remoteFailedReason = "the server is down",
        )

        assertSame(
            "the device must take the speech when the server failed",
            TranscriptionDecision.Local,
            decision,
        )
    }

    @Test
    fun theFailureOfTheServerIsReportedWhenThereIsNoLocalModel() {
        val decision = TranscriptionPolicy.decide(
            remote = FakeTranscriber(RemoteTranscription.Failed("the server is down")),
            localModelExists = false,
            remoteFailedReason = "the server is down",
        )

        assertTrue(
            "the failure must be reported when neither the server nor the device can work",
            decision is TranscriptionDecision.Fail,
        )
        assertSame(
            "the reason of the failure must reach the caller",
            "the server is down",
            (decision as TranscriptionDecision.Fail).reason,
        )
    }

    // ---------------------------------------------------- the policy needs no Android

    @Test
    fun thePolicyNeedsNoAndroid() {
        val source = policySource()

        assertFalse(
            "the policy must not use Android",
            source.contains(ANDROID_IMPORT),
        )
        assertFalse(
            "the policy must not use Android",
            Regex("""\bandroid\.""").containsMatchIn(source),
        )

        // The decision is a plain Kotlin type: it does not live in Android.
        val types = listOf(
            TranscriptionDecision::class.java,
            TranscriptionDecision.Local::class.java,
            TranscriptionDecision.Remote::class.java,
            TranscriptionDecision.Fail::class.java,
            TranscriptionPolicy::class.java,
        )
        for (type in types) {
            assertFalse(
                "the type " + type.name + " must not be an Android type",
                type.name.startsWith("android."),
            )
        }

        // The method of the policy takes and returns plain types only.
        val decide = TranscriptionPolicy::class.java.getDeclaredMethod(
            "decide",
            RemoteTranscriber::class.java,
            Boolean::class.javaPrimitiveType,
            String::class.java,
        )
        assertFalse(
            "the policy must not return an Android type",
            decide.returnType.name.startsWith("android."),
        )
        for (parameter in decide.parameterTypes) {
            assertFalse(
                "the policy must not take an Android type",
                parameter.name.startsWith("android."),
            )
        }
    }

    @Test
    fun theSuiteOfThePolicyRunsOnAPlainJvm() {
        // The suite itself needs no runtime of Android: it runs on a plain JVM.
        // It uses no runner (the default runner of JUnit is the runner of a
        // plain JVM) and it mentions no type of Android.
        assertNull(
            "the suite of the policy must use no runner at all",
            TranscriptionPolicyTest::class.java.getAnnotation(RunWith::class.java),
        )

        for (annotation in TranscriptionPolicyTest::class.java.getAnnotations()) {
            assertFalse(
                "the suite of the policy must not use the runner of Android",
                annotation.annotationClass.java.name.startsWith("org.robolectric"),
            )
        }

        for (field in TranscriptionPolicyTest::class.java.declaredFields) {
            assertFalse(
                "the field " + field.name + " must not be a type of Android",
                field.type.name.startsWith("android."),
            )
        }

        for (method in TranscriptionPolicyTest::class.java.declaredMethods) {
            assertFalse(
                "the method " + method.name + " must not return a type of Android",
                method.returnType.name.startsWith("android."),
            )
            for (parameter in method.parameterTypes) {
                assertFalse(
                    "the method " + method.name + " must not take a type of Android",
                    parameter.name.startsWith("android."),
                )
            }
        }
    }

    // ------------------------------------------- the frozen shape of the seam

    @Test
    fun theSeamOfTheVoiceInputHasTheFrozenShape() {
        val source = File(repoRoot(), SEAM_SOURCE).readText()

        assertTrue(
            "the transcriber must have the frozen signature",
            source.contains(
                "suspend fun transcribe(samples: FloatArray, sampleRate: Int): RemoteTranscription"
            ),
        )
        assertTrue(
            "the outcome of the text must have the frozen shape",
            source.contains("data class Text(val text: String) : RemoteTranscription()"),
        )
        assertTrue(
            "the outcome of the failure must have the frozen shape",
            source.contains("data class Failed(val reason: String) : RemoteTranscription()"),
        )

        // The transcriber is a suspending function: the continuation is the
        // last parameter of the method.
        val transcribe = RemoteTranscriber::class.java.getDeclaredMethod(
            "transcribe",
            FloatArray::class.java,
            Int::class.javaPrimitiveType,
            Continuation::class.java,
        )
        val parameters = transcribe.parameterTypes
        assertSame(
            "the transcriber must be a suspending function",
            Continuation::class.java,
            parameters[parameters.size - 1],
        )

        assertSame(
            "the text of the speech is an outcome of the transcription",
            RemoteTranscription::class.java,
            RemoteTranscription.Text::class.java.superclass,
        )
        assertSame(
            "the failure of the server is an outcome of the transcription",
            RemoteTranscription::class.java,
            RemoteTranscription.Failed::class.java.superclass,
        )
    }

    // ----------------------------------------------------------------- helpers

    /**
     * The transcriber of the tests: it never runs, the policy only asks
     * whether there is a server at all.
     */
    private class FakeTranscriber(
        private val outcome: RemoteTranscription
    ) : RemoteTranscriber {
        override suspend fun transcribe(samples: FloatArray, sampleRate: Int): RemoteTranscription =
            outcome
    }

    /**
     * The root of the repository, the one the sources of the product live in.
     */
    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, POLICY_SOURCE).isFile) {
                return dir
            }
            dir = dir.parentFile
        }
        throw AssertionError("the root of the repository was not found")
    }

    /** The source of the policy of the recognition. */
    private fun policySource(): String = File(repoRoot(), POLICY_SOURCE).readText()

    private companion object {
        // The needle is built in pieces: the file of the policy does not
        // contain it, therefore the check does not find itself.
        private const val ANDROID_IMPORT = "import " + "android"

        private const val POLICY_SOURCE =
            "voiceinput-shared/src/main/java/org/futo/voiceinput/shared/types/TranscriptionPolicy.kt"
        private const val SEAM_SOURCE =
            "voiceinput-shared/src/main/java/org/futo/voiceinput/shared/types/RemoteTranscriber.kt"
    }
}
