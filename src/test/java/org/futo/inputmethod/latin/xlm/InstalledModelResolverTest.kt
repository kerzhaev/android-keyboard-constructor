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
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Tests of the link between installed model packages and the model option setting.
 *
 * The tests run on a plain JVM: the packages are built in memory and the payload files
 * live in a temporary directory.
 */
class InstalledModelResolverTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var payload: File

    @Before
    fun setUp() {
        payload = temporaryFolder.newFile("ml4_q6_k-en.gguf")
    }

    private fun packageOf(
        name: String,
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

    @Test
    fun parsesAValidModelOption() {
        val option = InstalledModelResolver.parse("en:ml4_q6_k-en")
        assertEquals("en", option.language)
        assertEquals("ml4_q6_k-en", option.modelName)
    }

    @Test
    fun rejectsAnOptionWithoutSeparator() {
        try {
            InstalledModelResolver.parse("ml4_q6_k-en")
            fail("an option without a separator must be rejected")
        } catch (e: ModelOptionFormatException) {
            assertTrue(e.message!!.contains("ml4_q6_k-en"))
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
    fun formatsAModelOption() {
        assertEquals("en:ml4_q6_k-en", InstalledModelResolver.format("en", "ml4_q6_k-en"))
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
    fun buildsTheActivationValueFromTheManifestName() {
        val resolver = InstalledModelResolver(listOf(packageOf("ml4_q6_k-en", version = 3)))
        val value = resolver.activationValue(packageOf("ml4_q6_k-en", version = 3), "en")
        assertEquals("en:ml4_q6_k-en", value)
        val parsed = InstalledModelResolver.parse(value)
        assertEquals("en", parsed.language)
        assertEquals("ml4_q6_k-en", parsed.modelName)
    }

    @Test
    fun resolvesTheInstalledPayloadFile() {
        val resolver = InstalledModelResolver(listOf(packageOf("ml4_q6_k-en")))
        val file = resolver.resolve("en", "ml4_q6_k-en")
        assertEquals(payload.absolutePath, file.absolutePath)
    }

    @Test
    fun resolvesFromASettingValue() {
        val resolver = InstalledModelResolver(listOf(packageOf("ml4_q6_k-en")))
        val file = resolver.resolve("en:ml4_q6_k-en")
        assertEquals(payload.absolutePath, file.absolutePath)
    }

    @Test
    fun failsOnAnUnknownModel() {
        val resolver = InstalledModelResolver(listOf(packageOf("ml4_q6_k-en")))
        try {
            resolver.resolve("en", "unknown-model")
            fail("an unknown model must be reported")
        } catch (e: ModelResolutionException) {
            assertTrue(e.message!!.contains("unknown-model"))
        }
    }

    @Test
    fun failsWhenThePayloadFileIsMissing() {
        val missing = File(temporaryFolder.root, "missing.gguf")
        val resolver = InstalledModelResolver(
            listOf(packageOf("ml4_q6_k-en", payloadPath = missing.absolutePath)))
        try {
            resolver.resolve("en", "ml4_q6_k-en")
            fail("a missing payload must be reported")
        } catch (e: ModelResolutionException) {
            assertTrue(e.message!!.contains("missing"))
        }
    }

    @Test
    fun failsWhenTheModelDoesNotSupportTheLanguage() {
        val resolver = InstalledModelResolver(
            listOf(packageOf("ml4_q6_k-en", languages = listOf("de"))))
        try {
            resolver.resolve("en", "ml4_q6_k-en")
            fail("a model of another language must be reported")
        } catch (e: ModelResolutionException) {
            assertTrue(e.message!!.contains("en"))
        }
    }

    @Test
    fun failsOnAPackageThatIsNotInstalled() {
        val resolver = InstalledModelResolver(
            listOf(packageOf("ml4_q6_k-en", installed = false)))
        try {
            resolver.resolve("en", "ml4_q6_k-en")
            fail("a package that is not installed must be reported")
        } catch (e: ModelResolutionException) {
            assertTrue(e.message!!.contains("ml4_q6_k-en"))
        }
    }

    @Test
    fun picksTheNewestVersionWhenSeveralAreInstalled() {
        val older = temporaryFolder.newFile("older.gguf")
        val newer = temporaryFolder.newFile("newer.gguf")
        val resolver = InstalledModelResolver(listOf(
            packageOf("ml4_q6_k-en", version = 2, payloadPath = older.absolutePath),
            packageOf("ml4_q6_k-en", version = 7, payloadPath = newer.absolutePath),
        ))
        assertEquals(newer.absolutePath, resolver.resolve("en", "ml4_q6_k-en").absolutePath)
    }

    @Test
    fun listsOnlyTheCandidatesOfTheLanguage() {
        val resolver = InstalledModelResolver(listOf(
            packageOf("ml4_q6_k-en", languages = listOf("en")),
            packageOf("ml4_q6_k-de", languages = listOf("de")),
        ))
        val candidates = resolver.candidates("de")
        assertEquals(1, candidates.size)
        assertEquals("ml4_q6_k-de", candidates[0].manifest.name)
    }

    @Test
    fun matchesTheLanguageRegardlessOfTheRegion() {
        val resolver = InstalledModelResolver(
            listOf(packageOf("ml4_q6_k-en", languages = listOf("en"))))
        assertEquals(payload.absolutePath, resolver.resolve("en-US", "ml4_q6_k-en").absolutePath)
    }
}
