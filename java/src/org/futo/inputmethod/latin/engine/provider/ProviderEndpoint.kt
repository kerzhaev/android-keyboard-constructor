/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.provider

/**
 * The rule of the endpoint of a provider.
 *
 * There is ONE implementation of the rule, here: the screen uses it to warn the
 * user and the engine uses it to decide whether a request may be sent. The two
 * cannot disagree anymore.
 *
 * The rule of the contract:
 * - `https` is allowed for any host;
 * - `http` is only allowed towards a local server (localhost, 127.0.0.1, ::1 and
 *   the long form of the IPv6 loopback), because the API key would travel in
 *   clear text otherwise;
 * - an url without a scheme is refused;
 * - an url without a host is refused;
 * - the `/v1` segment is optional.
 */
object ProviderEndpoint {

    /** The hosts a plain http endpoint may point to. */
    private val LOOPBACK_HOSTS: Set<String> = setOf(
        "localhost",
        "127.0.0.1",
        "::1",
        "0:0:0:0:0:0:0:1",
    )

    private const val HTTP_SCHEME = "http"
    private const val HTTPS_SCHEME = "https"
    private const val SCHEME_SEPARATOR = "://"
    private const val V1_SEGMENT = "/v1"

    /** Why an endpoint is refused. */
    enum class Verdict {

        /** The endpoint may be used. */
        ALLOWED,

        /** The endpoint is empty. */
        EMPTY,

        /** The endpoint has no scheme: `api.openai.com` is not an url. */
        NO_SCHEME,

        /** The endpoint has no host: `https://` points nowhere. */
        EMPTY_HOST,

        /** The scheme is neither http nor https. */
        UNSUPPORTED_SCHEME,

        /** A plain http towards a host that is not local. */
        INSECURE,
    }

    /**
     * The verdict of the rule for [url].
     *
     * The url is read as it is: the scheme, then the host. The path, the query
     * string and the fragment are of no interest here.
     */
    fun check(url: String): Verdict {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            return Verdict.EMPTY
        }
        val scheme = schemeOf(trimmed) ?: return Verdict.NO_SCHEME
        if (scheme != HTTP_SCHEME && scheme != HTTPS_SCHEME) {
            return Verdict.UNSUPPORTED_SCHEME
        }
        val host = hostOf(trimmed)
        if (host.isEmpty()) {
            return Verdict.EMPTY_HOST
        }
        if (scheme == HTTPS_SCHEME) {
            return Verdict.ALLOWED
        }
        // A plain http only towards a local server: the API key would travel in
        // clear text to any other host.
        return if (isLoopbackHost(host)) Verdict.ALLOWED else Verdict.INSECURE
    }

    /** True when [url] may be used. */
    fun isAllowed(url: String): Boolean = check(url) == Verdict.ALLOWED

    /** True when [host] is a local one. */
    fun isLoopbackHost(host: String): Boolean =
        host.trim().trim('[', ']').lowercase() in LOOPBACK_HOSTS

    /**
     * The hosts a plain http endpoint may point to: the hosts of the rule.
     *
     * The accessor exists FOR THE PROOF of the agreement between the rule of the
     * endpoint and the configuration of the network security of the application:
     * the test reads the set through it and proves that the hosts of the
     * configuration are exactly these hosts.
     *
     * The set is read-only: the rule cannot be widened from the outside.
     */
    val loopbackHosts: Set<String> get() = LOOPBACK_HOSTS

    /**
     * The scheme of [url], in lower case, or null when it has none.
     */
    fun schemeOf(url: String): String? {
        val index = url.indexOf(SCHEME_SEPARATOR)
        if (index <= 0) return null
        return url.substring(0, index).lowercase()
    }

    /**
     * The host of [url], in lower case and without the brackets of an IPv6
     * literal.
     *
     * The host is empty when the url has none: `https://` points nowhere.
     */
    fun hostOf(url: String): String {
        val trimmed = url.trim()
        val afterScheme = trimmed.substringAfter(SCHEME_SEPARATOR, trimmed)
        val authority = afterScheme
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
        // The credentials of the url, if any, are not the host.
        val hostAndPort = authority.substringAfterLast('@')
        val host = if (hostAndPort.startsWith("[")) {
            val closing = hostAndPort.indexOf(']')
            if (closing < 0) "" else hostAndPort.substring(0, closing + 1).trim('[', ']')
        } else {
            hostAndPort.substringBefore(':')
        }
        return host.trim().lowercase()
    }

    /**
     * The url of the API of the endpoint, with the `/v1` segment.
     *
     * The segment is optional: it is added when it is missing and never twice.
     */
    fun v1Url(baseUrl: String): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        if (pathOf(trimmed).trimEnd('/').endsWith(V1_SEGMENT)) {
            return trimmed
        }
        return trimmed + V1_SEGMENT
    }

    /**
     * The path of [url], without the query string and without the fragment.
     */
    fun pathOf(url: String): String {
        val schemeEnd = url.indexOf(SCHEME_SEPARATOR)
        if (schemeEnd < 0) return ""
        val afterScheme = url.substring(schemeEnd + SCHEME_SEPARATOR.length)
        val pathStart = afterScheme.indexOf('/')
        if (pathStart < 0) return ""
        val path = afterScheme.substring(pathStart)
        val cut = path.indexOfFirst { character -> character == '?' || character == '#' }
        return if (cut >= 0) path.substring(0, cut) else path
    }
}
