/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.constructor

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.uix.settings.NavigationItemStyle
import org.futo.inputmethod.latin.uix.settings.UserSetting
import org.futo.inputmethod.latin.uix.settings.UserSettingsMenu
import org.futo.inputmethod.latin.uix.settings.pages.modelmanager.CatalogScreen
import org.futo.inputmethod.latin.uix.settings.pages.provider.ProviderLogScreen
import org.futo.inputmethod.latin.uix.settings.pages.provider.ProviderSettingsScreen
import org.futo.inputmethod.latin.uix.settings.pages.quality.QualityScreen
import org.futo.inputmethod.latin.uix.settings.pages.transform.TransformSettingsScreen
import org.futo.inputmethod.latin.uix.settings.pages.tts.TtsSettingsScreen
import org.futo.inputmethod.latin.uix.settings.userSettingNavigationItem

/**
 * The routes of the constructor.
 *
 * The names of the routes live here and nowhere else: the menu of the settings and
 * the graph of the navigator both take them from this object, so that the menu and
 * the navigator cannot disagree about the route of a screen.
 */
object ConstructorRoutes {
    /** The route of the group of the constructor itself. */
    const val MENU = "constructor"

    /** The route of the settings of the network provider. */
    const val PROVIDER = "constructor/provider"

    /** The route of the catalog of the model packages. */
    const val CATALOG = "constructor/catalog"

    /** The route of the journal of the requests to the provider. */
    const val PROVIDER_LOG = "constructor/providerLog"

    /** The route of the statistics of the quality of the predictions. */
    const val QUALITY = "constructor/quality"

    /** The route of the settings of the transformation of a text. */
    const val TRANSFORM = "constructor/transform"

    /** The settings of the synthesis of the speech. */
    const val TTS = "constructor/tts"

    /** The six routes of the screens of the constructor, in the order of the menu. */
    val ALL = listOf(PROVIDER, CATALOG, PROVIDER_LOG, QUALITY, TRANSFORM, TTS)
}

/**
 * One screen of the constructor: its title in the menu, the route it opens and the
 * item of the menu that opens it.
 *
 * The item and the route are built together, so that an item cannot lose its way.
 */
data class ConstructorScreen(
    @StringRes val title: Int,
    val route: String,
    @DrawableRes val icon: Int? = null,
    /**
     * The screen that the route opens.
     *
     * The screen and its route live together: the graph of the navigator is built out
     * of this list, so a route cannot open the screen of another one.
     */
    val screen: @Composable (NavHostController) -> Unit,
) {
    /** The item of the menu that opens the route of the screen. */
    val setting: UserSetting = userSettingNavigationItem(
        title = title,
        style = NavigationItemStyle.HomePrimary,
        navigateTo = route,
        icon = icon,
    )
}

/** The six screens of the constructor, in the order of the menu. */
val ConstructorScreens = listOf(
    ConstructorScreen(
        R.string.constructor_provider_title,
        ConstructorRoutes.PROVIDER,
        R.drawable.globe,
    ) { nav -> ProviderSettingsScreen(nav) },
    ConstructorScreen(
        R.string.constructor_catalog_title,
        ConstructorRoutes.CATALOG,
        R.drawable.cpu,
    ) { nav -> CatalogScreen() },
    ConstructorScreen(
        R.string.constructor_provider_log_title,
        ConstructorRoutes.PROVIDER_LOG,
        R.drawable.file_text,
    ) { nav -> ProviderLogScreen(nav) },
    ConstructorScreen(
        R.string.constructor_quality_title,
        ConstructorRoutes.QUALITY,
        R.drawable.text_prediction,
    ) { nav -> QualityScreen(nav) },
    ConstructorScreen(
        R.string.constructor_transform_title,
        ConstructorRoutes.TRANSFORM,
        R.drawable.file_text,
    ) { nav -> TransformSettingsScreen(nav) },
    ConstructorScreen(
        R.string.tts_menu_title,
        ConstructorRoutes.TTS,
        R.drawable.text_prediction,
    ) { nav -> TtsSettingsScreen(nav) },
)

/**
 * The group of the constructor in the settings.
 *
 * The group holds the six items of the screens and it is registered in the
 * navigation of the settings, so that the user can come back to it with the arrow
 * of the title.
 */
val ConstructorMenu = UserSettingsMenu(
    title = R.string.constructor_menu_title,
    navPath = ConstructorRoutes.MENU,
    registerNavPath = true,
    settings = ConstructorScreens.map { it.setting },
)

/**
 * The screens of the constructor, with the route of each of them.
 *
 * The graph of the navigator registers them one by one out of this list: the list
 * is the registration, so that the graph and the menu cannot disagree.
 */
val ConstructorNavGraph: List<Pair<String, @Composable (NavHostController) -> Unit>> =
    ConstructorScreens.map { screen -> screen.route to screen.screen }