/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */
package org.futo.inputmethod.constructor

import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.makedict.FormatSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The dictionaries of the delivery.
 *
 * The fork ships the dictionaries of seven languages: the files of the raw resources
 * `java/res/raw/main_<locale>.dict` are the files of the project
 * `platform/packages/inputmethods/LatinIME` of AOSP, under the Apache License, Version 2.0.
 *
 * The loader of the product needs no change to find them: `Dictionaries.getDictionaryIfExists`
 * asks `BundleHelper.obtainSplitAssetFileDescriptor(context, "main_<locale>", locale)`, and that
 * resolves the raw resource BY ITS NAME.
 *
 * The tests below check that every dictionary of the delivery:
 * - is in the tree of the fork and is big enough: the product refuses a resource under
 *   100 bytes (`BundleHelper.findBundledResourceIfExists` returns null for it);
 * - starts with the magic of the product (`FormatSpec.MAGIC_NUMBER`), which the file stores
 *   big endian, the way the native loader reads it;
 * - carries a version the native loader knows: `FormatUtils::getFormatVersion` maps 202, 402
 *   and 403 and returns UNKNOWN_VERSION for everything else, and the version is a big endian
 *   uint16 at the offset 4;
 * - resolves in the built package as a raw resource whose identifier is not zero.
 *
 * The numbers are taken from the product: the test writes neither the magic nor a version
 * a second time.
 */
class DictionariesDeliveryTest {

    private companion object {

        /** The directory of the raw resources of the product. */
        const val RAW_RESOURCES = "java/res/raw"

        /**
         * The smallest size of a resource that the product accepts: the loader refuses
         * anything shorter.
         */
        const val MINIMUM_SIZE = 100

        /** The file that marks the root of the repository. */
        const val PRODUCT_FILE = "java/src/org/futo/inputmethod/latin/makedict/FormatSpec.java"

        /**
         * The dictionaries of the delivery: the name of the file of the tree and the
         * identifier of the raw resource of the built package.
         */
        val DICTIONARIES = listOf(
            "main_de.dict" to R.raw.main_de,
            "main_en.dict" to R.raw.main_en,
            "main_es.dict" to R.raw.main_es,
            "main_fr.dict" to R.raw.main_fr,
            "main_it.dict" to R.raw.main_it,
            "main_pt_br.dict" to R.raw.main_pt_br,
            "main_ru.dict" to R.raw.main_ru,
        )

        /**
         * The versions the native loader knows: the ones `FormatUtils::getFormatVersion`
         * maps to a known version.
         */
        val KNOWN_VERSIONS = setOf(
            FormatSpec.VERSION202,
            FormatSpec.VERSION402,
            FormatSpec.VERSION403,
        )

        /** The number of the bytes of the header that the tests read. */
        const val HEADER_BYTES = 6
    }

    /**
     * The root of the repository, the one the sources of the product live in.
     */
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

    /**
     * The file of a dictionary of the delivery, in the tree of the fork.
     */
    private fun fileOf(name: String): File = File(repoRoot(), "$RAW_RESOURCES/$name")

    /**
     * The first bytes of a dictionary of the delivery, the header of the file.
     */
    private fun headerOf(name: String): ByteArray {
        val file = fileOf(name)
        assertTrue("the dictionary $name is not in the tree of the fork", file.isFile)
        val head = ByteArray(HEADER_BYTES)
        val read = file.inputStream().use { stream -> stream.read(head) }
        assertTrue("the dictionary $name is too short to hold a header", read == HEADER_BYTES)
        return head
    }

    /**
     * The magic of the product, the way the file stores it: big endian.
     */
    private fun magicOfTheProduct(): ByteArray {
        val magic = FormatSpec.MAGIC_NUMBER
        return byteArrayOf(
            (magic ushr 24).toByte(),
            (magic ushr 16).toByte(),
            (magic ushr 8).toByte(),
            magic.toByte(),
        )
    }

    /**
     * The version of the file, the way the native loader reads it: a big endian uint16
     * at the offset 4.
     */
    private fun versionOf(header: ByteArray): Int =
        ((header[4].toInt() and 0xFF) shl 8) or (header[5].toInt() and 0xFF)

    /**
     * Every dictionary of the delivery is in the tree of the fork and is big enough: the
     * product refuses a raw resource under 100 bytes.
     */
    @Test
    fun everyDictionaryOfTheDeliveryIsInTheTreeAndIsBigEnough() {
        for ((name, resource) in DICTIONARIES) {
            val file = fileOf(name)
            assertTrue("the dictionary $name is not in the tree of the fork", file.isFile)
            assertTrue(
                "the dictionary $name is smaller than $MINIMUM_SIZE bytes: " + file.length(),
                file.length() >= MINIMUM_SIZE,
            )
            assertTrue(
                "the raw resource of the dictionary $name does not resolve in the package: "
                    + resource,
                resource != 0,
            )
        }
    }

    /**
     * Every dictionary of the delivery starts with the magic of the product.
     */
    @Test
    fun everyDictionaryOfTheDeliveryCarriesTheMagicOfTheProduct() {
        val magic = magicOfTheProduct()
        for ((name, _) in DICTIONARIES) {
            val header = headerOf(name)
            assertTrue(
                "the dictionary $name does not start with the magic of the product",
                header.copyOfRange(0, 4).contentEquals(magic),
            )
        }
    }

    /**
     * Every dictionary of the delivery carries a version the native loader knows.
     */
    @Test
    fun everyDictionaryOfTheDeliveryCarriesAVersionTheLoaderKnows() {
        for ((name, _) in DICTIONARIES) {
            val header = headerOf(name)
            val version = versionOf(header)
            assertTrue(
                "the dictionary $name carries the version $version, which the native loader "
                    + "does not know",
                KNOWN_VERSIONS.contains(version),
            )
        }
    }

    /**
     * The fork ships no other dictionary: the delivery of the seven languages is the whole
     * of the dictionaries of the tree.
     */
    @Test
    fun theForkShipsNoOtherDictionary() {
        val directory = File(repoRoot(), RAW_RESOURCES)
        val files = directory.listFiles()
            ?: throw AssertionError("the directory $RAW_RESOURCES cannot be read")
        val shipped = files
            .filter { file -> file.isFile && file.name.startsWith("main_") && file.name.endsWith(".dict") }
            .map { file -> file.name }
            .sorted()

        assertEquals(
            "the fork ships dictionaries that the delivery does not name",
            DICTIONARIES.map { pair -> pair.first }.sorted(),
            shipped,
        )
    }
}
