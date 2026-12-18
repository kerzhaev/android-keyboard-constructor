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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Tests of the link between the installed model packages and the model option setting.
 *
 * The tests run on a plain JVM: the packages are built in memory and the payload files
 * live in a temporary directory.
 */
class InstalledModelResolverTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var storageRoot: File
    private lateinit var payload: File

    @Before
    fun setUp() {
        storageRoot = temporaryFolder.newFolder("model-packages")
        payload = File(storageRoot, "ml4_q6_k-en.gguf")
        payload.writeBytes(byteArrayOf(1, 2, 3))
    }

    private fun packageOf(
        name: String = "ml4_q6_k-en",
        version: Int = 1,
        languages: List<String> = listOf("en"),
        installed: Boolean = true,
        payloadPath: String = payload.absolutePath,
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
        installed = installed,
    )

    private fun resolverOf(vararg packages: ModelPackage) =
        InstalledModelResolver(storageRoot, packages.toList())

    // ------------------------------------------------------- the setting value

    @Test
    fun parsesAValidModelOption() {
        val option = InstalledModelResolver.parse("en:ml4_q6_k-en")
        assertEquals("en", option.language)
        assertEquals("ml4_q6_k-en", option.modelName)
    }

    @Test
    fun formatsAModelOption() {
        assertEquals("en:ml4_q6_k-en", InstalledModelResolver.format("en", "ml4_q6_k-en"))
    }

    @Test
    fun rejectsAnOptionWithoutSeparator() {
        try {
            InstalledModelResolver.parse("ml4_q6_k-en")
            fail("an option without a separator must be rejected")
        } catch (e: ModelOptionFormatException) {
            assertTrue(e.message!!.contains("ml4_q6_k-en"))
            assertTrue(e.message!!.contains("<language>:<modelName>"))
        }
    }

    @Test
    fun rejectsAnOptionWithAnEmptyLanguage() {
        try {
            InstalledModelResolver.parse(":ml4_q6_k-en")
            fail("an option without a language must be rejected")
        } catch (e: ModelOptionFormatException) {
            assertTrue(e.message!!.contains("language"))
        }
    }

    @Test
    fun rejectsAnOptionWithAnEmptyModelName() {
        try {
            InstalledModelResolver.parse("en:")
            fail("an option without a model name must be rejected")
        } catch (e: ModelOptionFormatException) {
            assertTrue(e.message!!.contains("model name"))
        }
    }

    @Test
    fun rejectsAnEmptyLanguageWhenFormatting() {
        try {
            InstalledModelResolver.format("  ", "ml4_q6_k-en")
            fail("an empty language must be rejected")
        } catch (e: ModelOptionFormatException) {
            assertTrue(e.message!!.contains("language"))
        }
    }

    @Test
    fun rejectsAnEmptyModelNameWhenFormatting() {
        try {
            InstalledModelResolver.format("en", "  ")
            fail("an empty model name must be rejected")
        } catch (e: ModelOptionFormatException) {
            assertTrue(e.message!!.contains("model name"))
        }
    }

    @Test
    fun aFormattedValueIsParsedBackWithoutLoss() {
        val value = InstalledModelResolver.format("en", "ml4_q6_k-en")
        val option = InstalledModelResolver.parse(value)
        assertEquals("en", option.language)
        assertEquals("ml4_q6_k-en", option.modelName)
        assertEquals(value, option.toSettingValue())
    }

    @Test
    fun buildsTheActivationValueFromTheManifestName() {
        val pkg = packageOf("ml4_q6_k-en", version = 3)
        val resolver = resolverOf(pkg)

        val value = resolver.activationValue(pkg, "en")

        assertEquals("en:ml4_q6_k-en", value)
        assertEquals("en:ml4_q6_k-en", resolver.optionValue("en", pkg.manifest.name))
        val parsed = InstalledModelResolver.parse(value)
        assertEquals("en", parsed.language)
        assertEquals("ml4_q6_k-en", parsed.modelName)
    }

    // -------------------------------------------------------- the model lookup

    @Test
    fun resolvesTheInstalledPayloadFile() {
        val resolver = resolverOf(packageOf("ml4_q6_k-en"))

        val file = resolver.resolve("en", "ml4_q6_k-en")

        assertEquals(payload.absolutePath, file.absolutePath)
    }

    @Test
    fun resolvesFromASettingValue() {
        val resolver = resolverOf(packageOf("ml4_q6_k-en"))

        val file = resolver.resolve("en:ml4_q6_k-en")

        assertEquals(payload.absolutePath, file.absolutePath)
    }

    @Test
    fun failsOnAnUnknownModel() {
        val resolver = resolverOf(packageOf("ml4_q6_k-en"))
        try {
            resolver.resolve("en", "unknown-model")
            fail("an unknown model must be reported")
        } catch (e: ModelNotInstalledException) {
            assertTrue(e.message!!.contains("unknown-model"))
            assertTrue(e.message!!.contains("not installed"))
        }
    }

    @Test
    fun failsWhenThePayloadFileIsMissing() {
        val missing = File(storageRoot, "missing.gguf")
        val resolver = resolverOf(packageOf("ml4_q6_k-en", payloadPath = missing.absolutePath))
        try {
            resolver.resolve("en", "ml4_q6_k-en")
            fail("a missing payload must be reported")
        } catch (e: ModelPayloadMissingException) {
            assertTrue(e.message!!.contains("missing.gguf"))
        }
    }

    @Test
    fun failsOnAPackageThatIsNotInstalled() {
        val resolver = resolverOf(packageOf("ml4_q6_k-en", installed = false))
        try {
            resolver.resolve("en", "ml4_q6_k-en")
            fail("a package that is not installed must be reported")
        } catch (e: ModelNotInstalledException) {
            assertTrue(e.message!!.contains("ml4_q6_k-en"))
        }
    }

    @Test
    fun failsWhenTheModelDoesNotSupportTheLanguage() {
        val resolver = resolverOf(packageOf("ml4_q6_k-en", languages = listOf("de")))
        try {
            resolver.resolve("en", "ml4_q6_k-en")
            fail("a model of another language must be reported")
        } catch (e: ModelNotInstalledException) {
            assertTrue(e.message!!.contains("en"))
        }
    }

    @Test
    fun theMissingPayloadIsADifferentErrorThanTheMissingModel() {
        val missing = File(storageRoot, "missing.gguf")
        val resolver = resolverOf(packageOf("ml4_q6_k-en", payloadPath = missing.absolutePath))
        try {
            resolver.resolve("en", "ml4_q6_k-en")
            fail("a missing payload must be reported")
        } catch (e: ModelResolutionException) {
            assertTrue(e is ModelPayloadMissingException)
            assertTrue(e !is ModelNotInstalledException)
        }
    }

    @Test
    fun picksTheNewestVersionWhenSeveralAreInstalled() {
        val older = File(storageRoot, "older.gguf").apply { writeBytes(byteArrayOf(1)) }
        val newer = File(storageRoot, "newer.gguf").apply { writeBytes(byteArrayOf(2)) }
        val resolver = resolverOf(
            packageOf("ml4_q6_k-en", version = 2, payloadPath = older.absolutePath),
            packageOf("ml4_q6_k-en", version = 7, payloadPath = newer.absolutePath),
        )

        assertEquals(newer.absolutePath, resolver.resolve("en", "ml4_q6_k-en").absolutePath)
    }

    @Test
    fun listsOnlyTheCandidatesOfTheLanguage() {
        val resolver = resolverOf(
            packageOf("ml4_q6_k-en", languages = listOf("en")),
            packageOf("ml4_q6_k-de", languages = listOf("de")),
        )

        val candidates = resolver.candidates("de")
        assertEquals(1, candidates.size)
        assertEquals("ml4_q6_k-de", candidates[0].manifest.name)
    }

    @Test
    fun matchesTheLanguageRegardlessOfTheRegion() {
        val resolver = resolverOf(packageOf("ml4_q6_k-en", languages = listOf("en")))
        assertEquals(payload.absolutePath, resolver.resolve("en-US", "ml4_q6_k-en").absolutePath)
    }

    // --------------------------------------------------------- the probe of the caller

    @Test
    fun findsNoInstalledModelForAnUnknownName() {
        val resolver = resolverOf(packageOf("ml4_q6_k-en"))

        assertNull(resolver.findInstalledModel("en", "unknown-model"))
    }

    @Test
    fun findsTheInstalledModelOfALanguage() {
        val resolver = resolverOf(packageOf("ml4_q6_k-en"))

        val file = resolver.findInstalledModel("en", "ml4_q6_k-en")

        assertEquals(payload.absolutePath, file!!.absolutePath)
    }

    @Test
    fun reportsAMissingPayloadOfAnInstalledModel() {
        val missing = File(storageRoot, "missing.gguf")
        val resolver = resolverOf(packageOf("ml4_q6_k-en", payloadPath = missing.absolutePath))
        try {
            resolver.findInstalledModel("en", "ml4_q6_k-en")
            fail("a missing payload must be reported")
        } catch (e: ModelPayloadMissingException) {
            assertTrue(e.message!!.contains("missing.gguf"))
        }
    }

    @Test
    fun knowsTheDirectoryOfAPackageInTheStorageRoot() {
        val resolver = resolverOf(packageOf("ml4_q6_k-en", version = 3))

        assertEquals(
            File(storageRoot, "ml4_q6_k-en@3").absolutePath,
            resolver.packageDirectory(packageOf("ml4_q6_k-en", version = 3)).absolutePath,
        )
    }

    // ------------------------------------------------------- the path of a package

    @Test
    fun keepsThePackageDirectoryInsideTheStorageRoot() {
        val pkg = packageOf("../escape", version = 1)
        val resolver = resolverOf(pkg)

        val directory = resolver.packageDirectory(pkg)

        val root = storageRoot.canonicalFile
        assertTrue(
            directory.canonicalFile.path.startsWith(root.path + File.separator),
        )
    }

    @Test
    fun keepsThePackageDirectoryInsideTheStorageRootForANameWithASeparator() {
        val pkg = packageOf("sub/escape", version = 1)
        val resolver = resolverOf(pkg)

        val directory = resolver.packageDirectory(pkg)

        val root = storageRoot.canonicalFile
        assertTrue(
            directory.canonicalFile.path.startsWith(root.path + File.separator),
        )
    }

    @Test
    fun showsOnlyPathsInsideTheStorageRootInTheErrorMessage() {
        val missing = File(storageRoot, "missing.gguf")
        val pkg = packageOf("../escape", version = 2, payloadPath = missing.absolutePath)
        val resolver = resolverOf(pkg)
        try {
            resolver.findInstalledModel("en", "../escape")
            fail("a missing payload must be reported")
        } catch (e: ModelPayloadMissingException) {
            val directory = resolver.packageDirectory(pkg)
            val root = storageRoot.canonicalFile
            assertTrue(
                directory.canonicalFile.path.startsWith(root.path + File.separator),
            )
            assertTrue(e.message!!.contains(directory.absolutePath))
            assertFalse(e.message!!.contains(".." + File.separator))
        }
    }

    @Test
    fun doesNotShowAPayloadOutsideOfTheStorageRoot() {
        val outside = File(temporaryFolder.root, "outside.gguf")
        val pkg = packageOf("ml4_q6_k-en", payloadPath = outside.absolutePath)
        val resolver = resolverOf(pkg)
        try {
            resolver.findInstalledModel("en", "ml4_q6_k-en")
            fail("a payload outside of the storage root must be reported")
        } catch (e: ModelPayloadMissingException) {
            assertFalse(e.message!!.contains("outside.gguf"))
        }
    }

    // --------------------------------------------- the rule of the name of a model

    @Test
    fun keepsTheNameOfAModelAsItIs() {
        assertEquals("ml4_q6_k-en", InstalledModelResolver.safeModelFileName("ml4_q6_k-en"))
    }

    @Test
    fun refusesANameWithAPathInIt() {
        assertNull(InstalledModelResolver.safeModelFileName("../../x"))
        assertNull(InstalledModelResolver.safeModelFileName("../x"))
        assertNull(InstalledModelResolver.safeModelFileName("sub/x"))
        assertNull(InstalledModelResolver.safeModelFileName("..\\x"))
    }

    @Test
    fun refusesANameThatIsNotTheNameOfAFile() {
        assertNull(InstalledModelResolver.safeModelFileName(""))
        assertNull(InstalledModelResolver.safeModelFileName("."))
        assertNull(InstalledModelResolver.safeModelFileName(".."))
        assertNull(InstalledModelResolver.safeModelFileName("a:b"))
    }

    @Test
    fun replacesTheCharactersThatMustNotAppearInTheNameOfAFile() {
        assertEquals("a_b", InstalledModelResolver.safeModelFileName("a b"))
    }
}
