/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.actions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tests of the registration of the action of the transformation of a text.
 *
 * They run on a plain JVM: the registry of the actions is a map of names and of
 * actions, so that no Android class and no Robolectric are needed here.
 */
class TransformActionTest {

    @Test
    fun theActionIsNamedInTheRegistryOfTheActions() {
        // The registry of the actions is the only place where an action is named.
        assertSame(TransformAction, AllActionsMap["transform"])
    }

    @Test
    fun theNameOfTheActionIsUniqueAmongTheActions() {
        val names = AllActions.map { it.name }
        assertEquals(names.size, names.toSet().size)
    }

    @Test
    fun theActionOpensAWindowAndNothingElse() {
        // The action opens the window of the transformation of the task T29.
        assertNotNull(TransformAction.windowImpl)
        assertNull(TransformAction.simplePressImpl)

        // The name and the icon of the action are resources of the application.
        assertTrue("the action has no name", TransformAction.name != 0)
        assertTrue("the action has no icon", TransformAction.icon != 0)
    }
}
