/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.constructor

import org.futo.inputmethod.latin.engine.BuiltInCatalogIndex
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.provider.ProviderEndpoint
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The guide of the user stays in step with the tree.
 *
 * The guide is a DECLARATION of the product: it tells the user what the screens show
 * and what the product does. The test reads the guide itself, the resources of the
 * application and the files of the tree; it does NOT read the source of the product.
 *
 * The claims of the test:
 *
 *  - the guide does not tell the user that a model is missing FOR A LANGUAGE: the
 *    message of the empty catalog speaks about the catalog itself, because the index
 *    is checked as a whole;
 *  - the guide quotes the message of the empty catalog exactly as the application
 *    shows it;
 *  - every file that the guide names exists in the tree;
 *  - the guide does not say that the built-in index holds no element when the index of
 *    the product holds one;
 *  - the guide names EVERY package of the built-in index, and it names no model that
 *    the built-in index does not hold;
 *  - the guide states the AUTHOR, the LICENSE, the LANGUAGES and the SIZE of every
 *    package of the built-in index in BOTH directions: every package of the index is
 *    named in the guide with its fields, and every package that the guide names in
 *    its table is held by the index;
 *  - every enumeration of the hosts of the rule of the endpoint that the guide holds
 *    names EXACTLY the hosts of that rule - no host missing and no extra host - in the
 *    place where the enumeration stands, and EVERY place of the guide that holds a name
 *    that can only be the name of a host is examined - whatever hosts it names, and
 *    whether it speaks of the rule of the endpoint or not.
 *
 * The built-in index `java/assets/model-catalog.json` is a DECLARATION of the product:
 * the application reads it and the checker of the product reads it. Reading it in a
 * test is therefore the ONE exception of the rule of the project ("a test that reads
 * the SOURCE of a file is not a proof, with ONE exception: when the file itself is a
 * declaration - a manifest, a configuration, a resource of the product"). The test
 * reads the file that the product ships: it does not build it and it does not copy it.
 *
 * The hosts of the rule of the endpoint are read through the accessor of the product
 * ([ProviderEndpoint.loopbackHosts]), NOT from the source of the file of the rule: the
 * set of the hosts is the DECLARATION of the product, and the accessor exists for the
 * proofs that compare it with the other declarations.
 */
class UserGuideTest {

    private companion object {
        /** The guide of the user: the declaration that this test checks. */
        const val GUIDE_FILE = "docs/user-guide.md"

        /** The resources of the application: the declaration of the texts of the screens. */
        const val RESOURCES_FILE = "java/res/values/strings.xml"

        /** The built-in index of the model packages: the declaration of the models. */
        const val INDEX_FILE = "java/assets/model-catalog.json"

        /** The file that marks the root of the repository. */
        const val PRODUCT_FILE = "java/src/org/futo/inputmethod/latin/engine/ModelPackageManifest.kt"

        /** The name of the resource of the message of the empty built in catalog. */
        const val EMPTY_MESSAGE_RESOURCE = "catalog_empty_verified"

        /** The content of the empty built-in index: the claim that the index holds nothing. */
        const val EMPTY_INDEX = "{\"packages\": []}"

        /** The roots under which the guide may name a file. */
        val ROOTS = listOf("", "java/src/org/futo/inputmethod/latin/")

        /**
         * The expressions that say that the built-in index holds no package.
         *
         * A sentence that holds one of them describes the STATE of the index of the
         * build. Such a sentence is a lie when the index of the product holds an
         * element. The same sentence, with a conditional word, describes the
         * MECHANISM of the screen: the message of the empty catalog is shown when the
         * index holds nothing. That sentence is the truth in every build.
         */
        val EMPTINESS_EXPRESSIONS = listOf(
            "holds no package",
            "no package",
            "no element",
            "holds nothing",
            "is empty",
            "are empty",
            "not chosen and verified",
            "the filling of the catalog is not done",
        )

        /** The words that make a sentence about the empty index a statement about the mechanism. */
        val CONDITIONAL = Regex("\\b(when|whenever|if|would|should|unless)\\b")

        /** The subjects of the emptiness: the index and the catalog of the models. */
        val SUBJECT = Regex("\\b(index|catalog)\\b")

        /** The shape of the name of a package: lower case letters, digits, dashes and underscores. */
        val MODEL_NAME = Regex("^[a-z0-9_-]+$")

        /** The marker of a list item of the guide. */
        val LIST_ITEM = Regex("^\\s*([*+-]|[0-9]+\\.)\\s")

        /** An IPv4 literal of a host: four groups of digits separated by dots. */
        val IPV4_HOST = Regex("^[0-9]{1,3}(\\.[0-9]{1,3}){3}$")

        /**
         * An IPv6 literal of a host: hexadecimal digits, the dots of an embedded IPv4 part
         * and at least two colons, in the short or in the long form.
         */
        val IPV6_HOST = Regex("^(?=[0-9A-Fa-f:.]*:[0-9A-Fa-f:.]*:)[0-9A-Fa-f:.]+$")

        /** A name of a host with a dot, in lower case: `api.openai.com` and the like. */
        val DOTTED_HOST = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)*\\.[a-z]{2,}$")

        /** The separator of the scheme and the name of the host in an url. */
        const val SCHEME_SEPARATOR = "://"

        /**
         * The separators of a list in the guide: a comma, a semicolon, "and" or "or".
         *
         * The hosts of the rule are a list of names; the words of the prose are not a
         * part of it.
         */
        val LIST_SEPARATOR = Regex("[,;]|\\b(?:and|or)\\b", RegexOption.IGNORE_CASE)

        /**
         * The marks of the document and the punctuation that stand around a name.
         *
         * The colons are not a part of the marks: the colons of an IPv6 literal are a
         * part of the name of the host.
         */
        val MARKS = charArrayOf('`', '"', '\'', '.', ',', ';', '!', '?', '(', ')', '[', ']', '{', '}', '<', '>', '*')

        /** The word of the header of the table of the guide that names the column of the author. */
        const val COLUMN_AUTHOR = "author"

        /** The word of the header of the table of the guide that names the column of the license. */
        const val COLUMN_LICENSE = "license"

        /** The word of the header of the table of the guide that names the column of the languages. */
        const val COLUMN_LANGUAGES = "language"

        /** The word of the header of the table of the guide that names the column of the size. */
        const val COLUMN_SIZE = "size"
    }

    /**
     * The guide does not speak about a language for the empty catalog.
     *
     * The message of the empty catalog speaks about the catalog itself: the index is
     * checked as a whole, therefore the guide may not tell the user that a model is
     * missing for a language.
     */
    @Test
    fun theGuideNamesNoLanguageForTheEmptyCatalog() {
        val guide = normalizedGuide()

        assertTrue(
            "the guide names a language for the empty catalog, but the message of the empty catalog speaks about the catalog itself",
            !guide.contains("for this language"),
        )
    }

    /**
     * The guide quotes the message of the empty catalog exactly as the application shows it.
     *
     * The message lives in the resources of the application: the guide and the product
     * must say the same thing, therefore the test compares the two declarations.
     */
    @Test
    fun theGuideQuotesTheMessageOfTheEmptyCatalog() {
        val message = messageOfTheEmptyCatalog()
        val guide = normalizedGuide()

        assertTrue(
            "the message of the empty catalog does not say that no model is verified yet: " + message,
            message.contains("verified"),
        )
        assertTrue(
            "the message of the empty catalog names a language: " + message,
            !message.lowercase().contains("language"),
        )
        assertTrue(
            "the guide does not quote the message of the empty catalog: " + message,
            guide.contains(message),
        )
    }

    /**
     * Every file that the guide names exists in the tree.
     *
     * The guide names the classes and the files of the product: a file that is moved
     * or renamed must be reflected in the guide, otherwise the guide is a lie.
     */
    @Test
    fun everyFileThatTheGuideNamesExistsInTheTree() {
        val missing = mutableListOf<String>()

        for (path in pathsNamedByTheGuide()) {
            val exists = ROOTS.any { root -> File(repoRoot(), root + path).isFile }
            if (!exists) {
                missing.add(path)
            }
        }

        assertTrue(
            "the guide names files that do not exist: " + missing.joinToString(", "),
            missing.isEmpty(),
        )
    }

    // ===================================================================================
    // The guide and the built-in index of the models: the guide speaks about the build
    // that exists.
    // ===================================================================================

    /**
     * The guide does not say that the built-in index holds no element when it holds one.
     *
     * The index of the product is a declaration: the guide has to speak about it. The
     * guide may describe the message of the empty catalog - that message is shown when
     * the index holds nothing - but it may not say that the index of this build is
     * empty.
     */
    @Test
    fun theGuideDoesNotSayThatTheBuiltInIndexIsEmpty() {
        val packages = indexOfTheProduct()
        if (packages.isEmpty()) {
            // The empty index may be described: the guide speaks about the state of the build.
            return
        }

        val guide = guideWithoutTheQuotedMessage()

        assertTrue(
            "the guide says that the built-in index is the file " + EMPTY_INDEX +
                ", but the index of the product holds " + packages.size + " element(s)",
            !guide.contains(EMPTY_INDEX),
        )

        val claims = mutableListOf<String>()
        for (sentence in sentencesOf(guide)) {
            val expression = EMPTINESS_EXPRESSIONS.firstOrNull { sentence.contains(it) }
            if (expression == null) {
                continue
            }
            if (!SUBJECT.containsMatchIn(sentence)) {
                // The sentence speaks about something else: the endpoint, the model of the
                // provider or the journal. It says nothing about the built-in index.
                continue
            }
            if (CONDITIONAL.containsMatchIn(sentence)) {
                // The sentence describes the mechanism of the screen, not the state of the build.
                continue
            }
            claims.add("\"" + expression + "\" in: " + sentence)
        }

        assertTrue(
            "the guide says that the built-in index holds no element, but the index of the " +
                "product holds " + packages.size + " element(s): " + claims.joinToString("; "),
            claims.isEmpty(),
        )
    }

    /**
     * The guide names every package of the built-in index.
     *
     * A package of the built-in index is a model of the product: the guide has to name
     * it, otherwise the user does not know what the catalog of the build holds.
     */
    @Test
    fun theGuideNamesEveryPackageOfTheBuiltInIndex() {
        val packages = indexOfTheProduct()
        val guide = guide()

        val missing = packages.filter { !guide.contains("`" + it.name + "`") }.map { it.name }

        assertTrue(
            "the guide does not name the packages of the built-in index: " + missing.joinToString(", "),
            missing.isEmpty(),
        )
    }

    /**
     * The guide names no model that the built-in index does not hold.
     *
     * The guide may not promise a model that the catalog of the product does not hold.
     */
    @Test
    fun theGuideNamesNoModelThatTheBuiltInIndexDoesNotHold() {
        val names = indexOfTheProduct().map { it.name }.toSet()
        val promised = modelNamesNamedByTheGuide()

        val unknown = promised.filter { !names.contains(it) }.sorted()

        assertTrue(
            "the guide names models that the built-in index does not hold: " + unknown.joinToString(", "),
            unknown.isEmpty(),
        )
    }

    // ===================================================================================
    // The table of the guide of the catalog: the author, the license, the languages and
    // the size of every package of the built-in index.
    // ===================================================================================

    /**
     * The guide states the author of every package of the built-in index.
     *
     * The author is a part of the identity of the artifact: the guide tells the user who
     * published the package, therefore the author of the guide must be the author of the
     * manifest.
     *
     * The correspondence is checked in BOTH directions: every package of the index is
     * named in the guide with its field, and every package that the guide names in
     * its table is held by the index.
     */
    @Test
    fun theGuideStatesTheAuthorOfEveryPackageOfTheBuiltInIndex() {
        val manifests = indexOfTheProduct()

        for (manifest in manifests) {
            val author = authorInTheGuide(manifest)

            assertTrue(
                "the guide says that the author of " + manifest.name + " is " + author +
                    ", but the manifest of the built-in index says " + manifest.author,
                author == manifest.author,
            )
        }

        for (name in packagesNamedInTheTableOfTheGuide()) {
            val manifest = manifestThatHolds(name, manifests)
            val author = authorInTheGuide(manifest)

            assertTrue(
                "the guide says that the author of " + name + " is " + author +
                    ", but the manifest of the built-in index says " + manifest.author,
                author == manifest.author,
            )
        }
    }

    /**
     * The guide states the license of the artifact of every package of the built-in index.
     *
     * The license decides what the user may do with the package: the guide may not name a
     * license that the manifest of the index does not hold.
     *
     * The correspondence is checked in BOTH directions: every package of the index is
     * named in the guide with its field, and every package that the guide names in
     * its table is held by the index.
     */
    @Test
    fun theGuideStatesTheLicenseOfEveryPackageOfTheBuiltInIndex() {
        val manifests = indexOfTheProduct()

        for (manifest in manifests) {
            val license = licenseInTheGuide(manifest)

            assertTrue(
                "the guide says that the license of " + manifest.name + " is " + license +
                    ", but the manifest of the built-in index says " + manifest.license,
                licenseKey(license) == licenseKey(manifest.license),
            )
        }

        for (name in packagesNamedInTheTableOfTheGuide()) {
            val manifest = manifestThatHolds(name, manifests)
            val license = licenseInTheGuide(manifest)

            assertTrue(
                "the guide says that the license of " + name + " is " + license +
                    ", but the manifest of the built-in index says " + manifest.license,
                licenseKey(license) == licenseKey(manifest.license),
            )
        }
    }

    /**
     * The guide states the languages of every package of the built-in index.
     *
     * The languages tell the user which language the package serves: the guide and the
     * manifest must hold the same set of languages, in any order.
     *
     * The correspondence is checked in BOTH directions: every package of the index is
     * named in the guide with its field, and every package that the guide names in
     * its table is held by the index.
     */
    @Test
    fun theGuideStatesTheLanguagesOfEveryPackageOfTheBuiltInIndex() {
        val manifests = indexOfTheProduct()

        for (manifest in manifests) {
            val languages = languagesInTheGuide(manifest)
            val declared = manifest.languages.map { it.trim().lowercase() }.toSet()

            assertTrue(
                "the guide says that the languages of " + manifest.name + " are " +
                    languages.joinToString(", ") + ", but the manifest of the built-in index says " +
                    declared.joinToString(", "),
                languages == declared,
            )
        }

        for (name in packagesNamedInTheTableOfTheGuide()) {
            val manifest = manifestThatHolds(name, manifests)
            val languages = languagesInTheGuide(manifest)
            val declared = manifest.languages.map { it.trim().lowercase() }.toSet()

            assertTrue(
                "the guide says that the languages of " + name + " are " +
                    languages.joinToString(", ") + ", but the manifest of the built-in index says " +
                    declared.joinToString(", "),
                languages == declared,
            )
        }
    }

    /**
     * The guide states the size of the file of every package of the built-in index.
     *
     * The size is the weight of the download: the guide writes it with the separators that
     * the reader may read, the manifest holds the exact number of bytes.
     *
     * The correspondence is checked in BOTH directions: every package of the index is
     * named in the guide with its field, and every package that the guide names in
     * its table is held by the index.
     */
    @Test
    fun theGuideStatesTheSizeOfEveryPackageOfTheBuiltInIndex() {
        val manifests = indexOfTheProduct()

        for (manifest in manifests) {
            val size = sizeInTheGuide(manifest)

            assertTrue(
                "the guide says that the size of " + manifest.name + " is " + size +
                    ", but the manifest of the built-in index says " + manifest.size + " bytes",
                size == manifest.size,
            )
        }

        for (name in packagesNamedInTheTableOfTheGuide()) {
            val manifest = manifestThatHolds(name, manifests)
            val size = sizeInTheGuide(manifest)

            assertTrue(
                "the guide says that the size of " + name + " is " + size +
                    ", but the manifest of the built-in index says " + manifest.size + " bytes",
                size == manifest.size,
            )
        }
    }

    // ===================================================================================
    // The endpoint of the guide: every enumeration of the hosts of the rule names exactly
    // the hosts of the rule, no host missing and no extra host.
    // ===================================================================================

    /**
     * Every enumeration of the hosts of the rule of the endpoint names exactly the hosts of
     * the rule.
     *
     * The rule of the endpoint allows a plain http towards the local servers only, and
     * the hosts of that rule are the ones the product holds
     * ([ProviderEndpoint.loopbackHosts]). The guide names those hosts: a place of the
     * guide that names ONE of them must name exactly them - no host missing and no host
     * that the rule does not allow - otherwise the guide describes a rule that is not
     * the rule of the product.
     *
     * The check is made PLACE BY PLACE: an enumeration that is short of a host, or that
     * names an extra host, is not rescued by another place of the guide.
     *
     * The PLACES that are examined are the ones that hold a name that can only be the
     * name of a host: a literal of an ip address, a host of the rule, or the host of an
     * url. The criterion does not depend on the words of the guide: a place that
     * speaks of the rule in other words is examined, and a place that names the
     * hosts of somebody else, and no host of the rule, is examined too.
     */
    @Test
    fun everyEnumerationOfTheHostsOfTheRuleInTheGuideNamesEveryHostOfTheRule() {
        val hosts = ProviderEndpoint.loopbackHosts
        val places = unitsOfTheGuide().filter { unit -> holdsANameThatCanOnlyBeAHost(unit, hosts) }
        val named = mutableListOf<Pair<String, Set<String>>>()

        for (place in places) {
            val hostsNamed = hostsNamedIn(place, hosts)
            if (hostsNamed.isEmpty()) {
                // The place names no host at all.
                continue
            }
            named.add(Pair(place, hostsNamed))
        }

        assertTrue(
            "the guide names no host of the rule of the endpoint, the hosts are: " +
                hosts.joinToString(", "),
            named.any { entry -> entry.second.any { host -> hosts.contains(host) } },
        )

        for ((place, hostsNamed) in named) {
            val unexpected = hostsNamed.filter { host -> !hosts.contains(host) }
            val missing = hosts.filter { host -> !hostsNamed.contains(host) }

            assertTrue(
                "the guide enumerates the hosts of the rule of the endpoint and names an " +
                    "unexpected host " + unexpected.joinToString(", ") + ": " + place,
                unexpected.isEmpty(),
            )
            assertTrue(
                "the guide enumerates the hosts of the rule of the endpoint and does not name " +
                    missing.joinToString(", ") + ": " + place,
                missing.isEmpty(),
            )
        }
    }

    // ===================================================================================
    // The helpers of the test.
    // ===================================================================================

    /**
     * The root of the repository, the one the sources of the product live in.
     */
    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, PRODUCT_FILE).isFile) {
                return dir
            }
            dir = dir.parentFile
        }
        throw AssertionError("the root of the repository was not found")
    }

    /**
     * The guide of the user.
     */
    private fun guide(): String = File(repoRoot(), GUIDE_FILE).readText()

    /**
     * The guide with the whitespace normalized: a sentence may be wrapped over several
     * lines, and the test looks for a phrase, not for a line.
     */
    private fun normalizedGuide(): String =
        guide().replace(Regex("\\s+"), " ").trim()

    /**
     * The units of the guide: the places where the guide may enumerate the hosts.
     *
     * A unit is a list item of the guide, or a sentence of a paragraph that holds no
     * list item. The sentences of a unit are units of their own: two enumerations of
     * the same paragraph are two places of the guide.
     */
    private fun unitsOfTheGuide(): List<String> {
        val items = mutableListOf<String>()
        var current = mutableListOf<String>()

        for (line in guide().split(Regex("\\r?\\n"))) {
            if (line.isBlank()) {
                items.add(current.joinToString(" "))
                current = mutableListOf()
                continue
            }
            if (LIST_ITEM.containsMatchIn(line) && current.isNotEmpty()) {
                items.add(current.joinToString(" "))
                current = mutableListOf()
            }
            current.add(line.trim())
        }
        items.add(current.joinToString(" "))

        return items.filter { it.isNotEmpty() }.flatMap { sentencesOf(it) }
    }

    /**
     * The hosts that a unit of the guide names.
     *
     * A name is a host of a url when it has the shape of one: an IPv4 literal, an IPv6
     * literal (with the colons of the short or of the long form), a name with a dot, or
     * one of the hosts of the rule [hosts] (the only host of the rule without a dot is
     * `localhost`). The shape does not hide a name: the marks of the document, the
     * punctuation, the scheme and the path of an url, the port of an url and the dot
     * that ends a name are not a part of the name, and the name is read in lower case.
     *
     * A name without a shape - a single label, like `evilhost` - is a host when it
     * stands alone in a list of names: the unit names a host by its shape, or the guide
     * writes the name as a name (in the code mark). The words of the prose are neither,
     * and the words of the scheme (`http`, `https`) are not names of a host.
     */
    private fun hostsNamedIn(unit: String, hosts: Set<String>): Set<String> {
        val items = itemsOfTheList(unit)
        val named = mutableSetOf<String>()
        var byShape = false

        for (item in items) {
            for (token in item) {
                val name = hostNameIn(token)
                if (name.isNotEmpty() && isTheHostOfAUrl(name, hosts)) {
                    named.add(name)
                    byShape = true
                }
            }
        }

        for (item in items) {
            if (item.size != 1) {
                // A name that stands in a list stands alone in it.
                continue
            }
            val name = hostNameIn(item[0])
            if (name.isEmpty() || isTheHostOfAUrl(name, hosts)) {
                continue
            }
            if (byShape || item[0].contains('`')) {
                named.add(name)
            }
        }

        return named
    }

    /**
     * The items of the list that a unit of the guide holds.
     *
     * The hosts of the rule are a list of names; the words of the prose are not a part
     * of it. A name that stands alone in an item stands alone in the list.
     */
    private fun itemsOfTheList(unit: String): List<List<String>> =
        LIST_SEPARATOR.split(unit)
            .map { item -> item.split(Regex("\\s+")).filter { token -> token.isNotEmpty() } }
            .filter { item -> item.isNotEmpty() }

    /**
     * The name that a token of a unit of the guide carries.
     *
     * The name is read the way the product reads the host of an endpoint: the scheme,
     * the path and the credentials of an url are not a part of it, the port of an url is
     * not a part of it, the brackets of an IPv6 literal are not a part of it, and the
     * name is read in lower case.
     */
    private fun hostNameIn(token: String): String {
        var name = token.trim()

        if (name.startsWith("[")) {
            val closing = name.indexOf(']')
            if (closing > 0) {
                name = name.substring(1, closing)
            }
        } else {
            name = name.trim(*MARKS)
        }

        if (name.contains("://")) {
            name = name.substringAfterLast("://")
            for (cut in listOf("/", "?", "#")) {
                if (name.contains(cut)) {
                    name = name.substringBefore(cut)
                }
            }
            val hostAndPort = name.substringAfterLast('@')
            name = if (hostAndPort.startsWith("[")) {
                val closing = hostAndPort.indexOf(']')
                if (closing < 0) "" else hostAndPort.substring(1, closing)
            } else {
                hostAndPort.substringBefore(':')
            }
        }

        if (!IPV6_HOST.matches(name) && name.count { it == ':' } == 1) {
            // A port: the name of the host ends before it.
            val port = name.substringAfterLast(':')
            if (port.all { it.isDigit() }) {
                name = name.substringBefore(':')
            }
        }

        return name.removeSuffix(":").trimEnd('.').lowercase()
    }

    /**
     * Whether a unit of the guide holds a name that can only be the name of a host.
     *
     * The guide writes the identifiers of the tree in the same mark as the names of the
     * hosts: a file (`model-catalog.json`), a class (`ProviderEndpoint.kt`) and a host
     * (`api.openai.com`) are all written between the marks of the code. A name with a
     * dot has therefore the shape of a host AND the shape of a file, and only the words
     * of the prose could tell them apart - the words of the prose are not a criterion.
     *
     * Three shapes have no such double:
     *  - the literal of an ip address: four groups of digits, or the colons of an ipv6
     *    literal, are the shape of no identifier of the guide;
     *  - the host of the rule ([hosts]): it comes from the product;
     *  - the host of an url: the scheme that stands before the name says that the name
     *    is the name of a host.
     *
     * A unit that holds one of those names is a place that speaks of the hosts, and it
     * is examined whatever hosts it names: the hosts of the rule, or the hosts of
     * somebody else.
     */
    private fun holdsANameThatCanOnlyBeAHost(unit: String, hosts: Set<String>): Boolean {
        for (item in itemsOfTheList(unit)) {
            for (token in item) {
                val name = hostNameIn(token)
                if (name.isEmpty()) {
                    continue
                }
                if (hosts.contains(name) || IPV4_HOST.matches(name) || IPV6_HOST.matches(name)) {
                    return true
                }
                if (token.trim(*MARKS).contains(SCHEME_SEPARATOR)) {
                    // The scheme stands before the name: the token is the url of a host.
                    return true
                }
            }
        }

        return false
    }

    /**
     * Whether the name has the shape of a host of a url.
     *
     * A host of the rule [hosts] keeps the shape of a host even when it has no dot
     * (`localhost`); the other words without a dot are words of the prose.
     */
    private fun isTheHostOfAUrl(name: String, hosts: Set<String>): Boolean =
        hosts.contains(name) ||
            IPV4_HOST.matches(name) ||
            IPV6_HOST.matches(name) ||
            DOTTED_HOST.matches(name)

    /**
     * The text of the resource of the message of the empty built in catalog.
     */
    private fun messageOfTheEmptyCatalog(): String {
        val resources = File(repoRoot(), RESOURCES_FILE).readText()
        val pattern = Regex("<string name=\"" + EMPTY_MESSAGE_RESOURCE + "\">(.*?)</string>")
        val match = pattern.find(resources)

        assertTrue("the resource " + EMPTY_MESSAGE_RESOURCE + " is missing", match != null)
        return match!!.groupValues[1].trim()
    }

    /**
     * The manifests of the built-in index of the product.
     *
     * The index is read with the checker of the product: an index that the product
     * refuses is an index that this test cannot speak about.
     */
    private fun indexOfTheProduct(): List<ModelPackageManifest> {
        val file = File(repoRoot(), INDEX_FILE)
        assertTrue("the built-in index of the product is missing: " + INDEX_FILE, file.isFile)
        return BuiltInCatalogIndex.manifests(file.readText())
    }

    /**
     * The manifest of the built-in index that holds the package [name].
     *
     * The second side of the correspondence: the guide may name in its table only the
     * packages that the built-in index holds. A guide that names a package that the
     * index does not hold is caught here, and the check does not pass vacuously when
     * the index holds nothing.
     */
    private fun manifestThatHolds(
        name: String,
        manifests: List<ModelPackageManifest>,
    ): ModelPackageManifest {
        val manifest = manifests.firstOrNull { it.name == name }

        assertTrue(
            "the guide names the package " + name + " in its table, but the built-in index of " +
                "the product holds " + manifests.size + " package(s) and not that one",
            manifest != null,
        )

        return manifest!!
    }

    /**
     * The guide without the message of the empty catalog.
     *
     * The message is a QUOTATION of the product: it says what the screen shows, and it
     * is not a claim of the guide about the state of the build.
     */
    private fun guideWithoutTheQuotedMessage(): String =
        normalizedGuide().replace(messageOfTheEmptyCatalog(), "THE MESSAGE OF THE EMPTY CATALOG")

    /**
     * The sentences of a text: the marks of the bold are removed, and the sentences are
     * cut at the full stop, the question mark and the exclamation mark.
     */
    private fun sentencesOf(text: String): List<String> =
        text.replace("**", "").split(Regex("(?<=[.!?])\\s+"))

    /**
     * The packages that the guide names in its table of the catalog.
     *
     * A cell of a table of the guide holds the name of a package when it has the shape
     * of the name of a model of the product. The names of the screens, of the classes,
     * of the settings and of the reasons of the journal do not have that shape.
     */
    private fun packagesNamedInTheTableOfTheGuide(): List<String> {
        val names = mutableListOf<String>()

        for (table in tablesOfTheGuide()) {
            for (row in table) {
                for (cell in row) {
                    val value = unquote(cell)
                    if (!isTheNameOfAModel(value)) {
                        continue
                    }
                    if (!names.contains(value)) {
                        names.add(value)
                    }
                }
            }
        }

        return names
    }

    /**
     * The names of the models that the guide names.
     *
     * The name of a package of the product is made of lower case words and of the tag
     * of the quantisation: it holds a dash and a digit, and every one of its parts
     * holds a letter. The other identifiers of the guide (the reasons of the journal,
     * the keys of the settings, the names of the classes) do not have that shape.
     */
    private fun modelNamesNamedByTheGuide(): List<String> {
        val names = mutableListOf<String>()

        for (token in guide().split(Regex("\\s+"))) {
            val value = token.trim('`', '"', '\'', '.', ',', ':', ';', '(', ')', '[', ']')
            if (!isTheNameOfAModel(value)) {
                continue
            }
            if (!names.contains(value)) {
                names.add(value)
            }
        }

        return names
    }

    /**
     * Whether the token is the name of a model of the product.
     */
    private fun isTheNameOfAModel(token: String): Boolean {
        if (!MODEL_NAME.matches(token)) {
            return false
        }
        if (!token.contains('-')) {
            return false
        }
        if (!token.any { it.isDigit() }) {
            return false
        }
        return token.split('-').all { part -> part.any { it.isLetter() } }
    }

    /**
     * The paths that the guide names, with the backticks of the document removed.
     *
     * A path is a token that holds a slash and the name of a file of the tree. The
     * tokens that hold a placeholder (the angle brackets) are not paths.
     */
    private fun pathsNamedByTheGuide(): List<String> {
        val paths = mutableListOf<String>()

        for (match in Regex("`([^`\\r\\n]+)`").findAll(guide())) {
            val value = match.groupValues[1]
            if (!value.contains("/")) {
                continue
            }
            if (!Regex("\\.(kt|java|json|xml|md|bin|cpp|h|gradle)$").containsMatchIn(value)) {
                continue
            }
            if (value.contains("<") || value.contains(">")) {
                continue
            }
            if (!paths.contains(value)) {
                paths.add(value)
            }
        }

        return paths
    }

    /**
     * A row of a table of the guide, with the header of the table that holds it.
     */
    private class GuideRow(val header: List<String>, val cells: List<String>)

    /**
     * The author that the guide states for a package of the built-in index.
     */
    private fun authorInTheGuide(manifest: ModelPackageManifest): String =
        unquote(cellOfTheRow(manifest, COLUMN_AUTHOR))

    /**
     * The license that the guide states for a package of the built-in index.
     */
    private fun licenseInTheGuide(manifest: ModelPackageManifest): String =
        unquote(cellOfTheRow(manifest, COLUMN_LICENSE))

    /**
     * The languages that the guide states for a package of the built-in index.
     *
     * The guide writes them as a list separated by commas: the set of the languages is the
     * fact, the order of the list is not.
     */
    private fun languagesInTheGuide(manifest: ModelPackageManifest): Set<String> =
        cellOfTheRow(manifest, COLUMN_LANGUAGES)
            .split(",")
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()

    /**
     * The size that the guide states for a package of the built-in index, in bytes.
     *
     * The guide writes the number with the separators that the reader may read; the digits
     * of the cell are the number of bytes.
     */
    private fun sizeInTheGuide(manifest: ModelPackageManifest): Long? {
        val number = Regex("[0-9][0-9\\s,_]*").find(cellOfTheRow(manifest, COLUMN_SIZE))
        if (number == null) {
            return null
        }
        return number.value.filter { it.isDigit() }.toLongOrNull()
    }

    /**
     * The cell of the row of the guide that describes a package of the built-in index.
     *
     * The column is found by the word of the header of the table: the name of the column is
     * the fact, the order of the columns is only the shape of the table.
     */
    private fun cellOfTheRow(manifest: ModelPackageManifest, column: String): String {
        val row = rowOfTheGuide(manifest)
        assertTrue(
            "the guide holds no row for the package " + manifest.name + " of the built-in index",
            row != null,
        )
        val header = row!!.header
        val index = header.indexOfFirst { it.lowercase().contains(column) }
        assertTrue(
            "the table of the guide has no column of " + column + " for the package " +
                manifest.name,
            index >= 0,
        )
        assertTrue(
            "the row of the package " + manifest.name + " holds no cell of " + column,
            index < row.cells.size,
        )
        return unquote(row.cells[index])
    }

    /**
     * The row of the guide that describes a package of the built-in index, with the header
     * of the table that holds it.
     */
    private fun rowOfTheGuide(manifest: ModelPackageManifest): GuideRow? {
        for (table in tablesOfTheGuide()) {
            for (row in table) {
                if (row.any { unquote(it) == manifest.name }) {
                    return GuideRow(table.first(), row)
                }
            }
        }
        return null
    }

    /**
     * The tables of the guide: the blocks of lines that begin with a bar.
     *
     * The first line of a block is the header of the table: it names the columns.
     */
    private fun tablesOfTheGuide(): List<List<List<String>>> {
        val tables = mutableListOf<List<List<String>>>()
        var table = mutableListOf<List<String>>()

        for (line in guide().split(Regex("\\r?\\n"))) {
            if (line.trim().startsWith("|")) {
                table.add(cellsOfLine(line))
            } else if (table.isNotEmpty()) {
                tables.add(table)
                table = mutableListOf()
            }
        }
        if (table.isNotEmpty()) {
            tables.add(table)
        }

        return tables
    }

    /**
     * The cells of a line of a table.
     *
     * The bars of the line hold the cells: the empty pieces at the two ends are dropped,
     * and every cell is trimmed.
     */
    private fun cellsOfLine(line: String): List<String> =
        line.trim().split("|").drop(1).dropLast(1).map { it.trim() }

    /**
     * The value of a cell, without the marks of the document.
     */
    private fun unquote(value: String): String =
        value.trim().replace("`", "").trim()

    /**
     * The key of a license: the name of the license without its case and without the
     * separators of the writing.
     *
     * The license is a closed value: the guide may write it as CC-BY-SA-4.0 or as
     * CC BY SA 4.0, but the NAME of the license may not change. The key keeps the family
     * of the license and its version: CC-BY-NC-4.0 is another key than CC-BY-SA-4.0.
     */
    private fun licenseKey(license: String): String =
        license.trim().trimEnd('.').uppercase().replace(Regex("[\\s_-]"), "")
}
