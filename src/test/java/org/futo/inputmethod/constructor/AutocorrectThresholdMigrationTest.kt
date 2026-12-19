/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.constructor

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.engine.AutocorrectThresholdMigration
import org.futo.inputmethod.latin.engine.OfflineSwitchPublisher
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.uix.SettingsExporter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * The threshold of the autocorrection is migrated once, in the store and in the import.
 *
 * CONTRACT-FROZEN. See docs/parallel/contracts.md, the wave 20.
 *
 * The table of the contract is a test, every row of it: the old key
 * `lm_autocorrect_threshold` and the new key `policy_autocorrect_threshold`, the value
 * that the product uses and the state of the old key after the transform.
 *
 * The tests run on a plain JVM: no Robolectric, no device and no Android context. The
 * datastore of the preferences is a fake and the state of the process is observed through
 * [NetworkSwitch], the single holder of that state.
 */
class AutocorrectThresholdMigrationTest {

    /** The frozen key of the threshold: the key the product reads. */
    private val newKey = ProviderSettings.AutocorrectThreshold.key

    /** The legacy key of the upstream: the key the migration reads. */
    private val oldKey = ProviderSettings.LegacyAutocorrectThreshold.key

    @Before
    fun setUp() {
        // The state of the master switch of the network is process wide: it is put back to
        // its default before every test, so that the other suites are not influenced.
        OfflineSwitchPublisher.publishValue(false)
    }

    @After
    fun tearDown() {
        OfflineSwitchPublisher.publishValue(false)
    }

    // ------------------------------------------------- the table of the contract

    @Test
    fun theThresholdStaysAtTheDefaultWhenNoKeyIsPresent() {
        val result = AutocorrectThresholdMigration.transform(snapshot())

        assertNull("the new key must not be written", result[newKey])
        assertFalse("the old key must not be there", result.contains(oldKey))
        assertEquals(4.0f, thresholdOf(result), 0.0f)
    }

    @Test
    fun theValueOfTheOldKeyIsTransferredWhenTheNewKeyIsAbsent() {
        val result = AutocorrectThresholdMigration.transform(snapshot(old = 6.5f))

        assertTrue("the new key must be written", result.contains(newKey))
        assertEquals(6.5f, thresholdOf(result), 0.0f)
        assertFalse("the old key must be removed", result.contains(oldKey))
    }

    @Test
    fun theValueOfTheOldKeyIsTransferredEvenWhenItIsTheDefault() {
        val result = AutocorrectThresholdMigration.transform(snapshot(old = 4.0f))

        // The value was written explicitly: the new key holds it, the default does not
        // stand in for it.
        assertTrue("the new key must be written", result.contains(newKey))
        assertEquals(4.0f, thresholdOf(result), 0.0f)
        assertFalse("the old key must be removed", result.contains(oldKey))
    }

    @Test
    fun theSmallestValueOfTheOldKeyIsTransferred() {
        val result = AutocorrectThresholdMigration.transform(snapshot(old = 0.0f))

        assertTrue("the new key must be written", result.contains(newKey))
        assertEquals(0.0f, thresholdOf(result), 0.0f)
        assertFalse("the old key must be removed", result.contains(oldKey))
    }

    @Test
    fun theBiggestValueOfTheOldKeyIsTransferred() {
        val result = AutocorrectThresholdMigration.transform(snapshot(old = 25.0f))

        assertTrue("the new key must be written", result.contains(newKey))
        assertEquals(25.0f, thresholdOf(result), 0.0f)
        assertFalse("the old key must be removed", result.contains(oldKey))
    }

    @Test
    fun theNewKeyWinsOverTheOldKey() {
        val result = AutocorrectThresholdMigration.transform(snapshot(old = 6.5f, new = 4.0f))

        // The value of the new key stays as it is, even when it is the default that was
        // written explicitly.
        assertTrue("the new key must stay", result.contains(newKey))
        assertEquals(4.0f, thresholdOf(result), 0.0f)
        assertFalse("the old key must be removed", result.contains(oldKey))
    }

    @Test
    fun theNewKeyWinsOverTheOldKeyEvenWhenItHoldsAnotherValue() {
        val result = AutocorrectThresholdMigration.transform(snapshot(old = 6.5f, new = 8.0f))

        assertTrue("the new key must stay", result.contains(newKey))
        assertEquals(8.0f, thresholdOf(result), 0.0f)
        assertFalse("the old key must be removed", result.contains(oldKey))
    }

    @Test
    fun theNewKeyStaysAsItIsWhenTheOldKeyIsAbsent() {
        val result = AutocorrectThresholdMigration.transform(snapshot(new = 7.0f))

        assertTrue("the new key must stay", result.contains(newKey))
        assertEquals(7.0f, thresholdOf(result), 0.0f)
        assertFalse("the old key must not be there", result.contains(oldKey))
    }

    @Test
    fun theValueThatIsNotANumberIsNotTransferred() {
        val result = AutocorrectThresholdMigration.transform(snapshot(old = Float.NaN))

        // Nothing is written: the default of the product stays in force.
        assertNull("the new key must not be written", result[newKey])
        assertEquals(4.0f, thresholdOf(result), 0.0f)
        assertFalse("the old key must be removed", result.contains(oldKey))
    }

    @Test
    fun theValueThatIsOutOfTheRangeIsNotTransferred() {
        val result = AutocorrectThresholdMigration.transform(snapshot(old = 100.0f))

        assertNull("the new key must not be written", result[newKey])
        assertEquals(4.0f, thresholdOf(result), 0.0f)
        assertFalse("the old key must be removed", result.contains(oldKey))
    }

    // ------------------------------------------------------ the effect is ONE-TIME

    @Test
    fun theMigrationIsOneTime() {
        val first = AutocorrectThresholdMigration.transform(snapshot(old = 6.5f))

        assertFalse("the old key must be gone after the transfer", first.contains(oldKey))

        val second = AutocorrectThresholdMigration.transform(first)

        // The repeated execution has nothing to transfer any more and gives the same
        // result: no flag of the completion of the migration is introduced.
        assertEquals("the repeated execution must not change the set", first.asMap().size, second.asMap().size)
        assertEquals(6.5f, thresholdOf(second), 0.0f)
        assertFalse("the old key must stay gone", second.contains(oldKey))
    }

    @Test
    fun theThresholdDoesNotComeBackAfterTheUserResetsIt() {
        val migrated = AutocorrectThresholdMigration.transform(snapshot(old = 6.5f))

        // The user resets the threshold: the key is removed, the default stays in force.
        val reset = migrated.toMutablePreferences()
        reset.remove(newKey)
        val afterReset = reset.toPreferences()

        assertFalse("the reset key must not be there", afterReset.contains(newKey))
        assertEquals(4.0f, thresholdOf(afterReset), 0.0f)

        // The migration runs again: the old key is gone, nothing comes back.
        val again = AutocorrectThresholdMigration.transform(afterReset)

        assertFalse("the old key must stay gone", again.contains(oldKey))
        assertNull("the threshold must not come back", again[newKey])
        assertEquals(4.0f, thresholdOf(again), 0.0f)
    }

    @Test
    fun theOtherKeysOfTheSetStayAsTheyAre() {
        val overrides = "{\"en\": 4.5}"
        val raw = mutablePreferencesOf(
            oldKey to 6.5f,
            ProviderSettings.AutocorrectThresholdOverrides.key to overrides,
            ProviderSettings.OfflineOnly.key to true,
        )

        val result = AutocorrectThresholdMigration.transform(raw)

        assertEquals(6.5f, thresholdOf(result), 0.0f)
        assertEquals(
            "the overrides of the policy must stay as they are",
            overrides,
            result[ProviderSettings.AutocorrectThresholdOverrides.key],
        )
        assertEquals(
            "the master switch of the network must stay as it is",
            true,
            result[ProviderSettings.OfflineOnly.key],
        )
    }

    // ------------------------------------------------------- the migration of the store

    @Test
    fun theMigrationOfThePermanentStoreIsTheSameTransform() = runBlocking {
        val migration = AutocorrectThresholdMigration.Migration

        val old = mutablePreferencesOf(oldKey to 6.5f)
        assertTrue("the store must be migrated", migration.shouldMigrate(old))

        val migrated = migration.migrate(old)
        assertEquals(6.5f, thresholdOf(migrated), 0.0f)
        assertFalse("the old key must be removed", migrated.contains(oldKey))

        // Nothing to migrate any more: the old key is gone.
        assertFalse("the store must not be migrated twice", migration.shouldMigrate(migrated))

        // The migration does nothing to a set that holds no old key.
        val fresh = mutablePreferencesOf(newKey to 7.0f)
        assertFalse("the store must not be migrated", migration.shouldMigrate(fresh))
        assertEquals(7.0f, thresholdOf(migration.migrate(fresh)), 0.0f)
    }

    // ------------------------------------------------------------- the import of the settings

    @Test
    fun theImportOfAnOldBackupTransfersTheThresholdWithoutARestart() = runBlocking {
        val datastore = FakeDataStore()

        // The backup of an old version of the keyboard holds the legacy key.
        val imported = mutablePreferencesOf(
            oldKey to 6.5f,
            ProviderSettings.OfflineOnly.key to false,
        )

        SettingsExporter.applyImportedPreferences(imported, datastore)

        val written = datastore.current
        assertTrue("the threshold must be written under the new key", written.contains(newKey))
        assertEquals(6.5f, thresholdOf(written), 0.0f)
        assertFalse("the old key must be removed", written.contains(oldKey))
    }

    @Test
    fun theImportReadsNothingOutsideTheImportedSet() = runBlocking {
        // The store holds a threshold of its own before the import.
        val datastore = FakeDataStore(mutablePreferencesOf(newKey to 9.0f))

        // The imported set holds the legacy key and no other threshold.
        val imported = mutablePreferencesOf(oldKey to 6.5f)

        SettingsExporter.applyImportedPreferences(imported, datastore)

        // The value of the imported set is the one that is kept: the threshold of the store
        // before the import is not read by the transform.
        val written = datastore.current
        assertTrue("the threshold must be written under the new key", written.contains(newKey))
        assertEquals(6.5f, thresholdOf(written), 0.0f)
    }

    @Test
    fun thePublicationOfTheOfflineSwitchHappensAfterTheImport() = runBlocking {
        // The state of the process before the import: the network is allowed.
        assertTrue(NetworkSwitch.isNetworkAllowed())

        val imported = mutablePreferencesOf(
            oldKey to 6.5f,
            ProviderSettings.OfflineOnly.key to true,
        )

        SettingsExporter.applyImportedPreferences(imported, FakeDataStore())

        // The state of the process follows the imported set at once, without a restart of
        // the process: the paths that follow that state are refused.
        assertFalse(
            "the network must be refused after the import turned the offline mode on",
            NetworkSwitch.isNetworkAllowed(),
        )
    }

    // --------------------------------------------------------------- the shape of the tree

    @Test
    fun theTransformIsOneFunctionAndItIsUsedInTheTwoPaths() {
        val migration = codeOf(sourceOf(MIGRATION))
        val settings = codeOf(sourceOf(SETTINGS))
        val exporter = codeOf(sourceOf(EXPORTER))

        // The transform is declared ONCE.
        assertEquals(
            "the transform must be declared once",
            1,
            Regex("fun transform\\(").findAll(migration).count(),
        )

        // The migration is given to the permanent store of the settings.
        assertTrue(
            "the migration must be given to the PreferenceDataStoreFactory of the settings",
            Regex("migrations\\s*=\\s*listOf\\([^)]*AutocorrectThresholdMigration").containsMatchIn(settings),
        )

        // The import of the settings goes through the SAME transform.
        assertTrue(
            "the import must go through the same transform",
            exporter.contains("AutocorrectThresholdMigration.transform("),
        )
        assertTrue(
            "the state of the master switch must be published from the set that was written",
            exporter.contains("OfflineSwitchPublisher.publishFrom(transformed)"),
        )
    }

    @Test
    fun thePresenceOfTheKeyIsCheckedWithContainsAndNotWithTheDefault() {
        // Only the CODE of the file is checked: the documentation of the file names the
        // getter of the setting, and the getter is not read.
        val migration = codeOf(sourceOf(MIGRATION))

        assertTrue(
            "the presence of the key must be checked with contains",
            migration.contains("contains(oldKey)"),
        )
        assertFalse(
            "the migration must not read the setting with the cached value",
            migration.contains("getSetting"),
        )
        assertFalse(
            "the migration must not compare the value with the default",
            migration.contains(".default"),
        )
    }

    @Test
    fun theMigrationBelongsToThePermanentStoreAndNotToTheTemporaryOne() {
        val settings = sourceOf(SETTINGS)

        val start = settings.indexOf("private object DefaultDataStore")
        val end = settings.indexOf("private var unlockedDataStore")
        assertTrue("the temporary store of the direct boot was not found", start >= 0 && end > start)

        assertFalse(
            "the migration must not be applied to the temporary store of the direct boot",
            settings.substring(start, end).contains("AutocorrectThresholdMigration"),
        )

        val unlocked = settings.indexOf("fun forceUnlockDatastore")
        assertTrue("the permanent store was not found", unlocked >= 0)
        assertTrue(
            "the migration must belong to the permanent store",
            settings.substring(unlocked).contains("AutocorrectThresholdMigration"),
        )
    }

    // --------------------------------------------------------------------- helpers

    /**
     * The raw snapshot of the preferences: only the keys that are given are there.
     *
     * A key that is not given is ABSENT: the snapshot is built without it, so that the
     * presence of the key is a fact of the set and not a comparison with a default.
     */
    private fun snapshot(old: Float? = null, new: Float? = null): Preferences {
        val pairs = mutableListOf<Preferences.Pair<*>>()
        if (old != null) pairs.add(oldKey.to(old))
        if (new != null) pairs.add(newKey.to(new))
        return mutablePreferencesOf(*pairs.toTypedArray())
    }

    /**
     * The threshold that the product uses for the given set: the value of the new key, or
     * the default of the product when the key is not there.
     */
    private fun thresholdOf(preferences: Preferences): Float =
        preferences[newKey] ?: ProviderSettings.AutocorrectThreshold.default

    /** The root of the repository, the one the sources of the product live in. */
    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, "NOTICE").isFile &&
                File(dir, "java/src/org/futo/inputmethod/latin/engine").isDirectory
            ) {
                return dir
            }
            dir = dir.parentFile
        }
        throw AssertionError("the root of the repository was not found")
    }

    /** The source of the file of the tree, at the given path. */
    private fun sourceOf(path: String): String = File(repoRoot(), path).readText()

    /**
     * The CODE of the source, without the comments.
     *
     * The check of the shape of the tree is a check of the code: the documentation of a
     * file may name a symbol that the file does not use.
     */
    private fun codeOf(source: String): String = source
        .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), " ")
        .replace(Regex("//[^\\r\\n]*"), " ")

    /**
     * The datastore of the preferences of the test: it keeps the set of the preferences in
     * memory and writes nothing on the disk.
     */
    private class FakeDataStore(
        initial: Preferences = mutablePreferencesOf(),
    ) : DataStore<Preferences> {

        private val state: MutableStateFlow<Preferences> = MutableStateFlow(initial)

        override val data: Flow<Preferences> = state

        override suspend fun updateData(
            transform: suspend (t: Preferences) -> Preferences,
        ): Preferences {
            val updated = transform(state.value)
            state.value = updated
            return updated
        }

        /** The set of the preferences that the datastore holds. */
        val current: Preferences get() = state.value
    }

    private companion object {

        /** The file of the migration of the threshold. */
        const val MIGRATION =
            "java/src/org/futo/inputmethod/latin/engine/AutocorrectThresholdMigration.kt"

        /** The file of the store of the settings. */
        const val SETTINGS = "java/src/org/futo/inputmethod/latin/uix/Settings.kt"

        /** The file of the import of the settings. */
        const val EXPORTER = "java/src/org/futo/inputmethod/latin/uix/SettingsExporter.kt"
    }
}
