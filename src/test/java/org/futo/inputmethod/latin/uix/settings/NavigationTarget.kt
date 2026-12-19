/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings

import org.futo.inputmethod.latin.R

/**
 * The route that an item of a menu of the settings opens.
 *
 * The target of the navigation lives in the closure of the component of the item
 * (see userSettingNavigationItem): that closure is what the product runs when the
 * user presses the item. A plain JVM cannot compose the item, so the closure is
 * read: the only string that it holds is the route to navigate to.
 *
 * The reading is not a proof by itself: the proof is the comparison of the route
 * that is read here with an expectation that the test writes itself.
 *
 * @return the route that the item opens, or null when the item opens no route.
 */
internal fun navigationTargetOf(item: UserSetting): String? {
    for (closure in closuresOf(item.component)) {
        val routes = closure.javaClass.declaredFields
            .filter { it.type == String::class.java }
            .map { field ->
                field.setAccessible(true)
                field.get(closure) as? String
            }
        if (routes.size == 1) {
            return routes.first()
        }
    }
    return null
}

/**
 * The style of an item of a menu of the settings.
 *
 * The style lives in the closure of the component of the item, the same way the route
 * lives there: the closure of userSettingNavigationItem holds the style of the item.
 * The field of the style is found by its TYPE, therefore the proof does not depend on
 * the name that the source of the product gives to the field.
 *
 * @return the style of the item, or null when the item carries no style.
 */
internal fun navigationItemStyleOf(item: UserSetting): NavigationItemStyle? {
    for (closure in closuresOf(item.component)) {
        val styles = closure.javaClass.declaredFields
            .filter { it.type == NavigationItemStyle::class.java }
            .map { field ->
                field.setAccessible(true)
                field.get(closure) as? NavigationItemStyle
            }
            .filterNotNull()
        if (styles.size == 1) {
            return styles.first()
        }
    }
    return null
}

/**
 * The icon of an item of a menu of the settings.
 *
 * The icon lives in the closure of the component of the item, the same way the route
 * lives there: the closure of userSettingNavigationItem holds the icon of the item.
 *
 * The field of the icon is found by its TYPE and by its VALUE, and NOT by its name: the
 * closure holds the id of the title and the id of the subtitle as well, and the name
 * that the source of the product gives to the fields is not a part of the proof. The
 * icon of an item is the id of a drawable of the product, therefore the field of the
 * icon is the only field of the closure that holds such an id.
 *
 * @return the id of the drawable of the icon of the item, or null when the item carries
 * no icon.
 */
internal fun navigationItemIconOf(item: UserSetting): Int? {
    val drawables = drawableIdsOfTheProduct()
    for (closure in closuresOf(item.component)) {
        val icons = closure.javaClass.declaredFields
            .filter { it.type == Int::class.javaObjectType }
            .map { field ->
                field.setAccessible(true)
                field.get(closure) as? Int
            }
            .filterNotNull()
            .filter { drawables.contains(it) }
        if (icons.size == 1) {
            return icons.first()
        }
    }
    return null
}

/**
 * The ids of the drawables of the product.
 *
 * The ids are read from the R class of the product: the class holds the id of every
 * drawable of the fork.
 */
private fun drawableIdsOfTheProduct(): Set<Int> =
    R.drawable::class.java.declaredFields
        .mapNotNull { field ->
            field.setAccessible(true)
            field.get(null) as? Int
        }
        .toSet()

/**
 * The closures of the component of an item.
 *
 * The component of an item is a composable, and the runtime of Compose wraps it:
 * the closure that holds the route is the one that the wrapper keeps.
 */
private fun closuresOf(component: Any): List<Any> {
    val wrapped = component.javaClass.declaredFields
        .map { field ->
            field.setAccessible(true)
            field.get(component)
        }
        .filter { it is Function<*> }
    return listOf(component) + wrapped
}

/**
 * The names of the functions of the product that a file of the product holds.
 *
 * The file of the product is a class of the bytecode, and its name is the name of
 * the file with the suffix of the classes of Kotlin: the name of a function of the
 * product is thus read from the product itself, and not from a constant of a test.
 *
 * @param binaryName the name of the class of the file, as the bytecode holds it.
 * @return the names of the functions of the file, empty when there is no such file.
 */
internal fun functionNamesOf(binaryName: String): List<String> {
    val file = try {
        Class.forName(binaryName)
    } catch (e: ClassNotFoundException) {
        return emptyList()
    }
    return file.methods.map { it.name }
}
