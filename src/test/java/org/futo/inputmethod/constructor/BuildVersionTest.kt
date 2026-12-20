/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */
package org.futo.inputmethod.constructor

import org.futo.inputmethod.latin.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The version of the build is a real one.
 *
 * The rule of the tree: the code of the version GROWS with the commits of the branch that is
 * BUILT, and the name of the version NAMES the commit that is built, so that a build of a device
 * can be traced to a commit. The environment variables of the CI keep their priority.
 *
 * The build names ONE commit: the SHA of the commit that the build read is in the field
 * BUILD_COMMIT_SHA, and the code and the name of the version speak about that commit. The tests
 * measure the version of the build against the history of THAT commit, and not against the HEAD
 * of the moment of the test: the HEAD can move while the build and the tests run (a commit lands
 * in the middle of the run), and a test that reads a moving HEAD fails for a reason that has
 * nothing to do with the product.
 */
class BuildVersionTest {

    /**
     * The code of the version of the build is a positive integer: a store refuses an upload
     * whose code is not positive, and the packages that ask for a newer application are
     * refused when the code is 1.
     */
    @Test
    fun theVersionCodeOfTheBuildIsPositive() {
        assertTrue(
            "the version code of the build is not a positive integer: " + BuildConfig.VERSION_CODE,
            BuildConfig.VERSION_CODE > 0,
        )
    }

    /**
     * The code of the version is the number of the commits of the branch that is built, so that
     * every commit of the branch grows it.
     */
    @Test
    fun theVersionCodeOfTheBuildIsTheNumberOfTheCommitsOfTheBranchThatIsBuilt() {
        if (theEnvironmentSetsTheCode()) {
            return
        }
        val sha = theCommitThatIsBuilt() ?: return
        val commits = commitsOf(sha)
            ?: throw AssertionError("git rev-list --count " + sha + " answered nothing")

        assertEquals(
            "the version code of the build is not the number of the commits of the branch that is built",
            commits.toLong(),
            BuildConfig.VERSION_CODE.toLong(),
        )
    }

    /**
     * The code of the version is NOT the number of the commits of a branch whose name is written
     * in the build script: the branch `master` holds one commit, therefore the code of such a
     * build never grows and the product can never be updated.
     */
    @Test
    fun theVersionCodeOfTheBuildIsNotTheNumberOfTheCommitsOfTheMasterBranch() {
        if (theEnvironmentSetsTheCode()) {
            return
        }
        val commitsOfMaster = commitsOf("master") ?: return

        assertNotEquals(
            "the version code of the build is the number of the commits of the branch 'master': "
                + "the code does not grow with the branch that is built",
            commitsOfMaster.toLong(),
            BuildConfig.VERSION_CODE.toLong(),
        )
    }

    /**
     * The environment variable of the CI keeps its priority: when it is set, it is the code of
     * the build.
     */
    @Test
    fun theEnvironmentKeepsItsPriorityOverTheCodeOfTheBranch() {
        val expected = theCodeOfTheEnvironment() ?: return

        assertEquals(
            "the environment variable VERSION_CODE does not keep its priority over the branch",
            expected.toLong(),
            BuildConfig.VERSION_CODE.toLong(),
        )
    }

    /**
     * The name of the version is not empty and is not the 0.0.0 of a tree that has no tag.
     */
    @Test
    fun theVersionNameOfTheBuildIsNotEmptyAndNotTheZeroOne() {
        val name = BuildConfig.VERSION_NAME

        assertTrue("the name of the version of the build is empty", name.isNotBlank())
        assertFalse(
            "the name of the version of the build is 0.0.0: " + name,
            name == "0.0.0" || name.startsWith("0.0.0-"),
        )
    }

    /**
     * The name of the version names the commit that is built, so that a build of a device can be
     * traced to a commit.
     */
    @Test
    fun theVersionNameOfTheBuildNamesTheCommitThatIsBuilt() {
        if (theEnvironmentSetsTheName()) {
            return
        }
        val sha = theCommitThatIsBuilt() ?: return
        val short = shortShaOf(sha)

        assertTrue(
            "the name of the version of the build does not name the commit that is built: "
                + BuildConfig.VERSION_NAME,
            BuildConfig.VERSION_NAME.contains(short),
        )
    }

    /**
     * The name of the version is a name, not a path: the name of a branch can hold a slash
     * ("feature/x"), and the name of the version goes into the manifest and into the name of
     * the variant of the build. A slash in it would turn the name into a directory.
     */
    @Test
    fun theVersionNameOfTheBuildHoldsNoSlash() {
        if (theEnvironmentSetsTheName()) {
            return
        }

        assertFalse(
            "the name of the version of the build holds a slash: " + BuildConfig.VERSION_NAME,
            BuildConfig.VERSION_NAME.contains("/"),
        )
    }

    /**
     * The build names the commit that it built: the field holds the whole SHA of a commit of the
     * history of the tree that is checked out. A build can therefore be traced to a commit even
     * when the HEAD moves after the build.
     */
    @Test
    fun theBuildNamesTheCommitThatItBuilt() {
        val sha = theCommitThatIsBuilt() ?: return

        assertTrue(
            "the SHA of the commit that is built is not a whole SHA: " + sha,
            sha.matches(Regex("[0-9a-f]{40}")),
        )
        assertTrue(
            "the commit that is built is not in the history of the tree that is checked out: " + sha,
            isAncestorOfHead(sha),
        )
    }
    // ------------------------------------------------------ the helpers of the test

    /**
     * The SHA of the commit that the build read: the field that the build wrote into its own
     * BuildConfig. It is empty when the build had no git (a source archive), and then there is
     * nothing to measure.
     */
    private fun theCommitThatIsBuilt(): String? =
        BuildConfig.BUILD_COMMIT_SHA.trim().ifEmpty { null }

    /**
     * The short form of the SHA, the way the name of the version writes it.
     */
    private fun shortShaOf(sha: String): String = git("rev-parse", "--short", sha)

    /**
     * Whether the commit is in the history of the HEAD of the tree that is checked out.
     */
    private fun isAncestorOfHead(sha: String): Boolean {
        val process = ProcessBuilder(listOf("git", "merge-base", "--is-ancestor", sha, "HEAD"))
            .directory(repoRoot())
            .redirectErrorStream(true)
            .start()
        process.inputStream.readBytes()
        if (!process.waitFor(60, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            throw AssertionError("git merge-base --is-ancestor did not answer in time")
        }
        // 0: the commit is an ancestor of the HEAD. 1: it is not. Anything else is a failure.
        return when (process.exitValue()) {
            0 -> true
            1 -> false
            else -> throw AssertionError(
                "git merge-base --is-ancestor failed with the code " + process.exitValue()
            )
        }
    }

    /**
     * The number of the commits of the branch that is named: the chain of its first parent.
     */
    private fun commitsOf(branch: String): Int? {
        val answer = gitOrNull("rev-list", "--first-parent", "--count", branch)

        return answer?.toIntOrNull()
            ?: if (answer == null) null
            else throw AssertionError("git rev-list --count " + branch + " answered: " + answer)
    }

    /** Whether the environment of the build sets the code of the version. */
    private fun theEnvironmentSetsTheCode(): Boolean = theCodeOfTheEnvironment() != null

    /** The code of the version that the environment of the build sets, when it sets one. */
    private fun theCodeOfTheEnvironment(): Int? =
        System.getenv("VERSION_CODE")?.trim()?.toIntOrNull()

    /** Whether the environment of the build sets the name of the version. */
    private fun theEnvironmentSetsTheName(): Boolean =
        System.getenv("VERSION_NAME")?.trim()?.isNotEmpty() == true

    /**
     * The answer of git: the text that it prints. The failure of git is the failure of the test.
     */
    private fun git(vararg args: String): String =
        gitOrNull(*args)
            ?: throw AssertionError("git " + args.joinToString(" ") + " failed")

    /**
     * The answer of git, or nothing when git cannot answer: a branch that is not in the tree has
     * no number of commits, and the test that asks for it has nothing to measure.
     */
    private fun gitOrNull(vararg args: String): String? {
        val process = ProcessBuilder(listOf("git") + args)
            .directory(repoRoot())
            .redirectErrorStream(true)
            .start()
        val answer = process.inputStream.bufferedReader().readText().trim()
        if (!process.waitFor(60, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            throw AssertionError("git " + args.joinToString(" ") + " did not answer in time")
        }
        if (process.exitValue() != 0) {
            return null
        }
        return answer
    }

    /** The root of the repository, the one the sources of the product live in. */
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

    private companion object {

        /** The file that marks the root of the repository. */
        const val PRODUCT_FILE = "java/src/org/futo/inputmethod/latin/engine/ModelPackageManifest.kt"
    }
}
