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
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import java.net.URLDecoder
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The permission of the network of the application.
 *
 * The fork has network features (the provider of the suggestions, the recognition of the
 * speech on the server of the user, the download of the packages of the models) and every one
 * of them opens a socket. Without the declaration of the permission in the manifest of the
 * application every socket of the application fails with "Permission denied".
 *
 * WHY reading the manifest is a proof here: the permission is a DECLARATION and the manifest
 * IS that declaration, there is no other place where it can live. That the declaration reached
 * the product is proved by the built APK (aapt2 dump permissions).
 */
class InternetPermissionTest {

    /**
     * The manifest of the application declares the permission of the network.
     */
    @Test
    fun theApplicationDeclaresThePermissionOfTheNetwork() {
        val manifest = manifestFileOfTheApplication()
        assertTrue("the manifest of the application is missing: " + manifest.path, manifest.isFile)

        val declared = declaredPermissions(manifest)
        assertTrue(
            "the manifest of the application must declare " + INTERNET_PERMISSION +
                ", it declares: " + declared,
            declared.contains(INTERNET_PERMISSION),
        )
    }

    /**
     * The permission is not removed by the manifest of a flavor.
     *
     * The manifest of the source set "main" is merged into every flavor of the fork (unstable,
     * stable, playstore), and a removal in the manifest of a flavor would take the permission
     * away from the product of that flavor.
     */
    @Test
    fun noManifestOfAFlavorRemovesThePermissionOfTheNetwork() {
        for (flavor in FLAVOR_MANIFESTS) {
            val file = File(repoRoot(), flavor)
            assertTrue("the manifest of the flavor is missing: " + flavor, file.isFile)
            for (permission in permissionElementsOf(file)) {
                if (permission.getAttribute(ANDROID_NAME) == INTERNET_PERMISSION) {
                    assertTrue(
                        flavor + " must not remove the permission of the network",
                        permission.getAttribute(TOOLS_NODE) != "remove",
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------ the helpers

    /**
     * The permissions that the manifest declares, read as XML.
     */
    private fun declaredPermissions(manifest: File): List<String> =
        permissionElementsOf(manifest).map { element -> element.getAttribute(ANDROID_NAME) }

    /**
     * The elements "uses-permission" of the manifest.
     */
    private fun permissionElementsOf(manifest: File): List<Element> {
        val document: Document = DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(manifest)
        val nodes = document.getElementsByTagName("uses-permission")
        val elements = ArrayList<Element>(nodes.length)
        for (index in 0 until nodes.length) {
            elements.add(nodes.item(index) as Element)
        }
        return elements
    }

    /**
     * The manifest of the application: the one of the source set "main".
     */
    private fun manifestFileOfTheApplication(): File = File(repoRoot(), APPLICATION_MANIFEST)

    /**
     * The root of the repository, the one the sources of the product live in.
     *
     * The root is searched from the working directory of the test and from the place of the
     * classes of the test: the test must not depend on the directory it is started from.
     */
    private fun repoRoot(): File {
        val starts = listOf(File("").absoluteFile, codeLocation())
        for (start in starts) {
            var dir: File? = start
            while (dir != null) {
                if (File(dir, "NOTICE").isFile &&
                    File(dir, "java/src/org/futo/inputmethod/latin/engine").isDirectory
                ) {
                    return dir
                }
                dir = dir.parentFile
            }
        }
        throw AssertionError("the root of the repository was not found")
    }

    /**
     * The place of the classes of the test, the directory of the build of the tree.
     */
    private fun codeLocation(): File? = try {
        val location = InternetPermissionTest::class.java.protectionDomain.codeSource?.location
        if (location == null) null else File(URLDecoder.decode(location.path, "UTF-8"))
    } catch (e: Exception) {
        null
    }

    private companion object {

        /** The permission of the network of Android. */
        const val INTERNET_PERMISSION: String = "android.permission.INTERNET"

        /** The name of the attribute of the permission of the manifest. */
        const val ANDROID_NAME: String = "android:name"

        /** The attribute of the merger of the manifests. */
        const val TOOLS_NODE: String = "tools:node"

        /** The manifest of the application, the one of the source set "main". */
        const val APPLICATION_MANIFEST: String = "java/AndroidManifest.xml"

        /** The manifests of the flavors, relative to the root of the repository. */
        val FLAVOR_MANIFESTS: List<String> = listOf(
            "java/stable/AndroidManifest.xml",
            "java/playstore/AndroidManifest.xml",
        )
    }
}
