/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.constructor

import org.futo.inputmethod.latin.engine.provider.ProviderEndpoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.NodeList
import java.io.File
import java.net.URLDecoder
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The configuration of the network security of the application.
 *
 * The rule of the endpoint ([ProviderEndpoint]) allows a plain http towards a local
 * server only, therefore the promise of the fork is that the server of the user MAY
 * be a local server that answers over a plain http. The platform of Android forbids
 * the plain http for every application that targets API 28 or higher, unless the
 * application declares a configuration of the network security: without that
 * declaration every plain http request of the fork fails BEFORE the socket is
 * opened, and the promise is dead in the build.
 *
 * WHY reading the file is a proof here: the configuration of the network security is
 * a DECLARATION and the XML file IS that declaration, there is no other place where
 * it can live. Reading the file proves the DECLARATION, it does NOT prove the
 * behaviour of the platform: the class that decides
 * (`android.security.NetworkSecurityPolicy`) is not available on a plain JVM. The
 * behaviour of the platform is proved by a live run on a device.
 *
 * The test proves three things: the manifest points at the resource that is shipped,
 * the resource forbids the plain http everywhere but on the hosts of the rule of the
 * endpoint, and the hosts of the configuration and the hosts of the rule are the same
 * set, in BOTH directions.
 */
class NetworkSecurityConfigTest {

    /**
     * The manifest of the application declares the configuration of the network
     * security, and it points at the resource that is shipped.
     */
    @Test
    fun theManifestDeclaresTheConfigurationOfTheNetworkSecurity() {
        val manifest = manifestFileOfTheApplication()
        assertTrue("the manifest of the application is missing: " + manifest.path, manifest.isFile)

        val declared = declaredResourceOfTheManifest()
        assertEquals(
            "the manifest of the application must declare " + ANDROID_NETWORK_SECURITY_CONFIG
                + " = " + EXPECTED_RESOURCE + ", it declares: '" + declared + "'",
            EXPECTED_RESOURCE,
            declared,
        )
    }

    /**
     * The resource that is shipped exists, is a well formed XML document, is a
     * configuration of the network security, and its base configuration forbids the
     * plain http.
     */
    @Test
    fun theConfigurationIsShippedAndItsBaseForbidsThePlainHttp() {
        val file = configurationFile()
        assertTrue("the configuration of the network security is missing: " + file.path, file.isFile)

        // A file that is not a well formed XML document makes the parser fail: the test
        // fails with the message of the parser.
        val document = parse(file)

        val root = document.documentElement
        assertEquals(
            "the root of the configuration of the network security",
            "network-security-config",
            root.tagName,
        )

        val base = elementsNamed(document, "base-config")
        assertEquals(
            "the configuration must hold exactly ONE base configuration, it holds: "
                + base.size,
            1,
            base.size,
        )
        assertEquals(
            "the base configuration must forbid the plain http",
            "false",
            base[0].getAttribute(CLEARTEXT_ATTRIBUTE),
        )
    }

    /**
     * The AGREEMENT, in both directions.
     *
     * Every host that the configuration allows as a plain http is a host that the rule
     * of the endpoint allows as a plain http, and every host that the rule of the
     * endpoint allows as a plain http is a host that the configuration allows as a
     * plain http.
     *
     * The hosts of the rule of the endpoint are read through the accessor of the rule
     * ([ProviderEndpoint.loopbackHosts]), NOT from the source of the file of the rule.
     */
    @Test
    fun theHostsOfTheConfigurationAndTheHostsOfTheRuleAreTheSameSet() {
        val allowedByTheConfiguration = hostsAllowedByTheConfiguration()

        // Every host that the configuration allows as a plain http is a host that the
        // rule of the endpoint allows as a plain http.
        for (host in allowedByTheConfiguration) {
            assertTrue(
                "the rule of the endpoint must allow the plain http towards " + host,
                ProviderEndpoint.isLoopbackHost(host),
            )
        }

        // Every host that the rule of the endpoint allows as a plain http is a host that
        // the configuration allows as a plain http.
        for (host in ProviderEndpoint.loopbackHosts) {
            assertTrue(
                "the configuration must allow the plain http towards " + host
                    + ", the hosts of the configuration are: " + allowedByTheConfiguration,
                allowedByTheConfiguration.contains(host),
            )
        }
    }

    /**
     * The configuration holds exactly ONE domain configuration, and it is the one that
     * allows the plain http.
     */
    @Test
    fun theConfigurationHoldsExactlyOneDomainConfigurationThatAllowsThePlainHttp() {
        val document = configurationDocument()

        val domainConfigurations = elementsNamed(document, "domain-config")
        assertEquals(
            "the configuration must hold exactly ONE domain configuration, it holds: "
                + domainConfigurations.size,
            1,
            domainConfigurations.size,
        )

        val domainConfiguration = domainConfigurations[0]
        assertEquals(
            "the ONE domain configuration of the configuration must allow the plain http",
            "true",
            domainConfiguration.getAttribute(CLEARTEXT_ATTRIBUTE),
        )
    }

    // ------------------------------------------------------------------ the helpers

    /**
     * The hosts that the configuration allows as a plain http.
     *
     * The form of an IPv6 literal carries the brackets in the file, because that is the
     * host of the url that the platform compares. The rule of the endpoint strips the
     * brackets ([ProviderEndpoint.hostOf]), the platform does not, therefore the
     * comparison of the two lists ignores the brackets.
     */
    private fun hostsAllowedByTheConfiguration(): Set<String> {
        val document = configurationDocument()
        val hosts = ArrayList<String>()
        for (domainConfiguration in elementsNamed(document, "domain-config")) {
            if (domainConfiguration.getAttribute(CLEARTEXT_ATTRIBUTE) != "true") continue
            for (domain in childElementsNamed(domainConfiguration, "domain")) {
                val host = domain.textContent.trim()
                if (host.isNotEmpty()) {
                    hosts.add(host)
                }
            }
        }
        return hosts.map { host -> host.trim('[', ']').lowercase() }.toSet()
    }

    /**
     * The resource of the network security that the manifest of the application
     * declares, the value of the attribute of the manifest.
     */
    private fun declaredResourceOfTheManifest(): String {
        val manifest = manifestFileOfTheApplication()
        assertTrue("the manifest of the application is missing: " + manifest.path, manifest.isFile)

        val applications = elementsNamed(parse(manifest), "application")
        assertEquals(
            "the manifest of the application must hold exactly ONE element \"application\", it holds: "
                + applications.size,
            1,
            applications.size,
        )
        return applications[0].getAttribute(ANDROID_NETWORK_SECURITY_CONFIG)
    }

    /**
     * The file of the configuration of the network security: the one the manifest points
     * at, in the directory of the resources of the source set "main".
     */
    private fun configurationFile(): File {
        val declared = declaredResourceOfTheManifest()
        val name = declared.removePrefix(RESOURCE_PREFIX)
        return File(repoRoot(), RESOURCE_DIRECTORY + name + ".xml")
    }

    /**
     * The manifest of the application: the one of the source set "main", the one that is
     * merged into every flavor of the fork.
     */
    private fun manifestFileOfTheApplication(): File = File(repoRoot(), APPLICATION_MANIFEST)

    /**
     * The document of the configuration of the network security.
     *
     * The file must exist: a configuration that is not shipped is a failure of the
     * declaration, and the message of the failure names the file that is missing.
     */
    private fun configurationDocument(): Document {
        val file = configurationFile()
        assertTrue(
            "the configuration of the network security is missing: " + file.path,
            file.isFile,
        )
        return parse(file)
    }

    /**
     * The document of the file, read as XML.
     */
    private fun parse(file: File): Document = DocumentBuilderFactory.newInstance()
        .newDocumentBuilder()
        .parse(file)

    /**
     * The elements of the document named [tag], at any depth.
     */
    private fun elementsNamed(document: Document, tag: String): List<Element> =
        elementsOf(document.getElementsByTagName(tag))

    /**
     * The elements of the list of the nodes.
     */
    private fun elementsOf(nodes: NodeList): List<Element> {
        val elements = ArrayList<Element>(nodes.length)
        for (index in 0 until nodes.length) {
            elements.add(nodes.item(index) as Element)
        }
        return elements
    }

    /**
     * The children of [parent] named [tag], and only them.
     */
    private fun childElementsNamed(parent: Element, tag: String): List<Element> {
        val children = parent.childNodes
        val elements = ArrayList<Element>()
        for (index in 0 until children.length) {
            val node = children.item(index)
            if (node is Element && node.tagName == tag) {
                elements.add(node)
            }
        }
        return elements
    }

    /**
     * The root of the repository, the one the sources of the product live in.
     *
     * The root is searched from the working directory of the test and from the place of
     * the classes of the test: the test must not depend on the directory it is started
     * from.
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
        val location = NetworkSecurityConfigTest::class.java.protectionDomain.codeSource?.location
        if (location == null) null else File(URLDecoder.decode(location.path, "UTF-8"))
    } catch (e: Exception) {
        null
    }

    private companion object {

        /** The attribute of the manifest that declares the configuration. */
        const val ANDROID_NETWORK_SECURITY_CONFIG: String = "android:networkSecurityConfig"

        /** The resource of the network security that the manifest must declare. */
        const val EXPECTED_RESOURCE: String = "@xml/network_security_config"

        /** The prefix of the name of a resource of the package of the xml. */
        const val RESOURCE_PREFIX: String = "@xml/"

        /** The directory of the resources of the source set "main". */
        const val RESOURCE_DIRECTORY: String = "java/res/xml/"

        /** The manifest of the application, the one of the source set "main". */
        const val APPLICATION_MANIFEST: String = "java/AndroidManifest.xml"

        /** The attribute that says whether the plain http is allowed. */
        const val CLEARTEXT_ATTRIBUTE: String = "cleartextTrafficPermitted"
    }
}
