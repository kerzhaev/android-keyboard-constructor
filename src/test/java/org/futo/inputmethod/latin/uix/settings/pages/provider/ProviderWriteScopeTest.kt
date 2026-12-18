/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.provider

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.ProviderType
import org.futo.inputmethod.latin.uix.SettingsKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tests of the scope that carries the writes of the settings of the provider.
 *
 * They run on a plain JVM: no Robolectric and no Android.
 *
 * The datastore of the tests models the REAL datastore of the application: it answers
 * LATER (the value is applied only when the gate opens), it applies the updates one
 * after the other, and it applies them in the context of the caller, so a write whose
 * caller was cancelled is lost. That is the behaviour that the bytecode of
 * `androidx.datastore:datastore-core-android:1.1.7` shows: `updateData` ->
 * `withContext(callerContext)`, and the transformation runs inside it.
 *
 * The tests are DIFFERENTIAL: the same write is lost in the scope of the screen and it
 * is kept in the scope of the process. That is the proof that the fix works and not
 * only that the new code says something new.
 *
 * The gate makes the race impossible: nothing is applied before the test opens it, so
 * the result of a test never depends on the speed of a thread.
 */
class ProviderWriteScopeTest {

    // ------------------------------------------------- the difference of the two scopes

    @Test
    fun aWriteInTheScopeOfTheScreenIsLostWhenTheScreenIsClosed() {
        val backend = GatedDatastoreBackend()
        val screenScope = CoroutineScope(Dispatchers.Default + Job())

        // The write starts in the scope of the screen, as it did before the fix.
        screenScope.launchProviderWrite {
            backend.set(ProviderSettings.Model, "a-model")
        }

        // The user closes the screen in the same frame: the scope of the composition
        // dies before the datastore applied the value.
        screenScope.cancel()
        backend.openTheGate()

        // The datastore never applied the value: the user would believe that the model
        // was saved, and it was not.
        assertFalse(
            "the write of a cancelled scope must not reach the datastore",
            backend.awaitWrites(1, 500),
        )
        assertTrue(backend.writes.isEmpty())
    }

    @Test
    fun aWriteInTheScopeOfTheProcessIsKeptWhenTheScreenIsClosed() {
        val backend = GatedDatastoreBackend()
        val screenScope = CoroutineScope(Dispatchers.Default + Job())

        // The same write, but through the ONLY entry point of the product.
        ProviderSettingsWrites.launch {
            backend.set(ProviderSettings.Model, "a-model")
        }

        // The screen leaves the composition: the scope of the screen dies, the scope of
        // the process does not.
        screenScope.cancel()
        backend.openTheGate()

        assertTrue(
            "the write of the process scope must survive the screen",
            backend.awaitValue(ProviderSettings.Model, "a-model"),
        )
    }

    @Test
    fun theScopeOfTheProcessSurvivesTheClosingOfTheScreen() {
        val screenScope = CoroutineScope(Dispatchers.Default + Job())

        screenScope.cancel()

        // The scope of the process is not the scope of the screen: it is still alive.
        assertTrue(ProviderSettingsWrites.scope.isActive)
    }

    // ------------------------------------------------- the whole chain of the writes

    @Test
    fun everyFieldOfTheProviderReachesTheDatastoreThroughTheScopeOfTheProcess() {
        val backend = GatedDatastoreBackend()
        val store = ContextProviderSettingsStore(backend)
        val model = ProviderViewModel(store, store)
        backend.openTheGate()

        // The fields are changed one after the other, as a user does: every change
        // reaches the datastore before the next one starts.
        ProviderSettingsWrites.launch { model.onTypeSelected(ProviderType.OPENAI_COMPATIBLE) }
        assertTrue(
            "the type must reach the datastore",
            backend.awaitValue(ProviderSettings.Type, "openai_compatible"),
        )

        ProviderSettingsWrites.launch { model.onBaseUrlChanged("http://127.0.0.1:11434") }
        assertTrue(
            "the endpoint must reach the datastore",
            backend.awaitValue(ProviderSettings.BaseUrl, "http://127.0.0.1:11434"),
        )

        ProviderSettingsWrites.launch { model.onApiKeyChanged("a-key") }
        assertTrue(
            "the key must reach the datastore",
            backend.awaitValue(ProviderSettings.ApiKey, "a-key"),
        )

        ProviderSettingsWrites.launch { model.onModelChanged("a-model") }
        assertTrue(
            "the model must reach the datastore",
            backend.awaitValue(ProviderSettings.Model, "a-model"),
        )

        ProviderSettingsWrites.launch { model.onMaxContextTokensChanged(16) }
        assertTrue(
            "the limit of the context must reach the datastore",
            backend.awaitValue(ProviderSettings.MaxContextTokens, 16),
        )

        ProviderSettingsWrites.launch { model.onTimeoutMsChanged(900) }
        assertTrue(
            "the timeout must reach the datastore",
            backend.awaitValue(ProviderSettings.TimeoutMs, 900),
        )

        ProviderSettingsWrites.launch { model.onEnabledChanged(true) }
        assertTrue(
            "the switch of the provider must reach the datastore",
            backend.awaitValue(ProviderSettings.Enabled, true),
        )

        ProviderSettingsWrites.launch { model.onOfflineOnlyChanged(false) }
        assertTrue(
            "the switch of the offline mode must reach the datastore",
            backend.awaitValue(ProviderSettings.OfflineOnly, false),
        )
    }

    @Test
    fun changesThatOverlapDoNotLoseAValue() {
        val backend = GatedDatastoreBackend()
        val store = ContextProviderSettingsStore(backend)
        val model = ProviderViewModel(store, store)

        // The eight changes are launched at the same time, as a fast typist does: the
        // store writes only the values that really changed, so two changes that
        // overlap would lose each other if they were not serialized.
        ProviderSettingsWrites.launch { model.onTypeSelected(ProviderType.OPENAI_COMPATIBLE) }
        ProviderSettingsWrites.launch { model.onBaseUrlChanged("http://127.0.0.1:11434") }
        ProviderSettingsWrites.launch { model.onApiKeyChanged("a-key") }
        ProviderSettingsWrites.launch { model.onModelChanged("a-model") }
        ProviderSettingsWrites.launch { model.onMaxContextTokensChanged(16) }
        ProviderSettingsWrites.launch { model.onTimeoutMsChanged(900) }
        ProviderSettingsWrites.launch { model.onEnabledChanged(true) }
        ProviderSettingsWrites.launch { model.onOfflineOnlyChanged(false) }

        backend.openTheGate()

        assertTrue(
            "every value must reach the datastore, even when the changes overlap",
            backend.awaitValues(
                ProviderSettings.Type to "openai_compatible",
                ProviderSettings.BaseUrl to "http://127.0.0.1:11434",
                ProviderSettings.ApiKey to "a-key",
                ProviderSettings.Model to "a-model",
                ProviderSettings.MaxContextTokens to 16,
                ProviderSettings.TimeoutMs to 900,
                ProviderSettings.Enabled to true,
                ProviderSettings.OfflineOnly to false,
            ),
        )
    }

    @Test
    fun theWriteOfTheProcessScopeIsNotCancelledByTheScopeOfTheScreen() {
        val screenScope = CoroutineScope(Dispatchers.Default + Job())

        // The write of the screen and the write of the process are two different jobs,
        // and both of them wait: the one of the screen dies with the screen, the one of
        // the process does not.
        val screenJob = screenScope.launchProviderWrite { awaitCancellation() }
        val processJob = ProviderSettingsWrites.launch { awaitCancellation() }

        screenScope.cancel()

        assertTrue("the write of the screen must die with the screen", screenJob.isCancelled)
        assertFalse("the write of the process must not die with the screen", processJob.isCancelled)
        assertTrue(processJob.isActive)

        processJob.cancel()
    }

    // --------------------------------------------------------------------- helper

    /**
     * The datastore of the tests: it models the real one.
     *
     * The real datastore answers later, applies the updates one after the other and
     * applies them in the context of the caller: a caller that was cancelled loses the
     * value. The fake does the same.
     */
    private class GatedDatastoreBackend : ProviderSettingsBackend {

        private val values: MutableMap<SettingsKey<*>, Any?> = mutableMapOf()

        /** Every write that really reached the datastore. */
        val writes: MutableList<Pair<SettingsKey<*>, Any?>> = mutableListOf()

        /** How many writes reached the datastore. */
        private val counter = AtomicInteger(0)

        /** The datastore answers only when this gate opens. */
        private val gate = CompletableDeferred<Unit>()

        /** The datastore applies the updates one after the other. */
        private val applyLock = Mutex()

        @Suppress("UNCHECKED_CAST")
        override fun <T> get(key: SettingsKey<T>): T {
            val stored = values[key] ?: return key.default
            return stored as T
        }

        override suspend fun <T> set(key: SettingsKey<T>, value: T) {
            // The datastore answers later: the value is applied when the caller is
            // resumed, not when the call is made.
            gate.await()
            applyLock.withLock {
                // The transformation runs in the context of the caller: a caller that
                // was cancelled never applies it.
                currentCoroutineContext().ensureActive()
                values[key] = value
                writes.add(key to value)
                counter.incrementAndGet()
            }
        }

        /** Opens the gate: the datastore applies the values that it holds. */
        fun openTheGate() {
            gate.complete(Unit)
        }

        /**
         * Waits until the given number of writes reached the datastore.
         *
         * It answers false when they did not arrive in time, so a test that waits for
         * a write that must NOT arrive fails instead of hanging.
         */
        fun awaitWrites(minimum: Int, timeoutMs: Long = 10_000): Boolean {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (counter.get() < minimum) {
                if (System.currentTimeMillis() > deadline) {
                    return false
                }
                Thread.sleep(5)
            }
            return true
        }

        /** Waits until the datastore holds the given value. */
        fun <T> awaitValue(key: SettingsKey<T>, value: T, timeoutMs: Long = 10_000): Boolean =
            awaitValues(key to value, timeoutMs = timeoutMs)

        /**
         * Waits until the datastore holds every given value.
         *
         * The values are waited for, not the number of the writes: a store that writes
         * only the values that changed writes a different number of times according to
         * the order of the changes.
         */
        fun awaitValues(
            vararg expected: Pair<SettingsKey<*>, Any?>,
            timeoutMs: Long = 10_000,
        ): Boolean {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (true) {
                val allThere = expected.all { (key, value) -> get(key) == value }
                if (allThere) {
                    return true
                }
                if (System.currentTimeMillis() > deadline) {
                    return false
                }
                Thread.sleep(5)
            }
        }
    }
}
