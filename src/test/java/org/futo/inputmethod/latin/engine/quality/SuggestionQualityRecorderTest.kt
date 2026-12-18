/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.quality

import org.futo.inputmethod.latin.engine.EngineWiring
import org.futo.inputmethod.latin.inputlogic.InputLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests of the recorder of the quality of the suggestions.
 *
 * The recorder is the bridge between the input logic of the keyboard and the
 * store: it takes the decisions of the user and it feeds the counters of the
 * language of the request. The tests run on a plain JVM: the recorder depends
 * on nothing but the standard library of the JVM and the store, so no Android
 * class and no Robolectric are needed.
 *
 * The last test proves that the counters are fed by the REAL flow of the
 * keyboard: the compiled code of the input logic calls the three methods of
 * the recorder, so the store is not a dead class that only the tests use.
 */
class SuggestionQualityRecorderTest {

    /**
     * A recorder with a store of its own: the test never touches the counters of
     * the application.
     */
    private fun recorder(store: SuggestionQualityStore): SuggestionQualityRecorder =
        SuggestionQualityRecorder(store)

    @Test
    fun anAcceptedSuggestionIncreasesTheCounterOfAcceptedOfItsLanguage() {
        val store = SuggestionQualityStore()
        val recorder = recorder(store)

        recorder.recordAccepted("en")

        val counters = store.countersOf("en")
        assertEquals(1L, counters.accepted)
        assertEquals(0L, counters.rejected)
        assertEquals(0L, counters.correctedByHand)
        assertEquals(1L, counters.total)
    }

    @Test
    fun aWordThatWasNotASuggestionIncreasesTheCounterOfRejected() {
        val store = SuggestionQualityStore()
        val recorder = recorder(store)

        // The user typed "helo" and the keyboard offered "hello" and "helmet": the
        // word of the user was not one of the words that were offered.
        recorder.recordRejectedIfNotOffered("en", "helo", listOf("hello", "helmet"))

        val counters = store.countersOf("en")
        assertEquals(0L, counters.accepted)
        assertEquals(1L, counters.rejected)
        assertEquals(0L, counters.correctedByHand)
    }

    @Test
    fun aWordThatTheUserChangedAfterTheCorrectionOfTheKeyboardIncreasesTheCounterOfCorrected() {
        val store = SuggestionQualityStore()
        val recorder = recorder(store)

        // The keyboard corrected the word of the user and the user undid the
        // correction by hand.
        recorder.recordCorrected("en")

        val counters = store.countersOf("en")
        assertEquals(0L, counters.accepted)
        assertEquals(0L, counters.rejected)
        assertEquals(1L, counters.correctedByHand)
    }

    @Test
    fun aFlowThatProducesNoSuggestionCountsNothing() {
        val store = SuggestionQualityStore()
        val recorder = recorder(store)

        // The keyboard offered nothing: there is no suggestion to refuse.
        recorder.recordRejectedIfNotOffered("en", "helo", emptyList())

        // The word of the user was one of the words that the keyboard offered: he
        // refused nothing.
        recorder.recordRejectedIfNotOffered("en", "hello", listOf("hello", "helmet"))

        assertEquals(0L, store.totals().total)
        assertEquals(0, store.report().languages.size)
    }

    @Test
    fun theWordThatTheKeyboardOfferedIsNotARefusalEvenWhenItIsCapitalized() {
        val store = SuggestionQualityStore()
        val recorder = recorder(store)

        // The keyboard capitalizes the words that it offers: the word of the user
        // is the same word.
        recorder.recordRejectedIfNotOffered("en", "hello", listOf("Hello", "Help"))

        assertEquals(0L, store.totals().total)
    }

    @Test
    fun theStoreOfTheProcessIsTheStoreThatTheScreenOfTheStatisticsReads() {
        // The wiring publishes the store of the process: the input logic records
        // into it and the screen of the statistics reads it.
        assertSame(SuggestionQualityStore.instance, EngineWiring.qualityStore())
    }

    @Test
    fun theLanguageOfTheCounterIsTheLocaleOfTheSuggestionAndTheLanguagesAreIndependent() {
        val store = SuggestionQualityStore()
        val recorder = recorder(store)

        recorder.recordAccepted("en")
        recorder.recordAccepted("en")
        recorder.recordRejectedIfNotOffered("ru", "привет", listOf("приветик"))
        recorder.recordCorrected("ru")

        val english = store.countersOf("en")
        assertEquals(2L, english.accepted)
        assertEquals(0L, english.rejected)
        assertEquals(0L, english.correctedByHand)

        val russian = store.countersOf("ru")
        assertEquals(0L, russian.accepted)
        assertEquals(1L, russian.rejected)
        assertEquals(1L, russian.correctedByHand)

        // The counters of the two languages do not mix.
        assertEquals(4L, store.totals().total)
        assertEquals(2, store.report().languages.size)
        assertEquals(listOf("en", "ru"), store.report().languages.map { row -> row.language })
    }

    @Test
    fun theRecorderNeverReachesTheUserWhenTheStoreIsNotReachable() {
        // The recorder that counts nothing: the keyboard works exactly the same
        // and nothing is counted.
        val recorder = SuggestionQualityRecorder.disabled()

        recorder.recordAccepted("en")
        recorder.recordRejected("en")
        recorder.recordCorrected("en")
        recorder.recordRejectedIfNotOffered("en", "helo", listOf("hello"))
    }

    @Test
    fun theInputLogicOfTheKeyboardFeedsTheThreeCounters() {
        val referenced = CompiledClassScanner.referencedMethodsOf(InputLogic::class.java)
        val recorder = "org/futo/inputmethod/latin/engine/quality/SuggestionQualityRecorder"

        assertTrue(
            "the input logic of the keyboard does not count the accepted suggestions",
            referenced.contains(recorder + ".recordAccepted"),
        )
        assertTrue(
            "the input logic of the keyboard does not count the refused suggestions",
            referenced.contains(recorder + ".recordRejectedIfNotOffered"),
        )
        assertTrue(
            "the input logic of the keyboard does not count the corrections by hand",
            referenced.contains(recorder + ".recordCorrected"),
        )
    }
}
