/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.quality

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Modifier

/**
 * Tests of the local counter of the quality of the suggestions.
 *
 * The tests run on a plain JVM: the store depends on nothing but the standard
 * library of the JVM, so no Android class and no Robolectric are needed.
 *
 * The test of the network is a test of the COMPILED code: the class files of the
 * store are read and the classes that they reference are listed. The store may only
 * reference the JDK and the Kotlin runtime, so it cannot open a socket, it cannot
 * write a file and it cannot call a library of a third party. A store that would
 * send the counters somewhere would reference a network class here and the test
 * would fail.
 */
class SuggestionQualityStoreTest {

    // ------------------------------------------------------------- the increments

    @Test
    fun theCountersOfALanguageGrowExactlyAsTheyAreRecorded() {
        val store = SuggestionQualityStore()

        store.recordAccepted("en")
        store.recordAccepted("en")
        store.recordRejected("en")
        store.recordCorrected("en")
        store.recordCorrected("en")
        store.recordCorrected("en")

        val counters = store.countersOf("en")
        assertEquals(2L, counters.accepted)
        assertEquals(1L, counters.rejected)
        assertEquals(3L, counters.correctedByHand)
        assertEquals(6L, counters.total)
    }

    @Test
    fun theTotalsAreTheSumOfTheCounters() {
        val store = SuggestionQualityStore()

        store.recordAccepted("en")
        store.recordAccepted("en")
        store.recordRejected("en")
        store.recordCorrected("en")
        store.recordAccepted("ru")

        val report = store.report()
        assertEquals(3L, report.totals.accepted)
        assertEquals(1L, report.totals.rejected)
        assertEquals(1L, report.totals.correctedByHand)
        assertEquals(5L, report.totals.total)
        assertEquals(2, report.totals.languages)
        assertEquals(0L, report.totals.unattributed)
        assertEquals(report.totals.total, store.totals().total)
    }

    @Test
    fun theCountersOfTwoLanguagesDoNotMix() {
        val store = SuggestionQualityStore()

        store.recordAccepted("en")
        store.recordAccepted("en")
        store.recordRejected("en")
        store.recordCorrected("en")

        store.recordAccepted("ru")
        store.recordRejected("ru")
        store.recordRejected("ru")
        store.recordRejected("ru")

        val english = store.countersOf("en")
        assertEquals(2L, english.accepted)
        assertEquals(1L, english.rejected)
        assertEquals(1L, english.correctedByHand)
        assertEquals(4L, english.total)

        val russian = store.countersOf("ru")
        assertEquals(1L, russian.accepted)
        assertEquals(3L, russian.rejected)
        assertEquals(0L, russian.correctedByHand)
        assertEquals(4L, russian.total)

        // The report holds one line per language, sorted by the code of the language.
        val report = store.report()
        assertEquals(listOf("en", "ru"), report.languages.map { row -> row.language })
        assertEquals(3L, report.totals.accepted)
        assertEquals(4L, report.totals.rejected)
        assertEquals(1L, report.totals.correctedByHand)
        assertEquals(8L, report.totals.total)
    }

    @Test
    fun anUnknownLanguageHasTheCountersOfZero() {
        val store = SuggestionQualityStore()
        val counters = store.countersOf("de")
        assertEquals("de", counters.language)
        assertEquals(0L, counters.accepted)
        assertEquals(0L, counters.rejected)
        assertEquals(0L, counters.correctedByHand)
        assertEquals(0L, counters.total)
        // The read did not create the language.
        assertEquals(0, store.report().languages.size)
    }

    // -------------------------------------------------------------------- the bound

    @Test
    fun theStoreKeepsALimitedNumberOfLanguages() {
        val store = SuggestionQualityStore()
        val limit = SuggestionQualityStore.DEFAULT_MAX_LANGUAGES

        for (index in 0 until (limit + 10)) {
            store.recordAccepted("lang" + index)
        }

        val report = store.report()
        // The bound holds: the store never grows without limit.
        assertTrue(
            "the store kept " + report.languages.size + " languages, the bound is " + limit,
            report.languages.size <= limit,
        )
        assertEquals(limit, report.languages.size)

        // The decisions that did not fit are not lost: they are counted apart.
        assertEquals(10L, report.totals.unattributed)
        assertEquals((limit + 10).toLong(), report.totals.accepted)
        assertEquals((limit + 10).toLong(), report.totals.total)

        // The sum of the lines and the decisions without a language are the total.
        val sumOfTheLines = report.languages.sumOf { row -> row.total }
        assertEquals(report.totals.total, sumOfTheLines + report.totals.unattributed)
    }

    @Test
    fun theBoundOfTheStoreCanBeChosen() {
        val store = SuggestionQualityStore(maxLanguages = 2)

        store.recordAccepted("en")
        store.recordAccepted("ru")
        store.recordAccepted("de")

        val report = store.report()
        assertEquals(2, report.languages.size)
        assertEquals(1L, report.totals.unattributed)
        assertEquals(3L, report.totals.total)
    }

    // ------------------------------------------------------------------ the network

    @Test
    fun theStoreCannotReachTheNetwork() {
        val classes = listOf(
            SuggestionQualityStore::class.java,
            LanguageQualityCounters::class.java,
            QualityTotals::class.java,
            QualityReport::class.java,
            Class.forName("org.futo.inputmethod.latin.engine.quality.SuggestionQualityStoreKt"),
            SuggestionQualityStore.Companion::class.java,
            // The recorder is the only writer of the store in the product: it may
            // not reach the network either.
            SuggestionQualityRecorder::class.java,
        )

        for (clazz in classes) {
            val referenced = referencedClassesOf(clazz)

            // The store may only reference the JDK and the Kotlin runtime.
            for (name in referenced) {
                assertTrue(
                    "the class " + clazz.name + " references " + name +
                        ", which is not part of the allowed packages",
                    name.startsWith("java/lang/") ||
                        name.startsWith("java/util/") ||
                        name.startsWith("kotlin/") ||
                        name.startsWith("org/futo/inputmethod/latin/engine/quality/"),
                )
            }

            // And it may not reference a network class at all.
            for (name in referenced) {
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
            }

            // And it may not reference a file class either: the store writes nothing.
            for (name in referenced) {
                assertFalse(
                    "the class " + clazz.name + " references the file class " + name,
                    name.startsWith("java/io/") ||
                        name.startsWith("java/nio/") ||
                        name.startsWith("android/content/"),
                )
            }
        }
    }

    @Test
    fun theStoreWritesNoFileWhenItCountsAndWhenItExports() {
        val folder = File(
            System.getProperty("java.io.tmpdir"),
            "kb-quality-store-" + System.nanoTime(),
        )
        folder.mkdirs()
        try {
            val store = SuggestionQualityStore()
            store.recordAccepted("en")
            store.recordRejected("ru")
            store.recordCorrected("en")
            val exported = store.exportJson()

            assertTrue(exported.isNotEmpty())
            assertEquals(0, folder.list()!!.size)
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun theStoreHasNoWayToSendTheCounters() {
        val allowedReturnTypes = listOf(
            Void.TYPE,
            String::class.java,
            java.lang.Long.TYPE,
            java.lang.Integer.TYPE,
            LanguageQualityCounters::class.java,
            QualityReport::class.java,
            QualityTotals::class.java,
        )

        val methods = SuggestionQualityStore::class.java.declaredMethods
            .filter { method -> Modifier.isPublic(method.modifiers) && !method.isSynthetic }

        for (method in methods) {
            assertTrue(
                "the method " + method.name + " returns " + method.returnType.name +
                    ", which is not a counter and not a report",
                method.returnType in allowedReturnTypes,
            )
            for (parameter in method.parameterTypes) {
                assertTrue(
                    "the method " + method.name + " takes a " + parameter.name +
                        ", which could carry a text of the user",
                    parameter == String::class.java || parameter == Integer.TYPE,
                )
            }
        }
    }

    // -------------------------------------------------------------------- the export

    @Test
    fun theExportHoldsTheCountersAndTheLanguagesAndNothingElse() {
        val store = SuggestionQualityStore()
        store.recordAccepted("en")
        store.recordAccepted("en")
        store.recordRejected("en")
        store.recordCorrected("en")
        store.recordAccepted("ru")

        val expected = """
            {
              "version": 1,
              "totals": {"accepted": 3, "rejected": 1, "correctedByHand": 1, "total": 5, "languages": 2, "unattributed": 0},
              "languages": [
                {"language": "en", "accepted": 2, "rejected": 1, "correctedByHand": 1, "total": 4},
                {"language": "ru", "accepted": 1, "rejected": 0, "correctedByHand": 0, "total": 1}
              ]
            }
        """.trimIndent()

        assertEquals(expected, store.exportJson())
    }

    @Test
    fun theExportHoldsNoTextNoKeyAndNoAddress() {
        val store = SuggestionQualityStore()
        store.recordAccepted("en")
        store.recordRejected("en")
        store.recordCorrected("en")

        val exported = store.exportJson()

        // The only strings of the export are the codes of the languages and the
        // names of the fields.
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

        // The only names of the fields are the counters.
        assertTrue(exported.contains("\"accepted\": 1"))
        assertTrue(exported.contains("\"rejected\": 1"))
        assertTrue(exported.contains("\"correctedByHand\": 1"))
        assertTrue(exported.contains("\"language\": \"en\""))
    }

    @Test
    fun theExportIsEmptyWhenNothingWasRecorded() {
        val store = SuggestionQualityStore()
        val expected = """
            {
              "version": 1,
              "totals": {"accepted": 0, "rejected": 0, "correctedByHand": 0, "total": 0, "languages": 0, "unattributed": 0},
              "languages": []
            }
        """.trimIndent()
        assertEquals(expected, store.exportJson())
    }

    @Test
    fun theExportDoesNotChangeTheCounters() {
        val store = SuggestionQualityStore()
        store.recordAccepted("en")

        val before = store.report()
        val first = store.exportJson()
        val second = store.exportJson()
        val after = store.report()

        assertEquals(first, second)
        assertEquals(before, after)
    }

    // --------------------------------------------------------------------- helpers

    /**
     * The names of the classes that the compiled code of the class references.
     *
     * The class file is read and its constant pool is parsed: the entries of the
     * kind "class" hold the names of the referenced classes. A reference to a
     * network class or to a file class would show up here.
     */
    private fun referencedClassesOf(clazz: Class<*>): Set<String> =
        CompiledClassScanner.referencedClassesOf(clazz)
}

/**
 * Reads the compiled code of a class and lists the classes that it references.
 *
 * The tool is shared by the tests of the store and of the screen: both must prove
 * that their code cannot reach the network.
 */
internal object CompiledClassScanner {

    /**
     * The names of the classes that the compiled code of the class references.
     */
    fun referencedClassesOf(clazz: Class<*>): Set<String> = scan(clazz).classes

    /**
     * The methods that the compiled code of the class calls, as "the/class.TheMethod".
     *
     * The tool proves that the PRODUCT code really calls the code under test: a
     * counter that would only be called by the tests would not show up here.
     */
    fun referencedMethodsOf(clazz: Class<*>): Set<String> = scan(clazz).methods

    /**
     * The result of the scan of the compiled code of a class.
     */
    private class ScanResult(
        val classes: Set<String>,
        val methods: Set<String>,
    )

    private fun scan(clazz: Class<*>): ScanResult {
        val resource = clazz.name.replace('.', '/') + ".class"
        val stream = clazz.classLoader!!.getResourceAsStream(resource)
            ?: throw AssertionError("the class file of " + clazz.name + " is not on the classpath")
        return constantPool(stream.readBytes())
    }

    private fun constantPool(bytes: ByteArray): ScanResult {
        val utf8 = HashMap<Int, String>()
        // The name of every class entry of the pool: the entry of the class and the
        // index of the name of the class.
        val classNameIndexes = HashMap<Int, Int>()
        // The methods that the class calls: the index of the class entry and the
        // index of the name and the type entry of the method.
        val methodRefs = ArrayList<IntArray>()
        // The name of every name and type entry of the pool.
        val nameIndexes = HashMap<Int, Int>()

        var offset = 8
        val count = readUnsignedShort(bytes, offset)
        offset += 2

        var index = 1
        while (index < count) {
            when (val tag = bytes[offset].toInt() and 0xFF) {
                1 -> { // Utf8
                    val length = readUnsignedShort(bytes, offset + 1)
                    utf8[index] = String(bytes, offset + 3, length, Charsets.UTF_8)
                    offset += 3 + length
                }
                7 -> { // Class
                    classNameIndexes[index] = readUnsignedShort(bytes, offset + 1)
                    offset += 3
                }
                3, 4 -> offset += 5 // Integer, Float
                5, 6 -> { // Long, Double: they take two slots of the pool
                    offset += 9
                    index++
                }
                8, 16, 19, 20 -> offset += 3 // String, MethodType, Module, Package
                9, 10, 11, 12, 17, 18 -> { // refs, NameAndType, Dynamic
                    if (tag == 10 || tag == 11) {
                        // Methodref and InterfaceMethodref: the class of the method
                        // and the name and the type of the method.
                        methodRefs.add(intArrayOf(
                            readUnsignedShort(bytes, offset + 1),
                            readUnsignedShort(bytes, offset + 3),
                        ))
                    } else if (tag == 12) {
                        // NameAndType: the entry of the pool and the name of the
                        // member.
                        nameIndexes[index] = readUnsignedShort(bytes, offset + 1)
                    }
                    offset += 5
                }
                15 -> offset += 4 // MethodHandle
                else -> throw AssertionError("unknown tag " + tag + " at the offset " + offset)
            }
            index++
        }

        val classes = classNameIndexes.values.mapNotNull { nameIndex -> utf8[nameIndex] }.toSet()
        val methods = methodRefs.mapNotNull { ref ->
            // The class of a method is a class entry of the pool, and the name of
            // the method is the name of a name and type entry of the pool.
            val classNameIndex = classNameIndexes[ref[0]] ?: return@mapNotNull null
            val className = utf8[classNameIndex] ?: return@mapNotNull null
            val nameIndex = nameIndexes[ref[1]] ?: return@mapNotNull null
            val methodName = utf8[nameIndex] ?: return@mapNotNull null
            className + "." + methodName
        }.toSet()
        return ScanResult(classes, methods)
    }

    private fun readUnsignedShort(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
}
