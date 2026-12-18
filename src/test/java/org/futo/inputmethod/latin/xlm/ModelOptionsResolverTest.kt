/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.xlm

import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.models.ModelPackage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Tests of the resolution of the model options.
 *
 * The tests run on a plain JVM: the values of the setting, the directory of the
 * built-in models and the registry of the packages are plain objects, the Android
 * framework is not needed.
 */
class ModelOptionsResolverTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var storageRoot: File
    private lateinit var modelDirectory: File
    private val warnings = mutableListOf<String>()
    private var scans = 0

    @Before
    fun setUp() {
        storageRoot = temporaryFolder.newFolder("model-packages")
        modelDirectory = temporaryFolder.newFolder("transformer-models")
        warnings.clear()
        scans = 0
    }

    /** A payload file of a package, inside the storage of the packages. */
    private fun payloadOf(name: String): File =
        File(storageRoot, name).apply { writeBytes(byteArrayOf(1, 2, 3)) }

    /** A file of the built-in model directory. */
    private fun builtInFileOf(name: String): File =
        File(modelDirectory, "$name.gguf").apply { writeBytes(byteArrayOf(4, 5, 6)) }

    private fun packageOf(
        name: String,
        version: Int = 1,
        languages: List<String> = listOf("en"),
        payloadPath: String,
    ): ModelPackage = ModelPackage(
        manifest = ModelPackageManifest(
            name = name,
            version = version,
            url = "https://example.org/models/$name.gguf",
            sha256 = "0".repeat(64),
            size = 1024,
            license = "MIT",
            author = "someone",
            languages = languages,
            features = listOf("base_v1"),
            tokenizer = "SentencePiece",
        ),
        payloadPath = payloadPath,
        installed = true,
    )

    private fun resolve(
        values: Collection<String>,
        packages: List<ModelPackage> = emptyList(),
    ): Map<String, ModelOptionsResolver.ResolvedModel> = ModelOptionsResolver.resolve(
        values = values,
        modelDirectory = modelDirectory,
        storageRoot = storageRoot,
        installedPackages = {
            scans++
            packages
        },
        onWarning = { warnings.add(it) },
    )

    // ------------------------------------------- the three cases of the card

    @Test
    fun skipsAMalformedValueAndKeepsTheOtherValues() {
        val payload = payloadOf("modelB")
        val packages = listOf(packageOf("modelB", payloadPath = payload.absolutePath))

        val resolved = resolve(setOf("en:modelB", "broken-value"), packages)

        assertEquals(1, resolved.size)
        assertEquals(payload.absolutePath, resolved["en"]!!.file.absolutePath)
        assertEquals(1, warnings.size)
        assertTrue(warnings[0].contains("broken-value"))
    }

    @Test
    fun reportsAnUnknownModelWithoutCrashing() {
        val resolved = resolve(setOf("en:unknown-model"))

        assertTrue(resolved.isEmpty())
        assertEquals(1, warnings.size)
        assertTrue(warnings[0].contains("unknown-model"))
        assertTrue(warnings[0].contains("en"))
    }

    @Test
    fun prefersTheInstalledPackageOverTheFileOfTheBuiltInDirectory() {
        val payload = payloadOf("ml4_q6_k-en")
        val builtIn = builtInFileOf("ml4_q6_k-en")
        val packages = listOf(packageOf("ml4_q6_k-en", payloadPath = payload.absolutePath))

        val resolved = resolve(setOf("en:ml4_q6_k-en"), packages)

        assertNotNull(resolved["en"])
        assertEquals(payload.absolutePath, resolved["en"]!!.file.absolutePath)
        assertNotEquals(builtIn.absolutePath, resolved["en"]!!.file.absolutePath)
    }

    // --------------------------------------------------- the order of the values

    @Test
    fun givesTheSameResultWhateverTheOrderOfTheValues() {
        val payloadA = payloadOf("modelA")
        val payloadB = payloadOf("modelB")
        val packages = listOf(
            packageOf("modelA", payloadPath = payloadA.absolutePath),
            packageOf("modelB", payloadPath = payloadB.absolutePath),
        )

        val first = resolve(listOf("en:modelA", "de:modelB"), packages)
        val second = resolve(listOf("de:modelB", "en:modelA"), packages)
        val third = resolve(linkedSetOf("de:modelB", "en:modelA"), packages)

        assertEquals(first, second)
        assertEquals(first, third)
    }

    @Test
    fun theWinnerIsTheLastValueInTheLexicographicOrder() {
        val payloadA = payloadOf("modelA")
        val payloadB = payloadOf("modelB")
        val packages = listOf(
            packageOf("modelA", payloadPath = payloadA.absolutePath),
            packageOf("modelB", payloadPath = payloadB.absolutePath),
        )

        val resolved = resolve(listOf("en:modelB", "en:modelA"), packages)
        assertEquals(payloadB.absolutePath, resolved["en"]!!.file.absolutePath)

        val reversed = resolve(listOf("en:modelA", "en:modelB"), packages)
        assertEquals(payloadB.absolutePath, reversed["en"]!!.file.absolutePath)
    }

    // ------------------------------------------------------ the missing payload

    @Test
    fun fallsBackToTheBuiltInFileWhenThePayloadOfThePackageDisappears() {
        val payload = payloadOf("ml4_q6_k-en")
        val builtIn = builtInFileOf("ml4_q6_k-en")
        val packages = listOf(packageOf("ml4_q6_k-en", payloadPath = payload.absolutePath))
        // The payload disappears between the scan of the registry and the check of the file.
        payload.delete()

        val resolved = resolve(setOf("en:ml4_q6_k-en"), packages)

        assertNotNull(resolved["en"])
        assertEquals(builtIn.absolutePath, resolved["en"]!!.file.absolutePath)
    }

    // -------------------------------------------------------- the scan of the registry

    @Test
    fun scansTheRegistryOnlyOncePerResolution() {
        val payloadA = payloadOf("modelA")
        val payloadB = payloadOf("modelB")
        val packages = listOf(
            packageOf("modelA", payloadPath = payloadA.absolutePath),
            packageOf("modelB", payloadPath = payloadB.absolutePath),
        )

        resolve(listOf("en:modelA", "de:modelB", "fr:modelA"), packages)

        assertEquals(1, scans)
    }

    // ------------------------------- the name of the setting cannot leave the directory

    @Test
    fun refusesANameThatPointsOutsideOfTheModelDirectory() {
        // The file is outside of the model directory, but a name that walks up the
        // tree of the model directory would find it.
        val outside = File(temporaryFolder.root, "outside.gguf")
            .apply { writeBytes(byteArrayOf(7, 8, 9)) }

        val resolved = resolve(setOf("en:../outside"))

        assertTrue(resolved.isEmpty())
        assertEquals(1, warnings.size)
        assertTrue(warnings[0].contains("en"))
        assertFalse(warnings[0].contains(outside.absolutePath))
        assertFalse(warnings[0].contains(outside.name))
        assertFalse(warnings[0].contains(".."))
    }

    @Test
    fun refusesANameWithAPathInItWithoutShowingAPath() {
        val resolved = resolve(setOf("en:../../x"))

        assertTrue(resolved.isEmpty())
        assertEquals(1, warnings.size)
        assertTrue(warnings[0].contains("en"))
        assertFalse(warnings[0].contains(".."))
        assertFalse(warnings[0].contains("/"))
        assertFalse(warnings[0].contains("\\"))
    }

    @Test
    fun resolvesTheFileOfTheBuiltInDirectoryForAnOrdinaryName() {
        val builtIn = builtInFileOf("ml4_q6_k-en")

        val resolved = resolve(setOf("en:ml4_q6_k-en"))

        assertNotNull(resolved["en"])
        assertEquals(builtIn.absolutePath, resolved["en"]!!.file.absolutePath)
        assertEquals("ml4_q6_k-en", resolved["en"]!!.name)
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun resolvesTheInstalledPackageForAnOrdinaryName() {
        val payload = payloadOf("ml4_q6_k-en")
        val packages = listOf(packageOf("ml4_q6_k-en", payloadPath = payload.absolutePath))

        val resolved = resolve(setOf("en:ml4_q6_k-en"), packages)

        assertNotNull(resolved["en"])
        assertEquals(payload.absolutePath, resolved["en"]!!.file.absolutePath)
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun skipsARefusedNameWithoutAffectingTheOtherValues() {
        val builtIn = builtInFileOf("modelB")

        val resolved = resolve(setOf("en:../outside", "de:modelB"))

        assertEquals(1, resolved.size)
        assertEquals(builtIn.absolutePath, resolved["de"]!!.file.absolutePath)
        assertEquals(1, warnings.size)
    }

    @Test
    fun givesTheSameResultWhateverTheOrderOfTheValuesWithARefusedName() {
        val builtIn = builtInFileOf("modelB")

        val first = resolve(listOf("en:../outside", "de:modelB"))
        val second = resolve(listOf("de:modelB", "en:../outside"))

        assertEquals(first, second)
        assertEquals(builtIn.absolutePath, first["de"]!!.file.absolutePath)
    }

    @Test
    fun skipsAMalformedValueAndKeepsTheBuiltInFileOfTheOtherValues() {
        val builtIn = builtInFileOf("modelB")

        val resolved = resolve(setOf("en:modelB", "broken-value"))

        assertEquals(1, resolved.size)
        assertEquals(builtIn.absolutePath, resolved["en"]!!.file.absolutePath)
        assertEquals(1, warnings.size)
        assertTrue(warnings[0].contains("broken-value"))
    }
}
