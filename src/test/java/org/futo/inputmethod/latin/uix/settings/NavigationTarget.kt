/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings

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
