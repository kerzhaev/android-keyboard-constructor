/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.constructor

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.URLDecoder

/**
 * The witness of the checks on the device is checked by a test of the tree.
 *
 * The checks 7, 9 and 10 of a model are confirmed ON THE DEVICE, not on the build
 * machine. The witness of that confirmation lives in the tree: the document
 * `docs/device-checks.md`. A witness without a test is a note in a chat, not a
 * witness, therefore this test reads that document and checks its content.
 *
 * The test reads ONLY the witness. It reads no file of the implementation
 * (the sources of the product, under `java/src` and under `native`): a document is not
 * a source, and the guard of the closed list of the proofs of the structure
 * (`M3SourceReadingProofsTest`) watches
 * the tree of the tests. This test proves what it reads, therefore it is not one
 * of the eight files of the clause of the contract.
 *
 * The claims of the test:
 *
 *  - the witness holds at least one model and at least one device;
 *  - the witness declares the number of the confirmed models, and every model of
 *    the list has a block, and every block has a model of the list;
 *  - every model names its name, its version, its license, its build (the version
 *    name AND the sha256 of the apk), the size of that apk and its device;
 *  - every model holds the observations of the three checks 7, 9 and 10, and every
 *    observation names the date of the observation and the journal of it;
 *  - the sha256 of the build is a string of 64 hexadecimal characters, and the size
 *    of the apk is a number;
 *  - a model whose check is missing from the witness is a FAILURE, not a warning:
 *    the last test of this file proves it on a copy of the witness that is built
 *    in the memory of the test, without touching the tree.
 */
class DeviceChecksWitnessTest {

    private companion object {

        /** The witness: the document that this test checks. */
        const val WITNESS_FILE = "docs/device-checks.md"

        /** The tree of the tests: the mark of the root of the repository. */
        const val TEST_TREE = "src/test"

        /** The heading of the section that names the device. */
        const val SECTION_DEVICE = "The device"

        /** The heading of the section that names the build on the device. */
        const val SECTION_BUILD = "The build on the device"

        /** The heading of the section that lists the confirmed models. */
        const val SECTION_MODELS = "The confirmed models"

        /** The prefix of the heading of the block of a model. */
        const val HEADING_MODEL = "Model "

        /** The label of the row that names the device of the observation. */
        const val ROW_DEVICE = "The manufacturer and the model of the device"

        /** The label of the row that names the version of the build. */
        const val ROW_VERSION_NAME = "The version name"

        /** The label of the row that names the model. */
        const val ROW_NAME = "The name"

        /** The label of the row that names the version of the model. */
        const val ROW_VERSION = "The version"

        /** The label of the row that names the license of the model. */
        const val ROW_LICENSE = "The license"

        /** The label of the row that names the build of the observation. */
        const val ROW_BUILD = "The build"

        /** The label of the row that names the sha256 of the apk of the build. */
        const val ROW_SHA256 = "The sha256 of the APK"

        /** The label of the row that names the size of the apk of the build. */
        const val ROW_SIZE = "The size of the APK"

        /** The label of the row that names the device of the model. */
        const val ROW_DEVICE_OF_THE_MODEL = "The device"

        /** The three checks that a confirmed model holds. */
        val CHECKS = listOf(7, 9, 10)

        /** The sha256 of a file: sixty four hexadecimal characters. */
        val SHA256 = Regex("[A-Fa-f0-9]{64}")

        /** A date of an observation. */
        val DATE = Regex("\\d{4}-\\d{2}-\\d{2}")

        /** The path of a journal of an observation. */
        val JOURNAL = Regex("tmp-dl/live-out/[A-Za-z0-9._-]+")

        /** The number of the confirmed models that the witness declares. */
        val DECLARED_NUMBER = Regex("The number of the confirmed models:\\s*(\\d+)")

        /** The heading of a section of the second level. */
        val HEADING = Regex("^##\\s+(.+)$")

        /** The heading of a section of the third level. */
        val SUBHEADING = Regex("^###\\s+(.+)$")

        /** A name in the marks of the document. */
        val NAME = Regex("`([^`]+)`")

        /** A version of a model. */
        val VERSION = Regex("^\\d+$")

        /** The size of an apk: a number of bytes. */
        val SIZE = Regex("(\\d+)\\s*bytes")
    }

    /**
     * The witness holds at least one model and at least one device.
     *
     * A witness without a model witnesses nothing, and a witness without a device
     * does not say WHERE the observation was made.
     */
    @Test
    fun theWitnessHoldsAtLeastOneModelAndAtLeastOneDevice() {
        val errors = errorsOf(witness()).filter { it.startsWith("[structure]") }

        assertTrue(
            "the witness does not hold a model and a device: " + errors.joinToString("; "),
            errors.isEmpty(),
        )
    }

    /**
     * Every confirmed model of the list of the witness has a block, and every
     * block of the witness is a model of the list.
     *
     * The list and the blocks are the two sides of the same statement. A block
     * that was removed from the witness without the list is a witness that hides
     * a model, and the test must say so.
     */
    @Test
    fun everyConfirmedModelOfTheListHasABlockInTheWitness() {
        val errors = errorsOf(witness()).filter { it.startsWith("[summary]") }

        assertTrue(
            "the list of the confirmed models does not agree with the blocks of the witness: " +
                errors.joinToString("; "),
            errors.isEmpty(),
        )
    }

    /**
     * Every model names its name, its version, its license, its build and its device.
     *
     * A block that names no build, or no device, does not say on what the model
     * was observed: the check would be a check of nothing.
     */
    @Test
    fun everyModelNamesItsNameItsVersionItsLicenseItsBuildAndItsDevice() {
        val errors = errorsOf(witness()).filter { it.startsWith("[model]") }

        assertTrue(
            "a model of the witness names no name, version, license, build or device: " +
                errors.joinToString("; "),
            errors.isEmpty(),
        )
    }

    /**
     * Every model holds the observations of the three checks 7, 9 and 10.
     *
     * A model whose check is missing from the witness is a FAILURE, not a warning:
     * the errors of this test are failures of JUnit, and the last test of this file
     * proves it on a copy of the witness.
     */
    @Test
    fun everyModelHoldsTheObservationsOfTheThreeChecks() {
        val errors = errorsOf(witness()).filter { it.startsWith("[checks]") }

        assertTrue(
            "a model of the witness holds no observation of the check 7, 9 or 10: " +
                errors.joinToString("; "),
            errors.isEmpty(),
        )
    }

    /**
     * The sha256 of the build is a sha256, and the size of the apk is a number.
     *
     * A sha256 that is not a sha256 names no file, and a size that is not a number
     * measures nothing.
     */
    @Test
    fun theSha256OfTheBuildIsASha256AndTheSizeOfTheApkIsANumber() {
        val errors = errorsOf(witness()).filter { it.startsWith("[digest]") }

        assertTrue(
            "the sha256 of the build is not a sha256, or the size of the apk is not a number: " +
                errors.joinToString("; "),
            errors.isEmpty(),
        )
    }

    /**
     * A model whose check is missing from the witness is a FAILURE, not a warning.
     *
     * The proof is made on a COPY of the witness that lives in the memory of the
     * test: the file of the tree is never written. The copy loses the observation
     * of the check 9 of the first model, and the same rules that judge the witness
     * of the tree must report it.
     */
    @Test
    fun aModelWithoutACheckIsAFailureAndNotAWarning() {
        val text = witness()

        val errorsOfTheTree = errorsOf(text).filter { it.startsWith("[checks]") }
        assertTrue(
            "the witness of the tree holds errors of the checks: " + errorsOfTheTree.joinToString("; "),
            errorsOfTheTree.isEmpty(),
        )

        val withoutTheCheck = removeTheSubsection(text, "Check 9")
        val errors = errorsOf(withoutTheCheck).filter { it.startsWith("[checks]") }

        assertTrue(
            "a model without the observation of the check 9 is not reported at all",
            errors.isNotEmpty(),
        )
        assertTrue(
            "the error of a model without the observation of the check 9 does not name the check: " +
                errors.joinToString("; "),
            errors.any { it.contains("check 9") },
        )
    }

    // =====================================================================================
    // The rules of the witness
    // =====================================================================================

    /**
     * The errors of a witness: every rule that the witness breaks, with its tag.
     *
     * The rules are a PURE function of the text of the witness, therefore the test
     * can judge a copy of the witness that lives in the memory of the test.
     *
     * @param text the text of the witness.
     * @return the errors, each one with its tag in front.
     */
    private fun errorsOf(text: String): List<String> {
        val errors = mutableListOf<String>()
        val sections = sectionsOf(text)
        val models = sections.filter { it.heading.startsWith(HEADING_MODEL) }
        val device = sections.firstOrNull { it.heading == SECTION_DEVICE }
        val build = sections.firstOrNull { it.heading == SECTION_BUILD }
        val summary = sections.firstOrNull { it.heading == SECTION_MODELS }

        val deviceName = device?.let { rowValue(it, ROW_DEVICE) }
        val versionName = build?.let { rowValue(it, ROW_VERSION_NAME) }

        if (models.isEmpty()) {
            errors.add("[structure] the witness holds no block of a model")
        }
        if (device == null) {
            errors.add("[structure] the witness holds no section of the device")
        } else if (deviceName.isNullOrEmpty()) {
            errors.add("[structure] the witness names no device")
        }
        if (build == null) {
            errors.add("[structure] the witness holds no section of the build")
        } else if (versionName.isNullOrEmpty()) {
            errors.add("[structure] the witness names no version of the build")
        }

        if (summary == null) {
            errors.add("[summary] the witness holds no section of the confirmed models")
        } else {
            val declared = DECLARED_NUMBER.find(summary.lines.joinToString("\n"))
                ?.groupValues?.get(1)?.toIntOrNull()
            if (declared == null) {
                errors.add("[summary] the witness declares no number of the confirmed models")
            } else if (declared != models.size) {
                errors.add(
                    "[summary] the witness declares " + declared + " confirmed models and holds " +
                        models.size + " blocks of models",
                )
            }
            val named = modelNamesOfTheList(summary)
            for (name in named) {
                if (models.none { nameOf(it) == name }) {
                    errors.add("[summary] the model '" + name + "' has no block in the witness")
                }
            }
            for (model in models) {
                val name = nameOf(model)
                if (name != null && name !in named) {
                    errors.add(
                        "[summary] the block of the model '" + name +
                            "' is not in the list of the confirmed models",
                    )
                }
            }
        }

        for (model in models) {
            errors.addAll(errorsOfTheModel(model, deviceName, versionName))
        }

        if (build != null) {
            val sha = rowValue(build, ROW_SHA256)
            if (sha == null || !SHA256.containsMatchIn(sha)) {
                errors.add("[digest] the sha256 of the build of the device is not a sha256")
            }
            val size = rowValue(build, ROW_SIZE)
            if (size == null || SIZE.find(size) == null) {
                errors.add("[digest] the size of the apk of the build of the device is not a number")
            }
        }

        return errors
    }

    /**
     * The errors of the block of a model.
     *
     * @param model the block of the model.
     * @param deviceName the device that the witness names, or null when it names none.
     * @param versionName the version of the build that the witness names, or null.
     * @return the errors, each one with its tag in front.
     */
    private fun errorsOfTheModel(
        model: Section,
        deviceName: String?,
        versionName: String?,
    ): List<String> {
        val errors = mutableListOf<String>()
        val name = nameOf(model) ?: ""

        val rowName = rowValue(model, ROW_NAME)
        if (rowName.isNullOrEmpty()) {
            errors.add("[model] the model '" + name + "' names no name")
        } else if (rowName != name) {
            errors.add("[model] the model '" + name + "' names '" + rowName + "' in its row of the name")
        }

        val version = rowValue(model, ROW_VERSION)
        if (version == null || !VERSION.matches(version)) {
            errors.add("[model] the model '" + name + "' names no version")
        }

        val license = rowValue(model, ROW_LICENSE)
        if (license.isNullOrEmpty()) {
            errors.add("[model] the model '" + name + "' names no license")
        }

        val modelBuild = rowValue(model, ROW_BUILD)
        if (modelBuild.isNullOrEmpty()) {
            errors.add("[model] the model '" + name + "' names no build")
        } else if (!versionName.isNullOrEmpty() && !modelBuild.contains(versionName)) {
            errors.add(
                "[model] the model '" + name + "' names the build '" + modelBuild +
                    "' and not the build of the device",
            )
        }

        val modelDevice = rowValue(model, ROW_DEVICE_OF_THE_MODEL)
        if (!deviceName.isNullOrEmpty() && (modelDevice == null || !modelDevice.contains(deviceName))) {
            errors.add("[model] the model '" + name + "' names no device")
        }

        val sha = rowValue(model, ROW_SHA256)
        if (sha == null || !SHA256.containsMatchIn(sha)) {
            errors.add(
                "[digest] the sha256 of the build of the model '" + name +
                    "' is not a string of 64 hexadecimal characters",
            )
        }

        val size = rowValue(model, ROW_SIZE)
        if (size == null || SIZE.find(size) == null) {
            errors.add("[digest] the size of the apk of the model '" + name + "' is not a number")
        }

        val subsections = subsectionsOf(model)
        for (check in CHECKS) {
            val subsection = subsections.firstOrNull {
                it.heading == "Check " + check || it.heading.startsWith("Check " + check + " ")
            }
            if (subsection == null) {
                errors.add("[checks] the model '" + name + "' holds no observation of the check " + check)
                continue
            }
            val body = subsection.lines.joinToString("\n")
            if (!DATE.containsMatchIn(body)) {
                errors.add(
                    "[checks] the observation of the check " + check + " of the model '" + name +
                        "' names no date",
                )
            }
            if (!JOURNAL.containsMatchIn(body)) {
                errors.add(
                    "[checks] the observation of the check " + check + " of the model '" + name +
                        "' names no journal",
                )
            }
        }

        return errors
    }

    // =====================================================================================
    // The parsing of the witness
    // =====================================================================================

    /**
     * A section of the witness: its heading and its lines.
     *
     * @param heading the heading of the section, without the marks of the document.
     * @param lines the lines of the body of the section.
     */
    private class Section(val heading: String, val lines: List<String>)

    /**
     * The sections of a witness, cut by the headings of the second level.
     */
    private fun sectionsOf(text: String): List<Section> {
        val sections = mutableListOf<Section>()
        var heading: String? = null
        var lines = mutableListOf<String>()
        for (line in text.split(Regex("\\r?\\n"))) {
            val match = HEADING.find(line)
            if (match != null) {
                if (heading != null) {
                    sections.add(Section(heading!!, lines))
                }
                heading = match.groupValues[1].trim()
                lines = mutableListOf()
            } else if (heading != null) {
                lines.add(line)
            }
        }
        if (heading != null) {
            sections.add(Section(heading, lines))
        }
        return sections
    }

    /**
     * The subsections of a section, cut by the headings of the third level.
     */
    private fun subsectionsOf(section: Section): List<Section> {
        val sections = mutableListOf<Section>()
        var heading: String? = null
        var lines = mutableListOf<String>()
        for (line in section.lines) {
            val match = SUBHEADING.find(line)
            if (match != null) {
                if (heading != null) {
                    sections.add(Section(heading!!, lines))
                }
                heading = match.groupValues[1].trim()
                lines = mutableListOf()
            } else if (heading != null) {
                lines.add(line)
            }
        }
        if (heading != null) {
            sections.add(Section(heading, lines))
        }
        return sections
    }

    /**
     * The value of the row of a section that carries the given label.
     *
     * @return the value without the marks of the document, or null when the section
     *         holds no row of that label.
     */
    private fun rowValue(section: Section, label: String): String? {
        for (line in section.lines) {
            if (!line.trim().startsWith("|")) {
                continue
            }
            val cells = line.trim().split("|").drop(1).dropLast(1).map { it.trim() }
            if (cells.size < 2) {
                continue
            }
            if (unquote(cells[0]).equals(label, ignoreCase = true)) {
                return unquote(cells[1])
            }
        }
        return null
    }

    /**
     * The names of the models of the list of the confirmed models.
     */
    private fun modelNamesOfTheList(summary: Section): List<String> {
        val names = mutableListOf<String>()
        for (line in summary.lines) {
            if (!line.trim().startsWith("|")) {
                continue
            }
            val cells = line.trim().split("|").drop(1).dropLast(1).map { it.trim() }
            if (cells.size < 3) {
                continue
            }
            val value = unquote(cells[0])
            if (value.isEmpty() || value.startsWith("-") || value.equals("The model", ignoreCase = true)) {
                continue
            }
            if (!names.contains(value)) {
                names.add(value)
            }
        }
        return names
    }

    /**
     * The name of the model of a block: the name in the marks of the heading.
     */
    private fun nameOf(section: Section): String? {
        val match = NAME.find(section.heading)
        return match?.groupValues?.get(1)?.trim()
    }

    /**
     * The value of a cell of the witness, without the marks of the document.
     */
    private fun unquote(value: String): String = value.trim().trim('`').trim()

    /**
     * A copy of the witness that lost a subsection: the copy lives in the memory
     * of the test, and the file of the tree is never written.
     *
     * @param text the text of the witness.
     * @param heading the heading of the subsection that the copy loses, the first one.
     * @return the text of the copy.
     */
    private fun removeTheSubsection(text: String, heading: String): String {
        val lines = text.split(Regex("\\r?\\n"))
        val kept = mutableListOf<String>()
        var index = 0
        var removed = false
        while (index < lines.size) {
            val line = lines[index]
            if (!removed && line.startsWith("### ") && line.contains(heading)) {
                removed = true
                index++
                while (index < lines.size && !lines[index].startsWith("### ") && !lines[index].startsWith("## ")) {
                    index++
                }
                continue
            }
            kept.add(line)
            index++
        }
        return kept.joinToString("\n")
    }

    // =====================================================================================
    // The places of the tree
    // =====================================================================================

    /**
     * The witness of the checks on the device: the document that this test checks.
     */
    private fun witness(): String {
        val file = File(repoRoot(), WITNESS_FILE)
        assertTrue("the witness of the checks on the device is missing: " + WITNESS_FILE, file.isFile)
        return file.readText()
    }

    /**
     * The root of the repository, the one the witness lives in.
     */
    private fun repoRoot(): File {
        val starts = listOf(File("").absoluteFile, codeLocation())
        for (start in starts) {
            var directory: File? = start
            while (directory != null) {
                if (File(directory, WITNESS_FILE).isFile && File(directory, TEST_TREE).isDirectory) {
                    return directory
                }
                directory = directory.parentFile
            }
        }
        throw AssertionError("the root of the repository was not found")
    }

    /**
     * The place of the classes of the test, the directory of the build of the tree.
     */
    private fun codeLocation(): File? = try {
        val location = DeviceChecksWitnessTest::class.java.protectionDomain?.codeSource?.location
        if (location == null) null else File(URLDecoder.decode(location.path, "UTF-8"))
    } catch (e: Exception) {
        null
    }
}
