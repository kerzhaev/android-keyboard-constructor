/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.quality

import org.futo.inputmethod.latin.engine.quality.CompiledClassScanner
import org.futo.inputmethod.latin.engine.quality.QualityReport
import org.futo.inputmethod.latin.engine.quality.SuggestionQualityStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests of the screen of the statistics of the quality of the suggestions.
 *
 * The tests run on a plain JVM: the screen takes its counters through the injected
 * source, so the test gives it a fake source and no Android class and no
 * Robolectric are needed.
 */
class QualityScreenTest {

    /**
     * A source that counts how many times the screen asks for the counters and how
     * many times it asks for the export.
     */
    private class FakeSource(
        val store: SuggestionQualityStore = SuggestionQualityStore(),
    ) : QualityStatisticsSource {

        var reportCalls = 0
        var exportCalls = 0

        override fun report(): QualityReport {
            reportCalls++
            return store.report()
        }

        override fun exportJson(): String {
            exportCalls++
            return store.exportJson()
        }
    }

    @Test
    fun theScreenShowsTheThreeCountersAndTheTotalsOfEveryLanguage() {
        val store = SuggestionQualityStore()
        store.recordAccepted("en")
        store.recordAccepted("en")
        store.recordRejected("en")
        store.recordCorrected("en")
        store.recordAccepted("ru")

        val model = QualityScreenModel(FakeSource(store))
        val state = model.state()

        assertEquals(2, state.rows.size)
        assertEquals("en", state.rows[0].language)
        assertEquals(2L, state.rows[0].accepted)
        assertEquals(1L, state.rows[0].rejected)
        assertEquals(1L, state.rows[0].correctedByHand)
        assertEquals(4L, state.rows[0].total)
        assertEquals("ru", state.rows[1].language)
        assertEquals(1L, state.rows[1].accepted)

        // The totals of the screen are the totals of the store.
        assertEquals(3L, state.accepted)
        assertEquals(1L, state.rejected)
        assertEquals(1L, state.correctedByHand)
        assertEquals(5L, state.total)
        assertEquals(0L, state.unattributed)
    }

    @Test
    fun theExportIsNotProducedUntilTheUserAsksForIt() {
        val store = SuggestionQualityStore()
        store.recordAccepted("en")
        val source = FakeSource(store)
        val model = QualityScreenModel(source)

        // The state of the screen asks for the counters, and for nothing else.
        val state = model.state()
        assertEquals(1, source.reportCalls)
        assertEquals(0, source.exportCalls)
        assertNull(state.exported)

        // The export appears only when the user asks for it.
        val exported = model.export()
        assertEquals(2, source.reportCalls)
        assertEquals(1, source.exportCalls)
        assertNotNull(exported.exported)
        assertTrue(exported.exported!!.isNotEmpty())

        // The counters of the screen did not change.
        assertEquals(1L, exported.accepted)
        assertEquals(0L, exported.rejected)
    }

    @Test
    fun theExportOfTheScreenHoldsTheCountersAndTheLanguagesOnly() {
        val store = SuggestionQualityStore()
        store.recordAccepted("en")
        store.recordRejected("en")
        store.recordCorrected("en")

        val model = QualityScreenModel(FakeSource(store))
        val exported = model.export().exported!!

        val expected = """
            {
              "version": 1,
              "totals": {"accepted": 1, "rejected": 1, "correctedByHand": 1, "total": 3, "languages": 1, "unattributed": 0},
              "languages": [
                {"language": "en", "accepted": 1, "rejected": 1, "correctedByHand": 1, "total": 3}
              ]
            }
        """.trimIndent()

        assertEquals(expected, exported)

        // The export holds no address, no key and no text of the user.
        val forbidden = listOf(
            "http", "://", "@", "api", "key", "url", "host", "port", "token",
            "text", "word", "suggestion", "mail", "phone", "user",
        )
        for (needle in forbidden) {
            assertFalse(
                "the export holds the forbidden text " + needle,
                exported.contains(needle, ignoreCase = true),
            )
        }
    }

    @Test
    fun theScreenCannotReachTheNetwork() {
        // The classes of the screen that hold its logic: they may only reference the
        // JDK, the Kotlin runtime, the store of the counters and their own package.
        val pureClasses = listOf(
            QualityScreenModel::class.java,
            QualityScreenState::class.java,
            QualityLanguageRow::class.java,
            QualityStatisticsSource::class.java,
            StoreQualityStatisticsSource::class.java,
        )

        for (clazz in pureClasses) {
            val referenced = CompiledClassScanner.referencedClassesOf(clazz)
            for (name in referenced) {
                assertTrue(
                    "the class " + clazz.name + " references " + name +
                        ", which is not part of the allowed packages",
                    name.startsWith("java/lang/") ||
                        name.startsWith("java/util/") ||
                        name.startsWith("kotlin/") ||
                        name.startsWith("org/futo/inputmethod/latin/engine/quality/") ||
                        name.startsWith("org/futo/inputmethod/latin/uix/settings/pages/quality/"),
                )
                assertFalse(
                    "the class " + clazz.name + " references the network class " + name,
                    name.startsWith("java/net/") ||
                        name.startsWith("javax/net/") ||
                        name.startsWith("sun/net/") ||
                        name.startsWith("okhttp3/") ||
                        name.startsWith("retrofit2/") ||
                        name.startsWith("org/apache/http/") ||
                        name.startsWith("android/net/") ||
                        name.startsWith("android/webkit/"),
                )
                assertFalse(
                    "the class " + clazz.name + " references the file class " + name,
                    name.startsWith("java/io/") ||
                        name.startsWith("java/nio/") ||
                        name.startsWith("android/content/"),
                )
            }
        }

        // The composable of the screen fetches nothing either.
        val composable = Class.forName(
            "org.futo.inputmethod.latin.uix.settings.pages.quality.QualityScreenKt"
        )
        for (name in CompiledClassScanner.referencedClassesOf(composable)) {
            assertFalse(
                "the screen references the network class " + name,
                name.startsWith("java/net/") ||
                    name.startsWith("javax/net/") ||
                    name.startsWith("sun/net/") ||
                    name.startsWith("okhttp3/") ||
                    name.startsWith("retrofit2/") ||
                    name.startsWith("org/apache/http/") ||
                    name.startsWith("android/net/") ||
                    name.startsWith("android/webkit/"),
            )
        }
    }
}
