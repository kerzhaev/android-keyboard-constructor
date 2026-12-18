/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.actions

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.futo.inputmethod.latin.LatinIME
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.uix.Action
import org.futo.inputmethod.latin.uix.ActionWindow
import org.futo.inputmethod.latin.uix.KeyboardManagerForAction
import org.futo.inputmethod.latin.uix.settings.pages.transform.TransformTextAction

/**
 * The action that transforms the text the user selected in the editor.
 *
 * The action opens the action of the transformation of the task T29 with the
 * text that the user has selected in the editor of the keyboard. It registers
 * itself nowhere: the registry of the actions is the only place where an
 * action is named.
 */
val TransformAction = Action(
    icon = R.drawable.edit_text,
    name = R.string.transform_settings_title,
    simplePressImpl = null,
    persistentState = null,
    canShowKeyboard = true,
    windowImpl = { manager, _ ->
        // The text is read once, when the action opens: the selection of the
        // editor belongs to the moment the user pressed the action.
        val text = selectedTextOf(manager)

        object : ActionWindow() {
            @Composable
            override fun windowName(): String {
                return stringResource(R.string.transform_settings_title)
            }

            @Composable
            override fun WindowContents(keyboardShown: Boolean) {
                TransformTextAction(text)
            }
        }
    }
)

/**
 * The text that the user has selected in the editor of the keyboard.
 *
 * The editor is reached the way the screen of the transformation reaches it:
 * through the connection of the input method of the service. The text is empty
 * when nothing is selected or when there is no connection: the screen of the
 * transformation tells the user that there is no text to transform.
 */
private fun selectedTextOf(manager: KeyboardManagerForAction): String {
    val connection = (manager.getContext() as? LatinIME)?.currentInputConnection ?: return ""
    return connection.getSelectedText(0)?.toString() ?: ""
}
