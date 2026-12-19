/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences

/**
 * The migration of the threshold of the autocorrection.
 *
 * CONTRACT-FROZEN. See docs/parallel/contracts.md, the wave 20.
 *
 * The upstream key `lm_autocorrect_threshold` is read ONLY here and inside the transform
 * of the import of the settings. Every other path of the product reads the frozen key
 * `policy_autocorrect_threshold`.
 *
 * The transform is ONE function and it is used in the TWO paths:
 *  - the migration of the permanent DataStore at its initialization;
 *  - the import of the settings in `SettingsExporter.applyImportedPreferences`.
 *
 * The effect of the transform is ONE-TIME and no flag of its completion is introduced: the
 * old key is removed in the SAME transform that transfers the value, therefore the repeated
 * execution has nothing to transfer any more and gives the same result.
 */
object AutocorrectThresholdMigration {

    /** The smallest value that the old key may hold and that may be transferred. */
    const val MINIMUM_TRANSFERABLE: Float = 0.0f

    /** The biggest value that the old key may hold and that may be transferred. */
    const val MAXIMUM_TRANSFERABLE: Float = 25.0f

    /**
     * The transform of the set of the preferences.
     *
     * The presence of a key is checked with [Preferences.contains] on the RAW snapshot:
     * never with a comparison with the default and never with the cached `getSetting()`,
     * that substitutes the default and hides the absence of the key.
     *
     * The rule of the transform:
     *  - if the new key is present, its value stays as it is, including an explicitly
     *    written `4.0f`;
     *  - otherwise, if the old key is present, its value is transferred when it is a
     *    finite number in the range `0.0f..25.0f`, including an explicitly written
     *    `4.0f`;
     *  - otherwise nothing is written and the default `4.0f` stays in force;
     *  - a value that is `NaN`, infinite or outside `0.0f..25.0f` is NOT transferred.
     *
     * The old key is removed in the SAME transform, and every other key of the set stays
     * as it is: `policy_autocorrect_overrides` and the other parameters of the policy are
     * not touched.
     */
    fun transform(preferences: Preferences): Preferences {
        val newKey = ProviderSettings.AutocorrectThreshold.key
        val oldKey = ProviderSettings.LegacyAutocorrectThreshold.key

        // Nothing to migrate: the old key is not in the set.
        if (!preferences.contains(oldKey)) return preferences

        val oldValue = preferences[oldKey] ?: return preferences

        val result = preferences.toMutablePreferences()

        // The old key is removed in the SAME transform that transfers the value: the effect
        // of the transfer is ONE-TIME and the repeated execution gives the same result.
        result.remove(oldKey)

        // The new key wins: when it is present, its value stays as it is, even when it is
        // the default that was written explicitly.
        if (!preferences.contains(newKey) && isTransferable(oldValue)) {
            result[newKey] = oldValue
        }

        return result.toPreferences()
    }

    /**
     * Whether the value of the old key may be transferred to the new key.
     *
     * A value that is `NaN` or infinite is not a number at all, and a value that is
     * outside of the range of the threshold is refused.
     */
    private fun isTransferable(value: Float): Boolean =
        value.isFinite() && value >= MINIMUM_TRANSFERABLE && value <= MAXIMUM_TRANSFERABLE

    /**
     * The migration of the permanent DataStore of the settings.
     *
     * The migration is given to the `PreferenceDataStoreFactory` of `uix/Settings.kt`. It
     * is NOT applied to the temporary `DefaultDataStore` of the direct boot: the
     * preferences of the direct boot are not the preferences of the user.
     */
    val Migration: DataMigration<Preferences> = object : DataMigration<Preferences> {

        override suspend fun shouldMigrate(currentData: Preferences): Boolean =
            currentData.contains(ProviderSettings.LegacyAutocorrectThreshold.key)

        override suspend fun migrate(currentData: Preferences): Preferences =
            transform(currentData)

        override suspend fun cleanUp() {
            // Nothing to clean up: the transform writes the whole set that it reads.
        }
    }
}
