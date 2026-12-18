/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.constructor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tests of the menu of the constructor.
 *
 * They run on a plain JVM: the menu is a list of items and of routes, so that no
 * Android class and no Robolectric are needed here.
 */
class ConstructorMenuTest {

    /** The five routes of the constructor. */
    private val routes = listOf(
        ConstructorRoutes.PROVIDER,
        ConstructorRoutes.CATALOG,
        ConstructorRoutes.PROVIDER_LOG,
        ConstructorRoutes.QUALITY,
        ConstructorRoutes.TRANSFORM,
    )

    @Test
    fun theMenuHoldsExactlyTheFiveItemsOfTheConstructor() {
        assertEquals(5, ConstructorScreens.size)
        assertEquals(5, ConstructorMenu.settings.size)

        // The items of the menu are the items of the five screens, in the same order.
        assertEquals(ConstructorScreens.map { it.setting }, ConstructorMenu.settings)
        for (item in ConstructorMenu.settings) {
            assertTrue("an item of the menu has no title", item.name != 0)
        }
    }

    @Test
    fun everyItemOfTheMenuOpensItsOwnRoute() {
        for (screen in ConstructorScreens) {
            // The item of the screen is the item of the menu.
            assertEquals(screen.title, screen.setting.name)

            // Its route is one of the routes of the constructor.
            assertTrue(
                "the route " + screen.route + " is not a route of the constructor",
                ConstructorRoutes.ALL.contains(screen.route)
            )
        }

        // Every screen has its own route.
        val own = ConstructorScreens.map { it.route }
        assertEquals(own.size, own.toSet().size)
        assertEquals(ConstructorRoutes.ALL.toSet(), own.toSet())
    }

    @Test
    fun theFiveRoutesAreDifferentAndNotEmpty() {
        assertEquals(5, routes.size)
        assertEquals(5, routes.toSet().size)

        for (route in routes) {
            assertTrue("a route of the constructor is empty", route.isNotEmpty())
        }

        // The list of the routes holds the same routes, in the same order.
        assertEquals(routes, ConstructorRoutes.ALL)
    }

    @Test
    fun everyRouteOpensItsOwnScreen() {
        // The graph of the navigator is built out of the list of the screens: the
        // binding of a route to its screen lives in ONE place, and this test pins it.
        // A swap of two screens would fail here.
        assertEquals(ConstructorScreens.size, ConstructorNavGraph.size)
        for ((index, screen) in ConstructorScreens.withIndex()) {
            assertEquals(screen.route, ConstructorNavGraph[index].first)
            assertSame(screen.screen, ConstructorNavGraph[index].second)
        }
    }

    @Test
    fun theGraphOfTheNavigatorRegistersTheFiveRoutes() {
        // The navigator registers the screens out of this list: the list is the
        // registration, so the graph and the menu cannot disagree.
        assertEquals(5, ConstructorNavGraph.size)
        assertEquals(ConstructorRoutes.ALL, ConstructorNavGraph.map { it.first })
    }

    @Test
    fun theScreenOfTheTransformationIsRegisteredUnderItsOwnRoute() {
        // The route of the transformation of a text is its own.
        assertEquals("constructor/transform", ConstructorRoutes.TRANSFORM)

        // One screen only carries it.
        val screens = ConstructorScreens.filter { it.route == ConstructorRoutes.TRANSFORM }
        assertEquals(1, screens.size)
        val screen = screens.first()

        // Its title is the title of its item of the menu, and it is its own title.
        assertEquals(screen.title, screen.setting.name)
        assertTrue("the item of the transformation has no title", screen.title != 0)
        assertEquals(1, ConstructorScreens.count { it.title == screen.title })

        // The graph of the navigator opens the screen of the transformation under
        // the route of the transformation, and under no other route.
        val bound = ConstructorNavGraph.filter { it.first == ConstructorRoutes.TRANSFORM }
        assertEquals(1, bound.size)
        assertSame(screen.screen, bound.first().second)
    }
}
