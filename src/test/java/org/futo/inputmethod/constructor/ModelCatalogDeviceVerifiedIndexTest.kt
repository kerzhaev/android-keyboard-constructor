/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.constructor

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.futo.inputmethod.latin.engine.BuiltInCatalogIndex
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.models.ModelDownloadRequest
import org.futo.inputmethod.latin.engine.models.ModelDownloadResponse
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloadResult
import org.futo.inputmethod.latin.engine.models.ModelPackageTransport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * The built-in index of the model packages, the device check, and the CONDITIONS of the
 * license of a model.
 *
 * A model goes into the built-in index only after EVERY check of the contract, and two of
 * those checks need a device: the model performs its function on the device, and the removal
 * of the model does not break the keyboard.
 *
 * ONE candidate of the wave 21 passed the device check: the model of the suggestions
 * `daen-xbu-q6_k` was installed on the device of the owner, it performed its function
 * there, and its removal did not break the keyboard. The built-in index of the product
 * therefore holds that model, and these tests prove it:
 *
 *  - the index of the product passes the strict check of the checker;
 *  - the number of the elements of the file is the number of the elements that the checker
 *    accepted: nothing is dropped silently;
 *  - the index holds every model that passed the device check, and nothing else;
 *  - the element of a verified model carries the data of the publisher: the address, the
 *    checksum and the size of the real file, the license and the author of the artifact;
 *  - the index declares no model that was not verified on a device, and no model whose
 *    license is incompatible with the distribution of the fork;
 *  - every refusal of the rule of the license is REACHABLE from the data of the test and
 *    LOCKED by a test of its own case.
 *
 * The rule of the license of the tree is the clause of the contract of the 22.12.2026: the
 * CONDITIONS of the license of the artifact must be KNOWN, and they must be COMPATIBLE with
 * THIS distribution of the fork (free of charge, non-commercial, the artifact is neither
 * modified nor redistributed by the fork). A model whose license forbids the non-commercial
 * use, or forbids the redistribution as such, does NOT go into the index, and a model whose
 * license is NOT known does NOT go into the index either: no license is invented and no
 * condition is guessed.
 *
 * The former rule of the tree (the license forbids the commercial use) is void: the product is
 * not sold, it is distributed free of charge and for non-commercial purposes. Therefore the
 * NC term of CC-BY-NC-4.0 does NOT refuse a model by itself.
 *
 * The data of the rule of the license is honest. The table of the licenses that the project
 * knows holds the licenses that the REAL candidates of the wave 21 carry, and nothing else.
 * The SYNTHETIC table of the cases of the rule holds the conditions of the two refusals that
 * no real candidate of the wave 21 can reach: no publisher of a candidate of the wave 21
 * declares a license whose conditions forbid the non-commercial use, and none declares a
 * license whose conditions forbid the redistribution as such. The license that is NAMED and
 * whose conditions are NOT KNOWN is a REAL license whose text the project has not read.
 *
 * The same file closes the inherited finding F-4: the conditions of the license of the
 * model that IS in the built-in index are checked, and not only its name. The model of the
 * built-in index is `daen-xbu-q6_k`, and its artifact is licensed under CC-BY-SA-4.0. The
 * conditions that the product must respect are named here, and the MODE of the distribution is
 * proved:
 *
 *  - the ATTRIBUTION is there: the author and the name of the license are in the index AND in
 *    the guide of the user;
 *  - the CONDITIONS are known, and they fit the distribution: the license does not forbid the
 *    non-commercial use and it does not forbid the redistribution as such;
 *  - the share-alike binds a REDISTRIBUTION or a MODIFICATION, and the fork does neither: the
 *    material is not in the tree, and the product refuses an artifact whose checksum is not
 *    the checksum that the publisher published. The share-alike therefore does not reach the
 *    code of the fork, and the proof is a real one.
 *
 * The list of the candidates is REFRESHED by the task that verifies a candidate on a device:
 * the flag of the candidate is flipped and the element is written into the index. A model
 * that is added to the index without that refresh makes these tests fail, which is the point:
 * the product must not declare a model that was never verified.
 *
 * The two mutations of the card are the tests at the end of the file:
 *
 *  - the loss of ONE element of a COPY of the index is reported;
 *  - a manifest whose sha256 is NOT the sha256 of the file it names is reported.
 */
class ModelCatalogDeviceVerifiedIndexTest {

    private companion object {
        /** The built-in index of the product: the file that the application reads. */
        const val INDEX_FILE = "java/assets/model-catalog.json"

        /** The file that marks the root of the repository. */
        const val PRODUCT_FILE = "java/src/org/futo/inputmethod/latin/engine/ModelPackageManifest.kt"

        /** The guide of the user: the declaration that the user reads. */
        const val GUIDE_FILE = "docs/user-guide.md"

        /** The word of the header of the table of the guide that names the column of the author. */
        const val COLUMN_AUTHOR = "author"

        /** The word of the header of the table of the guide that names the column of the license. */
        const val COLUMN_LICENSE = "license"

        /**
         * The model that the built-in index of the product holds: the model of the suggestions
         * that the owner verified on a device.
         */
        const val MODEL_OF_THE_BUILT_IN_INDEX = "daen-xbu-q6_k"

        /** The directories of the tree that hold no file of the product. */
        val IGNORED_DIRECTORIES = setOf(".git", ".gradle", ".cxx", "build")

        /** The name of the model of the fixture. */
        const val NAME = "ggml-tiny.en"

        /** The version of the model of the fixture. */
        const val VERSION = 1

        /** The source of the model of the fixture: HTTPS, pinned to a commit of the publisher. */
        const val URL =
            "https://huggingface.co/ggerganov/whisper.cpp/resolve/" +
                "5359861c739e955e79d9a303bcbc70fb988958b1/ggml-tiny.en.bin"

        /**
         * A REAL license whose conditions the project has NOT read and NOT recorded.
         *
         * A publisher may declare any license for the artifact of a model. The project has
         * read and recorded the conditions of the three licenses of the table of the licenses
         * that it knows, and of no other: the conditions of this one are therefore NOT known
         * to the project, and the model of such a publisher does NOT go into the index. No
         * license is invented and no condition is guessed.
         */
        const val LICENSE_NAMED_AND_NOT_KNOWN = "GPL-3.0"

        /** The license of the model of the fixture. */
        const val LICENSE = "MIT"

        /** The author of the model of the fixture. */
        const val AUTHOR = "Georgi Gerganov (ggml / whisper.cpp)"

        /** The bytes of the file of the fixture: the payload that the server serves. */
        val PAYLOAD: ByteArray = ByteArray(4096) { ((it * 31) % 251).toByte() }
    }

    /**
     * A candidate of the wave 21: a model that the owner wants in the catalog.
     *
     * @property name the name of the model.
     * @property license the license of the ARTIFACT, as the publisher declared it, or null
     *   when the license of the artifact is not declared anywhere: the report of the wave 21
     *   proves it for `pl_keyboard_q4km` and for the models of the voice input of the
     *   upstream (no tag of the license, no LICENSE file, no field in the file).
     * @property deviceCheckDone true when the model passed the device check: it performs its
     *   function on the device, and its removal does not break the keyboard.
     */
    private class Candidate(
        val name: String,
        val license: String?,
        val deviceCheckDone: Boolean,
    )

    /**
     * The conditions of a license of an artifact, as far as THIS distribution of the fork
     * needs them.
     *
     * The fork is distributed free of charge and for non-commercial purposes, and it neither
     * modifies nor redistributes the artifact of a model. Three conditions of the license
     * therefore decide whether a model may go into the built-in index:
     *
     *  - the conditions are KNOWN: no license is invented and no condition is guessed;
     *  - the license does not forbid the NON-COMMERCIAL use;
     *  - the license does not forbid the REDISTRIBUTION as such.
     *
     * The condition that the license forbids the COMMERCIAL use decides NOTHING by itself: the
     * product is not sold, it is distributed free of charge and for non-commercial purposes
     * (the decision of the owner of 22.12.2026, which replaced the former rule).
     *
     * @property name the name of the license.
     * @property terms the named conditions of the license, as the license states them.
     * @property attributionRequired the license asks for the attribution.
     * @property shareAlikeBindsRedistributionOrModification the share-alike binds a
     *   redistribution or a modification of the artifact.
     * @property forbidsCommercialUse the license forbids the commercial use.
     * @property forbidsNonCommercialUse the license forbids the non-commercial use.
     * @property forbidsRedistribution the license forbids the redistribution as such.
     */
    private class LicenseConditions(
        val name: String,
        val terms: List<String>,
        val attributionRequired: Boolean,
        val shareAlikeBindsRedistributionOrModification: Boolean,
        val forbidsCommercialUse: Boolean,
        val forbidsNonCommercialUse: Boolean,
        val forbidsRedistribution: Boolean,
    )

    /**
     * The licenses whose conditions the project knows.
     *
     * Every entry is a license that a REAL candidate of the wave 21 really carries:
     *
     *  - MIT: the license of the models of the speech of `ggerganov/whisper.cpp`. The text of
     *    the license: https://raw.githubusercontent.com/ggerganov/whisper.cpp/master/LICENSE
     *  - CC-BY-SA-4.0: the license of the weights of `MrBob1337/keyboard-lm-daen`. The LICENSE
     *    file of the publisher names it, and the conditions are the ones of
     *    https://creativecommons.org/licenses/by-sa/4.0/
     *  - CC-BY-NC-4.0: the license of the weights of `deliciousagony/keyboard-lm-nl`. The
     *    conditions are the ones of https://creativecommons.org/licenses/by-nc/4.0/
     *
     * The license of a candidate that is NOT in this table is a license whose conditions the
     * project does not know: such a model does NOT go into the index.
     *
     * The conditions of every entry of this table are the conditions that the project has READ
     * and RECORDED: the project has recorded nothing about any other license, and it guesses
     * nothing. The cases of the rule that this table cannot reach are in the SYNTHETIC table
     * of the cases that follows it.
     */
    private val LICENSES = listOf(
        LicenseConditions(
            name = "MIT",
            terms = listOf("attribution", "no warranty"),
            attributionRequired = true,
            shareAlikeBindsRedistributionOrModification = false,
            forbidsCommercialUse = false,
            forbidsNonCommercialUse = false,
            forbidsRedistribution = false,
        ),
        LicenseConditions(
            name = "CC-BY-SA-4.0",
            terms = listOf("attribution", "share-alike", "no additional restrictions"),
            attributionRequired = true,
            shareAlikeBindsRedistributionOrModification = true,
            forbidsCommercialUse = false,
            forbidsNonCommercialUse = false,
            forbidsRedistribution = false,
        ),
        LicenseConditions(
            name = "CC-BY-NC-4.0",
            terms = listOf("attribution", "non-commercial", "no additional restrictions"),
            attributionRequired = true,
            shareAlikeBindsRedistributionOrModification = false,
            forbidsCommercialUse = true,
            forbidsNonCommercialUse = false,
            forbidsRedistribution = false,
        ),
    )

    /**
     * The SYNTHETIC cases of the rule: the conditions that stand for the refusals that the
     * REAL data of the wave 21 cannot reach.
     *
     * These entries are NOT licenses: no publisher declares them, and their names name no
     * license of the world. They are written down for the two refusals that no real
     * candidate of the wave 21 can reach, because no real candidate carries a license whose
     * conditions forbid the non-commercial use, and no real candidate carries a license whose
     * conditions forbid the redistribution as such.
     *
     * The rule of the license reads this table together with the table of the licenses that
     * the project knows: the conditions of an entry of this table are the conditions of the
     * CASE, and the test of the case proves that the refusal of the rule is REACHABLE and
     * LOCKED.
     *
     * No license is invented and no condition of a real license is guessed: the terms of these
     * entries say what the case is, and nothing else.
     */
    private val CASES_OF_THE_RULE = listOf(
        LicenseConditions(
            name = "SYNTHETIC-CASE-THAT-FORBIDS-THE-NON-COMMERCIAL-USE",
            terms = listOf("the non-commercial use is forbidden"),
            attributionRequired = false,
            shareAlikeBindsRedistributionOrModification = false,
            forbidsCommercialUse = false,
            forbidsNonCommercialUse = true,
            forbidsRedistribution = false,
        ),
        LicenseConditions(
            name = "SYNTHETIC-CASE-THAT-FORBIDS-THE-REDISTRIBUTION",
            terms = listOf("the redistribution as such is forbidden"),
            attributionRequired = false,
            shareAlikeBindsRedistributionOrModification = false,
            forbidsCommercialUse = false,
            forbidsNonCommercialUse = false,
            forbidsRedistribution = true,
        ),
    )

    /**
     * The candidates of the wave 21 and the state of their checks.
     *
     * SEVEN of them are the REAL candidates of the wave 21. ONE of them passed the device
     * check: `daen-xbu-q6_k` was installed on the device of the owner, it performed its
     * function there, and its removal did not break the keyboard. THREE of them may NEVER go
     * into the index because the conditions of the license of their artifact are NOT known:
     * the report of the wave 21 proves that the license is not declared anywhere for them.
     *
     * `nl-Q6_K` carries the NC term: its license forbids the COMMERCIAL use, and the fork is
     * not commercial, therefore the license does NOT refuse the distribution of the fork. The
     * model does not go into the index because it did not pass the device check, and NOT
     * because of its license: the former rule was based on a false premise and was replaced by
     * the decision of the owner of 22.12.2026.
     *
     * The EIGHTH candidate is SYNTHETIC: it stands for the case of the rule that the real
     * data cannot reach, a license that is NAMED and whose conditions are NOT KNOWN. It is
     * the model of no publisher, and it did not pass the device check either.
     */
    private val CANDIDATES = listOf(
        Candidate("ggml-tiny.en", license = "MIT", deviceCheckDone = false),
        Candidate("ggml-tiny", license = "MIT", deviceCheckDone = false),
        Candidate("daen-xbu-q6_k", license = "CC-BY-SA-4.0", deviceCheckDone = true),
        Candidate("giga-am-v4-ru-en", license = "MIT", deviceCheckDone = true),
        Candidate("nl-Q6_K", license = "CC-BY-NC-4.0", deviceCheckDone = false),
        Candidate("pl_keyboard_q4km", license = null, deviceCheckDone = false),
        Candidate("voice-input-english-39.bin", license = null, deviceCheckDone = false),
        Candidate("voice-input-multilingual-39.bin", license = null, deviceCheckDone = false),
        Candidate(
            "synthetic-candidate-with-a-named-license-that-is-not-known",
            license = LICENSE_NAMED_AND_NOT_KNOWN,
            deviceCheckDone = false,
        ),
    )

    /**
     * The model that passed the device check: the manifest of the publisher.
     *
     * The data is the data of the artifact: the address is the HTTPS address of the
     * publisher, the checksum and the size are the checksum and the size of the real file,
     * the license and the author are named by the publisher.
     */
    private val VERIFIED_MODEL = ModelPackageManifest(
        name = "daen-xbu-q6_k",
        version = 1,
        url = "https://huggingface.co/MrBob1337/keyboard-lm-daen/resolve/" +
            "0bc4e92782575cdb324328c523a6649a7615ece4/daen-xbu-q6_k.gguf",
        sha256 = "47b3a97a80ab96df2c7148b8bb155f471d0fe74bffed392c0c4ea220d36ea5f8",
        size = 54763904L,
        license = "CC-BY-SA-4.0",
        author = "MrBob1337",
        languages = listOf("da", "en"),
        features = listOf("base_v1", "xbu_char_autocorrect_v1", "char_embed_mixing_v1"),
        tokenizer = "SentencePiece",
        baseModel = null,
        adapter = null,
        minAppVersion = 1,
    )

    private lateinit var root: File

    @Before
    fun setUp() {
        root = File(System.getProperty("java.io.tmpdir"), "kb-catalog-device-test-" + System.nanoTime())
        root.mkdirs()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    // ===================================================================================
    // The index of the product: the file itself is the proof.
    // ===================================================================================

    @Test
    fun theBuiltInIndexOfTheProductPassesTheStrictCheck() {
        val errors = BuiltInCatalogIndex.check(indexOfTheProduct())

        assertTrue(
            "the built-in index of the product is broken: " + errors.joinToString("; "),
            errors.isEmpty(),
        )
    }

    @Test
    fun theBuiltInIndexOfTheProductHoldsEveryModelThatPassedTheDeviceCheckAndNothingElse() {
        val verified = CANDIDATES.filter { it.deviceCheckDone }.map { it.name }.sorted()
        val declared = BuiltInCatalogIndex.manifests(indexOfTheProduct()).map { it.name }.sorted()

        assertEquals(
            "the built-in index must hold every model that passed the device check, " +
                "and nothing else",
            verified,
            declared,
        )
    }

    @Test
    fun theVerifiedModelIsDeclaredWithTheDataOfItsPublisher() {
        val declared = BuiltInCatalogIndex.manifests(indexOfTheProduct())
        val element = declared.firstOrNull {
            it.name == VERIFIED_MODEL.name && it.version == VERIFIED_MODEL.version
        }

        assertTrue(
            "the model that passed the device check is missing from the built-in index",
            element != null,
        )

        assertEquals(
            "the address of the element must be the address of the publisher",
            VERIFIED_MODEL.url,
            element!!.url,
        )
        assertEquals(
            "the checksum of the element must be the checksum of the real file",
            VERIFIED_MODEL.sha256,
            element.sha256,
        )
        assertEquals(
            "the size of the element must be the size of the real file",
            VERIFIED_MODEL.size,
            element.size,
        )
        assertEquals(
            "the license of the element must be the license of the artifact",
            VERIFIED_MODEL.license,
            element.license,
        )
        assertEquals(
            "the author of the element must be the author of the artifact",
            VERIFIED_MODEL.author,
            element.author,
        )
        assertEquals(
            "the languages of the element must be the languages of the file",
            VERIFIED_MODEL.languages,
            element.languages,
        )
        assertEquals(
            "the features of the element must be the features of the file",
            VERIFIED_MODEL.features,
            element.features,
        )
        assertEquals(
            "the tokenizer of the element must be the tokenizer of the file",
            VERIFIED_MODEL.tokenizer,
            element.tokenizer,
        )
    }

    @Test
    fun theNumberOfTheElementsOfTheFileIsTheNumberOfTheAcceptedElements() {
        val json = indexOfTheProduct()

        val elements = (Json.parseToJsonElement(json) as JsonObject)["packages"] as JsonArray
        val accepted = BuiltInCatalogIndex.manifests(json)

        assertEquals(elements.size, accepted.size)
    }

    @Test
    fun theIndexDeclaresNoModelThatWasNotVerifiedOnADevice() {
        val declared = BuiltInCatalogIndex.manifests(indexOfTheProduct()).map { it.name }

        for (candidate in CANDIDATES) {
            if (!candidate.deviceCheckDone) {
                assertTrue(
                    "the built-in index declares the model '" + candidate.name +
                        "', but it did not pass the device check",
                    !declared.contains(candidate.name),
                )
            }
        }
    }

    /**
     * The rule of the license of the tree: the CONDITIONS of the license of the artifact must be
     * KNOWN and COMPATIBLE with THIS distribution of the fork.
     *
     * The rule is proved on the REAL candidates of the wave 21 and on the REAL licenses that
     * their publishers declared:
     *
     *  - MIT, CC-BY-SA-4.0 and CC-BY-NC-4.0 are compatible: the fork is distributed free of
     *    charge and for non-commercial purposes, and it neither modifies nor redistributes the
     *    artifact;
     *  - the NC term of CC-BY-NC-4.0 forbids the COMMERCIAL use, and the fork is not
     *    commercial: the rule does NOT refuse `nl-Q6_K` because of its license;
     *  - the candidates whose license is not declared anywhere are refused: no license is
     *    invented and no condition is guessed.
     *
     * EVERY refusal of the rule has its OWN test, and every test of a refusal falls when that
     * refusal is removed from the rule: the license that is not declared, the license that is
     * named and not known, the license whose conditions forbid the non-commercial use, and the
     * license whose conditions forbid the redistribution as such.
     */
    @Test
    fun theLicenseRuleAcceptsTheCompatibleLicensesOfTheRealCandidates() {
        val compatible = CANDIDATES.filter { candidate ->
            candidate.license != null && LICENSES.any { it.name == candidate.license }
        }

        assertEquals(
            "the rule of the license must accept every candidate whose license is declared " +
                "and whose conditions the project knows, and the license is compatible with " +
                "the distribution of the fork",
            listOf("daen-xbu-q6_k", "ggml-tiny", "ggml-tiny.en", "giga-am-v4-ru-en", "nl-Q6_K"),
            compatible.map { it.name }.sorted(),
        )

        for (candidate in compatible) {
            assertTrue(
                "the rule of the license must accept the candidate '" + candidate.name +
                    "', whose license '" + candidate.license + "' is compatible with the " +
                    "distribution of the fork",
                reasonWhyTheLicenseRefusesTheIndex(candidate.license) == null,
            )
        }

        // The NC term of CC-BY-NC-4.0 forbids the COMMERCIAL use alone: the fork is not
        // commercial, therefore the license does NOT refuse the model.
        val nc = LICENSES.first { it.name == "CC-BY-NC-4.0" }
        assertTrue(
            "the license 'CC-BY-NC-4.0' forbids the commercial use: the NC term is its term",
            nc.forbidsCommercialUse,
        )
        assertFalse(
            "the license 'CC-BY-NC-4.0' does NOT forbid the non-commercial use: the fork is " +
                "distributed free of charge and for non-commercial purposes only",
            nc.forbidsNonCommercialUse,
        )
    }

    /**
     * The rule refuses the candidate whose license is NOT DECLARED anywhere.
     *
     * The report of the wave 21 proves that the license of the artifact of these candidates
     * is not declared anywhere: no tag of the license, no LICENSE file, no field in the file.
     * The conditions of the license of such an artifact are therefore NOT known, and the model
     * does NOT go into the index: no license is invented and no condition is guessed.
     *
     * This test falls when the refusal of the license that is not declared is removed from the
     * rule, and it falls when the rule refuses such a candidate with another reason.
     */
    @Test
    fun theLicenseRuleRefusesTheCandidatesWhoseLicenseIsNotDeclared() {
        val notDeclared = CANDIDATES.filter { it.license == null }

        assertEquals(
            "the candidates whose license is not declared anywhere are the ones of the wave 21",
            listOf(
                "pl_keyboard_q4km",
                "voice-input-english-39.bin",
                "voice-input-multilingual-39.bin",
            ),
            notDeclared.map { it.name }.sorted(),
        )

        for (candidate in notDeclared) {
            assertEquals(
                "the rule of the license must refuse the candidate '" + candidate.name +
                    "', whose license is not declared anywhere",
                "the conditions of the license of its artifact are not known: no license is " +
                    "invented and no condition is guessed",
                reasonWhyTheLicenseRefusesTheIndex(candidate.license),
            )
        }
    }

    /**
     * The rule refuses the candidate whose license is NAMED and whose conditions are NOT KNOWN.
     *
     * The license of this candidate is a REAL license whose text the project has not read: the
     * conditions of it are therefore NOT known to the project, and the model does NOT go into
     * the index: no license is invented and no condition is guessed.
     *
     * This refusal was DEAD before the repair: no candidate of the wave 21 carried a license
     * that was named and unknown, so the refusal could be removed and NOTHING fell. The
     * candidate of this test carries such a license, and the test falls when the refusal is
     * removed from the rule.
     */
    @Test
    fun theLicenseRuleRefusesTheCandidateWhoseLicenseIsNamedAndNotKnown() {
        val candidate = CANDIDATES.first { it.license == LICENSE_NAMED_AND_NOT_KNOWN }

        val reason = reasonWhyTheLicenseRefusesTheIndex(candidate.license)

        assertTrue(
            "the rule of the license must refuse the candidate '" + candidate.name +
                "', whose license '" + candidate.license + "' is named and not known",
            reason != null,
        )
        assertTrue(
            "the refusal must name the license whose conditions are not known: " + reason,
            reason!!.contains("'" + LICENSE_NAMED_AND_NOT_KNOWN + "'"),
        )
    }

    /**
     * The rule refuses the license whose conditions FORBID THE NON-COMMERCIAL USE.
     *
     * The distribution of the fork is free of charge and NON-COMMERCIAL, therefore a license
     * whose conditions forbid the non-commercial use does NOT go into the index.
     *
     * The license of this case is SYNTHETIC (see the table of the cases of the rule): no real
     * candidate of the wave 21 carries a license with such a term, therefore the case is
     * written down instead of being waited for. The test falls when the refusal of the
     * non-commercial use is removed from the rule.
     */
    @Test
    fun theLicenseRuleRefusesTheLicenseThatForbidsTheNonCommercialUse() {
        val conditions = CASES_OF_THE_RULE.first { it.forbidsNonCommercialUse }

        val reason = reasonWhyTheLicenseRefusesTheIndex(conditions.name)

        assertTrue(
            "the rule of the license must refuse the license '" + conditions.name +
                "', whose conditions forbid the non-commercial use",
            reason != null,
        )
        assertTrue(
            "the refusal must name the term that forbids the non-commercial use: " + reason,
            reason!!.contains("forbids the non-commercial use"),
        )
    }

    /**
     * The rule refuses the license whose conditions FORBID THE REDISTRIBUTION as such.
     *
     * The fork neither modifies nor redistributes the artifact of a model, but a license whose
     * conditions forbid the redistribution as such does NOT go into the index.
     *
     * The license of this case is SYNTHETIC (see the table of the cases of the rule): no real
     * candidate of the wave 21 carries a license with such a term, therefore the case is
     * written down instead of being waited for. The test falls when the refusal of the
     * redistribution is removed from the rule.
     */
    @Test
    fun theLicenseRuleRefusesTheLicenseThatForbidsTheRedistribution() {
        val conditions = CASES_OF_THE_RULE.first { it.forbidsRedistribution }

        val reason = reasonWhyTheLicenseRefusesTheIndex(conditions.name)

        assertTrue(
            "the rule of the license must refuse the license '" + conditions.name +
                "', whose conditions forbid the redistribution as such",
            reason != null,
        )
        assertTrue(
            "the refusal must name the term that forbids the redistribution as such: " + reason,
            reason!!.contains("forbids the redistribution as such"),
        )
    }

    /**
     * The index declares no model whose license is incompatible with the distribution of the
     * fork.
     *
     * The check is made on the elements of the FILE, and not on the manifests that the checker
     * of the product accepts: a broken element must be NAMED, not skipped silently.
     *
     * Every element of the index must hold a model whose artifact was examined, must hold the
     * license that the publisher declared for that model, must hold a license whose conditions
     * the project knows, and those conditions must be compatible with the distribution of the
     * fork.
     */
    @Test
    fun theIndexDeclaresNoModelWhoseLicenseIsIncompatibleWithTheDistributionOfTheFork() {
        val errors = mutableListOf<String>()

        for (element in elementsOfTheIndex()) {
            val name = nameOf(element)
            val candidate = CANDIDATES.firstOrNull { it.name == name }
            if (candidate == null) {
                errors.add(
                    "the built-in index declares the model '" + name + "', but its artifact was " +
                        "never examined: the conditions of its license are not known",
                )
                continue
            }
            if (candidate.license == null) {
                errors.add(
                    "the built-in index declares the model '" + name + "', but the license of its " +
                        "artifact is not declared anywhere: no license is invented and no " +
                        "condition is guessed",
                )
                continue
            }
            val declared = licenseOf(element)
            if (declared != candidate.license) {
                errors.add(
                    "the built-in index declares the model '" + name + "' with the license '" +
                        declared + "', but the publisher declared '" + candidate.license + "'",
                )
                continue
            }
            val reason = reasonWhyTheLicenseRefusesTheIndex(candidate.license)
            if (reason != null) {
                errors.add("the built-in index declares the model '" + name + "', but " + reason)
            }
        }

        assertTrue(
            "the built-in index declares a model whose license is incompatible with the " +
                "distribution of the fork: " + errors.joinToString("; "),
            errors.isEmpty(),
        )
    }

    // ===================================================================================
    // The conditions of the license of the model of the built-in index: the closure of F-4.
    // ===================================================================================

    /**
     * The attribution of every package of the built-in index is in the index AND in the guide.
     *
     * The attribution is a condition of the license of the model of the built-in index: the
     * author and the name of the license must be named. The index is the declaration that the
     * product ships, and the guide is the declaration that the user reads: both must name the
     * author and the license of the artifact, and they must name the SAME ones.
     */
    @Test
    fun theAttributionOfEveryPackageOfTheBuiltInIndexIsInTheIndexAndInTheGuide() {
        val packages = elementsOfTheIndex()
        assertTrue(
            "the built-in index of the product holds no package: there is no attribution to check",
            packages.isNotEmpty(),
        )

        for (element in packages) {
            val name = nameOf(element)
            val author = authorOf(element)
            val license = licenseOf(element)

            assertTrue(
                "the attribution is missing: the built-in index names no author for the model '" +
                    name + "'",
                author.isNotEmpty(),
            )
            assertTrue(
                "the attribution is missing: the built-in index names no license for the model '" +
                    name + "'",
                license.isNotEmpty(),
            )

            val row = rowOfTheGuide(name)
            assertTrue(
                "the attribution is missing: the guide holds no row for the model '" + name +
                    "' of the built-in index",
                row != null,
            )

            val guideRow = row!!
            assertEquals(
                "the attribution is missing: the guide names the author '" +
                    cellOfTheRow(guideRow, COLUMN_AUTHOR) + "' for the model '" + name +
                    "', but the built-in index names '" + author + "'",
                author,
                cellOfTheRow(guideRow, COLUMN_AUTHOR),
            )
            assertEquals(
                "the attribution is missing: the guide names the license '" +
                    cellOfTheRow(guideRow, COLUMN_LICENSE) + "' for the model '" + name +
                    "', but the built-in index names '" + license + "'",
                license,
                cellOfTheRow(guideRow, COLUMN_LICENSE),
            )
        }
    }

    /**
     * The conditions of the license of every package of the built-in index are KNOWN, and they
     * are COMPATIBLE with THIS distribution of the fork.
     *
     * The check is not on the NAME of the license alone: the conditions of the license are
     * named in this file, and the compatibility is decided with them. The fork is distributed
     * free of charge and for non-commercial purposes, and it neither modifies nor
     * redistributes the artifact: a license that forbids the non-commercial use, or that
     * forbids the redistribution as such, refuses the model.
     *
     * A license whose conditions the project does not know refuses the model as well: no
     * license is invented and no condition is guessed.
     */
    @Test
    fun theConditionsOfTheLicenseOfEveryPackageOfTheBuiltInIndexAreKnownAndCompatible() {
        for (element in elementsOfTheIndex()) {
            val name = nameOf(element)
            val license = licenseOf(element)
            val conditions = LICENSES.firstOrNull { it.name == license }

            assertTrue(
                "the conditions of the license '" + license + "' of the model '" + name +
                    "' are NOT known: no license is invented and no condition is guessed",
                conditions != null,
            )

            assertTrue(
                "the attribution is a condition of the license '" + license + "' of the model '" +
                    name + "', and the product must respect it",
                conditions!!.attributionRequired,
            )
            assertFalse(
                "the license '" + license + "' of the model '" + name + "' forbids the " +
                    "non-commercial use, and the distribution of the fork is not commercial",
                conditions.forbidsNonCommercialUse,
            )
            assertFalse(
                "the license '" + license + "' of the model '" + name + "' forbids the " +
                    "redistribution as such",
                conditions.forbidsRedistribution,
            )
        }
    }

    /**
     * The conditions of the license of the model of the built-in index are the ones of
     * CC-BY-SA-4.0, and the product must respect them.
     *
     * The conditions are NAMED here: the attribution, the share-alike that binds a
     * redistribution or a modification, and the ban of the additional restrictions. The test
     * proves that the model of the built-in index carries that license, and that the
     * conditions of that license are the conditions of the product.
     */
    @Test
    fun theConditionsOfTheLicenseOfTheModelOfTheBuiltInIndexAreTheOnesOfCCBYSA40() {
        val element = elementOfTheModelOfTheBuiltInIndex()
        val license = licenseOf(element)
        val conditions = LICENSES.firstOrNull { it.name == license }

        assertTrue(
            "the model of the built-in index declares the license '" + license + "', and the " +
                "conditions of that license are NOT known",
            conditions != null,
        )
        assertEquals(
            "the conditions of the license of the model of the built-in index are not the ones " +
                "that the license states",
            listOf("attribution", "share-alike", "no additional restrictions"),
            conditions!!.terms,
        )
        assertTrue(
            "the share-alike of the license of the model of the built-in index does not bind a " +
                "redistribution or a modification: it is a condition that the product must respect",
            conditions.shareAlikeBindsRedistributionOrModification,
        )
        assertTrue(
            "the ban of the additional restrictions is a condition of the license of the model " +
                "of the built-in index, and the product must respect it",
            conditions.terms.contains("no additional restrictions"),
        )
    }

    /**
     * The fork does NOT redistribute the artifact of the model of the built-in index.
     *
     * The index holds the ADDRESS of the publisher, pinned to a commit, and the device of the
     * user downloads the file. The tree holds no file of the model: the fork cannot
     * redistribute what it does not hold.
     *
     * The proof is the TREE itself: the test walks it and finds no file of the model.
     */
    @Test
    fun theForkHoldsTheAddressOfThePublisherAndNoFileOfTheModel() {
        for (element in elementsOfTheIndex()) {
            val name = nameOf(element)
            val url = urlOf(element)

            assertTrue(
                "the built-in index must hold the HTTPS address of the publisher of the model '" +
                    name + "': " + url,
                url.startsWith("https://"),
            )
            assertTrue(
                "the built-in index must hold the address of the FILE of the publisher of the " +
                    "model '" + name + "': " + url,
                url.substringAfterLast('/').contains(name),
            )

            val files = filesOfTheTreeThatCarry(listOf(name, url.substringAfterLast('/')))

            assertTrue(
                "the fork must not carry the file of the model '" + name + "': the tree holds " +
                    files.joinToString(", "),
                files.isEmpty(),
            )
        }
    }

    /**
     * The share-alike of the license of the model of the built-in index does not reach the code
     * of the fork.
     *
     * The share-alike binds a REDISTRIBUTION or a MODIFICATION of the material. The fork does
     * neither, and the test proves it:
     *
     *  - the fork does not redistribute: the material is not in the tree, and the index holds
     *    the address of the publisher;
     *  - the fork does not modify: the product refuses an artifact whose checksum is not the
     *    checksum that the publisher published, therefore the modified material cannot be
     *    installed even on the device of the user. This half is a proof on the COMPILED code:
     *    the downloader of the product answers it.
     *
     * The code of the fork is therefore not a redistribution and not a modification of the
     * material, and the share-alike does not bind it.
     */
    @Test
    fun theShareAlikeDoesNotReachTheCodeOfTheFork() = runBlocking {
        val element = elementOfTheModelOfTheBuiltInIndex()
        val name = nameOf(element)
        val license = licenseOf(element)
        val conditions = LICENSES.firstOrNull { it.name == license }

        assertTrue(
            "the conditions of the license '" + license + "' of the model of the built-in index " +
                "are NOT known",
            conditions != null,
        )
        assertTrue(
            "the share-alike of the license of the model of the built-in index must bind a " +
                "redistribution or a modification: it is the condition that the product must " +
                "respect",
            conditions!!.shareAlikeBindsRedistributionOrModification,
        )

        // The fork does not redistribute the material: it holds the address, not the file.
        val files = filesOfTheTreeThatCarry(listOf(name, urlOf(element).substringAfterLast('/')))
        assertTrue(
            "the fork must not carry the file of the model '" + name + "': the tree holds " +
                files.joinToString(", "),
            files.isEmpty(),
        )

        // The fork does not modify the material: the product refuses the file whose checksum is
        // not the checksum of the file of the publisher.
        val downloader = ModelPackageDownloader(root, FakeTransport(PAYLOAD))
        val result = downloader.download(manifestOf(element))

        assertFalse(
            "the product must not install an artifact whose checksum is not the checksum of the " +
                "file of the publisher",
            result.isSuccess,
        )
        val failure = result as ModelPackageDownloadResult.Failed
        assertEquals(
            "the product must refuse the artifact whose checksum is wrong: " + failure.message,
            ModelPackageDownloadResult.Reason.CHECKSUM_MISMATCH,
            failure.reason,
        )
    }

    // ===================================================================================
    // The witness of the index: it holds every verified model, and nothing else.
    // ===================================================================================

    @Test
    fun theLossOfAnElementOfTheIndexIsReported() {
        // The copy of the file of the product, in the state in which one model was verified
        // on a device. The file of the product is NOT touched.
        val copy = copyOfTheIndexOfTheProduct(listOf(element()))
        val verified = listOf(manifest())

        // The mutation: ONE element is deleted from the copy of the index.
        val mutated = JsonObject(
            mapOf("packages" to JsonArray(packagesOf(copy).dropLast(1)))
        ).toString()

        val errors = errorsOfTheIndex(mutated, verified)

        assertTrue(
            "the loss of an element of the index was not reported: " + errors.joinToString("; "),
            errors.any { it.contains(NAME + "@" + VERSION) && it.contains("missing") },
        )
    }

    @Test
    fun aModelThatWasNotVerifiedIsReportedWhenItIsDeclared() {
        val copy = copyOfTheIndexOfTheProduct(listOf(element()))

        val errors = errorsOfTheIndex(copy.toString(), emptyList())

        assertTrue(
            "the model that was not verified was not reported: " + errors.joinToString("; "),
            errors.any { it.contains(NAME + "@" + VERSION) && it.contains("not verified") },
        )
    }

    // ===================================================================================
    // The checksum of a manifest: the sha256 of the file, not the sha256 of the manifest.
    // ===================================================================================

    @Test
    fun aManifestWithABrokenChecksumIsReportedByTheCheckerOfTheIndex() {
        val copy = copyOfTheIndexOfTheProduct(listOf(element(sha256 = "abc123")))

        val errors = BuiltInCatalogIndex.check(copy.toString())

        assertTrue(
            "the broken checksum was not reported: " + errors.joinToString("; "),
            errors.any { it.contains("sha256") },
        )
    }

    @Test
    fun aManifestWhoseChecksumIsNotTheChecksumOfTheFileIsNotInstalled() = runBlocking {
        val wrong = "0".repeat(64)
        val downloader = ModelPackageDownloader(root, FakeTransport(PAYLOAD))

        // The manifest names a checksum that is NOT the checksum of the file it points at.
        val result = downloader.download(manifest(sha256 = wrong))

        assertFalse("the package must not be installed", result.isSuccess)
        val failure = result as ModelPackageDownloadResult.Failed
        assertEquals(ModelPackageDownloadResult.Reason.CHECKSUM_MISMATCH, failure.reason)
        assertTrue(
            "the failure must name the checksum: " + failure.message,
            failure.message.contains("sha256") || failure.message.contains("checksum"),
        )
        assertTrue("nothing may be installed", downloader.installedPackages().isEmpty())
        assertFalse(
            "no payload may be installed",
            File(downloader.packageDir(manifest()), "ggml-tiny.en.bin").exists(),
        )
    }

    @Test
    fun aManifestWhoseChecksumIsTheChecksumOfTheFileIsInstalled() = runBlocking {
        val downloader = ModelPackageDownloader(root, FakeTransport(PAYLOAD))

        // The control of the test above: the manifest names the checksum of the file.
        val result = downloader.download(manifest())

        assertTrue("the package must be installed", result.isSuccess)
        assertEquals(1, downloader.installedPackages().size)
    }

    // ===================================================================================
    // The helpers of the test.
    // ===================================================================================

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
     * The built-in index of the product: the file that the application reads.
     */
    private fun indexOfTheProduct(): String {
        val file = File(repoRoot(), INDEX_FILE)
        assertTrue("the built-in index of the product is missing: " + INDEX_FILE, file.isFile)
        return file.readText()
    }

    /**
     * The element of the built-in index that holds the model of the product.
     *
     * The built-in index holds ONE package, the model of the suggestions `daen-xbu-q6_k`. The
     * test names it by the model and not by its position: the position is the shape of the
     * file, the model is the fact.
     */
    private fun elementOfTheModelOfTheBuiltInIndex(): JsonObject {
        val element = elementsOfTheIndex().firstOrNull {
            nameOf(it) == MODEL_OF_THE_BUILT_IN_INDEX
        }
        assertTrue(
            "the built-in index of the product holds no model '" + MODEL_OF_THE_BUILT_IN_INDEX + "'",
            element != null,
        )
        return element!!
    }

    /**
     * The author of the artifact of an element of the index.
     */
    private fun authorOf(element: JsonObject): String =
        (element["author"] as? JsonPrimitive)?.content ?: ""

    /**
     * The address of the publisher of an element of the index.
     */
    private fun urlOf(element: JsonObject): String =
        (element["url"] as? JsonPrimitive)?.content ?: ""

    /**
     * The manifest of an element of the index, as the product reads it.
     */
    private fun manifestOf(element: JsonObject): ModelPackageManifest =
        ModelPackageManifest(
            name = nameOf(element),
            version = (element["version"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 1,
            url = urlOf(element),
            sha256 = (element["sha256"] as? JsonPrimitive)?.content ?: "",
            size = (element["size"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L,
            license = licenseOf(element),
            author = authorOf(element),
            languages = stringsOf(element, "languages"),
            features = stringsOf(element, "features"),
            tokenizer = (element["tokenizer"] as? JsonPrimitive)?.content ?: "",
            baseModel = null,
            adapter = null,
            minAppVersion = 1,
        )

    /**
     * The strings of a field of an element of the index.
     */
    private fun stringsOf(element: JsonObject, key: String): List<String> {
        val array = element[key] as? JsonArray ?: return emptyList()
        return array.mapNotNull { (it as? JsonPrimitive)?.content }
    }

    /**
     * The files of the tree whose name carries one of the given names.
     *
     * The walk does not enter the directories that hold no file of the product (the history of
     * git, the caches of the build), because the claim of the test is about the files that the
     * product ships.
     */
    private fun filesOfTheTreeThatCarry(names: List<String>): List<String> {
        val root = repoRoot()
        val found = mutableListOf<String>()

        root.walkTopDown().onEnter { dir ->
            !IGNORED_DIRECTORIES.contains(dir.name)
        }.filter { it.isFile }.forEach { file ->
            for (name in names) {
                if (name.isNotEmpty() && file.name.contains(name, ignoreCase = true)) {
                    found.add(file.relativeTo(root).path)
                    break
                }
            }
        }

        return found
    }

    /**
     * The row of the guide that describes a package of the built-in index, with the header of
     * the table that holds it.
     */
    private class GuideRow(val header: List<String>, val cells: List<String>)

    /**
     * The row of the table of the built-in index of the guide that holds the given model.
     *
     * The table is the one whose header names the author and the license: the name of a model
     * may appear in another table of the guide, and that row says nothing about the license.
     */
    private fun rowOfTheGuide(name: String): GuideRow? {
        for (table in tablesOfTheGuide()) {
            val header = table.first()
            if (header.none { it.lowercase().contains(COLUMN_AUTHOR) }) {
                continue
            }
            if (header.none { it.lowercase().contains(COLUMN_LICENSE) }) {
                continue
            }
            for (row in table) {
                if (row.any { unquote(it) == name }) {
                    return GuideRow(header, row)
                }
            }
        }
        return null
    }

    /**
     * The cell of the row of the guide that holds the given column.
     *
     * The column is found by the word of the header: the name of the column is the fact, the
     * order of the columns is only the shape of the table.
     */
    private fun cellOfTheRow(row: GuideRow, column: String): String {
        val index = row.header.indexOfFirst { it.lowercase().contains(column) }
        assertTrue("the table of the guide has no column of " + column, index >= 0)
        assertTrue("the row of the guide holds no cell of " + column, index < row.cells.size)
        return unquote(row.cells[index])
    }

    /**
     * The tables of the guide: the blocks of lines that begin with a bar.
     *
     * The first line of a block is the header of the table: it names the columns.
     */
    private fun tablesOfTheGuide(): List<List<List<String>>> {
        val tables = mutableListOf<List<List<String>>>()
        var table = mutableListOf<List<String>>()

        for (line in File(repoRoot(), GUIDE_FILE).readText().split(Regex("\\r?\\n"))) {
            if (line.trim().startsWith("|")) {
                table.add(cellsOfLine(line))
            } else if (table.isNotEmpty()) {
                tables.add(table)
                table = mutableListOf()
            }
        }
        if (table.isNotEmpty()) {
            tables.add(table)
        }

        return tables
    }

    /**
     * The cells of a line of a table: the bars of the line hold the cells, and the empty
     * pieces at the two ends are dropped.
     */
    private fun cellsOfLine(line: String): List<String> =
        line.trim().split("|").drop(1).dropLast(1).map { it.trim() }

    /**
     * The value of a cell, without the marks of the document.
     */
    private fun unquote(value: String): String =
        value.trim().replace("`", "").trim()

    /**
     * The elements of the built-in index of the product, as they are in the FILE.
     *
     * The elements are read from the document, and not from the manifests that the checker of
     * the product accepts: a broken element must be NAMED by the test that refuses it.
     */
    private fun elementsOfTheIndex(): List<JsonObject> {
        val document = Json.parseToJsonElement(indexOfTheProduct()) as JsonObject
        val packages = document["packages"] as JsonArray
        return packages.map { it as JsonObject }
    }

    /**
     * The name of a model of an element of the index.
     */
    private fun nameOf(element: JsonObject): String =
        (element["name"] as? JsonPrimitive)?.content ?: ""

    /**
     * The license of the artifact of an element of the index.
     */
    private fun licenseOf(element: JsonObject): String =
        (element["license"] as? JsonPrimitive)?.content ?: ""

    /**
     * The reason why the license of a model refuses the built-in index, or nothing when the
     * license is compatible with the distribution of the fork.
     *
     * The rule of the tree: the CONDITIONS of the license of the artifact must be KNOWN and
     * COMPATIBLE with THIS distribution of the fork (free of charge, non-commercial, the
     * artifact is neither modified nor redistributed by the fork).
     *
     * The conditions are read from the table of the licenses that the project knows and from
     * the SYNTHETIC table of the cases of the rule: a license that is in neither table is a
     * license whose conditions the project does not know.
     *
     * @param license the name of the license of the artifact, or null when the license of the
     *   artifact is not declared anywhere.
     */
    private fun reasonWhyTheLicenseRefusesTheIndex(license: String?): String? {
        if (license == null) {
            return "the conditions of the license of its artifact are not known: no license is " +
                "invented and no condition is guessed"
        }
        val conditions = conditionsOf(license)
        if (conditions == null) {
            return "the conditions of the license '" + license + "' are not known: no license is " +
                "invented and no condition is guessed"
        }
        if (conditions.forbidsNonCommercialUse) {
            return "the license '" + license + "' forbids the non-commercial use"
        }
        if (conditions.forbidsRedistribution) {
            return "the license '" + license + "' forbids the redistribution as such"
        }
        return null
    }

    /**
     * The conditions of the license of the given name, or nothing when the project does not
     * know them.
     *
     * The conditions are read from the table of the licenses that the project knows (the
     * licenses that the real candidates of the wave 21 carry) and from the SYNTHETIC table of
     * the cases of the rule (the conditions of the two refusals that no real candidate can
     * reach). A license that is in neither table is a license whose conditions the project
     * does not know.
     *
     * @param license the name of the license.
     */
    private fun conditionsOf(license: String): LicenseConditions? =
        LICENSES.firstOrNull { it.name == license }
            ?: CASES_OF_THE_RULE.firstOrNull { it.name == license }

    /**
     * A COPY of the built-in index of the product, with the given elements added to it.
     *
     * The file of the product is read and never written.
     */
    private fun copyOfTheIndexOfTheProduct(elements: List<Map<String, JsonElement>>): JsonObject {
        val document = Json.parseToJsonElement(indexOfTheProduct()) as JsonObject
        val packages = packagesOf(document)
        return JsonObject(
            mapOf(
                "packages" to JsonArray(
                    packages.toList() + elements.map { element -> JsonObject(element) }
                )
            )
        )
    }

    /**
     * The elements of an index document.
     */
    private fun packagesOf(document: JsonObject): JsonArray =
        document["packages"] as JsonArray

    /**
     * The witness of the built-in index: the index must hold every model that passed the
     * device check, and it must hold nothing else.
     *
     * The list of the errors is empty when the index speaks the truth. A model that is
     * missing from the index is reported, and so is a model that was not verified.
     */
    private fun errorsOfTheIndex(
        index: String,
        verified: List<ModelPackageManifest>,
    ): List<String> {
        val errors = mutableListOf<String>()
        val manifests = BuiltInCatalogIndex.manifests(index)
        for (manifest in verified) {
            val key = manifest.name + "@" + manifest.version
            if (manifests.none { it.name == manifest.name && it.version == manifest.version }) {
                errors += "the model '" + key + "' is missing from the built-in index"
            }
        }
        for (manifest in manifests) {
            val key = manifest.name + "@" + manifest.version
            if (verified.none { it.name == manifest.name && it.version == manifest.version }) {
                errors += "the built-in index declares the model '" + key +
                    "' that was not verified on a device"
            }
        }
        return errors
    }

    /**
     * The sha256 of the bytes of a file.
     */
    private fun sha256Of(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val hex = StringBuilder()
        for (byte in digest) {
            val value = byte.toInt() and 0xFF
            hex.append("0123456789abcdef"[value ushr 4])
            hex.append("0123456789abcdef"[value and 0x0F])
        }
        return hex.toString()
    }

    /**
     * The manifest of the model of the fixture.
     */
    private fun manifest(sha256: String = sha256Of(PAYLOAD)): ModelPackageManifest =
        ModelPackageManifest(
            name = NAME,
            version = VERSION,
            url = URL,
            sha256 = sha256,
            size = PAYLOAD.size.toLong(),
            license = LICENSE,
            author = AUTHOR,
            languages = listOf("en"),
            features = listOf("asr_v1"),
            tokenizer = "whisper-bpe",
            baseModel = null,
            adapter = null,
            minAppVersion = 1,
        )

    /**
     * The element of the index that describes the model of the fixture.
     */
    private fun element(
        name: String = NAME,
        version: Int = VERSION,
        sha256: String = sha256Of(PAYLOAD),
    ): Map<String, JsonElement> = linkedMapOf(
        "name" to JsonPrimitive(name),
        "version" to JsonPrimitive(version),
        "url" to JsonPrimitive(URL),
        "sha256" to JsonPrimitive(sha256),
        "size" to JsonPrimitive(PAYLOAD.size.toLong()),
        "license" to JsonPrimitive(LICENSE),
        "author" to JsonPrimitive(AUTHOR),
        "languages" to JsonArray(listOf(JsonPrimitive("en"))),
        "features" to JsonArray(listOf(JsonPrimitive("asr_v1"))),
        "tokenizer" to JsonPrimitive("whisper-bpe"),
        "base_model" to JsonPrimitive(null as String?),
        "adapter" to JsonPrimitive(null as String?),
        "min_app_version" to JsonPrimitive(1),
    )

    /**
     * The transport that serves the bytes of the file of the fixture.
     */
    private class FakeTransport(private val payload: ByteArray) : ModelPackageTransport {
        override fun open(request: ModelDownloadRequest): ModelDownloadResponse =
            object : ModelDownloadResponse {
                override val statusCode: Int = 200
                override val contentLength: Long? = payload.size.toLong()
                override val contentRangeStart: Long? = null
                override val totalLength: Long? = payload.size.toLong()
                override fun bodyStream(): InputStream = ByteArrayInputStream(payload)
                override fun close() {}
            }
    }
}
